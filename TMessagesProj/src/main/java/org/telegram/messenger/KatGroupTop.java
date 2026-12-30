package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;

/**
 * Kat: who sent the most messages in a group in a period, asked to Telegram itself, as KatMessageCounts. With few messages
 * in the period (READ_ALL) they are all read. With more, SAMPLES pages spread along it tell who writes there, and then
 * Telegram is asked how many each of the most active ones sent (ASK_MAX people, one answer each), also those of the tops
 * seen before: the numbers shown are always exact. With the same limits as the counts of one person: one thing at a time,
 * a pause between requests, the same messages a minute, as long as Telegram asks to wait, and few big tops a day.
 * Bots, deleted accounts and those who left the group aren't in it. A top is good for FRESH_MS.
 * A big top counted in full is left with @HeyKatAI (who was at the top, for a while that grows with the period): the next one,
 * by anyone, reads only SAVED_SAMPLES pages and asks about them and the most active of those pages (the owner, 2026-12-20).
 */
public class KatGroupTop {

    public static final String[] PERIODS = {"h24", "d7", "d30", "d365", "total"};
    private static final int[] DAYS = {1, 7, 30, 365, 0};
    public static final int SIZE = 20;

    private static final long FRESH_MS = 10 * 60_000L;
    private static final int PAGE = 100;
    private static final int READ_ALL = 6000;
    private static final int SAMPLES = 40;
    private static final int ASK_MAX = 80, ASK_KNOWN = 30;
    private static final int PACE_MS = 420, READ_PACE_MS = 650, SLOW_MS = 1000;
    private static final int BIG_A_DAY = 15;
    private static final int MAX_ERRORS = 4;
    private static final int SAVED_MIN = 1000, SAVED_SAMPLES = 8, SAVED_ASK = 30, SAVED_IDS = 25;
    private static final long SAVED_WAIT_MS = 6000;

    public static final int OK = 0, FAILED = 1, BUSY = 2, LIMIT = 3;

    /** Someone in it: a user's id, or the negative one of the group (the anonymous admins) or of a channel. */
    public static class Row {
        public final long id;
        public final int count;
        public boolean hidden;   // (an admin who is anonymous: not by their name)

        Row(long id, int count) {
            this.id = id;
            this.count = count;
        }
    }

    private static final HashMap<String, KatGroupTop> cache = new HashMap<>();
    private static KatGroupTop running;

    public final int account;
    public final TLGen_Chat chat;
    public final int period;
    private final String key;

    public ArrayList<Row> rows = new ArrayList<>();
    public int total;                 // (the group's messages in the period)
    private long finishedAt;
    private int problem;

    private final ArrayList<Runnable> watchers = new ArrayList<>();
    private final Runnable resume = this::next;
    private int since, newestId, boundaryId;
    private boolean measured, whole, read, asked;
    private int offsetId, sample, errors, requestId, batch, pace = PACE_MS;
    private long lastAt;
    private final HashMap<Long, Integer> found = new HashMap<>();   // (in what was read)
    private final HashMap<Long, Integer> messageOf = new HashMap<>();
    private final HashSet<Integer> seen = new HashSet<>();
    private final ArrayList<Long> toAsk = new ArrayList<>();
    private int askedCount;
    private final LinkedHashMap<Long, Integer> counts = new LinkedHashMap<>();
    private ArrayList<Row> sorted;
    private int checked;
    private String refusal = "";      // (why the last request was skipped)
    private boolean cannotCheck;      // (the group doesn't tell who is in it)
    private ArrayList<Long> saved;    // (the last top @HeyKatAI has, if any)
    private boolean savedAsked, waitingSaved, fromSaved;

    private KatGroupTop(int account, TLGen_Chat chat, int period, String key) {
        this.account = account;
        this.chat = chat;
        this.period = period;
        this.key = key;
    }

    public static KatGroupTop of(int account, TLGen_Chat chat, int period) {
        final String key = UserConfig.getInstance(account).getClientUserId() + "_" + chat.id + "_" + period;
        KatGroupTop top = cache.get(key);
        if (top == null) {
            cache.put(key, top = new KatGroupTop(account, chat, period, key));
        }
        return top;
    }

    /** "h24"… → its place in PERIODS, or -1. */
    public static int periodOf(String name) {
        return Arrays.asList(PERIODS).indexOf(name);
    }

