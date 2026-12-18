package org.telegram.ui.Components;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Rect;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.KatGifEncoder;
import org.telegram.messenger.video.WebmEncoder;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

/** Kat: converts stickers (webp, webm, tgs) to PNG, GIF or Lottie JSON, and GIFs (mp4) to video stickers. */
public class KatStickerTools {

    public interface Progress {
        void onProgress(float progress);

        boolean isCancelled();
    }

    private static final int GIF_MAX_FRAMES = 240;
    private static final int GIF_MAX_FPS = 30;

    // ---------- frames ----------

    /** The frames of an animation, one after the other, with the time of each in milliseconds. */
    private abstract static class Frames {
        int width, height, durationMs;

        /** Draws the next frame into `bitmap` (width × height) and returns its time, or -1 at the end. */
        abstract int next(Bitmap bitmap);

        abstract void close();
    }

    private static class LottieFrames extends Frames {
        final RLottieNative lottie;
        final int count, fps;
        int frame;

        LottieFrames(File file, int size) throws IOException {
            lottie = RLottieNative.createFromFile(file.getAbsolutePath());
            if (lottie == null) {
                throw new IOException("not a lottie file");
            }
            count = lottie.getFrameCount();
            fps = Math.max(1, lottie.getFps());
            width = height = size;
            durationMs = count * 1000 / fps;
        }

        @Override
        int next(Bitmap bitmap) {
            if (frame >= count) {
                return -1;
            }
            bitmap.eraseColor(0);
            lottie.getFrame(frame, bitmap, true);
            return (frame++) * 1000 / fps;
        }

        @Override
        void close() {
            lottie.recycle();
        }
    }

    private static class VideoFrames extends Frames {
        final AnimatedFileNative decoder;
        final int[] meta = new int[8];
        int lastTime = -1, empty;

        VideoFrames(File file, int account) throws IOException {
            decoder = AnimatedFileNative.createDecoderFrom(file.getAbsolutePath(), meta, account, 0, null, false);
            if (decoder == null || decoder.getWidth() <= 0 || decoder.getHeight() <= 0) {
                throw new IOException("cannot decode " + file);
            }
            width = decoder.getWidth();
            height = decoder.getHeight();
            durationMs = meta[4];
        }

        void seek(long ms) {
            decoder.seekToMs(ms, true);
        }

        @Override
        int next(Bitmap bitmap) {
            while (empty < 6) {
                bitmap.eraseColor(0);
                if (decoder.getVideoFrame(bitmap, false, 0, 0, false) == 0) {
                    empty++;
                    continue;
                }
                final int time = meta[3];
                if (time < lastTime) {
                    return -1;  // it went back to the start
                }
                lastTime = time;
                return time;
            }
            return -1;
        }

        @Override
        void close() {
            decoder.recycle();
        }
    }

    private static Frames open(File file, int kind, int account) throws IOException {
        if (kind == KIND_TGS) {
            return new LottieFrames(file, 512);
        }
        return new VideoFrames(file, account);
    }

    public static final int KIND_WEBP = 0, KIND_WEBM = 1, KIND_TGS = 2;

    // ---------- conversions ----------

