package org.telegram.messenger;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * A small animated GIF writer: one palette for the whole animation (median cut, 255 colours plus a
 * transparent one), each frame compressed with LZW. Pixels with little alpha become transparent.
 */
public class KatGifEncoder {

    private final OutputStream out;
    private final int width, height;
    private int[] palette;            // up to 255 colours, index + 1 in the file (0 is transparent)
    private final byte[] table = new byte[32768];  // RGB555 -> index in the file
    private final byte[] indices;
    private Lzw lzw;

    public KatGifEncoder(OutputStream out, int width, int height) {
        this.out = out;
        this.width = width;
        this.height = height;
        this.indices = new byte[width * height];
    }

    /** The palette comes from sample frames (ARGB), before the first frame is added. */
    public void start(List<int[]> samples) throws IOException {
        final int[] histogram = new int[32768];
        for (int[] frame : samples) {
            for (int p : frame) {
                if ((p >>> 24) >= 128) {
                    histogram[rgb555(p)]++;
                }
            }
        }
        palette = medianCut(histogram, 255);
        for (int c = 0; c < 32768; c++) {
            final int r = (c >> 10 & 31) << 3 | 4, g = (c >> 5 & 31) << 3 | 4, b = (c & 31) << 3 | 4;
            int best = 0, bestDistance = Integer.MAX_VALUE;
            for (int i = 0; i < palette.length; i++) {
                final int dr = r - (palette[i] >> 16 & 255), dg = g - (palette[i] >> 8 & 255), db = b - (palette[i] & 255);
                final int d = dr * dr * 3 + dg * dg * 4 + db * db * 2;
                if (d < bestDistance) {
                    bestDistance = d;
                    best = i;
                }
            }
            table[c] = (byte) (best + 1);
        }

        out.write("GIF89a".getBytes());
        writeShort(width);
        writeShort(height);
        out.write(0xF7);  // global colour table of 256 entries
        out.write(0);
        out.write(0);
        final byte[] colors = new byte[256 * 3];
        for (int i = 0; i < palette.length; i++) {
            colors[(i + 1) * 3] = (byte) (palette[i] >> 16);
            colors[(i + 1) * 3 + 1] = (byte) (palette[i] >> 8);
            colors[(i + 1) * 3 + 2] = (byte) palette[i];
        }
        out.write(colors);
        // loop for ever
        out.write(new byte[]{0x21, (byte) 0xFF, 0x0B});
        out.write("NETSCAPE2.0".getBytes());
        out.write(new byte[]{0x03, 0x01, 0x00, 0x00, 0x00});
    }

    /** Adds a frame of ARGB pixels shown for `delay` hundredths of a second. */
    public void addFrame(int[] argb, int delay) throws IOException {
        for (int i = 0; i < argb.length; i++) {
            final int p = argb[i];
            indices[i] = (p >>> 24) < 128 ? 0 : table[rgb555(p)];
        }
        // graphic control: restore to background (so transparent parts stay clear), transparent index 0
        out.write(new byte[]{0x21, (byte) 0xF9, 0x04, 0x09});
        writeShort(Math.max(2, delay));
        out.write(0);
        out.write(0);
        out.write(0x2C);
        writeShort(0);
        writeShort(0);
        writeShort(width);
        writeShort(height);
        out.write(0);
        out.write(8);
        if (lzw == null) {
            lzw = new Lzw(out);
        }
        lzw.encode(indices);
        out.write(0);
    }

    public void finish() throws IOException {
        out.write(0x3B);
        out.flush();
    }

    private void writeShort(int v) throws IOException {
        out.write(v & 255);
        out.write(v >> 8 & 255);
    }

    private static int rgb555(int p) {
        return (p >> 9 & 0x7C00) | (p >> 6 & 0x3E0) | (p >> 3 & 0x1F);
    }

    // ---------- palette ----------