    public static boolean isRunning() {
        return running != null;
    }

    static String runningTitle() {
        return running == null ? "" : running.chat.title;
    }

    /** Counts it, unless it was a moment ago. `watcher` is told of every change until unwatch. UI thread. */
    public void watch(Runnable watcher) {
        watchers.add(watcher);
        if (running == this) {
            watcher.run();
            return;
        }
        problem = OK;
        if (isReady()) {
            watcher.run();
            return;
        }
        if (running != null && running.chat.id == chat.id && running.account == account && running.watchers.isEmpty()) {
            running.stop();   // (left going on: another period is wanted now)
        }
        if (running != null || KatMessageCounts.isAnyCounting()) {
            problem = BUSY;
            watcher.run();
            return;
        }
        reset();
        running = this;
        now();
        watcher.run();
        next();
    }

    /** The period being counted of a group, or -1. */
    public static int runningPeriod(int account, long chatId) {
        return running != null && running.account == account && running.chat.id == chatId ? running.period : -1;
    }

    /** With nobody waiting for it, it stops, unless it `goesOn` (its numbers will be there the next time). */
    public void unwatch(Runnable watcher, boolean goesOn) {
        watchers.remove(watcher);
        if (watchers.isEmpty() && running == this && !goesOn) {
            stop();
        }
    }

    public boolean isReady() {
        final long age = System.currentTimeMillis() - finishedAt;
        return finishedAt != 0 && age >= 0 && age < FRESH_MS;
    }

    /** Whether it is taking its time: not all the messages are read, people are asked about. */
    public boolean isBig() {
        return measured && !whole;
    }

    /** OK, or why it ended without a top. */
    public int problem() {
        return problem;
    }

    /** How far it got, 0…1. */
    public float progress() {
        if (isReady()) {
            return 1f;
        }
        if (!measured) {
            return 0f;
        }
        if (whole) {
            return 0.95f * Math.min(1f, read ? 1f : seen.size() / (float) Math.max(1, total));
        }
        final float left = toAsk.isEmpty() ? 0f : askedCount / (float) toAsk.size();
        return 0.3f * (read ? 1f : sample / (float) samples()) + 0.65f * (read ? left : 0f);
    }

    /** The seconds left until it goes on, when it has to wait; else 0. */
    public int pausedFor() {
        final long wait = running != this ? 0 : Math.max(KatMessageCounts.pausedUntil - System.currentTimeMillis(), measured && !read ? KatMessageCounts.restLeft() : 0);
        return wait <= 0 ? 0 : (int) ((wait + 999) / 1000);
    }

    private void now() {
        final int time = ConnectionsManager.getInstance(account).getCurrentTime();
        since = DAYS[period] == 0 ? 0 : time - DAYS[period] * 86400;
    }

    private void reset() {
        measured = whole = read = asked = false;
        cannotCheck = false;
        saved = null;
        savedAsked = waitingSaved = fromSaved = false;
        finishedAt = 0;
        rows = new ArrayList<>();
        total = newestId = boundaryId = offsetId = sample = errors = askedCount = checked = 0;
        pace = PACE_MS;
        found.clear();
        messageOf.clear();
        seen.clear();
        toAsk.clear();
        counts.clear();
        sorted = null;
    }

    private void stop() {
        batch++;
        AndroidUtilities.cancelRunOnUIThread(resume);
        if (requestId != 0) {
            ConnectionsManager.getInstance(account).cancelRequest(requestId, true);
            requestId = 0;
        }
        if (running == this) {
            running = null;
        }
    }

    private void end(int problem) {
        this.problem = problem;
        stop();
        tell();
    }

    private void tell() {
        for (Runnable watcher : new ArrayList<>(watchers)) {
            watcher.run();
        }
    }

    private void later(long ms) {
        AndroidUtilities.cancelRunOnUIThread(resume);
        AndroidUtilities.runOnUIThread(resume, ms);
    }

