package org.telegram.messenger;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.QuoteSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.UnderlineSpan;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_iv;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Kat: the messages of @HeyKatAI's widget (KatBotWidgetProvider): the last ones, oldest first, as simple bubbles. */
public class KatBotWidgetService extends RemoteViewsService {
    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new KatBotWidgetFactory(getApplicationContext());
    }
}

class KatBotWidgetFactory implements RemoteViewsService.RemoteViewsFactory, NotificationCenter.NotificationCenterDelegate {

    private static final int COUNT = 60;   // ("almost the whole chat", to scroll)

    private final Context context;
    private final ArrayList<MessageObject> messages = new ArrayList<>();
    private volatile ArrayList<MessageObject> loaded;
    private volatile CountDownLatch latch;
    private int classGuid;
    private int account;

    KatBotWidgetFactory(Context context) {
        this.context = context;
    }

    private static int retries;

    /** Nothing known yet of the chat: the widget shows its skeleton instead of "no messages". */
    static volatile boolean loading = true;

    /** What the bot is writing now (its live draft), or null. */
    static volatile MessageObject draft;
    /** Waiting for the bot's answer: the widget shows that it's thinking. */
    static volatile boolean waiting;
    static final int WAIT_SECONDS = 30;

    private CharSequence thinking;   // (the last row: the bot's draft, or "Thinking"; null if there's none)
    private int animateId;           // (the message that has just come: it slides in)
    private boolean animateThinking;
    private static final Runnable endWait = () -> KatBotWidgetProvider.refreshAll(ApplicationLoader.applicationContext);

    // After the list changes: what is new in it, and whether the bot owes an answer (for 30 seconds at most)
    private void update(ArrayList<MessageObject> before) {
        animateId = 0;
        final MessageObject last = messages.isEmpty() ? null : messages.get(messages.size() - 1);
        if (last != null && !before.isEmpty()) {
            boolean known = false;
            for (MessageObject m : before) {
                // (a message sent from here gets its final id later: it's the same one)
                known |= m.getId() == last.getId() || last.isOutOwner() && m.isOutOwner() && m.getId() < 0;
            }
            if (!known) {
                animateId = last.getId();
            }
        }
        final boolean had = thinking != null;
        thinking = null;
        boolean wait = false;
        if (last != null && last.isOutOwner() && !last.isSendError()) {
            final int left = WAIT_SECONDS - (ConnectionsManager.getInstance(account).getCurrentTime() - last.messageOwner.date);
            final MessageObject live = draft;
            if (left > 0 || live != null) {
                wait = true;
                String text = live != null ? textOf(live, false).toString().trim() : "";
                while (text.endsWith(".") || text.endsWith("…")) {
                    text = text.substring(0, text.length() - 1);
                }
                thinking = TextUtils.isEmpty(text) ? LocaleController.getString(R.string.KatBotWidgetThinking) : text;
                AndroidUtilities.cancelRunOnUIThread(endWait);
                AndroidUtilities.runOnUIThread(endWait, Math.max(2, left + 1) * 1000L);
            }
        }
        waiting = wait;
        animateThinking = wait && !had;
    }

    /** Everything in the list, for the widget's own update: the newest ones that fit (Android limits an update's size). */
    @androidx.annotation.RequiresApi(31)
    RemoteViews.RemoteCollectionItems items() {
        final ArrayList<RemoteViews> views = new ArrayList<>();
        final ArrayList<Long> ids = new ArrayList<>();
        int size = 0;
        for (int i = getCount() - 1; i >= 0 && size < 300 * 1024; i--) {
            final RemoteViews rv = getViewAt(i);
            if (rv == null) {
                continue;
            }
            final android.os.Parcel parcel = android.os.Parcel.obtain();
            rv.writeToParcel(parcel, 0);
            size += parcel.dataSize();
            parcel.recycle();
            views.add(rv);
            ids.add(getItemId(i));
        }
        final RemoteViews.RemoteCollectionItems.Builder items = new RemoteViews.RemoteCollectionItems.Builder();
        for (int i = views.size() - 1; i >= 0; i--) {
            items.addItem(ids.get(i), views.get(i));
        }
        return items.setHasStableIds(true).setViewTypeCount(getViewTypeCount()).build();
    }