    private static int[] medianCut(int[] histogram, int max) {
        final List<Integer> colors = new ArrayList<>();
        for (int c = 0; c < histogram.length; c++) {
            if (histogram[c] > 0) colors.add(c);
        }
        if (colors.isEmpty()) {
            return new int[]{0};
        }
        final List<List<Integer>> boxes = new ArrayList<>();
        boxes.add(colors);
        while (boxes.size() < max) {
            // split the box that covers most pixels times its widest range
            int pick = -1;
            long pickScore = 0;
            for (int i = 0; i < boxes.size(); i++) {
                final List<Integer> box = boxes.get(i);
                if (box.size() < 2) continue;
                long count = 0;
                for (int c : box) count += histogram[c];
                final long score = count * range(box)[0];
                if (score > pickScore) {
                    pickScore = score;
                    pick = i;
                }
            }
            if (pick < 0) break;
            final List<Integer> box = boxes.remove(pick);
            final int channel = range(box)[1];
            Collections.sort(box, (a, b) -> Integer.compare(channelOf(a, channel), channelOf(b, channel)));
            long total = 0;
            for (int c : box) total += histogram[c];
            long seen = 0;
            int cut = 1;
            for (int i = 0; i < box.size() - 1; i++) {
                seen += histogram[box.get(i)];
                if (seen * 2 >= total) {
                    cut = i + 1;
                    break;
                }
                cut = i + 1;
            }
            boxes.add(new ArrayList<>(box.subList(0, cut)));
            boxes.add(new ArrayList<>(box.subList(cut, box.size())));
        }
        final int[] result = new int[boxes.size()];
        for (int i = 0; i < boxes.size(); i++) {
            long r = 0, g = 0, b = 0, n = 0;
            for (int c : boxes.get(i)) {
                final int w = histogram[c];
                r += (long) ((c >> 10 & 31) << 3 | 4) * w;
                g += (long) ((c >> 5 & 31) << 3 | 4) * w;
                b += (long) ((c & 31) << 3 | 4) * w;
                n += w;
            }
            n = Math.max(1, n);
            result[i] = (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
        }
        return result;
    }

    private static int channelOf(int c, int channel) {
        return channel == 0 ? c >> 10 & 31 : channel == 1 ? c >> 5 & 31 : c & 31;
    }

    /** {widest range, its channel} */
    private static int[] range(List<Integer> box) {
        final int[] min = {31, 31, 31}, max = {0, 0, 0};
        for (int c : box) {
            for (int ch = 0; ch < 3; ch++) {
                final int v = channelOf(c, ch);
                if (v < min[ch]) min[ch] = v;
                if (v > max[ch]) max[ch] = v;
            }
        }
        int best = 0;
        for (int ch = 1; ch < 3; ch++) {
            if (max[ch] - min[ch] > max[best] - min[best]) best = ch;
        }
        return new int[]{max[best] - min[best], best};
    }

    // ---------- LZW, as GIF wants it ----------

    private static class Lzw {
        private static final int CLEAR = 256, END = 257, MAX = 4096;
        private final OutputStream out;
        private final int[] codes = new int[MAX << 8];
        private final int[] stamps = new int[MAX << 8];
        private int generation = 1;
        private int bits = 9, maxCode = 511, next = 258;
        private boolean clearFlag;
        private int accumulator, accumulated;
        private final byte[] block = new byte[256];
        private int blockSize;

        Lzw(OutputStream out) {
            this.out = out;
        }

        void encode(byte[] pixels) throws IOException {
            generation++;
            bits = 9;
            maxCode = 511;
            next = 258;
            clearFlag = false;
            accumulator = 0;
            accumulated = 0;
            blockSize = 0;
            output(CLEAR);
            int prefix = pixels[0] & 255;
            for (int i = 1; i < pixels.length; i++) {
                final int k = pixels[i] & 255;
                final int key = prefix << 8 | k;
                if (stamps[key] == generation) {
                    prefix = codes[key];
                    continue;
                }
                output(prefix);
                prefix = k;
                if (next < MAX) {
                    codes[key] = next++;
                    stamps[key] = generation;
                } else {
                    generation++;
                    next = 258;
                    clearFlag = true;
                    output(CLEAR);
                }
            }
            output(prefix);
            output(END);
            if (accumulated > 0) {
                byteOut(accumulator & 255);
            }
            flushBlock();
        }

        private void output(int code) throws IOException {
            accumulator |= code << accumulated;
            accumulated += bits;
            while (accumulated >= 8) {
                byteOut(accumulator & 255);
                accumulator >>>= 8;
                accumulated -= 8;
            }
            if (next > maxCode || clearFlag) {
                if (clearFlag) {
                    bits = 9;
                    maxCode = 511;
                    clearFlag = false;
                } else {
                    bits++;
                    maxCode = bits == 12 ? MAX : (1 << bits) - 1;
                }
            }
        }

        private void byteOut(int b) throws IOException {
            block[blockSize++] = (byte) b;
            if (blockSize == 255) {
                flushBlock();
            }
        }

        private void flushBlock() throws IOException {
            if (blockSize > 0) {
                out.write(blockSize);
                out.write(block, 0, blockSize);
                blockSize = 0;
            }
        }
    }
}