    private void next() {
        if (running != this || requestId != 0 || waitingSaved) {
            return;
        }
        if (!savedAsked) {
            askSaved();
            return;
        }
        final long wait = Math.max(KatMessageCounts.pausedUntil - System.currentTimeMillis(), measured && !read ? KatMessageCounts.restLeft() : 0);
        if (wait > 0) {
            tell();
            later(Math.min(1000, wait + 100));
            return;
        }
        final int gap = measured && !read ? Math.max(pace, READ_PACE_MS) : pace;   // (pages of messages cost Telegram more)
        final long pause = lastAt + gap - System.currentTimeMillis();
        if (pause > 0 && pause <= gap) {
            later(pause);
            return;
        }
        lastAt = System.currentTimeMillis();
        if (!measured) {
            measure();
        } else if (!read) {
            if (whole) {
                readNext();
            } else {
                readSample();
            }
        } else if (!whole && !asked) {
            askNext();
        } else {
            checkNext();
        }
    }

    private TLMethod_messages_getHistory history() {
        final TLMethod_messages_getHistory req = new TLMethod_messages_getHistory();
        req.peer = MessagesController.getInputPeer(chat);
        return req;
    }

    private static int countOf(TLGen_messages_Messages res) {
        return res instanceof TLGen_messages_Messages_messages ? res.messages.size() : Math.max(res.count, res.messages.size());
    }

    /** How many messages there are in the period, and between which ids. */
    private void measure() {
        final TLMethod_messages_getHistory req = history();
        req.limit = 1;
        if (newestId == 0) {
            send(req, response -> {
                final TLGen_messages_Messages res = (TLGen_messages_Messages) response;
                total = countOf(res);
                newestId = res.messages.isEmpty() ? 0 : res.messages.get(0).id;
                if (newestId == 0) {
                    total = 0;
                    finish();
                } else if (since == 0) {
                    decide();
                }
            });
            return;
        }
        req.offset_date = since;
        send(req, response -> {
            final TLGen_messages_Messages res = (TLGen_messages_Messages) response;
            if (!res.messages.isEmpty() && res.messages.get(0).date <= since) {
                boundaryId = res.messages.get(0).id;
                // (the messages newer than it; without that number, what the ids say, or all of them)
                total = res.offset_id_offset > 0 ? Math.min(total, res.offset_id_offset) : ChatObject.isChannel(chat) ? Math.min(total, newestId - boundaryId) : total;
            }
            if (total <= 0 || boundaryId >= newestId) {
                total = 0;
                finish();
            } else {
                decide();
            }
        });
    }

    private void decide() {
        measured = true;
        if (saved != null && total > SAVED_MIN) {
            whole = false;
            fromSaved = true;   // (few requests: not one of the big ones of the day)
            return;
        }
        whole = total <= READ_ALL;
        if (whole) {
            return;
        }
        final LinkedHashSet<String> today = bigToday();
        if (!today.contains(key) && today.size() >= BIG_A_DAY) {
            end(LIMIT);
            return;
        }
        today.add(key);
        prefs().edit().putString("big_" + UserConfig.getInstance(account).getClientUserId(), day() + "|" + TextUtils.join("|", today)).apply();
    }

    /** Takes note of who sent them. → how many are of the period and weren't seen. */
    private int take(TLGen_messages_Messages res) {
        KatMessageCounts.countRead(res.messages.size());
        int added = 0;
        for (TLRPC.Message message : res.messages) {
            if (message.id <= boundaryId || message.date < since || message instanceof TLRPC.TL_messageEmpty || !seen.add(message.id)) {
                continue;
            }
            added++;
            final long from = senderOf(message);
            if (from != 0) {
                final Integer had = found.get(from);
                found.put(from, had == null ? 1 : had + 1);
                messageOf.put(from, message.id);
            }
        }
        return added;
    }

    private void readNext() {
        final TLMethod_messages_getHistory req = history();
        req.limit = PAGE;
        req.offset_id = offsetId;
        send(req, response -> {
            final TLGen_messages_Messages res = (TLGen_messages_Messages) response;
            final int added = take(res);
            if (!res.messages.isEmpty()) {
                offsetId = res.messages.get(res.messages.size() - 1).id;
            }
            if (added == 0 || offsetId <= boundaryId + 1 || seen.size() > READ_ALL * 2) {
                read = true;
                total = seen.size();
                for (Map.Entry<Long, Integer> entry : found.entrySet()) {
                    counts.put(entry.getKey(), entry.getValue());
                }
            }
        });
    }

