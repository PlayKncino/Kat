package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

import org.telegram.messenger.Emoji;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.MediaDataController;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.StickerEmojiCell;

import java.util.ArrayList;

/**
 * Kat: quick sticker reply. Holding the sticker / emoji / GIF button of the message field shows the recent ones of
 * that kind floating over it ({@link KatFloatRow}); sliding to one and lifting the finger sends it, without opening
 * the panel.
 */
public class KatQuickPicker {

    public static final int MODE_EMOJI = 0, MODE_STICKER = 1, MODE_GIF = 2;

    private static final int MAX = 20;

    public interface Delegate {
        /** @param item a String (emoji) or a TLRPC.Document (sticker or GIF) */
        void onPicked(int mode, Object item, Object parent);
    }

    /** The row of recent ones over the button, or null when there is nothing recent of that kind. */
    public static KatFloatRow create(View anchor, int account, int mode, Theme.ResourcesProvider resourcesProvider, Delegate delegate) {
        final ArrayList<Object> found = new ArrayList<>();
        final ArrayList<Object> parents = new ArrayList<>();
        if (mode == MODE_EMOJI) {
            Emoji.loadRecentEmoji();
            for (String code : Emoji.recentEmoji) {
                if (found.size() >= MAX) break;
                found.add(code);
                parents.add(null);
            }
        } else if (mode == MODE_STICKER) {
            final MediaDataController data = MediaDataController.getInstance(account);
            addDocuments(found, parents, data.getRecentStickers(MediaDataController.TYPE_IMAGE), "recent");
            addDocuments(found, parents, data.getRecentStickers(MediaDataController.TYPE_FAVE), "fav");
        } else {
            addDocuments(found, parents, MediaDataController.getInstance(account).getRecentGifs(), "gif");
        }
        if (found.isEmpty()) {
            // (just after the app starts the recent ones may not be loaded yet: the next hold finds them)
            final MediaDataController data = MediaDataController.getInstance(account);
            if (mode == MODE_STICKER) {
                data.loadRecents(MediaDataController.TYPE_IMAGE, false, true, false);
                data.loadRecents(MediaDataController.TYPE_FAVE, false, true, false);
            } else if (mode == MODE_GIF) {
                data.loadRecents(0, true, true, false);
            }
            return null;
        }
        final Context context = anchor.getContext();
        final ArrayList<KatFloatRow.Item> items = new ArrayList<>();
        for (int i = 0; i < found.size(); i++) {
            final Object item = found.get(i), parent = parents.get(i);
            items.add(new KatFloatRow.Item(createView(context, mode, item, parent, resourcesProvider), null, () -> delegate.onPicked(mode, item, parent)));
        }
        return new KatFloatRow(anchor, items, mode == MODE_EMOJI ? 52 : 76, resourcesProvider);
    }

    private static void addDocuments(ArrayList<Object> found, ArrayList<Object> parents, ArrayList<TLRPC.Document> documents, String parent) {
        if (documents == null) {
            return;
        }
        for (TLRPC.Document d : documents) {
            if (found.size() >= MAX) {
                return;
            }
            if (d == null || d instanceof TLRPC.TL_documentEmpty) {
                continue;
            }
            boolean known = false;
            for (Object o : found) {
                if (o instanceof TLRPC.Document && ((TLRPC.Document) o).id == d.id) {
                    known = true;
                    break;
                }
            }
            if (!known) {
                found.add(d);
                parents.add(parent);
            }
        }
    }

    private static View createView(Context context, int mode, Object item, Object parent, Theme.ResourcesProvider resourcesProvider) {
        if (item instanceof String) {
            // (the emoji pictures arrive a moment later: it looks again until they are there)
            final android.widget.ImageView image = new android.widget.ImageView(context);
            image.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            image.setPadding(dp(6), dp(6), dp(6), dp(6));
            final android.graphics.drawable.Drawable emoji = Emoji.getEmojiBigDrawable((String) item);
            if (emoji == null) {
                final TextView text = new TextView(context);
                text.setGravity(Gravity.CENTER);
                text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 34);
                text.setText((String) item);
                return text;
            }
            image.setImageDrawable(emoji);
            for (int delay : new int[] {100, 300, 700, 1500}) {
                image.postDelayed(image::invalidate, delay);
            }
            return image;
        }
        final TLRPC.Document document = (TLRPC.Document) item;
        if (mode == MODE_STICKER) {
            final StickerEmojiCell cell = new StickerEmojiCell(context, false, resourcesProvider);
            cell.setSticker(document, parent, false);
            return cell;
        }
        final BackupImageView image = new BackupImageView(context);
        image.setRoundRadius(dp(12));
        final TLRPC.PhotoSize thumb = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, 320);
        // (the GIF itself plays: recent ones are usually on the device already)
        image.getImageReceiver().setAllowStartAnimation(true);
        image.getImageReceiver().setAutoRepeat(1);
        image.getImageReceiver().setImage(ImageLocation.getForDocument(document), org.telegram.messenger.ImageLoader.AUTOPLAY_FILTER, ImageLocation.getForDocument(thumb, document), "76_76", null, document.size, null, "gif", 1);
        return image;
    }
}