    /** The first frame (or the only picture) as PNG. */
    public static void toPng(File src, int kind, int account, File out) throws IOException {
        Bitmap bitmap;
        if (kind == KIND_WEBP) {
            bitmap = BitmapFactory.decodeFile(src.getAbsolutePath());
            if (bitmap == null) {
                throw new IOException("cannot decode " + src);
            }
        } else {
            final Frames frames = open(src, kind, account);
            try {
                bitmap = Bitmap.createBitmap(frames.width, frames.height, Bitmap.Config.ARGB_8888);
                if (frames.next(bitmap) < 0) {
                    throw new IOException("no frames");
                }
            } finally {
                frames.close();
            }
        }
        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, os);
        } finally {
            bitmap.recycle();
        }
    }

    /** The whole animation as a looping GIF, at most 30 frames a second. */
    public static void toGif(File src, int kind, int account, File out, Progress progress) throws IOException {
        if (kind == KIND_WEBP) {
            final Bitmap bitmap = BitmapFactory.decodeFile(src.getAbsolutePath());
            if (bitmap == null) {
                throw new IOException("cannot decode " + src);
            }
            final int[] pixels = new int[bitmap.getWidth() * bitmap.getHeight()];
            bitmap.getPixels(pixels, 0, bitmap.getWidth(), 0, 0, bitmap.getWidth(), bitmap.getHeight());
            final ArrayList<int[]> one = new ArrayList<>();
            one.add(pixels);
            try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out))) {
                final KatGifEncoder gif = new KatGifEncoder(os, bitmap.getWidth(), bitmap.getHeight());
                gif.start(one);
                gif.addFrame(pixels, 100);
                gif.finish();
            }
            bitmap.recycle();
            return;
        }
        // first pass: which frames to keep (at most 30 a second), their times, and some of them for the colours
        final List<Integer> times = new ArrayList<>();
        final List<int[]> samples = new ArrayList<>();
        int width, height, duration;
        Frames frames = open(src, kind, account);
        try {
            width = frames.width;
            height = frames.height;
            duration = frames.durationMs;
            final int sampleEvery = Math.max(1, (int) (Math.max(1, duration) * GIF_MAX_FPS / 1000L / 12));
            final Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            int lastKept = -1_000_000, time;
            while ((time = frames.next(bitmap)) >= 0 && times.size() < GIF_MAX_FRAMES) {
                if (progress != null && progress.isCancelled()) {
                    throw new IOException("cancelled");
                }
                if (time - lastKept < 1000 / GIF_MAX_FPS - 2) {
                    continue;
                }
                lastKept = time;
                if (times.size() % sampleEvery == 0) {
                    final int[] pixels = new int[width * height];
                    bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
                    samples.add(pixels);
                }
                times.add(time);
                if (progress != null && duration > 0) {
                    progress.onProgress(0.3f * Math.min(1f, time / (float) duration));
                }
            }
            bitmap.recycle();
        } finally {
            frames.close();
        }
        if (times.isEmpty()) {
            throw new IOException("no frames");
        }
        final int end = Math.max(duration, times.get(times.size() - 1) + 1000 / GIF_MAX_FPS);
        // second pass: the same frames again, written one by one
        frames = open(src, kind, account);
        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out))) {
            final KatGifEncoder gif = new KatGifEncoder(os, width, height);
            gif.start(samples);
            samples.clear();
            final Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            final int[] pixels = new int[width * height];
            int index = 0, time;
            while (index < times.size() && (time = frames.next(bitmap)) >= 0) {
                if (progress != null && progress.isCancelled()) {
                    throw new IOException("cancelled");
                }
                if (time < times.get(index)) {
                    continue;
                }
                bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
                final int to = index + 1 < times.size() ? times.get(index + 1) : end;
                // delays in hundredths, without drifting from the real times
                gif.addFrame(pixels, Math.round(to / 10f) - Math.round(time / 10f));
                index++;
                if (progress != null) {
                    progress.onProgress(0.3f + 0.7f * index / times.size());
                }
            }
            bitmap.recycle();
            gif.finish();
        } finally {
            frames.close();
        }
    }

    private static boolean isGzip(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            return in.read() == 0x1f && in.read() == 0x8b;
        }
    }

    /** The sticker as it is sent: a tgs is a gzipped Lottie JSON, which Telegram keeps unzipped once downloaded. */
    public static void original(File src, int kind, File out) throws IOException {
        if (kind == KIND_TGS && !isGzip(src)) {
            try (InputStream in = new FileInputStream(src); OutputStream os = new java.util.zip.GZIPOutputStream(new FileOutputStream(out))) {
                AndroidUtilitiesCopy.copy(in, os);
            }
        } else {
            try (InputStream in = new FileInputStream(src); OutputStream os = new FileOutputStream(out)) {
                AndroidUtilitiesCopy.copy(in, os);
            }
        }
    }

    private static class AndroidUtilitiesCopy {
        static void copy(InputStream in, OutputStream os) throws IOException {
            final byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) {
                os.write(buffer, 0, n);
            }
        }
    }

    /** The Lottie JSON of a tgs, for Lottie editors. */
    public static void tgsToJson(File src, File out) throws IOException {
        try (InputStream in = isGzip(src) ? new GZIPInputStream(new FileInputStream(src)) : new FileInputStream(src); OutputStream os = new FileOutputStream(out)) {
            final byte[] buffer = new byte[8192];
            long total = 0;
            int n;
            while ((n = in.read(buffer)) != -1) {
                total += n;
                if (total > 16 * 1024 * 1024) {
                    throw new IOException("too big");
                }
                os.write(buffer, 0, n);
            }
        }
    }

    // ---------- GIF to video sticker ----------

    public static final int STICKER_MAX_MS = 3000;
    private static final long STICKER_MAX_SIZE = 255 * 1024;

    /**
     * A part of a GIF (an mp4 without sound) as a video sticker: VP9 webm, 512 px on its longest side,
     * 30 frames a second, at most 3 seconds and 256 KB.
     */
    public static void gifToSticker(File src, int account, long startMs, long endMs, File out, Progress progress) throws IOException {
        endMs = Math.min(endMs, startMs + STICKER_MAX_MS);
        long bitrate = 600_000;
        for (int attempt = 0; attempt < 4; attempt++) {
            encodeSticker(src, account, startMs, endMs, out, bitrate, progress);
            final long size = out.length();
            if (size > 0 && size <= STICKER_MAX_SIZE) {
                return;
            }
            if (size <= 0) {
                throw new IOException("encoder failed");
            }
            bitrate = (long) (bitrate * (STICKER_MAX_SIZE / (double) size) * 0.85);
            out.delete();
        }
        throw new IOException("too big");
    }

    private static void encodeSticker(File src, int account, long startMs, long endMs, File out, long bitrate, Progress progress) throws IOException {
        final VideoFrames frames = new VideoFrames(src, account);
        long ptr = 0;
        try {
            final float scale = 512f / Math.max(frames.width, frames.height);
            final int w = Math.max(2, Math.round(frames.width * scale) & ~1), h = Math.max(2, Math.round(frames.height * scale) & ~1);
            final int fps = 30;
            ptr = WebmEncoder.katCreate(out.getAbsolutePath(), w, h, fps, bitrate);
            if (ptr == 0) {
                throw new IOException("no encoder");
            }
            Bitmap source = Bitmap.createBitmap(frames.width, frames.height, Bitmap.Config.ARGB_8888);
            final Bitmap target = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            final Canvas canvas = new Canvas(target);
            final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            final Rect to = new Rect(0, 0, w, h);
            final ByteBuffer buffer = ByteBuffer.allocateDirect(target.getByteCount());
            if (startMs > 0) {
                frames.seek(startMs);
            }
            int shownTime = frames.next(source);
            if (shownTime < 0) {
                throw new IOException("no frames");
            }
            final int count = (int) Math.max(1, Math.ceil((endMs - startMs) * fps / 1000.0));
            Bitmap spare = Bitmap.createBitmap(frames.width, frames.height, Bitmap.Config.ARGB_8888);
            int spareTime = -2;
            for (int i = 0; i < count; i++) {
                if (progress != null && progress.isCancelled()) {
                    throw new IOException("cancelled");
                }
                final long want = startMs + i * 1000L / fps;
                // move on while the next decoded frame is not later than the wanted time
                while (true) {
                    if (spareTime == -2) {
                        spareTime = frames.next(spare);
                    }
                    if (spareTime < 0 || spareTime > want) {
                        break;
                    }
                    // the newer frame replaces the shown one (drawing it on top would keep the old pixels where it is transparent)
                    final Bitmap shown = source;
                    source = spare;
                    spare = shown;
                    shownTime = spareTime;
                    spareTime = -2;
                }
                canvas.drawColor(0, PorterDuff.Mode.CLEAR);
                canvas.drawBitmap(source, null, to, paint);
                buffer.rewind();
                target.copyPixelsToBuffer(buffer);
                buffer.flip();
                if (!WebmEncoder.katWrite(ptr, buffer, w, h)) {
                    throw new IOException("write failed at " + i);
                }
                if (progress != null) {
                    progress.onProgress((i + 1f) / count);
                }
            }
            source.recycle();
            spare.recycle();
            target.recycle();
        } finally {
            if (ptr != 0) {
                WebmEncoder.stop(ptr);
            }
            frames.close();
        }
    }

    /** The first frame of a part of a GIF, as a webp, to show it before it is sent or added. */
    public static void stickerPreview(File src, int account, long startMs, File out) throws IOException {
        final VideoFrames frames = new VideoFrames(src, account);
        try {
            final Bitmap bitmap = Bitmap.createBitmap(frames.width, frames.height, Bitmap.Config.ARGB_8888);
            if (startMs > 0) {
                frames.seek(startMs);
            }
            if (frames.next(bitmap) < 0) {
                throw new IOException("no frames");
            }
            final float scale = 512f / Math.max(frames.width, frames.height);
            final Bitmap scaled = Bitmap.createScaledBitmap(bitmap, Math.round(frames.width * scale), Math.round(frames.height * scale), true);
            try (OutputStream os = new FileOutputStream(out)) {
                scaled.compress(Bitmap.CompressFormat.WEBP, 90, os);
            }
            bitmap.recycle();
            scaled.recycle();
        } finally {
            frames.close();
        }
    }
}
