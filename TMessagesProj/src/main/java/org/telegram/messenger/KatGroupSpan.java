package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * Kat: which periods of the counts a group has (the owner's request, 2026-12-20), in the order of KatGroupTop.PERIODS: one
 * fits when the group's first message (the first one this user can see) is at least that old, and there is some message in
 * it. A group of a day has only "Total"; one quiet for over a year, too. The total is always there. Unknown: all of them.
 */
public class KatGroupSpan {

    private static final int[] DAYS = {1, 7, 30, 365};
    private static final long FIRST_CHECK_MS = 24 * 3600_000L;   // (the first message may be deleted, or its history hidden)
    private static final long LAST_FRESH_MS = 60_000L;
    private static final long TIMEOUT_MS = 6000L;

    private static class Span {
        int first, last;
        long lastAt;
        final ArrayList<Utilities.Callback<boolean[]>> waiting = new ArrayList<>();
    }

    private static final HashMap<String, Span> spans = new HashMap<>();

    /** The periods it has; `done` runs once, on the UI thread (now, if they are known). */
    public static void get(int account, TLGen_Chat chat, Utilities.Callback<boolean[]> done) {
        final String key = account + "_" + chat.id;
        Span span = spans.get(key);
        if (span == null) {
            spans.put(key, span = new Span());
            final String[] saved = prefs().getString(prefKey(account, chat), "").split("\\|");
            if (saved.length == 2 && System.currentTimeMillis() - Utilities.parseLong(saved[1]) < FIRST_CHECK_MS) {
                span.first = Utilities.parseInt(saved[0]);
            }
        }
        if (span.first > 0 && span.last > 0 && System.currentTimeMillis() - span.lastAt < LAST_FRESH_MS) {
            done.run(periodsOf(account, span));
            return;
        }
        span.waiting.add(done);
        if (span.waiting.size() > 1) {
            return;
        }
        final Span s = span;
        final boolean[] ended = new boolean[1];
        final Runnable end = () -> {
            if (ended[0]) {
                return;
            }
            ended[0] = true;
            final boolean[] has = s.first > 0 && s.last > 0 ? periodsOf(account, s) : null;
            final ArrayList<Utilities.Callback<boolean[]>> list = new ArrayList<>(s.waiting);
            s.waiting.clear();
            for (Utilities.Callback<boolean[]> callback : list) {
                callback.run(has);
            }
        };
        AndroidUtilities.runOnUIThread(end, TIMEOUT_MS);
        final int[] left = {s.first > 0 ? 1 : 2};
        final Runnable step = () -> {
            if (--left[0] == 0) {
                AndroidUtilities.cancelRunOnUIThread(end);
                end.run();
            }
        };
        // the newest message
        final TLMethod_messages_getHistory newest = new TLMethod_messages_getHistory();
        newest.peer = MessagesController.getInputPeer(chat);
        newest.limit = 1;
        ConnectionsManager.getInstance(account).sendRequest(newest, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            final int date = dateOf(response);
            if (date > 0) {
                s.last = date;
                s.lastAt = System.currentTimeMillis();
            }
            step.run();
        }));
        if (s.first > 0) {
            return;
        }
        // and the first one: the oldest after the id 1
        final TLMethod_messages_getHistory oldest = new TLMethod_messages_getHistory();
        oldest.peer = MessagesController.getInputPeer(chat);
        oldest.offset_id = 1;
        oldest.add_offset = -1;
        oldest.limit = 1;
        ConnectionsManager.getInstance(account).sendRequest(oldest, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            final int date = dateOf(response);
            if (date > 0) {
                s.first = date;
                prefs().edit().putString(prefKey(account, chat), date + "|" + System.currentTimeMillis()).apply();
            }
            step.run();
        }));
    }

    /** The one to show instead of `period` when it isn't there: the next longer one it has. */
    public static int fit(boolean[] has, int period) {
        if (has == null || period < 0) {
            return Math.max(0, period);
        }
        for (int i = period; i < has.length; i++) {
            if (has[i]) {
                return i;
            }
        }
        return has.length - 1;
    }

    /** As the bot takes it: "11001". */
    public static String text(boolean[] has) {
        final StringBuilder text = new StringBuilder();
        for (boolean one : has) {
            text.append(one ? '1' : '0');
        }
        return text.toString();
    }

    private static boolean[] periodsOf(int account, Span span) {
        final int now = ConnectionsManager.getInstance(account).getCurrentTime();
        final boolean[] has = new boolean[DAYS.length + 1];
        for (int i = 0; i < DAYS.length; i++) {
            final int length = DAYS[i] * 86400;
            has[i] = now - span.first >= length && now - span.last < length;
        }
        has[DAYS.length] = true;
        return has;
    }

    private static int dateOf(org.telegram.tgnet.TLObject response) {
        if (!(response instanceof TLGen_messages_Messages)) {
            return 0;
        }
        for (TLRPC.Message message : ((TLGen_messages_Messages) response).messages) {
            if (!(message instanceof TLRPC.TL_messageEmpty) && message.date > 0) {
                return message.date;
            }
        }
        return 0;
    }

    private static String prefKey(int account, TLGen_Chat chat) {
        return "first_" + UserConfig.getInstance(account).getClientUserId() + "_" + chat.id;
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("kat_group_top", Context.MODE_PRIVATE);
    }
}