    /** A page at each of SAMPLES places, at the same distance from each other. */
    private void readSample() {
        final TLMethod_messages_getHistory req = history();
        req.limit = PAGE;
        req.offset_id = sample == 0 ? 0 : (int) (newestId - (long) (newestId - boundaryId) * sample / samples());
        send(req, response -> {
            take((TLGen_messages_Messages) response);
            if (++sample >= samples()) {
                read = true;
                choose();
            }
        });
    }

    /** Who is asked about: the ones found the most, and the first ones of the last tops. */
    private void choose() {
        final ArrayList<Map.Entry<Long, Integer>> byCount = new ArrayList<>(found.entrySet());
        Collections.sort(byCount, (a, b) -> Integer.compare(b.getValue(), a.getValue()));
        final LinkedHashSet<Long> ids = new LinkedHashSet<>();
        if (fromSaved) {
            for (long id : saved) {
                if (id > 0 && messageOf.containsKey(id) ? !isKnownBot(id) : !isLeftOut(id)) {
                    ids.add(id);
                }
            }
        }
        for (Map.Entry<Long, Integer> entry : byCount) {
            if (ids.size() >= (fromSaved ? SAVED_ASK : ASK_MAX)) {
                break;
            }
            if (!isLeftOut(entry.getKey())) {
                ids.add(entry.getKey());
            }
        }
        int known = fromSaved ? ASK_KNOWN : 0;
        for (String id : prefs().getString(knownKey(), "").split(",")) {
            final long peer = Utilities.parseLong(id);
            if (peer != 0 && !ids.contains(peer) && !isLeftOut(peer) && known++ < ASK_KNOWN) {
                ids.add(peer);
            }
        }
        toAsk.addAll(ids);
        asked = toAsk.isEmpty();
    }

    private String knownKey() {
        return "known_" + UserConfig.getInstance(account).getClientUserId() + "_" + chat.id;
    }

    private boolean isKnownBot(long id) {
        final TLGen_User user = MessagesController.getInstance(account).getUser(id);
        return user != null && isLeftOut(id);
    }

    private boolean isLeftOut(long id) {
        if (id < 0) {
            return false;
        }
        final TLGen_User user = MessagesController.getInstance(account).getUser(id);
        return user == null || user.bot || UserObject.isDeleted(user) || UserObject.isReplyUser(user) || UserObject.isService(id);
    }

    private TLGen_InputPeer peerOf(long id) {
        final MessagesController controller = MessagesController.getInstance(account);
        final TLGen_User user = id > 0 ? controller.getUser(id) : null;
        final Integer message = messageOf.get(id);
        if ((user == null || user.min) && id > 0 && message != null) {
            final TLGen_InputPeer_inputPeerUserFromMessage peer = new TLGen_InputPeer_inputPeerUserFromMessage();
            peer.peer = MessagesController.getInputPeer(chat);
            peer.msg_id = message;
            peer.user_id = id;
            return peer;
        }
        return controller.getInputPeer(id);
    }

    private void askNext() {
        final long id = toAsk.get(askedCount);
        final TLMethod_messages_search req = new TLMethod_messages_search();
        req.peer = MessagesController.getInputPeer(chat);
        req.from_id = peerOf(id);
        req.q = "";
        req.filter = new TLGen_MessagesFilter_inputMessagesFilterEmpty();
        req.limit = 1;
        req.min_date = since == 0 ? 1 + ConnectionsManager.getInstance(account).getCurrentTime() % 1_000_000 : since;   // (see KatMessageCounts.anyDate)
        send(req, response -> {
            if (response != null) {
                final TLGen_messages_Messages res = (TLGen_messages_Messages) response;
                final int count = countOf(res);
                // (Telegram may answer for the whole group when it can't tell who that is: their last message must be theirs)
                if (count > 0 && !res.messages.isEmpty() && senderOf(res.messages.get(0)) == id) {
                    messageOf.put(id, res.messages.get(0).id);   // (for the top left with @HeyKatAI)
                    counts.put(id, count);
                }
            }
            asked = ++askedCount >= toAsk.size();
        }, true);
    }