    private RemoteViews thinkingView() {
        final RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.kat_bot_widget_thinking);
        rv.setInt(R.id.kat_widget_bubble, "setColorFilter", Theme.getColor(Theme.key_chat_inBubble));
        rv.setTextViewText(R.id.kat_widget_text, thinking);
        final int color = Theme.getColor(Theme.key_chat_messageTextIn);
        rv.setTextColor(R.id.kat_widget_text, color);
        rv.setTextColor(R.id.kat_widget_dots1, color);
        rv.setTextColor(R.id.kat_widget_dots2, color);
        rv.setTextColor(R.id.kat_widget_dots3, color);
        if (animateThinking) {
            rv.showNext(R.id.kat_widget_enter);
        }
        rv.setOnClickFillInIntent(R.id.kat_widget_item, fillIn(0));
        return rv;
    }

    private Intent fillIn(int messageId) {
        final Bundle extras = new Bundle();
        extras.putLong("userId", KatDefaultChats.BOT_ID);
        if (messageId > 0) {
            extras.putInt("message_id", messageId);
        }
        extras.putInt("currentAccount", account);
        final Intent fill = new Intent();
        fill.putExtras(extras);
        return fill;
    }

    private static void loaded() {
        if (loading) {
            loading = false;
            AndroidUtilities.runOnUIThread(() -> KatBotWidgetProvider.refreshAll(ApplicationLoader.applicationContext));
        }
    }

    @Override
    public void onCreate() {
        ApplicationLoader.postInitApplication();
    }

    @Override
    public void onDestroy() {
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(account).removeObserver(this, NotificationCenter.messagesDidLoad));
    }

    @Override
    public void onDataSetChanged() {
        account = KatBotWidgetProvider.account();
        if (!UserConfig.getInstance(account).isClientActivated()) {
            messages.clear();
            thinking = null;
            waiting = false;
            loaded();
            return;
        }
        final CountDownLatch wait = new CountDownLatch(1);
        latch = wait;
        loaded = null;
        AndroidUtilities.runOnUIThread(() -> {
            NotificationCenter.getInstance(account).addObserver(this, NotificationCenter.messagesDidLoad);
            if (classGuid == 0) {
                classGuid = ConnectionsManager.generateClassGuid();
            }
            KatDefaultChats.withBot(account, bot -> {
                if (bot == null) {
                    wait.countDown();
                    return;
                }
                MessagesController.getInstance(account).loadMessages(KatDefaultChats.BOT_ID, 0, false, COUNT, 0, 0, true, 0, classGuid, 0, 0, 0, 0, 0, 1, false);
            });
        });
        try {
            wait.await(6, TimeUnit.SECONDS);
        } catch (Exception e) {
            FileLog.e(e);
        }
        final ArrayList<MessageObject> before = new ArrayList<>(messages);
        final ArrayList<MessageObject> got = loaded;
        if (got != null) {
            final ArrayList<MessageObject> list = new ArrayList<>();
            for (MessageObject m : got) {
                if (m != null && m.messageOwner != null && !(m.messageOwner instanceof org.telegram.tgnet.TLRPC.TL_messageService)) {
                    list.add(m);
                }
            }
            Collections.sort(list, (a, b) -> Integer.compare(order(a), order(b)));
            messages.clear();
            messages.addAll(list);
        }
        update(before);
        if (!messages.isEmpty() || retries >= 2) {
            loaded();
        }
        // Right after the phone starts the app isn't ready yet (no bot, nothing loaded): asked again a few times
        if (messages.isEmpty() && retries < 6) {
            retries++;
            AndroidUtilities.runOnUIThread(() -> KatBotWidgetProvider.refreshAll(ApplicationLoader.applicationContext), 5000L * retries);
        } else if (!messages.isEmpty()) {
            retries = 0;
        }
    }

    // By id; the ones still being sent (negative ids, going down) after all the others
    private static int order(MessageObject m) {
        return m.getId() > 0 ? m.getId() : Integer.MAX_VALUE / 2 - m.getId() % 1000000;
    }

    @SuppressWarnings("unchecked")
    @Override
    public void didReceivedNotification(int id, int acc, Object... args) {
        if (id == NotificationCenter.messagesDidLoad && (Integer) args[10] == classGuid) {
            loaded = new ArrayList<>((ArrayList<MessageObject>) args[2]);
            final CountDownLatch wait = latch;
            if (wait != null) {
                wait.countDown();
            }
        }
    }

    @Override
    public int getCount() {
        return messages.size() + (thinking != null ? 1 : 0);
    }

    @Override
    public RemoteViews getViewAt(int position) {
        if (position == messages.size() && thinking != null) {
            return thinkingView();
        }
        if (position < 0 || position >= messages.size()) {
            return null;
        }
        final MessageObject m = messages.get(position);
        final boolean out = m.isOutOwner();
        final RemoteViews rv = new RemoteViews(context.getPackageName(), out ? R.layout.kat_bot_widget_out : R.layout.kat_bot_widget_in);
        rv.setInt(R.id.kat_widget_bubble, "setColorFilter", Theme.getColor(out ? Theme.key_chat_outBubble : Theme.key_chat_inBubble));
        rv.setTextColor(R.id.kat_widget_text, Theme.getColor(out ? Theme.key_chat_messageTextOut : Theme.key_chat_messageTextIn));
        rv.setTextColor(R.id.kat_widget_time, Theme.getColor(out ? Theme.key_chat_outTimeText : Theme.key_chat_inTimeText));
        if (m.isVoice()) {
            // A voice message looks like one: play button, its wave and its length (drawn: a widget has no such view)
            rv.setViewVisibility(R.id.kat_widget_text, android.view.View.GONE);
            rv.setViewVisibility(R.id.kat_widget_voice, android.view.View.VISIBLE);
            rv.setImageViewBitmap(R.id.kat_widget_voice, voice(m, out));
        } else {
            rv.setViewVisibility(R.id.kat_widget_text, android.view.View.VISIBLE);
            rv.setViewVisibility(R.id.kat_widget_voice, android.view.View.GONE);
            rv.setTextViewText(R.id.kat_widget_text, textOf(m, out));
        }
        // (on its way, or not sent: told beside the time)
        final String state = m.isSendError() ? "❗ " : m.getId() < 0 ? "🕓 " : "";
        rv.setTextViewText(R.id.kat_widget_time, state + LocaleController.getInstance().getFormatterDay().format(m.messageOwner.date * 1000L));
        // The buttons under the message: shown as in the chat (a tap opens the message there)
        rv.removeAllViews(R.id.kat_widget_buttons);
        boolean buttons = false;
        if (m.messageOwner.reply_markup instanceof TLRPC.TL_replyInlineMarkup) {
            int rows = 0;
            for (org.telegram.tgnet.tl.TL_keyboard.KeyboardInlineButtonRow row : ((TLRPC.TL_replyInlineMarkup) m.messageOwner.reply_markup).rows) {
                if (row == null || row.buttons == null || row.buttons.isEmpty() || rows >= 8) {
                    continue;
                }
                final RemoteViews rowViews = new RemoteViews(context.getPackageName(), R.layout.kat_bot_widget_button_row);
                for (org.telegram.tgnet.tl.TL_keyboard.KeyboardInlineButton button : row.buttons) {
                    final RemoteViews b = new RemoteViews(context.getPackageName(), R.layout.kat_bot_widget_button);
                    b.setTextViewText(R.id.kat_widget_button, button.getText());
                    rowViews.addView(R.id.kat_widget_button_row, b);
                }
                rv.addView(R.id.kat_widget_buttons, rowViews);
                rows++;
                buttons = true;
            }
        }
        rv.setViewVisibility(R.id.kat_widget_buttons, buttons ? android.view.View.VISIBLE : android.view.View.GONE);
        if (m.getId() == animateId) {
            rv.showNext(R.id.kat_widget_enter);   // (its only child again, with the entrance animation)
        }
        rv.setOnClickFillInIntent(R.id.kat_widget_item, fillIn(m.getId()));
        return rv;
    }

    // The voice message's player, as in the chat: a round play button in the theme's color, the wave below which its length.
    private static android.graphics.Bitmap voice(MessageObject m, boolean out) {
        final float d = AndroidUtilities.density;
        final int circle = (int) (40 * d), gap = (int) (10 * d), barW = Math.max(2, (int) (2.5f * d)), barGap = Math.max(1, (int) (1.5f * d));
        final int bars = 36, waveW = bars * barW + (bars - 1) * barGap, waveH = (int) (18 * d);
        final int w = circle + gap + waveW, h = circle;
        final android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        final android.graphics.Canvas c = new android.graphics.Canvas(b);
        final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        p.setColor(Theme.getColor(out ? Theme.key_chat_outLoader : Theme.key_chat_inLoader));
        c.drawCircle(circle / 2f, circle / 2f, circle / 2f, p);
        p.setColor(Theme.getColor(out ? Theme.key_chat_outMediaIcon : Theme.key_chat_inMediaIcon));
        final android.graphics.Path play = new android.graphics.Path();
        final float cx = circle / 2f + 1.5f * d, cy = circle / 2f, s = 7.5f * d;
        play.moveTo(cx - s * 0.8f, cy - s);
        play.lineTo(cx + s, cy);
        play.lineTo(cx - s * 0.8f, cy + s);
        play.close();
        p.setPathEffect(new android.graphics.CornerPathEffect(2 * d));
        c.drawPath(play, p);
        p.setPathEffect(null);

        // The wave: its 5-bit samples, as many as there are bars
        final byte[] wave = m.getWaveform();
        final int samples = wave != null ? wave.length * 8 / 5 : 0;
        p.setColor(Theme.getColor(out ? Theme.key_chat_outVoiceSeekbarFill : Theme.key_chat_inVoiceSeekbarFill));
        final float left = circle + gap, top = 3 * d;
        for (int i = 0; i < bars; i++) {
            int v = 4;
            if (samples > 0) {
                final int sample = Math.min(samples - 1, i * samples / bars);
                final int byteNum = sample * 5 / 8, shift = sample * 5 % 8;
                final int lo = wave[byteNum] & 0xff, hi = byteNum + 1 < wave.length ? wave[byteNum + 1] & 0xff : 0;
                v = ((lo | (hi << 8)) >> shift) & 31;
            }
            final float bh = Math.max(barW, waveH * v / 31f);
            final float x = left + i * (barW + barGap);
            c.drawRoundRect(new android.graphics.RectF(x, top + waveH - bh, x + barW, top + waveH), barW / 2f, barW / 2f, p);
        }

        p.setColor(Theme.getColor(out ? Theme.key_chat_outTimeText : Theme.key_chat_inTimeText));
        p.setTextSize(12 * d);
        c.drawText(AndroidUtilities.formatShortDuration((int) m.getDuration()), left, h - 3 * d, p);
        return b;
    }

    /**
     * Text the widget can hold: only Android's own spans travel to the launcher, so the message's formats (bold,
     * italic, code, links, strikethrough, spoilers) are given again with them. A voice message, a rich message's
     * blocks (its buttons included, shown as such), a caption, the text.
     */
    private static CharSequence textOf(MessageObject m, boolean out) {
        final int link = Theme.getColor(out ? Theme.key_chat_messageLinkOut : Theme.key_chat_messageLinkIn);
        if (m.messageOwner.rich_message != null) {
            final SpannableStringBuilder sb = new SpannableStringBuilder();
            blocks(org.telegram.tgnet.tl.TL_iv.pageBlockGroup.unwrap(m.messageOwner.rich_message.blocks), sb, link);
            if (sb.length() > 0) {
                return sb;
            }
        }
        if (m.messageOwner.media instanceof TLRPC.TL_messageMediaPoll) {
            // A poll: its question and its answers
            final TLGen_Poll poll = ((TLRPC.TL_messageMediaPoll) m.messageOwner.media).poll;
            final SpannableStringBuilder sb = new SpannableStringBuilder();
            if (poll != null && poll.question != null && !TextUtils.isEmpty(poll.question.text)) {
                line(sb, "📊 " + poll.question.text, 1f, true, null);
                for (TLRPC.PollAnswer answer : poll.answers) {
                    if (answer.text != null) {
                        line(sb, "○ " + answer.text.text, 1f, false, null);
                    }
                }
                return sb;
            }
        }
        final String text = !TextUtils.isEmpty(m.messageOwner.message) ? m.messageOwner.message : m.caption != null ? m.caption.toString() : m.messageText != null ? m.messageText.toString() : "";
        final SpannableStringBuilder sb = new SpannableStringBuilder(text);
        if (m.messageOwner.entities != null && text.equals(m.messageOwner.message)) {
            for (TLRPC.MessageEntity e : m.messageOwner.entities) {
                final int start = Math.max(0, e.offset), end = Math.min(sb.length(), e.offset + e.length);
                if (start >= end) {
                    continue;
                }
                if (e instanceof TLRPC.TL_messageEntityBold) {
                    span(sb, new StyleSpan(Typeface.BOLD), start, end);
                } else if (e instanceof TLRPC.TL_messageEntityItalic) {
                    span(sb, new StyleSpan(Typeface.ITALIC), start, end);
                } else if (e instanceof TLRPC.TL_messageEntityUnderline) {
                    span(sb, new UnderlineSpan(), start, end);
                } else if (e instanceof TLRPC.TL_messageEntityStrike) {
                    span(sb, new StrikethroughSpan(), start, end);
                } else if (e instanceof TLRPC.TL_messageEntityCode || e instanceof TLRPC.TL_messageEntityPre) {
                    span(sb, new TypefaceSpan("monospace"), start, end);
                    span(sb, new ForegroundColorSpan(link), start, end);
                } else if (e instanceof TLRPC.TL_messageEntitySpoiler) {
                    final int hidden = Theme.multAlpha(Theme.getColor(out ? Theme.key_chat_messageTextOut : Theme.key_chat_messageTextIn), 0.35f);
                    span(sb, new BackgroundColorSpan(hidden), start, end);
                    span(sb, new ForegroundColorSpan(0), start, end);
                } else if (e instanceof TLRPC.TL_messageEntityBlockquote) {
                    span(sb, new QuoteSpan(link), start, end);
                } else if (e instanceof TLRPC.TL_messageEntityTextUrl || e instanceof TLRPC.TL_messageEntityUrl || e instanceof TLRPC.TL_messageEntityMention
                        || e instanceof TLRPC.TL_messageEntityMentionName || e instanceof TLRPC.TL_messageEntityBotCommand || e instanceof TLRPC.TL_messageEntityHashtag
                        || e instanceof TLRPC.TL_messageEntityEmail || e instanceof TLRPC.TL_messageEntityPhone || e instanceof TLRPC.TL_messageEntityCashtag) {
                    span(sb, new ForegroundColorSpan(link), start, end);
                }
            }
        }
        return sb;
    }

    private static void span(SpannableStringBuilder sb, Object span, int start, int end) {
        sb.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    // A rich message, simplified: headings bigger and in bold, paragraphs, lists with bullets, folded sections as
    // "▸ title", quotes with their bar, and its buttons as buttons.
    private static void blocks(java.util.List<TL_iv.PageBlock> list, SpannableStringBuilder out, int link) {
        if (list == null) {
            return;
        }
        for (TL_iv.PageBlock b : list) {
            if (out.length() > 4000) {
                return;
            }
            if (b instanceof TL_iv.pageBlockHeading1 || b instanceof TL_iv.pageBlockTitle || b instanceof TL_iv.pageBlockHeader) {
                line(out, rich(b.text, link), 1.25f, true, null);
            } else if (b instanceof TL_iv.pageBlockHeading2 || b instanceof TL_iv.pageBlockHeading3 || b instanceof TL_iv.pageBlockHeading4
                    || b instanceof TL_iv.pageBlockSubheader) {
                line(out, rich(b.text, link), 1.1f, true, null);
            } else if (b instanceof TL_iv.pageBlockParagraph || b instanceof TL_iv.pageBlockThinking || b instanceof TL_iv.pageBlockKicker || b instanceof TL_iv.pageBlockPreformatted) {
                line(out, rich(b.text, link), 1f, false, null);
            } else if (b instanceof TL_iv.pageBlockFooter) {
                line(out, rich(b.text, link), 0.9f, false, null);
            } else if (b instanceof TL_iv.pageBlockBlockquote || b instanceof TL_iv.pageBlockPullquote) {
                line(out, rich(b.text, link), 1f, false, new QuoteSpan(link));
            } else if (b instanceof TL_iv.pageBlockBlockquoteBlocks) {
                final int start = out.length();
                blocks(((TL_iv.pageBlockBlockquoteBlocks) b).blocks, out, link);
                if (out.length() > start) {
                    span(out, new QuoteSpan(link), start, out.length());
                }
            } else if (b instanceof TL_iv.pageBlockDetails) {
                final SpannableStringBuilder title = new SpannableStringBuilder("▸ ").append(rich(((TL_iv.pageBlockDetails) b).title, link));
                line(out, title, 1f, false, null);
            } else if (b instanceof TL_iv.pageBlockList) {
                for (TLGen_PageListItem item : ((TL_iv.pageBlockList) b).items) {
                    if (item instanceof TLGen_PageListItem_pageListItemText) {
                        line(out, new SpannableStringBuilder("• ").append(rich(((TLGen_PageListItem_pageListItemText) item).text, link)), 1f, false, null);
                    }
                }
            } else if (b instanceof TL_iv.pageBlockButtonRow) {
                final SpannableStringBuilder row = new SpannableStringBuilder();
                for (org.telegram.tgnet.tl.TL_keyboard.PageButton button : ((TL_iv.pageBlockButtonRow) b).buttons) {
                    if (row.length() > 0) {
                        row.append("  ");
                    }
                    chip(row, plainText(button.text), link);
                }
                line(out, row, 1f, false, null);
            }
        }
    }

    private static void line(SpannableStringBuilder out, CharSequence text, float size, boolean bold, Object paragraph) {
        if (text == null || TextUtils.isEmpty(text.toString().trim())) {
            return;
        }
        if (out.length() > 0) {
            out.append('\n');
        }
        final int start = out.length();
        out.append(text);
        if (bold) {
            span(out, new StyleSpan(Typeface.BOLD), start, out.length());
        }
        if (size != 1f) {
            span(out, new RelativeSizeSpan(size), start, out.length());
        }
        if (paragraph != null) {
            out.setSpan(paragraph, start, out.length(), Spanned.SPAN_PARAGRAPH);
        }
    }

    // A button, as one: its words in bold, in the link color, on a soft background
    private static void chip(SpannableStringBuilder sb, String text, int link) {
        if (TextUtils.isEmpty(text)) {
            return;
        }
        final int start = sb.length();
        sb.append(" ").append(text.trim()).append(" ");
        span(sb, new BackgroundColorSpan(Theme.multAlpha(link, 0.16f)), start, sb.length());
        span(sb, new ForegroundColorSpan(link), start, sb.length());
        span(sb, new StyleSpan(Typeface.BOLD), start, sb.length());
    }

    // A rich text with its formats: bold, italic, underline, strikethrough, code, links, spoilers; buttons as buttons
    private static CharSequence rich(TL_iv.RichText t, int link) {
        final SpannableStringBuilder sb = new SpannableStringBuilder();
        rich(t, link, sb);
        return sb;
    }

    private static void rich(TL_iv.RichText t, int link, SpannableStringBuilder sb) {
        if (t == null || sb.length() > 4000) {
            return;
        }
        if (t instanceof TL_iv.textPlain) {
            final String s = ((TL_iv.textPlain) t).text;
            sb.append(s == null ? "" : s);
            return;
        }
        if (t instanceof TL_iv.textCustomEmoji) {
            final String alt = ((TL_iv.textCustomEmoji) t).alt;
            sb.append(alt == null ? "" : alt);
            return;
        }
        if (t instanceof TL_iv.textButton) {
            chip(sb, plainText(t.text), link);
            return;
        }
        final int start = sb.length();
        if (t instanceof TL_iv.textDate && ((TL_iv.textDate) t).flags != 0 && !((TL_iv.textDate) t).relative) {
            // (a relative one keeps its own text: nothing updates it here as time passes)
            final org.telegram.tgnet.TLRPC.TL_messageEntityFormattedDate entity = new org.telegram.tgnet.TLRPC.TL_messageEntityFormattedDate();
            entity.flags = ((TL_iv.textDate) t).flags;
            entity.date = ((TL_iv.textDate) t).date;
            entity.applyFlags();
            sb.append(LocaleController.formatEntityFormattedDate(entity));
            span(sb, new ForegroundColorSpan(link), start, sb.length());
            return;
        }
        if (t.texts != null && !t.texts.isEmpty()) {
            for (TL_iv.RichText x : t.texts) {
                rich(x, link, sb);
            }
        } else if (t.text != null) {
            rich(t.text, link, sb);
        }
        final int end = sb.length();
        if (start >= end) {
            return;
        }
        if (t instanceof TL_iv.textBold) {
            span(sb, new StyleSpan(Typeface.BOLD), start, end);
        } else if (t instanceof TL_iv.textItalic) {
            span(sb, new StyleSpan(Typeface.ITALIC), start, end);
        } else if (t instanceof TL_iv.textUnderline) {
            span(sb, new UnderlineSpan(), start, end);
        } else if (t instanceof TL_iv.textStrike) {
            span(sb, new StrikethroughSpan(), start, end);
        } else if (t instanceof TL_iv.textFixed) {
            span(sb, new TypefaceSpan("monospace"), start, end);
            span(sb, new ForegroundColorSpan(link), start, end);
        } else if (t instanceof TL_iv.textMarked) {
            span(sb, new BackgroundColorSpan(Theme.multAlpha(link, 0.2f)), start, end);
        } else if (t instanceof TL_iv.textSpoiler) {
            span(sb, new BackgroundColorSpan(Theme.multAlpha(link, 0.35f)), start, end);
            span(sb, new ForegroundColorSpan(0), start, end);
        } else if (t instanceof TL_iv.textUrl || t instanceof TL_iv.textEmail || t instanceof TL_iv.textPhone || t instanceof TL_iv.textMention
                || t instanceof TL_iv.textMentionName || t instanceof TL_iv.textHashtag || t instanceof TL_iv.textBotCommand || t instanceof TL_iv.textCashtag
                || t instanceof TL_iv.textAutoUrl || t instanceof TL_iv.textAutoEmail || t instanceof TL_iv.textAutoPhone) {
            span(sb, new ForegroundColorSpan(link), start, end);
        }
    }

    // The words of a button's text, plain
    private static String plainText(TL_iv.RichText t) {
        final SpannableStringBuilder sb = new SpannableStringBuilder();
        rich(t, 0, sb);
        return sb.toString();
    }

    @Override
    public RemoteViews getLoadingView() {
        return new RemoteViews(context.getPackageName(), R.layout.kat_bot_widget_skeleton_row);
    }

    @Override
    public int getViewTypeCount() {
        return 3;
    }

    @Override
    public long getItemId(int position) {
        return position < messages.size() ? messages.get(position).getId() : Long.MIN_VALUE;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }
}
