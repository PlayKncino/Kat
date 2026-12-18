package org.telegram.messenger;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import org.telegram.tgnet.ConnectionsManager;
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
        final ArrayList<MessageObject> got = loaded;
        if (got != null) {
            final ArrayList<MessageObject> list = new ArrayList<>();
            for (MessageObject m : got) {
                if (m != null && m.messageOwner != null && !(m.messageOwner instanceof org.telegram.tgnet.TLRPC.TL_messageService) && m.getId() > 0) {
                    list.add(m);
                }
            }
            Collections.sort(list, (a, b) -> Integer.compare(a.getId(), b.getId()));
            messages.clear();
            messages.addAll(list);
        }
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
        return messages.size();
    }

    @Override
    public RemoteViews getViewAt(int position) {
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
            rv.setTextViewText(R.id.kat_widget_text, textOf(m));
        }
        rv.setTextViewText(R.id.kat_widget_time, LocaleController.getInstance().getFormatterDay().format(m.messageOwner.date * 1000L));
        final Bundle extras = new Bundle();
        extras.putLong("userId", KatDefaultChats.BOT_ID);
        extras.putInt("message_id", m.getId());
        extras.putInt("currentAccount", account);
        final Intent fill = new Intent();
        fill.putExtras(extras);
        rv.setOnClickFillInIntent(R.id.kat_widget_item, fill);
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

    /** Text the widget can hold (no app's own spans): a voice message, a rich message's blocks, a caption, the text. */
    private static CharSequence textOf(MessageObject m) {
        if (m.isVoice()) {
            final int seconds = (int) m.getDuration();
            return "🎤 " + LocaleController.getString(R.string.AttachAudio) + " · " + AndroidUtilities.formatShortDuration(seconds);
        }
        if (m.messageOwner.rich_message != null) {
            final android.text.SpannableStringBuilder out = new android.text.SpannableStringBuilder();
            blocks(org.telegram.tgnet.tl.TL_iv.pageBlockGroup.unwrap(m.messageOwner.rich_message.blocks), out);
            if (out.length() > 0) {
                return out;
            }
        }
        if (!TextUtils.isEmpty(m.caption)) {
            return m.caption.toString();
        }
        final CharSequence text = m.messageText;
        return text == null ? "" : text.toString();
    }

    // A rich message, simplified: headings in bold, paragraphs, lists with bullets, folded sections as "▸ title".
    private static void blocks(java.util.List<org.telegram.tgnet.tl.TL_iv.PageBlock> list, android.text.SpannableStringBuilder out) {
        if (list == null) {
            return;
        }
        for (org.telegram.tgnet.tl.TL_iv.PageBlock b : list) {
            if (out.length() > 4000) {
                return;
            }
            if (b instanceof org.telegram.tgnet.tl.TL_iv.pageBlockHeading1 || b instanceof org.telegram.tgnet.tl.TL_iv.pageBlockHeading2
                    || b instanceof org.telegram.tgnet.tl.TL_iv.pageBlockHeading3 || b instanceof org.telegram.tgnet.tl.TL_iv.pageBlockHeading4
                    || b instanceof org.telegram.tgnet.tl.TL_iv.pageBlockTitle || b instanceof org.telegram.tgnet.tl.TL_iv.pageBlockHeader
                    || b instanceof org.telegram.tgnet.tl.TL_iv.pageBlockSubheader) {
                line(out, plain(b.text), true);
            } else if (b instanceof org.telegram.tgnet.tl.TL_iv.pageBlockParagraph || b instanceof org.telegram.tgnet.tl.TL_iv.pageBlockFooter
                    || b instanceof org.telegram.tgnet.tl.TL_iv.pageBlockKicker) {
                line(out, plain(b.text), false);
            } else if (b instanceof org.telegram.tgnet.tl.TL_iv.pageBlockBlockquote || b instanceof org.telegram.tgnet.tl.TL_iv.pageBlockPullquote) {
                line(out, "❝ " + plain(b.text), false);
            } else if (b instanceof org.telegram.tgnet.tl.TL_iv.pageBlockBlockquoteBlocks) {
                blocks(((org.telegram.tgnet.tl.TL_iv.pageBlockBlockquoteBlocks) b).blocks, out);
            } else if (b instanceof org.telegram.tgnet.tl.TL_iv.pageBlockDetails) {
                line(out, "▸ " + plain(((org.telegram.tgnet.tl.TL_iv.pageBlockDetails) b).title), false);
            } else if (b instanceof org.telegram.tgnet.tl.TL_iv.pageBlockList) {
                for (org.telegram.tgnet.tl.TL_iv.PageListItem item : ((org.telegram.tgnet.tl.TL_iv.pageBlockList) b).items) {
                    if (item instanceof org.telegram.tgnet.tl.TL_iv.TL_pageListItemText) {
                        line(out, "• " + plain(((org.telegram.tgnet.tl.TL_iv.TL_pageListItemText) item).text), false);
                    }
                }
            } else if (b instanceof org.telegram.tgnet.tl.TL_iv.pageBlockPreformatted) {
                line(out, plain(b.text), false);
            }
        }
    }

    private static void line(android.text.SpannableStringBuilder out, CharSequence text, boolean bold) {
        final String t = text == null ? "" : text.toString().trim();
        if (t.isEmpty()) {
            return;
        }
        if (out.length() > 0) {
            out.append('\n');
        }
        final int start = out.length();
        out.append(t);
        if (bold) {
            out.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, out.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    // Any rich text's characters: custom emoji by their emoji, commands and links by their text.
    private static String plain(org.telegram.tgnet.tl.TL_iv.RichText t) {
        if (t == null) {
            return "";
        }
        if (t instanceof org.telegram.tgnet.tl.TL_iv.textPlain) {
            final String s = ((org.telegram.tgnet.tl.TL_iv.textPlain) t).text;
            return s == null ? "" : s;
        }
        if (t instanceof org.telegram.tgnet.tl.TL_iv.textCustomEmoji) {
            final String alt = ((org.telegram.tgnet.tl.TL_iv.textCustomEmoji) t).alt;
            return alt == null ? "" : alt;
        }
        if (t.texts != null && !t.texts.isEmpty()) {
            final StringBuilder sb = new StringBuilder();
            for (org.telegram.tgnet.tl.TL_iv.RichText x : t.texts) {
                sb.append(plain(x));
            }
            return sb.toString();
        }
        return t.text != null ? plain(t.text) : "";
    }

    @Override
    public RemoteViews getLoadingView() {
        return null;
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public long getItemId(int position) {
        return position < messages.size() ? messages.get(position).getId() : position;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }
}
