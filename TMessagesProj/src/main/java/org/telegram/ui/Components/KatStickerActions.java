package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.VideoEditedInfo;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.ContentPreviewViewer;
import org.telegram.ui.Components.Paint.Views.StickerMakerView;
import org.telegram.ui.PhotoViewer;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

import java.io.File;
import java.util.ArrayList;

/** Kat: "Download sticker" with a choice of formats, and "Create sticker" from photos and GIFs in chats. */
public class KatStickerActions {

    // ---------- download ----------

    private static final int ORIGINAL = 0, PNG = 1, GIF = 2, JSON = 3;

    public static boolean canSave(MessageObject message) {
        return message != null && message.getDocument() != null && (message.isSticker() || message.isAnimatedSticker() || message.isVideoSticker())
            && !message.isAnimatedEmoji() && !message.isDice();
    }

    public static void showSaveSticker(BaseFragment fragment, TLRPC.Document document) {
        final Activity activity = fragment == null ? null : fragment.getParentActivity();
        if (activity == null || document == null) {
            return;
        }
        final File file = FileLoader.getInstance(fragment.getCurrentAccount()).getPathToAttach(document, true);
        if (file == null || !file.exists()) {
            BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.KatStickerNotLoaded)).show();
            return;
        }
        final int kind = MessageObject.isAnimatedStickerDocument(document, true) ? KatStickerTools.KIND_TGS
            : MessageObject.isVideoStickerDocument(document) ? KatStickerTools.KIND_WEBM : KatStickerTools.KIND_WEBP;
        final ArrayList<CharSequence> labels = new ArrayList<>();
        final ArrayList<Integer> formats = new ArrayList<>();
        final String original = kind == KatStickerTools.KIND_TGS ? "TGS" : kind == KatStickerTools.KIND_WEBM ? "WEBM" : "WEBP";
        labels.add(LocaleController.formatString(R.string.KatStickerFormatOriginal, original));
        formats.add(ORIGINAL);
        if (kind == KatStickerTools.KIND_WEBP) {
            labels.add("PNG");
            formats.add(PNG);
        } else {
            labels.add(getString(R.string.KatStickerFormatGif));
            formats.add(GIF);
            labels.add(getString(R.string.KatStickerFormatPngFrame));
            formats.add(PNG);
            if (kind == KatStickerTools.KIND_TGS) {
                labels.add(getString(R.string.KatStickerFormatJson));
                formats.add(JSON);
            }
        }
        new AlertDialog.Builder(activity, fragment.getResourceProvider())
            .setTitle(getString(R.string.KatStickerDownload))
            .setItems(labels.toArray(new CharSequence[0]), (d, which) -> save(fragment, document, file, kind, formats.get(which)))
            .setNegativeButton(getString(R.string.Cancel), null)
            .show();
    }

    private static void save(BaseFragment fragment, TLRPC.Document document, File file, int kind, int format) {
        final String base = "sticker_" + document.id;
        final String originalExt = kind == KatStickerTools.KIND_TGS ? ".tgs" : kind == KatStickerTools.KIND_WEBM ? ".webm" : ".webp";
        final String ext = format == ORIGINAL ? originalExt : format == PNG ? ".png" : format == GIF ? ".gif" : ".json";
        final String mime = format == ORIGINAL ? (kind == KatStickerTools.KIND_TGS ? "application/x-tgsticker" : document.mime_type)
            : format == PNG ? "image/png" : format == GIF ? "image/gif" : "application/json";
        final File dir = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "kat_stickers");
        dir.mkdirs();
        final File out = new File(dir, base + ext);
        final AlertDialog progress = new AlertDialog(fragment.getParentActivity(), format == GIF ? AlertDialog.ALERT_TYPE_LOADING : AlertDialog.ALERT_TYPE_SPINNER);
        if (format == GIF) {
            progress.setMessage(getString(R.string.KatStickerConverting));
        }
        final boolean[] cancelled = {false};
        progress.setOnCancelListener(d -> cancelled[0] = true);
        progress.setCanCancel(true);
        progress.showDelayed(250);
        final int account = fragment.getCurrentAccount();
        new Thread(() -> {
            boolean ok = false;
            try {
                if (format == ORIGINAL) {
                    KatStickerTools.original(file, kind, out);
                } else if (format == PNG) {
                    KatStickerTools.toPng(file, kind, account, out);
                } else if (format == JSON) {
                    KatStickerTools.tgsToJson(file, out);
                } else {
                    KatStickerTools.toGif(file, kind, account, out, new KatStickerTools.Progress() {
                        @Override
                        public void onProgress(float p) {
                            AndroidUtilities.runOnUIThread(() -> progress.setProgress((int) (p * 100)));
                        }

                        @Override
                        public boolean isCancelled() {
                            return cancelled[0];
                        }
                    });
                }
                ok = out.exists() && out.length() > 0;
            } catch (Throwable e) {
                FileLog.e(e);
            }
            final boolean success = ok;
            AndroidUtilities.runOnUIThread(() -> {
                progress.dismiss();
                if (cancelled[0]) {
                    out.delete();
                } else if (success) {
                    saveToDownloads(fragment, out, out.getName(), mime);
                } else {
                    BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.KatStickerConvertFailed)).show();
                }
            });
        }, "KatStickerConvert").start();
    }

    static void saveToDownloads(BaseFragment fragment, File file, String name, String mime) {
        MediaController.saveFile(file.getAbsolutePath(), fragment.getParentActivity(), 2, name, mime, uri -> AndroidUtilities.runOnUIThread(() -> {
            if (uri != null) {
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.ic_download, AndroidUtilities.replaceTags(getString(R.string.KatStickerSaved))).show();
            }
        }));
    }

    // ---------- create sticker ----------

    public static boolean canCreateFromPhoto(ChatActivity chat, MessageObject message) {
        return chat != null && message != null && message.isPhoto() && !message.isLivePhoto() && !chat.isPeerNoForwards() && !message.messageOwner.noforwards
            && message.messageOwner.ttl == 0 && !message.needDrawBluredPreview();
    }

    public static boolean canCreateFromGif(ChatActivity chat, MessageObject message) {
        return chat != null && message != null && message.isGif() && !chat.isPeerNoForwards() && !message.messageOwner.noforwards && message.messageOwner.ttl == 0
            && !message.needDrawBluredPreview();
    }

    private static File localFile(int account, MessageObject message) {
        if (!TextUtils.isEmpty(message.messageOwner.attachPath)) {
            final File file = new File(message.messageOwner.attachPath);
            if (file.exists()) {
                return file;
            }
        }
        final File file = FileLoader.getInstance(account).getPathToMessage(message.messageOwner, true);
        if (file != null && file.exists()) {
            return file;
        }
        final File other = FileLoader.getInstance(account).getPathToMessage(message.messageOwner);
        return other != null && other.exists() ? other : null;
    }

    /** Gives the file of a message, downloading it first (with a spinner) when it is not on the device yet. */
    private static void withLocalFile(ChatActivity chat, MessageObject message, Utilities.Callback<File> then) {
        final int account = chat.getCurrentAccount();
        final File ready = localFile(account, message);
        if (ready != null) {
            then.run(ready);
            return;
        }
        if (message.isPhoto()) {
            final TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, AndroidUtilities.getPhotoSize());
            if (size == null) {
                BulletinFactory.of(chat).createErrorBulletin(getString(R.string.KatStickerConvertFailed)).show();
                return;
            }
            FileLoader.getInstance(account).loadFile(ImageLocation.getForObject(size, message.photoThumbsObject), message, "jpg", FileLoader.PRIORITY_HIGH, 0);
        } else {
            FileLoader.getInstance(account).loadFile(message.getDocument(), message, FileLoader.PRIORITY_HIGH, 0);
        }
        final AlertDialog progress = new AlertDialog(chat.getParentActivity(), AlertDialog.ALERT_TYPE_SPINNER);
        final boolean[] cancelled = {false};
        progress.setCanCancel(true);
        progress.setOnCancelListener(d -> cancelled[0] = true);
        progress.showDelayed(150);
        final long started = System.currentTimeMillis();
        final Runnable[] check = new Runnable[1];
        check[0] = () -> {
            if (cancelled[0] || chat.getParentActivity() == null) {
                progress.dismiss();
                return;
            }
            final File file = localFile(account, message);
            if (file != null) {
                progress.dismiss();
                then.run(file);
            } else if (System.currentTimeMillis() - started > 60_000) {
                progress.dismiss();
                BulletinFactory.of(chat).createErrorBulletin(getString(R.string.KatStickerConvertFailed)).show();
            } else {
                AndroidUtilities.runOnUIThread(check[0], 300);
            }
        };
        AndroidUtilities.runOnUIThread(check[0], 300);
    }

    /** Opens Telegram's own sticker maker with the photo of a message, as when choosing it from the gallery. */
    public static void createFromPhoto(ChatActivity chat, MessageObject message) {
        withLocalFile(chat, message, file -> openPhotoSticker(chat, file));
    }

    private static void openPhotoSticker(ChatActivity chat, File file) {
        final ArrayList<Object> photos = new ArrayList<>();
        photos.add(new MediaController.PhotoEntry(0, 0, 0, file.getAbsolutePath(), 0, false, 0, 0, 0));
        PhotoViewer.getInstance().setParentActivity(chat, chat.getResourceProvider());
        PhotoViewer.getInstance().openPhotoForSelect(photos, 0, PhotoViewer.SELECT_TYPE_STICKER, false, new PhotoViewer.EmptyPhotoViewerProvider() {
            @Override
            public boolean allowCaption() {
                return false;
            }

            @Override
            public boolean isEditingSticker() {
                return true;
            }
        }, chat);
        PhotoViewer.getInstance().enableStickerMode(null, null, false, null);
        PhotoViewer.getInstance().prepareSegmentImage();
        ContentPreviewViewer.getInstance().setStickerSetForCustomSticker(null);
    }

    public static void createFromGif(ChatActivity chat, MessageObject message) {
        withLocalFile(chat, message, file -> chat.showDialog(new GifStickerSheet(chat, message, file)));
    }

    /** Chooses up to 3 seconds of a GIF, makes a video sticker of them and offers Telegram's usual choices for it. */
    private static class GifStickerSheet extends BottomSheet {

        private final ChatActivity chat;
        private final File file;
        private long durationMs;
        private float left = 0, right = 1;
        private final TextView rangeView;
        private final ButtonWithCounterView button;
        private boolean working;

        GifStickerSheet(ChatActivity chat, MessageObject message, File file) {
            super(chat.getParentActivity(), false, chat.getResourceProvider());
            this.chat = chat;
            this.file = file;
            fixNavigationBar();
            final Context context = getContext();
            final Theme.ResourcesProvider rp = chat.getResourceProvider();

            final LinearLayout layout = new LinearLayout(context);
            layout.setOrientation(LinearLayout.VERTICAL);
            layout.setPadding(dp(16), dp(16), dp(16), dp(8));

            final TextView title = new TextView(context);
            title.setText(getString(R.string.KatCreateSticker));
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
            title.setTypeface(AndroidUtilities.bold());
            title.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, rp));
            layout.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 12));

            final BackupImageView preview = new BackupImageView(context);
            preview.getImageReceiver().setAllowStartAnimation(true);
            preview.getImageReceiver().setAutoRepeat(1);
            preview.getImageReceiver().setAspectFit(true);
            final TLRPC.Document document = message.getDocument();
            final TLRPC.PhotoSize thumb = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, 320);
            preview.getImageReceiver().setImage(ImageLocation.getForDocument(document), ImageLoaderFilter.AUTOPLAY, ImageLocation.getForDocument(thumb, document), "b", document.size, null, message, 0);
            layout.addView(preview, LayoutHelper.createLinear(200, 200, Gravity.CENTER_HORIZONTAL, 0, 0, 0, 12));

            // the real length of the file; the one in the message is rounded to seconds
            final int[] fileInfo = new int[org.telegram.ui.Components.voip.AnimatedFileInfo.PARAM_NUM_COUNT];
            AnimatedFileNative.getVideoInfo(file.getAbsolutePath(), fileInfo, 0);
            durationMs = fileInfo[org.telegram.ui.Components.voip.AnimatedFileInfo.PARAM_NUM_DURATION];
            if (durationMs <= 0) {
                durationMs = (long) (message.getDuration() * 1000);
            }

            rangeView = new TextView(context);
            rangeView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            rangeView.setGravity(Gravity.CENTER);
            rangeView.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, rp));

            if (durationMs > KatStickerTools.STICKER_MAX_MS) {
                right = KatStickerTools.STICKER_MAX_MS / (float) durationMs;
                final VideoTimelinePlayView timeline = new VideoTimelinePlayView(context);
                timeline.setMode(VideoTimelinePlayView.MODE_VIDEO);
                timeline.setMaxProgressDiff(KatStickerTools.STICKER_MAX_MS / (float) durationMs);
                timeline.setMinProgressDiff(Math.min(1f, 300f / durationMs));
                timeline.setVideoPath(file.getAbsolutePath(), 0, left, right, 0);
                timeline.setDelegate(new VideoTimelinePlayView.VideoTimelineViewDelegate() {
                    @Override
                    public void onLeftProgressChanged(float progress) {
                        left = progress;
                        right = timeline.getRightProgress();
                        updateRange();
                    }

                    @Override
                    public void onRightProgressChanged(float progress) {
                        right = progress;
                        left = timeline.getLeftProgress();
                        updateRange();
                    }

                    @Override
                    public void onPlayProgressChanged(float progress) {
                    }

                    @Override
                    public void didStartDragging(int type) {
                    }

                    @Override
                    public void didStopDragging(int type) {
                    }
                });
                layout.addView(timeline, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 58, 0, 0, 0, 4));
            }
            layout.addView(rangeView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 4));

            final TextView info = new TextView(context);
            info.setText(getString(R.string.KatCreateStickerGifInfo));
            info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            info.setGravity(Gravity.CENTER);
            info.setTextColor(Theme.getColor(Theme.key_dialogTextGray3, rp));
            layout.addView(info, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 8, 0, 8, 12));

            button = new ButtonWithCounterView(context, rp);
            button.setText(getString(R.string.KatCreateSticker), false);
            button.setOnClickListener(v -> make());
            layout.addView(button, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));

            updateRange();
            setCustomView(layout);
        }

        private long startMs() {
            return durationMs > 0 ? (long) (left * durationMs) : 0;
        }

        private long endMs() {
            if (durationMs <= 0) {
                return KatStickerTools.STICKER_MAX_MS;
            }
            return Math.min((long) (right * durationMs), startMs() + KatStickerTools.STICKER_MAX_MS);
        }

        private void updateRange() {
            if (durationMs <= 0) {
                rangeView.setText("");
                return;
            }
            rangeView.setText(LocaleController.formatString(R.string.KatCreateStickerRange, seconds(startMs()), seconds(endMs())));
        }

        private static String seconds(long ms) {
            return String.format(LocaleController.getInstance().getCurrentLocale(), "%.1f", ms / 1000f);
        }

        private void make() {
            if (working) {
                return;
            }
            working = true;
            button.setLoading(true);
            setCanDismissWithSwipe(false);
            final int account = chat.getCurrentAccount();
            final long start = startMs(), end = endMs();
            final File dir = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "kat_stickers");
            dir.mkdirs();
            final File webm = new File(dir, "gif_sticker_" + System.currentTimeMillis() + ".webm");
            final File preview = new File(dir, "gif_sticker_" + System.currentTimeMillis() + ".webp");
            new Thread(() -> {
                boolean ok = false;
                try {
                    KatStickerTools.stickerPreview(file, account, start, preview);
                    KatStickerTools.gifToSticker(file, account, start, end, webm, null);
                    ok = webm.length() > 0;
                } catch (Throwable e) {
                    FileLog.e(e);
                }
                final boolean success = ok;
                AndroidUtilities.runOnUIThread(() -> {
                    working = false;
                    button.setLoading(false);
                    setCanDismissWithSwipe(true);
                    if (!success) {
                        BulletinFactory.of(container, resourcesProvider).createErrorBulletin(getString(R.string.KatStickerConvertFailed)).show();
                        return;
                    }
                    dismiss();
                    offer(chat, webm, preview, true, "😀");
                });
            }, "KatGifSticker").start();
        }
    }

    /** Telegram's menu for a new sticker (send, add to favourites, add to a pack or a new one), for a ready sticker: webm or webp. */
    static void offer(ChatActivity chat, File file, File preview, boolean video, String emojiForIt) {
        if (chat.getParentActivity() == null || !(chat.getFragmentView() instanceof FrameLayout)) {
            return;
        }
        // one helper view per chat screen: it uploads the sticker and shows the progress
        final FrameLayout parent = (FrameLayout) chat.getFragmentView();
        for (int i = parent.getChildCount() - 1; i >= 0; i--) {
            if ("kat_sticker_maker".equals(parent.getChildAt(i).getTag())) {
                parent.removeViewAt(i);
            }
        }
        final StickerMakerView maker = new StickerMakerView(chat.getParentActivity(), chat.getResourceProvider());
        maker.setTag("kat_sticker_maker");
        maker.katHelperOnly = true;
        maker.setCurrentAccount(chat.getCurrentAccount());
        parent.addView(maker, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        final VideoEditedInfo info = video ? new VideoEditedInfo() : null;
        if (info != null) {
            info.isSticker = true;
            info.katEncodedWebm = true;
            info.mediaEntities = new ArrayList<>();
        }
        final ArrayList<String> emojis = new ArrayList<>();
        emojis.add(emojiForIt);
        final String path = file.getAbsolutePath();
        final Runnable remove = () -> { };
        ContentPreviewViewer.getInstance().setStickerSetForCustomSticker(null);
        ContentPreviewViewer.getInstance().showCustomStickerActions(preview.getAbsolutePath(), null, maker, emojis, new ContentPreviewViewer.ContentPreviewViewerDelegate() {
            @Override
            public boolean canSendSticker() {
                return chat.getCurrentChat() == null || ChatObject.canSendStickers(chat.getCurrentChat());
            }

            @Override
            public void sendSticker(String emoji) {
                maker.uploadStickerFile(path, info, emoji, null, false, chat.getDialogId(), null, null, null, null, null, null);
                remove.run();
            }

            @Override
            public void addToFavoriteSelected(String emoji) {
                maker.uploadStickerFile(path, info, emoji, null, true, 0, null, null, null, null, null, null);
                remove.run();
            }

            @Override
            public void stickerSetSelected(TLRPC.StickerSet stickerSet, String emoji) {
                maker.uploadStickerFile(path, info, emoji, null, false, 0, stickerSet, null, null, null, null, null);
                remove.run();
            }

            @Override
            public void newStickerPackSelected(CharSequence name, String emoji, Utilities.Callback<Boolean> whenDone) {
                maker.uploadStickerFile(path, info, emoji, name, false, 0, null, null, null, null, whenDone, null);
                remove.run();
            }

            @Override
            public boolean isStickerEditor() {
                return false;
            }

            @Override
            public long getDialogId() {
                return chat.getDialogId();
            }
        });
    }

    private static class ImageLoaderFilter {
        static final String AUTOPLAY = org.telegram.messenger.ImageLoader.AUTOPLAY_FILTER;
    }
}
