package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_iv;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.Paint.Views.MessageEntityView;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;

/**
 * Kat: makes a sticker (or a PNG) with the bubble of a message, as the chat draws it but without the background,
 * the time, the reactions, the buttons, the role badge or the boosts. The tag of the member (admin label) stays.
 */
public class KatQuoteSticker {

    /** More bubbles than these would be too small to read in a sticker. */
    public static final int MAX_MESSAGES = 5;
    private static final int SIZE = 512;
    /** Widths (dp) given to the text: the first one, or the one that keeps a long text from being much taller than wide. */
    private static final int[] WIDTHS = {320, 400, 520, 680, 900};

    public static boolean canCreate(ChatActivity chat, MessageObject message) {
        if (chat == null || message == null || message.messageOwner == null || message.contentType != org.telegram.ui.Cells.Messages.ChatItemType.MESSAGE || message.isSponsored()) {
            return false;
        }
        if (message.messageOwner instanceof TLRPC.TL_messageService || message.isSending() || message.isSendError() || message.isEditing()) {
            return false;
        }
        if (chat.isPeerNoForwards() || message.messageOwner.noforwards || DialogObject.isEncryptedDialog(message.getDialogId())) {
            return false;
        }
        return message.messageOwner.ttl == 0 && !message.needDrawBluredPreview() && !message.isHiddenSensitive() && !message.isExpiredStory();
    }

    public static void show(ChatActivity chat, MessageObject message) {
        if (message != null) {
            final ArrayList<MessageObject> one = new ArrayList<>();
            one.add(message);
            show(chat, one);
        }
    }

    /** One picture with the bubbles of several messages, from the oldest to the newest. */
    public static void show(ChatActivity chat, ArrayList<MessageObject> messages) {
        if (chat == null || chat.getParentActivity() == null || messages.isEmpty() || messages.size() > MAX_MESSAGES) {
            return;
        }
        chat.showDialog(new Sheet(chat, messages));
    }

    private static boolean sameAuthor(MessageObject a, MessageObject b) {
        return a.getFromChatId() == b.getFromChatId();
    }

    private static boolean hasReply(MessageObject message) {
        final MessageObject reply = message.replyMessageObject;
        return reply != null && reply.messageOwner != null && !(reply.messageOwner instanceof TLRPC.TL_messageEmpty)
            && !(reply.messageOwner.action instanceof TLGen_MessageAction_messageActionTopicCreate) && message.messageOwner.reply_to != null;
    }

    // ---------- long messages ----------

    /** Where a text is cut so the sticker can be read: by letters and by lines, at a space when there is one near. -1: it fits. */
    private static int cutAt(String text, int maxChars, int maxLines) {
        int end = text.length() > maxChars ? maxChars : -1;
        int lines = 1;
        for (int i = 0; i < (end < 0 ? text.length() : end); i++) {
            if (text.charAt(i) == '\n' && ++lines > maxLines) {
                return i;
            }
        }
        if (end < 0) {
            return -1;
        }
        for (int i = end; i > end - 24 && i > 0; i--) {
            if (Character.isWhitespace(text.charAt(i))) {
                return i;
            }
        }
        return Character.isLowSurrogate(text.charAt(end)) ? end - 1 : end;
    }

    private static TLRPC.MessageEntity shorter(TLRPC.MessageEntity entity, int length) {
        final SerializedData out = new SerializedData(entity.getObjectSize());
        entity.serializeToStream(out);
        final SerializedData in = new SerializedData(out.toByteArray());
        final TLRPC.MessageEntity copy = TLRPC.MessageEntity.TLdeserialize(in, in.readInt32(true), true);
        copy.length = length;
        return copy;
    }