    /** The first ones must be in the group: asked one by one until there are SIZE. */
    private void checkNext() {
        if (sorted == null) {
            sorted = new ArrayList<>();
            for (Map.Entry<Long, Integer> entry : counts.entrySet()) {
                if (!isLeftOut(entry.getKey())) {
                    sorted.add(new Row(entry.getKey(), entry.getValue()));
                }
            }
            Collections.sort(sorted, (a, b) -> a.count != b.count ? Integer.compare(b.count, a.count) : Long.compare(a.id, b.id));
            if (!whole) {
                final StringBuilder known = new StringBuilder();
                for (int i = 0; i < Math.min(ASK_KNOWN * 2, sorted.size()); i++) {
                    known.append(i == 0 ? "" : ",").append(sorted.get(i).id);
                }
                prefs().edit().putString(knownKey(), known.toString()).apply();
            }
        }
        while (rows.size() < SIZE && checked < sorted.size()) {
            final Row row = sorted.get(checked);
            if (row.id < 0 || cannotCheck || !ChatObject.isChannel(chat)) {
                checked++;
                if (row.id < 0 || cannotCheck || isInBasicGroup(row.id)) {
                    rows.add(row);
                }
                continue;
            }
            final TLMethod_channels_getParticipant req = new TLMethod_channels_getParticipant();
            req.channel = MessagesController.getInputChannel(chat);
            req.participant = peerOf(row.id);
            send(req, response -> {
                if (response == null && refusal.startsWith("CHAT_ADMIN_REQUIRED")) {
                    cannotCheck = true;
                    return;
                }
                checked++;
                if (response == null) {
                    if (!refusal.startsWith("USER_NOT_PARTICIPANT")) {
                        rows.add(row);   // (unknown)
                    }
                    return;
                }
                final TLRPC.ChannelParticipant participant = ((TLGen_channels_ChannelParticipant) response).participant;
                if (participant instanceof TLRPC.TL_channelParticipantLeft || participant instanceof TLRPC.TL_channelParticipantBanned && participant.left) {
                    return;
                }
                row.hidden = participant.admin_rights != null && participant.admin_rights.anonymous;
                rows.add(row);
            }, true);
            return;
        }
        finish();
    }

    private boolean isInBasicGroup(long id) {
        final TLGen_ChatFull full = MessagesController.getInstance(account).getChatFull(chat.id);
        if (full == null || full.participants == null || full.participants.participants.isEmpty()) {
            return true;   // (unknown)
        }
        for (TLRPC.ChatParticipant participant : full.participants.participants) {
            if (participant.user_id == id) {
                return true;
            }
        }
        return false;
    }

    private void finish() {
        finishedAt = System.currentTimeMillis();
        if (!fromSaved && measured && total > SAVED_MIN) {
            putSaved();
        }
        found.clear();
        messageOf.clear();
        seen.clear();
        end(OK);
    }

    private long senderOf(TLRPC.Message message) {
        return message.from_id == null ? (message.peer_id instanceof TLGen_Peer_peerUser ? 0 : -chat.id) : MessageObject.getPeerId(message.from_id);
    }

    private int samples() {
        return fromSaved ? SAVED_SAMPLES : SAMPLES;
    }

    /** What @HeyKatAI has of this top (KatGroupSpan's supergroups only), before anything is read. */
    private void askSaved() {
        savedAsked = true;
        if (!ChatObject.isChannel(chat) || KatBotAccount.is(account)) {
            next();
            return;
        }
        waitingSaved = true;
        final int current = batch;
        final boolean[] answered = new boolean[1];
        final Utilities.Callback<org.json.JSONObject> done = answer -> {
            if (answered[0]) {
                return;
            }
            answered[0] = true;
            if (current != batch || running != this) {
                return;   // (stopped: reset() starts over)
            }
            waitingSaved = false;
            // ("<id>.<a message of theirs>", in base 36: with that message they can be asked about, also if this device never saw them)
            final ArrayList<Long> ids = new ArrayList<>();
            final String text = answer == null ? "" : answer.optString("ids");
            for (String entry : text.isEmpty() ? new String[0] : text.split(",")) {
                try {
                    final String[] parts = entry.split("\\.");
                    final long id = Long.parseLong(parts[0], 36);
                    ids.add(id);
                    if (parts.length > 1) {
                        messageOf.put(id, (int) Long.parseLong(parts[1], 36));
                    }
                } catch (NumberFormatException ignore) {
                }
            }
            saved = ids.isEmpty() ? null : ids;
            next();
        };
        AndroidUtilities.runOnUIThread(() -> done.run(null), SAVED_WAIT_MS);
        KatWelcome.query(account, "kat:top get -100" + chat.id + " " + PERIODS[period], answer -> AndroidUtilities.runOnUIThread(() -> done.run(answer)));
    }