    /** The text up to the limit, with an ellipsis, and its formats; null when it fits. */
    private static TLRPC.TL_textWithEntities cut(String text, ArrayList<TLRPC.MessageEntity> entities, int maxChars, int maxLines) {
        if (text == null) {
            return null;
        }
        int end = cutAt(text, maxChars, maxLines);
        if (end < 0) {
            return null;
        }
        if (entities != null) {
            for (TLRPC.MessageEntity entity : entities) {
                // a premium emoji is whole or is not there
                if (entity instanceof TLRPC.TL_messageEntityCustomEmoji && entity.offset < end && entity.offset + entity.length > end) {
                    end = entity.offset;
                }
            }
        }
        while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) {
            end--;
        }
        final TLRPC.TL_textWithEntities result = new TLRPC.TL_textWithEntities();
        result.text = text.substring(0, end) + "…";
        if (entities != null) {
            for (TLRPC.MessageEntity entity : entities) {
                if (entity.offset + entity.length <= end) {
                    result.entities.add(entity);
                } else if (entity.offset < end) {
                    result.entities.add(shorter(entity, end - entity.offset));
                }
            }
        }
        return result;
    }

    private static int lengthOf(TL_iv.RichText text) {
        if (text == null) {
            return 0;
        }
        if (text instanceof TL_iv.textPlain) {
            final String plain = ((TL_iv.textPlain) text).text;
            return plain == null ? 0 : plain.length();
        }
        if (text.text == null && text.texts.isEmpty()) {
            return 2;
        }
        int length = lengthOf(text.text);
        for (TL_iv.RichText part : text.texts) {
            length += lengthOf(part);
        }
        return length;
    }

    /** Shortens a text in its place; returns the letters left for what follows, or -1 once it was cut. */
    private static int cut(TL_iv.RichText text, int left) {
        if (text instanceof TL_iv.textPlain) {
            final TL_iv.textPlain plain = (TL_iv.textPlain) text;
            final int length = plain.text == null ? 0 : plain.text.length();
            if (length <= left) {
                return left - length;
            }
            final int end = cutAt(plain.text, left, Integer.MAX_VALUE);
            plain.text = plain.text.substring(0, Math.max(0, end)) + "…";
            return -1;
        }
        if (text.text == null && text.texts.isEmpty()) {
            return Math.max(0, left - 2);
        }
        if (text.text != null) {
            left = cut(text.text, left);
        }
        for (int i = 0; i < text.texts.size(); i++) {
            if (left < 0) {
                while (text.texts.size() > i) {
                    text.texts.remove(text.texts.size() - 1);
                }
                break;
            }
            left = cut(text.texts.get(i), left);
        }
        return left;
    }

    /** A rich message with only its first blocks, up to the limit of letters; a picture or a table counts as some of them. */
    private static TLGen_RichMessage cut(TLGen_RichMessage rich, int maxChars) {
        if (rich == null) {
            return null;
        }
        final TLGen_RichMessage result = new TLGen_RichMessage();
        result.rtl = rich.rtl;
        result.part = rich.part;
        result.photos = rich.photos;
        result.documents = rich.documents;
        int left = maxChars;
        for (TL_iv.PageBlock block : rich.blocks) {
            final boolean onlyText = block.text != null && block.caption == null;
            final int cost = onlyText ? lengthOf(block.text) + 20 : Math.max(120, block.getObjectSize() / 3);
            if (cost <= left) {
                result.blocks.add(block);
                left -= cost;
                continue;
            }
            if (onlyText && left > 40) {
                final SerializedData out = new SerializedData(block.getObjectSize());
                block.serializeToStream(out);
                final SerializedData in = new SerializedData(out.toByteArray());
                final TL_iv.PageBlock copy = TL_iv.PageBlock.TLdeserialize(in, in.readInt32(true), true);
                final boolean hasDots = cut(copy.text, left - 20) < 0;
                result.blocks.add(copy);
                if (hasDots) {
                    return result;
                }
            }
            if (result.blocks.isEmpty()) {
                result.blocks.add(block);
            }
            final TL_iv.pageBlockParagraph more = new TL_iv.pageBlockParagraph();
            final TL_iv.textPlain dots = new TL_iv.textPlain();
            dots.text = "…";
            more.text = dots;
            result.blocks.add(more);
            return result;
        }
        return rich;
    }

    /** Leaves in the copy only what can be read in a sticker shared by `count` messages. */
    private static void shorten(TLRPC.Message message, int count) {
        int maxChars = count == 1 ? 450 : 600 / count;
        int maxLines = count == 1 ? 14 : Math.max(3, 16 / count);
        if (message.media != null && !(message.media instanceof TLRPC.TL_messageMediaEmpty) && !(message.media instanceof TLRPC.TL_messageMediaWebPage)) {
            // the photo or the video already takes most of the height
            maxChars = Math.min(maxChars, 200);
            maxLines = Math.min(maxLines, 5);
        }
        try {
            final TLRPC.TL_textWithEntities text = cut(message.message, message.entities, maxChars, maxLines);
            if (text != null) {
                message.message = text.text;
                message.entities = text.entities;
            }
            if (message.translatedText != null) {
                final TLRPC.TL_textWithEntities translated = cut(message.translatedText.text, message.translatedText.entities, maxChars, maxLines);
                if (translated != null) {
                    message.translatedText = translated;
                }
            }
            message.rich_message = cut(message.rich_message, maxChars);
            message.translatedRichMessage = cut(message.translatedRichMessage, maxChars);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    // ---------- picture ----------

    private static MessageObject copy(MessageObject original, boolean withReply, int width, int count) {
        final int account = original.currentAccount;
        final TLRPC.Message message = MessageEntityView.copyMessage(original.messageOwner);
        if (message == original.messageOwner) {
            return null;
        }
        message.out = false;
        message.unread = false;
        message.pinned = false;
        message.edit_date = 0;
        message.reactions = null;
        message.reply_markup = null;
        message.replies = null;
        message.from_boosts_applied = 0;
        message.from_rank = original.messageOwner.from_rank;
        message.voiceTranscriptionOpen = false;
        message.flags &= ~(TLRPC.MESSAGE_FLAG_HAS_VIEWS | TLRPC.MESSAGE_FLAG_EDITED | TLRPC.MESSAGE_FLAG_HAS_MARKUP);
        message.grouped_id = 0;
        shorten(message, count);
        if (message.from_id == null) {
            message.from_id = message.peer_id;
        }
        MessageObject reply = original.replyMessageObject;
        if (!withReply) {
            message.reply_to = null;
            message.replyMessage = null;
            message.replyStory = null;
            message.flags &= ~TLRPC.MESSAGE_FLAG_REPLY;
            reply = null;
        }
        final MessagesController controller = MessagesController.getInstance(account);
        final MessageObject object = new MessageObject(account, message, reply, controller.getUsers(), controller.getChats(), null, null, true, true, 0, true, false, false);
        object.katQuote = true;
        object.parentWidth = width;
        object.resetLayout();
        object.checkLayout();
        return object;
    }

    /** Gives the cell only the tags of the members; without getKatRole there is no role badge. */
    private static class Tags implements ChatMessageCell.ChatMessageCellDelegate {
        private final MessagesController controller;
        private final long chatId;

        Tags(int account, TLGen_Chat chat) {
            controller = MessagesController.getInstance(account);
            chatId = chat != null && !ChatObject.isChannelAndNotMegaGroup(chat) ? chat.id : 0;
        }

        @Override
        public String getAdminRank(long uid) {
            return chatId != 0 ? controller.getAdminRank(chatId, uid) : null;
        }

        @Override
        public boolean isOwner(long uid) {
            return chatId != 0 && controller.isOwner(chatId, uid);
        }

        @Override
        public boolean isAdmin(long uid) {
            return chatId != 0 && controller.isAdmin(chatId, uid);
        }

        @Override
        public boolean canDrawOutboundsContent() {
            return true;
        }

        @Override
        public boolean canPerformActions() {
            return false;
        }
    }

    /** Keeps the cell in the window (it loads its pictures only there) without showing it. */
    private static class Host extends FrameLayout {
        final ArrayList<ChatMessageCell> cells = new ArrayList<>();
        int cellWidth;

        Host(Context context) {
            super(context);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            for (ChatMessageCell cell : cells) {
                cell.measure(MeasureSpec.makeMeasureSpec(cellWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            }
            setMeasuredDimension(1, 1);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int y = 0;
            for (ChatMessageCell cell : cells) {
                cell.layout(0, y, cell.getMeasuredWidth(), y + cell.getMeasuredHeight());
                y += cell.getMeasuredHeight();
            }
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
        }

        void show(ArrayList<MessageObject> messages, int width, Theme.ResourcesProvider resourcesProvider) {
            removeAllViews();
            cells.clear();
            cellWidth = width;
            for (int i = 0; i < messages.size(); i++) {
                final MessageObject message = messages.get(i);
                final ChatMessageCell cell = new ChatMessageCell(getContext(), message.currentAccount, false, null, resourcesProvider);
                final TLGen_Chat chat = MessagesController.getInstance(message.currentAccount).getChat(-message.getDialogId());
                cell.isChat = true;
                cell.isMegagroup = ChatObject.isMegagroup(chat);
                cell.setDelegate(new Tags(message.currentAccount, chat));
                cell.setParentViewSize(width, AndroidUtilities.displaySize.y);
                cells.add(cell);
                addView(cell);
                // bubbles in a row from the same person: the name on the first one and the photo next to the last one
                final boolean bottomNear = i + 1 < messages.size() && sameAuthor(message, messages.get(i + 1));
                final boolean topNear = i > 0 && sameAuthor(message, messages.get(i - 1)) && !messages.get(i - 1).shouldDrawWithoutBackground();
                cell.setMessageObject(message, null, bottomNear, topNear, false);
            }
            measure(0, 0);
            layout(0, 0, 1, 1);
        }

        int contentHeight() {
            int height = 0;
            for (ChatMessageCell cell : cells) {
                height += cell.getMeasuredHeight();
            }
            return height;
        }

        /** The bubble and the avatar, cropped to what is drawn. */
        Bitmap picture() {
            final int height = contentHeight();
            if (cellWidth <= 0 || height <= 0) {
                return null;
            }
            final int pad = dp(8), w = cellWidth + pad * 2, h = height + pad * 2;
            // a very long message is drawn already reduced: it would end at 512 px anyway
            final float scale = Math.min(1f, SIZE * 4 / (float) Math.max(w, h));
            final Bitmap full = Bitmap.createBitmap(Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)), Bitmap.Config.ARGB_8888);
            drawInto(new Canvas(full), scale);
            final Rect bounds = bounds(full);
            if (bounds == null) {
                full.recycle();
                return null;
            }
            final Bitmap cropped = Bitmap.createBitmap(full, bounds.left, bounds.top, bounds.width(), bounds.height());
            if (cropped != full) {
                full.recycle();
            }
            return cropped;
        }

        void drawInto(Canvas canvas, float scale) {
            final int pad = dp(8);
            canvas.save();
            canvas.scale(scale, scale);
            canvas.translate(pad, pad);
            for (ChatMessageCell cell : cells) {
                cell.draw(canvas);
                final ImageReceiver avatar = cell.getAvatarImage();
                if (avatar != null && cell.isAvatarVisible && !cell.isPinnedBottom()) {
                    avatar.setImageY(cell.getMeasuredHeight() - avatar.getImageHeight() - dp(2));
                    avatar.setVisible(true, false);
                    avatar.setAlpha(1f);
                    avatar.draw(canvas);
                }
                canvas.translate(0, cell.getMeasuredHeight());
            }
            canvas.restore();
        }

        static boolean isAnimated(MessageObject m) {
            return m != null && (m.isAnimatedSticker() || m.isVideoSticker() || m.isAnimatedEmoji());
        }

        boolean hasAnimation() {
            for (ChatMessageCell cell : cells) {
                if (isAnimated(cell.getMessageObject())) {
                    return true;
                }
            }
            return false;
        }

        /** Where the moving stickers are drawn, in the picture drawn at `scale` (they may move outside of what is drawn now). */
        void addAnimatedAreas(Rect into, float scale) {
            final int pad = dp(8);
            int y = 0;
            for (ChatMessageCell cell : cells) {
                final ImageReceiver image = cell.getPhotoImage();
                if (isAnimated(cell.getMessageObject()) && image != null) {
                    into.union(Math.round((pad + image.getImageX()) * scale), Math.round((pad + y + image.getImageY()) * scale),
                        Math.round((pad + image.getImageX2()) * scale), Math.round((pad + y + image.getImageY2()) * scale));
                }
                y += cell.getMeasuredHeight();
            }
        }
    }

    private static Rect bounds(Bitmap bitmap) {
        final int w = bitmap.getWidth(), h = bitmap.getHeight();
        final int[] row = new int[w];
        int left = w, right = -1, top = -1, bottom = -1;
        for (int y = 0; y < h; y++) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                if ((row[x] >>> 24) > 6) {
                    if (top < 0) {
                        top = y;
                    }
                    bottom = y;
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                }
            }
        }
        return right < left || top < 0 ? null : new Rect(left, top, right + 1, bottom + 1);
    }

    /** The picture with its longest side at 512 px, as Telegram asks for stickers. */
    private static Bitmap fit(Bitmap source) {
        Bitmap from = source;
        final float scale = SIZE / (float) Math.max(source.getWidth(), source.getHeight());
        final int w = Math.max(1, Math.min(SIZE, Math.round(source.getWidth() * scale)));
        final int h = Math.max(1, Math.min(SIZE, Math.round(source.getHeight() * scale)));
        // by halves first: a single big reduction makes the letters jagged
        while (from.getWidth() > w * 2 && from.getHeight() > h * 2) {
            final Bitmap half = Bitmap.createScaledBitmap(from, from.getWidth() / 2, from.getHeight() / 2, true);
            if (from != source) {
                from.recycle();
            }
            from = half;
        }
        final Bitmap result = Bitmap.createScaledBitmap(from, w, h, true);
        if (from != source && from != result) {
            from.recycle();
        }
        return result;
    }

    private static class PreviewView extends View {
        private final Paint light = new Paint(), dark = new Paint(), picturePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Path clip = new Path();
        private final RectF rect = new RectF();
        Bitmap bitmap;

        PreviewView(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            final boolean isDark = AndroidUtilities.computePerceivedBrightness(Theme.getColor(Theme.key_dialogBackground, resourcesProvider)) < 0.5f;
            light.setColor(isDark ? 0xFF2B2F33 : 0xFFF1F3F5);
            dark.setColor(isDark ? 0xFF353A3F : 0xFFE0E4E8);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            rect.set(0, 0, getWidth(), getHeight());
            clip.rewind();
            clip.addRoundRect(rect, dp(12), dp(12), Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);
            canvas.drawRect(rect, light);
            // the squares that stand for "no background"
            final int cell = dp(10);
            for (int y = 0; y * cell < getHeight(); y++) {
                for (int x = y % 2; x * cell < getWidth(); x += 2) {
                    canvas.drawRect(x * cell, y * cell, (x + 1) * cell, (y + 1) * cell, dark);
                }
            }
            if (bitmap != null) {
                final float scale = Math.min((getWidth() - dp(24)) / (float) bitmap.getWidth(), (getHeight() - dp(24)) / (float) bitmap.getHeight());
                final float w = bitmap.getWidth() * scale, h = bitmap.getHeight() * scale;
                rect.set((getWidth() - w) / 2f, (getHeight() - h) / 2f, (getWidth() + w) / 2f, (getHeight() + h) / 2f);
                canvas.drawBitmap(bitmap, null, rect, picturePaint);
            }
            canvas.restore();
        }
    }

    private static class Sheet extends BottomSheet {
        private final ChatActivity chat;
        private final ArrayList<MessageObject> messages;
        private final Host host;
        private final PreviewView preview;
        private final ButtonWithCounterView createButton, saveButton;
        private boolean withReply, working, closed;
        private int widthIndex;
        // the pictures of the message (photo, avatar, thumbnails) arrive little by little
        private int drawn;
        private static final int[] REDRAW = {60, 250, 500, 900, 1500, 2500, 4000, 7000, 12000};
        private final Runnable redraw = this::redraw;

        Sheet(ChatActivity chat, ArrayList<MessageObject> messages) {
            super(chat.getParentActivity(), false, chat.getResourceProvider());
            this.chat = chat;
            this.messages = messages;
            fixNavigationBar();
            final Context context = getContext();
            int replies = 0;
            for (MessageObject message : messages) {
                if (hasReply(message)) {
                    replies++;
                }
            }
            final boolean canReply = replies > 0;
            withReply = canReply;

            final LinearLayout layout = new LinearLayout(context);
            layout.setOrientation(LinearLayout.VERTICAL);
            layout.setPadding(0, dp(16), 0, dp(8));

            final TextView title = new TextView(context);
            title.setText(getString(R.string.KatQuoteSticker));
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
            title.setTypeface(AndroidUtilities.bold());
            title.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
            title.setGravity(org.telegram.messenger.LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
            layout.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 20, 0, 20, 12));

            final FrameLayout box = new FrameLayout(context);
            host = new Host(context);
            box.addView(host, LayoutHelper.createFrame(1, 1));
            preview = new PreviewView(context, resourcesProvider);
            preview.setContentDescription(getString(R.string.KatQuoteSticker));
            box.addView(preview, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            layout.addView(box, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 280, 16, 0, 16, 8));

            if (canReply) {
                final TextCheckCell check = new TextCheckCell(context, 21, true, resourcesProvider);
                check.setTextAndCheck(getString(replies > 1 ? R.string.KatQuoteStickerReplies : R.string.KatQuoteStickerReply), withReply, false);
                check.setBackground(Theme.getSelectorDrawable(false));
                check.setOnClickListener(v -> {
                    if (working) {
                        return;
                    }
                    withReply = !withReply;
                    check.setChecked(withReply);
                    widthIndex = 0;
                    build();
                });
                layout.addView(check, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            }

            createButton = new ButtonWithCounterView(context, resourcesProvider);
            createButton.setText(getString(R.string.KatCreateSticker), false);
            createButton.setOnClickListener(v -> export(true));
            layout.addView(createButton, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16, 8, 16, 0));

            saveButton = new ButtonWithCounterView(context, false, resourcesProvider);
            saveButton.setText(getString(R.string.KatQuoteStickerSave), false);
            saveButton.setOnClickListener(v -> export(false));
            layout.addView(saveButton, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16, 4, 16, 0));

            setCustomView(layout);
            host.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                    // after the attaching ends: the cell needs to be in the window to fill itself
                    AndroidUtilities.runOnUIThread(Sheet.this::build);
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                }
            });
        }

        private void build() {
            if (closed) {
                return;
            }
            final int width = Math.min(dp(WIDTHS[widthIndex]), Math.max(AndroidUtilities.displaySize.x, AndroidUtilities.displaySize.y));
            final ArrayList<MessageObject> copies = new ArrayList<>();
            for (MessageObject message : messages) {
                final MessageObject copy = copy(message, withReply, width, messages.size());
                if (copy == null) {
                    failed();
                    return;
                }
                copies.add(copy);
            }
            try {
                host.show(copies, width, resourcesProvider);
            } catch (Throwable e) {
                FileLog.e(e);
                failed();
                return;
            }
            // too tall: once more with the width that makes it more or less square
            if (widthIndex == 0 && isLongText()) {
                final float ratio = host.contentHeight() / (float) width;
                if (ratio > 1.15f) {
                    final float wanted = WIDTHS[0] * (float) Math.sqrt(ratio);
                    do {
                        widthIndex++;
                    } while (widthIndex + 1 < WIDTHS.length && WIDTHS[widthIndex] < wanted);
                    build();
                    return;
                }
            }
            drawn = 0;
            AndroidUtilities.cancelRunOnUIThread(redraw);
            redraw();
        }

        private void redraw() {
            if (closed) {
                return;
            }
            Bitmap picture = null;
            try {
                picture = host.picture();
            } catch (Throwable e) {
                FileLog.e(e);
            }
            if (picture != null) {
                final Bitmap result = fit(picture);
                if (result != picture) {
                    picture.recycle();
                }
                preview.bitmap = result;
                preview.invalidate();
            }
            if (drawn < REDRAW.length) {
                AndroidUtilities.runOnUIThread(redraw, REDRAW[drawn++]);
            }
        }

        private boolean isLongText() {
            for (ChatMessageCell cell : host.cells) {
                final MessageObject current = cell.getMessageObject();
                if (current != null && (current.type == MessageObject.TYPE_TEXT || current.type == MessageObject.TYPE_ARTICLE) && current.textHeight() > dp(80)) {
                    return true;
                }
            }
            return false;
        }

        private void failed() {
            BulletinFactory.of(container, resourcesProvider).createErrorBulletin(getString(R.string.KatStickerConvertFailed)).show();
        }

        private void export(boolean sticker) {
            final Bitmap bitmap = preview.bitmap;
            if (working || bitmap == null) {
                return;
            }
            if (sticker && host.hasAnimation()) {
                working = true;
                AndroidUtilities.cancelRunOnUIThread(redraw);
                createButton.setLoading(true);
                exportAnimated(500_000, 0);
                return;
            }
            working = true;
            AndroidUtilities.cancelRunOnUIThread(redraw);
            (sticker ? createButton : saveButton).setLoading(true);
            final File dir = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "kat_stickers");
            dir.mkdirs();
            final String name = "quote_" + System.currentTimeMillis() + (sticker ? ".webp" : ".png");
            final File file = new File(dir, name);
            Utilities.globalQueue.postRunnable(() -> {
                boolean ok = false;
                try (OutputStream os = new BufferedOutputStream(new FileOutputStream(file))) {
                    ok = bitmap.compress(sticker ? Bitmap.CompressFormat.WEBP : Bitmap.CompressFormat.PNG, sticker ? 95 : 100, os);
                } catch (Throwable e) {
                    FileLog.e(e);
                }
                final boolean success = ok && file.length() > 0;
                AndroidUtilities.runOnUIThread(() -> {
                    working = false;
                    createButton.setLoading(false);
                    saveButton.setLoading(false);
                    if (!success) {
                        failed();
                        return;
                    }
                    dismiss();
                    if (sticker) {
                        KatStickerActions.offer(chat, file, file, false, "\uD83D\uDCAC");
                    } else {
                        KatStickerActions.saveToDownloads(chat, file, name, "image/png");
                    }
                });
            });
        }

        private static final int FPS = 30, FRAMES = 90; // 3 seconds, the most a video sticker may last

        /**
         * With moving stickers in it: a video sticker (webm), made of what the bubbles show during 3 seconds. Videos
         * stay as they are drawn (still).
         */
        private void exportAnimated(long bitrate, int attempt) {
            final int height = host.contentHeight(), pad = dp(8);
            final int w0 = host.cellWidth + pad * 2, h0 = height + pad * 2;
            final float scale = Math.min(1f, SIZE * 2 / (float) Math.max(w0, h0));
            final Bitmap full = Bitmap.createBitmap(Math.max(2, Math.round(w0 * scale)), Math.max(2, Math.round(h0 * scale)), Bitmap.Config.ARGB_8888);
            final Canvas fullCanvas = new Canvas(full);
            host.drawInto(fullCanvas, scale);
            final Rect crop = bounds(full);
            if (crop == null) {
                full.recycle();
                animatedFailed();
                return;
            }
            host.addAnimatedAreas(crop, scale);
            if (!crop.intersect(0, 0, full.getWidth(), full.getHeight())) {
                full.recycle();
                animatedFailed();
                return;
            }
            final float s = SIZE / (float) Math.max(crop.width(), crop.height());
            final int w = Math.max(2, Math.min(SIZE, Math.round(crop.width() * s)) & ~1), h = Math.max(2, Math.min(SIZE, Math.round(crop.height() * s)) & ~1);
            final Bitmap target = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            final Canvas targetCanvas = new Canvas(target);
            final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            final Rect to = new Rect(0, 0, w, h);

            final File dir = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "kat_stickers");
            dir.mkdirs();
            final long now = System.currentTimeMillis();
            final File file = new File(dir, "quote_" + now + ".webm");
            final File still = new File(dir, "quote_" + now + ".webp");
            // the encoder works aside, while the frames are taken at their time (the stickers move by the clock)
            final java.util.concurrent.ExecutorService encoder = java.util.concurrent.Executors.newSingleThreadExecutor();
            final java.util.concurrent.ArrayBlockingQueue<java.nio.ByteBuffer> free = new java.util.concurrent.ArrayBlockingQueue<>(8);
            for (int i = 0; i < 8; i++) {
                free.add(java.nio.ByteBuffer.allocateDirect(w * h * 4));
            }
            final long[] ptr = new long[1];
            final boolean[] bad = new boolean[1];
            encoder.execute(() -> {
                ptr[0] = org.telegram.messenger.video.WebmEncoder.katCreate(file.getAbsolutePath(), w, h, FPS, bitrate);
                bad[0] = ptr[0] == 0;
            });
            final long start = android.os.SystemClock.elapsedRealtime();
            final Runnable[] tick = new Runnable[1];
            final int[] index = new int[1];
            tick[0] = () -> {
                if (closed || bad[0]) {
                    encoder.execute(() -> {
                        if (ptr[0] != 0) org.telegram.messenger.video.WebmEncoder.stop(ptr[0]);
                        file.delete();
                    });
                    encoder.shutdown();
                    full.recycle();
                    target.recycle();
                    if (!closed) {
                        animatedFailed();
                    }
                    return;
                }
                java.nio.ByteBuffer buffer = null;
                try {
                    buffer = free.poll(300, java.util.concurrent.TimeUnit.MILLISECONDS);
                } catch (InterruptedException ignore) {
                }
                if (buffer == null) {
                    bad[0] = true;
                    AndroidUtilities.runOnUIThread(tick[0]);
                    return;
                }
                full.eraseColor(0);
                host.drawInto(fullCanvas, scale);
                target.eraseColor(0);
                targetCanvas.drawBitmap(full, crop, to, paint);
                if (index[0] == 0) {
                    preview.bitmap = target.copy(Bitmap.Config.ARGB_8888, false);
                    preview.invalidate();
                }
                buffer.rewind();
                target.copyPixelsToBuffer(buffer);
                buffer.flip();
                final java.nio.ByteBuffer frame = buffer;
                encoder.execute(() -> {
                    if (!bad[0] && !org.telegram.messenger.video.WebmEncoder.katWrite(ptr[0], frame, w, h)) {
                        bad[0] = true;
                    }
                    free.offer(frame);
                });
                index[0]++;
                if (index[0] < FRAMES) {
                    final long next = start + index[0] * 1000L / FPS;
                    AndroidUtilities.runOnUIThread(tick[0], Math.max(0, next - android.os.SystemClock.elapsedRealtime()));
                    return;
                }
                // the first frame, still, to show it while it is sent
                final Bitmap first = preview.bitmap;
                encoder.execute(() -> {
                    if (ptr[0] != 0) org.telegram.messenger.video.WebmEncoder.stop(ptr[0]);
                    boolean stillOk = false;
                    try (OutputStream os = new BufferedOutputStream(new FileOutputStream(still))) {
                        stillOk = first != null && first.compress(Bitmap.CompressFormat.WEBP, 90, os);
                    } catch (Throwable e) {
                        FileLog.e(e);
                    }
                    final long size = file.length();
                    final boolean ok = !bad[0] && stillOk && size > 0;
                    AndroidUtilities.runOnUIThread(() -> {
                        full.recycle();
                        target.recycle();
                        if (closed) {
                            return;
                        }
                        if (ok && size > 255 * 1024 && attempt < 3) {
                            // too big for a sticker: once more, lighter
                            file.delete();
                            exportAnimated((long) (bitrate * (255 * 1024 / (double) size) * 0.85), attempt + 1);
                            return;
                        }
                        if (!ok || size > 255 * 1024) {
                            animatedFailed();
                            return;
                        }
                        working = false;
                        createButton.setLoading(false);
                        dismiss();
                        KatStickerActions.offer(chat, file, still, true, "\uD83D\uDCAC");
                    });
                });
                encoder.shutdown();
            };
            AndroidUtilities.runOnUIThread(tick[0]);
        }

        private void animatedFailed() {
            working = false;
            createButton.setLoading(false);
            failed();
        }

        @Override
        public void dismiss() {
            closed = true;
            AndroidUtilities.cancelRunOnUIThread(redraw);
            super.dismiss();
        }
    }
}