    /** Leaves who is at the top with @HeyKatAI, as many as fit in a query. */
    private void putSaved() {
        if (!ChatObject.isChannel(chat) || rows.isEmpty() || KatBotAccount.is(account)) {
            return;
        }
        final String start = "top put -100" + chat.id + " " + PERIODS[period] + " ";
        final ArrayList<String> entries = new ArrayList<>();
        for (int i = 0; i < Math.min(SAVED_IDS, rows.size()); i++) {
            final Row row = rows.get(i);
            final Integer message = messageOf.get(row.id);
            entries.add(Long.toString(row.id, 36) + (message != null && message > 0 ? "." + Long.toString(message, 36) : ""));
        }
        // in two parts, each as long as a query may be: the second one once the first is there
        final String[] parts = new String[2];
        int next = 0;
        for (int part = 0; part < 2; part++) {
            final StringBuilder text = new StringBuilder();
            while (next < entries.size() && 4 + start.length() + 2 + text.length() + entries.get(next).length() + 1 + 44 <= 250) {
                text.append(text.length() == 0 ? "" : ",").append(entries.get(next++));
            }
            parts[part] = text.length() == 0 ? null : start + part + " " + text;
        }
        final long self = UserConfig.getInstance(account).getClientUserId();
        if (parts[0] != null) {
            KatWelcome.query(account, KatWelcome.signed(self, parts[0]), answer -> {
                if (parts[1] != null && answer != null && answer.optInt("ok") == 1) {
                    KatWelcome.query(account, KatWelcome.signed(self, parts[1]), second -> {});
                }
            });
        }
    }

    private void send(org.telegram.tgnet.TLMethod<?> req, Utilities.Callback<TLObject> done) {
        send(req, done, false);
    }

    /** `skips`: an answer that isn't one (someone who can't be asked about) gives null, and it goes on. */
    private void send(org.telegram.tgnet.TLMethod<?> req, Utilities.Callback<TLObject> done, boolean skips) {
        final int current = ++batch;
        requestId = ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (current != batch) {
                return;
            }
            requestId = 0;
            final MessagesController controller = MessagesController.getInstance(account);
            if (response instanceof TLGen_messages_Messages) {
                controller.putUsers(((TLGen_messages_Messages) response).users, false);
                controller.putChats(((TLGen_messages_Messages) response).chats, false);
            } else if (response instanceof TLGen_channels_ChannelParticipant) {
                controller.putUsers(((TLGen_channels_ChannelParticipant) response).users, false);
            }
            final String text = error == null || error.text == null ? "" : error.text;
            if (error == null || skips && error.code == 400) {
                errors = 0;
                refusal = text;
                if (error != null && BuildVars.DEBUG_VERSION) {
                    android.util.Log.d("KatTop", req.getClass().getSimpleName() + " " + text);
                }
                done.run(error == null ? response : null);
            } else if (text.startsWith("FLOOD_WAIT_")) {
                KatMessageCounts.pausedUntil = Math.max(KatMessageCounts.pausedUntil, System.currentTimeMillis() + Math.max(1, Utilities.parseInt(text)) * 1000L);
                pace = SLOW_MS;
            } else if (++errors >= MAX_ERRORS) {
                FileLog.d("kat top: " + text);
                end(FAILED);
                return;
            } else {
                later(errors * 1500L);
                return;
            }
            if (running == this) {
                tell();
                next();
            }
        }), ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    private static String day() {
        final long time = System.currentTimeMillis();
        return String.valueOf((time + java.util.TimeZone.getDefault().getOffset(time)) / 86_400_000L);
    }

    /** Saved as "day|key|key…". */
    private LinkedHashSet<String> bigToday() {
        final LinkedHashSet<String> keys = new LinkedHashSet<>();
        final String[] parts = prefs().getString("big_" + UserConfig.getInstance(account).getClientUserId(), "").split("\\|");
        if (parts[0].equals(day())) {
            keys.addAll(Arrays.asList(parts).subList(1, parts.length));
        }
        return keys;
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("kat_group_top", Context.MODE_PRIVATE);
    }
}
