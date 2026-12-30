package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;

/**
 * Kat: how many messages someone has in a group, asked to Telegram itself with its search, so it works without
 * @HeyKatAI and counts what was sent before. The totals of each period come in one answer each. Telegram doesn't filter
 * by type and person at once (INPUT_FILTER_INVALID), so for the types their messages are read 100 at a time, newest
 * first, and sorted here: what was read is kept on the device (only the numbers), and the next time it goes on from
 * there. One page is asked at a time, with a pause (going faster,
 * Telegram asks to wait), no more than A_MINUTE messages a minute, and an account starts few big counts a day. A finished count, or a big part of one, is also left with
 * @HeyKatAI for some days, so whoever counts the same person next only reads what is missing. A search gives 10000 messages at most, so it is started again from the date it got to. As it may take minutes, the types
 * are counted only when the user asks for it (countKinds). Then it goes on until the last message even if the panel is
 * closed, for one person at a time, and waits as long as Telegram asks.
 */
public class KatMessageCounts {

    public static final int DAY = 0, WEEK = 1, MONTH = 2, YEAR = 3, TOTAL = 4;
    private static final int PERIODS = 5;
    private static final int[] ORDER = {TOTAL, DAY, WEEK, MONTH, YEAR};

    public static final int TEXT = 0, PHOTO = 1, VIDEO = 2, GIF = 3, STICKER = 4, VOICE = 5, ROUND = 6, MUSIC = 7, FILE = 8, OTHER = 9;
    public static final int KINDS = 10;

    public static final int UNKNOWN = -1;
    private static final long FRESH_MS = 60_000L;
    private static final int PAGE = 100;
    private static final int MAX_PER_SEARCH = 9500;
    private static final int SAVE_EVERY = 20;           // (batches)
    private static final int MAX_ERRORS = 5;
    private static final int MAX_TO_RECOUNT = 500;
    private static final int MAX_NEWER_ALONE = 1000;
    private static final int PACE_MS = 420;             // (between requests, so Telegram doesn't ask to wait)
    private static final int SLOW_MS = 900;             // (once it did)
    private static final int BIG = 5000;                // (messages left to read: a big count)
    private static final int BIG_A_DAY = 10;
    private static final int A_MINUTE = 10000;          // (messages read, at most: then it rests until the minute ends)
    private static final int MIN_TO_SHARE = 1000;       // (with less, asking the bot isn't worth it)
    private static final int MIN_PART_TO_SHARE = 2000;

    private static final HashMap<String, KatMessageCounts> cache = new HashMap<>();
    static long pausedUntil;   // (Telegram asked to wait)
    private static long minuteStart;   // (of the types, whoever they are of)
    private static int minuteRead;
    private static KatMessageCounts running;   // (whose types are being counted)

    private final int account;
    private final TLGen_Chat chat;
    private final TLGen_InputPeer from;
    private final String key;
    private final long peerId;

    private final int[] values = new int[PERIODS];
    private long askedAt;
    private int now;

    // the messages read, from `newest` to `oldest`
    private int[] kinds = new int[KINDS];
    private int newest, oldest, oldestDate;
    private int searchDate, searchRead;   // (the date this search starts from, or 0, and the messages it gave)
    private boolean done;
    // the ones sent after `newest`, joined to the others once they are all read
    private int[] recent;
    private int recentNewest, recentOldest;
    private boolean upToDate, recounted;
    private int batches, errors, retries;
    private int pace = PACE_MS;
    private boolean asking, sharedAsked, adopted;   // (what others counted, left with @HeyKatAI)
    private int sharedRead;
    private boolean sharedDone;
    private long lastPageAt;

    private final Runnable resume = this::next;
    private Runnable listener;
    private final ArrayList<Runnable> watchers = new ArrayList<>();   // (pictures waiting for the numbers: KatStats)
    private final ArrayList<Integer> requests = new ArrayList<>();
    private int batch;   // (the answers of an older one are ignored)
    private boolean failed;

    private KatMessageCounts(int account, TLGen_Chat chat, long peerId, String key, String text) {
        this.peerId = peerId;
        this.account = account;
        this.chat = chat;
        this.from = MessagesController.getInstance(account).getInputPeer(peerId);
        this.key = key;
        Arrays.fill(values, UNKNOWN);
        parse(text);
    }

    /** The counts of a user or a channel (its dialog id) in a group. UI thread. */
    public static KatMessageCounts of(int account, TLGen_Chat chat, long peerId) {
        final String key = UserConfig.getInstance(account).getClientUserId() + "_" + chat.id + "_" + peerId;
        KatMessageCounts counts = cache.get(key);
        if (counts == null) {
            if (cache.size() > 100) {
                cache.clear();
            }
            cache.put(key, counts = new KatMessageCounts(account, chat, peerId, key, prefs().getString(key, null)));
        }
        return counts;
    }

    /** Asks the periods, and what is new of the types already counted, telling `listener` after each answer. */
    public void start(Runnable listener) {
        this.listener = listener;
        begin();
    }

    /** As start, besides the panel that may be listening: told of every change until unwatch. */
    public void watch(Runnable watcher) {
        watchers.add(watcher);
        begin();
    }

    public void unwatch(Runnable watcher) {
        watchers.remove(watcher);
        save();
    }

    private void begin() {
        failed = false;
        errors = 0;
        if (Math.abs(System.currentTimeMillis() - askedAt) > FRESH_MS) {
            askedAt = System.currentTimeMillis();
            now = ConnectionsManager.getInstance(account).getCurrentTime();
            Arrays.fill(values, UNKNOWN);
            upToDate = false;
            recounted = false;
            retries = 0;
            sharedAsked = false;
        }
        notifyListener();
        next();
    }

    public void stop() {
        listener = null;
        save();
    }

    /** Counts the types, or goes on where it was left. */
    public void countKinds() {
        if (isOverLimit() || isBusy() || !KatPlan.isInfinite(account)) {
            notifyListener();
            return;
        }
        if (isBig()) {
            rememberBig();
        }
        running = this;
        failed = false;
        errors = 0;
        notifyListener();
        next();
    }

    /** Someone else is being counted: only one at a time (theirs can be paused). */
    public boolean isBusy() {
        return running != null && running != this && running.isCounting() || KatGroupTop.isRunning();
    }

    static boolean isAnyCounting() {
        return running != null && running.isCounting();
    }

    /** Who is being counted. */
    public static String busyName() {
        if (!isAnyCounting() && KatGroupTop.isRunning()) {
            return KatGroupTop.runningTitle().replace("*", "");
        }
        if (running == null) {
            return "";
        }
        final MessagesController controller = MessagesController.getInstance(running.account);
        final TLGen_User user = running.peerId > 0 ? controller.getUser(running.peerId) : null;
        final TLGen_Chat from = running.peerId < 0 ? controller.getChat(-running.peerId) : null;
        return (user != null ? UserObject.getUserName(user) : from != null ? from.title : "ID " + running.peerId).replace("*", "");
    }

    private boolean isBig() {
        return values[TOTAL] - read() >= BIG;
    }

    /** It is a big count, and this account already started all it may today (one it started today may go on). */
    public boolean isOverLimit() {
        if (!isBig()) {
            return false;
        }
        final java.util.Set<String> today = bigToday();
        return today.size() >= BIG_A_DAY && !today.contains(key);
    }

    private String bigKey() {
        return "big_" + UserConfig.getInstance(account).getClientUserId();
    }

    private static String day() {
        final long time = System.currentTimeMillis();
        return String.valueOf((time + java.util.TimeZone.getDefault().getOffset(time)) / 86_400_000L);
    }

    /** Saved as "day|key|key…". */
    private java.util.Set<String> bigToday() {
        final java.util.LinkedHashSet<String> keys = new java.util.LinkedHashSet<>();
        final String[] parts = bigPrefs().getString(bigKey(), "").split("\\|");
        if (parts[0].equals(day())) {
            keys.addAll(Arrays.asList(parts).subList(1, parts.length));
        }
        return keys;
    }

    private void rememberBig() {
        final java.util.Set<String> today = bigToday();
        if (today.add(key)) {
            bigPrefs().edit().putString(bigKey(), day() + "|" + TextUtils.join("|", today)).apply();
        }
    }

    private static SharedPreferences bigPrefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("kat_big_counts", Context.MODE_PRIVATE);
    }

    /** They were all read once, but too much was sent since to read it unasked. */
    public boolean isBehind() {
        return done && !upToDate && running != this && values[TOTAL] - read() > MAX_NEWER_ALONE;
    }

    /** The types are being counted now. */
    public boolean isCounting() {
        return running == this && !isComplete();
    }

    /** There is something to show of the types. */
    public boolean hasKinds() {
        return newest != 0 || done || recounted || running == this;
    }

    public void pause() {
        if (running == this) {
            running = null;
        }
        AndroidUtilities.cancelRunOnUIThread(resume);
        batch++;
        for (int id : requests) {
            ConnectionsManager.getInstance(account).cancelRequest(id, true);
        }
        requests.clear();
        save();
        share();
        notifyListener();
        next();   // (the periods, if they were left halfway)
    }

    /** The seconds left until it goes on, when Telegram asked to wait; else 0. */
    public int pausedFor() {
        final long wait = Math.max(pausedUntil - System.currentTimeMillis(), restLeft());
        return wait <= 0 ? 0 : (int) ((wait + 999) / 1000);
    }

    /** A_MINUTE messages were read in this minute: the ms left of it; else 0. */
    static long restLeft() {
        final long passed = System.currentTimeMillis() - minuteStart;
        return minuteRead < A_MINUTE || passed < 0 || passed >= 60_000L ? 0 : 60_000L - passed;
    }

    static void countRead(int messages) {
        final long passed = System.currentTimeMillis() - minuteStart;
        if (passed < 0 || passed >= 60_000L) {
            minuteStart = System.currentTimeMillis();
            minuteRead = 0;
        }
        minuteRead += messages;
    }

    /** The messages of a period; UNKNOWN while it isn't known. */
    public int get(int period) {
        return values[period];
    }

    /** The numbers of the periods are all there. */
    public boolean hasPeriods() {
        for (int value : values) {
            if (value == UNKNOWN) {
                return false;
            }
        }
        return true;
    }

    /** The messages of a type among the ones read; UNKNOWN before reading any. */
    public int kind(int kind) {
        return newest == 0 && !done ? UNKNOWN : kinds[kind] + (recent == null ? 0 : recent[kind]);
    }

    /** How many messages were read. */
    public int read() {
        int sum = 0;
        for (int n : kinds) {
            sum += n;
        }
        for (int i = 0; recent != null && i < KINDS; i++) {
            sum += recent[i];
        }
        return sum;
    }

    /** All their messages were read. */
    public boolean isComplete() {
        return done && upToDate;
    }

    /** They were all read once (maybe not what was sent since). */
    public boolean isDone() {
        return done;
    }

    /** It couldn't be asked (what is missing won't come now). */
    public boolean isFailed() {
        return failed;
    }

    private void next() {
        if (running != this && listener == null && watchers.isEmpty() || !requests.isEmpty() || asking) {
            return;
        }
        final long wait = pausedUntil - System.currentTimeMillis();
        if (wait > 0) {
            // it goes on by itself, with what is known in sight
            AndroidUtilities.cancelRunOnUIThread(resume);
            AndroidUtilities.runOnUIThread(resume, wait + 200);
            return;
        }
        for (int period : ORDER) {
            if (values[period] == UNKNOWN) {
                askPeriod(period);
                return;
            }
        }
        if (running != this && !KatPlan.isInfinite(account)) {
            return;   // (the types are only for those with infinite tokens)
        }
        if (!sharedAsked && values[TOTAL] > MIN_TO_SHARE && ChatObject.isChannel(chat) && (!done || values[TOTAL] - read() > MAX_NEWER_ALONE)) {
            askShared();
            return;
        }
        final boolean counting = running == this || recounted;
        if (!counting && (!done || !upToDate && values[TOTAL] - read() > MAX_NEWER_ALONE)) {
            return;
        }
        final long rest = isComplete() ? 0 : restLeft();
        if (rest > 0) {
            AndroidUtilities.cancelRunOnUIThread(resume);
            AndroidUtilities.runOnUIThread(resume, rest + 200);
            notifyListener();
            return;
        }
        if (!isComplete() && values[TOTAL] > MAX_TO_RECOUNT) {
            final long pause = lastPageAt + pace - System.currentTimeMillis();
            if (pause > 0 && pause <= pace) {
                AndroidUtilities.cancelRunOnUIThread(resume);
                AndroidUtilities.runOnUIThread(resume, pause);
                return;
            }
            lastPageAt = System.currentTimeMillis();
        }
        if (!upToDate && newest != 0) {
            askNewer();
        } else if (!done) {
            askOlder();
        } else if (read() < values[TOTAL] && retries < 2) {
            // the last ones may take a moment to be listed
            retries++;
            upToDate = false;
            now = ConnectionsManager.getInstance(account).getCurrentTime();
            AndroidUtilities.cancelRunOnUIThread(resume);
            AndroidUtilities.runOnUIThread(resume, retries * 2000L);
        } else if (adopted && values[TOTAL] - read() > tolerance()) {
            // what another counted lacks messages (they may not see the group's whole history): counted from the start
            adopted = false;
            reset();
            save();
            notifyListener();
            next();
        } else if (read() != values[TOTAL] && values[TOTAL] <= MAX_TO_RECOUNT && !recounted) {
            // some were deleted since they were read: counted again, with the old numbers gone
            recounted = true;
            reset();
            askOlder();
        } else {
            share();
            if (running == this) {
                running = null;
                notifyListener();
            }
        }
    }

    private int tolerance() {
        return Math.max(20, values[TOTAL] / 50);
    }

    /** What another one (or this user, on another device) counted of them, kept by @HeyKatAI: only a start, the total is always Telegram's. */
    private void askShared() {
        asking = sharedAsked = true;
        final boolean[] answered = new boolean[1];
        final Utilities.Callback<org.json.JSONObject> done = answer -> {
            if (answered[0]) {
                return;
            }
            answered[0] = true;
            asking = false;
            if (answer != null) {
                adopt(answer.optString("c"));
            }
            notifyListener();
            next();
        };
        AndroidUtilities.runOnUIThread(() -> done.run(null), 8000);
        KatWelcome.query(account, "kat:count get -100" + chat.id + " " + peerId, done);
    }

    private void adopt(String text) {
        final KatMessageCounts other = new KatMessageCounts(account, chat, peerId, key, text);
        final int theirs = other.read();
        if (other.newest <= 0 || other.oldest <= 0 || theirs > values[TOTAL] + tolerance()) {
            return;
        }
        sharedRead = theirs;
        sharedDone = other.done;
        if (other.done == done ? theirs <= read() : done) {
            return;   // (this device knows more)
        }
        parse(text);
        recent = null;
        upToDate = false;
        adopted = true;
        save();
    }

    /** Leaves it with @HeyKatAI (which keeps it only from members who may see it), if it says more than what it has. */
    private void share() {
        final int read = read();
        if (newest == 0 || recent != null || !ChatObject.isChannel(chat) || values[TOTAL] <= MIN_TO_SHARE || adopted && !done
            || (done ? sharedDone && Math.abs(read - sharedRead) < 100 : sharedDone || read - sharedRead < MIN_PART_TO_SHARE)) {
            return;
        }
        sharedRead = read;
        sharedDone = done;
        final String query = KatWelcome.signed(UserConfig.getInstance(account).getClientUserId(), "count put -100" + chat.id + " " + peerId + " " + text());
        if (query.length() <= 250) {
            KatWelcome.query(account, query, answer -> {});
        }
    }

    /** A date of January 1970, before any message, that changes: Telegram repeats for minutes its answer to the same search, without what was sent since. */
    private int anyDate() {
        return 1 + now % 1_000_000;
    }

    private TLMethod_messages_search search() {
        final TLMethod_messages_search req = new TLMethod_messages_search();
        req.peer = MessagesController.getInputPeer(chat);
        req.from_id = from;
        req.saved_reaction = null;
        req.q = "";
        req.filter = new TLGen_MessagesFilter_inputMessagesFilterEmpty();
        return req;
    }

    private void askPeriod(int period) {
        final TLMethod_messages_search req = search();
        req.limit = 1;
        if (period == TOTAL) {
            req.min_date = anyDate();
        } else {
            req.min_date = now - (period == DAY ? 1 : period == WEEK ? 7 : period == MONTH ? 30 : 365) * 86400;
        }
        send(Collections.singletonList(req), answers -> {
            values[period] = countOf(answers[0]);
            for (int value : values) {
                // (Telegram brings its total up to date some seconds after the dated counts)
                if (values[TOTAL] != UNKNOWN && value > values[TOTAL]) {
                    values[TOTAL] = value;
                }
            }
            if (period == TOTAL && values[TOTAL] == 0) {
                Arrays.fill(values, 0);
                reset();
                done = upToDate = true;
            }
        });
    }

    /** A page of what was sent after `newest`. */
    private void askNewer() {
        final TLMethod_messages_search req = search();
        req.limit = PAGE;
        req.min_id = newest;
        req.min_date = anyDate();
        req.offset_id = recent == null ? 0 : recentOldest;
        send(Collections.singletonList(req), answers -> {
            if (recent == null) {
                recent = new int[KINDS];
                recentNewest = recentOldest = 0;
            }
            countRead(answers[0].messages.size());
            int added = 0;
            boolean reached = false;
            for (TLRPC.Message message : answers[0].messages) {
                if (message.id <= newest) {
                    reached = true;
                } else if (recentOldest == 0 || message.id < recentOldest) {
                    recentNewest = Math.max(recentNewest, message.id);
                    recentOldest = message.id;
                    recent[kindOf(message)]++;
                    added++;
                }
            }
            if (added == 0 || reached) {
                for (int i = 0; i < KINDS; i++) {
                    kinds[i] += recent[i];
                }
                newest = Math.max(newest, recentNewest);
                recent = null;
                upToDate = true;
                save();
            }
        });
    }

    private void newSearch() {
        searchDate = oldestDate == 0 ? 0 : oldestDate + 1;   // (the same second may have more)
        searchRead = 0;
    }

    /** The next pages of what was sent before `oldest`. */
    private void askOlder() {
        if (searchRead >= MAX_PER_SEARCH) {
            newSearch();
        }
        final int count = 1;
        final ArrayList<TLMethod_messages_search> pages = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            final TLMethod_messages_search req = search();
            req.limit = PAGE;
            req.max_date = searchDate;
            req.min_date = searchDate == 0 ? anyDate() : 0;
            req.offset_id = oldest;
            req.add_offset = i * PAGE;
            pages.add(req);
        }
        send(pages, answers -> {
            countRead(answers[0].messages.size());
            int added = 0;
            boolean full = true;
            for (int i = 0; i < answers.length; i++) {
                final ArrayList<TLRPC.Message> messages = answers[i].messages;
                if (!full && !messages.isEmpty()) {
                    // the page before came incomplete: what is between them would be lost, so it goes on from there
                    break;
                }
                for (TLRPC.Message message : messages) {
                    if (oldest == 0 || message.id < oldest) {
                        newest = Math.max(newest, message.id);
                        oldest = message.id;
                        oldestDate = message.date;
                        kinds[kindOf(message)]++;
                        added++;
                    }
                }
                full = messages.size() >= PAGE;
            }
            upToDate = true;
            searchRead += added;
            if (added == 0 && searchRead > 0 && read() < values[TOTAL]) {
                newSearch();   // (it gave all it gives, not all there is)
            } else {
                done = added == 0 || !full && read() >= values[TOTAL];
            }
            if (done || ++batches % SAVE_EVERY == 0) {
                save();
            }
        });
    }

    private static int countOf(TLGen_messages_Messages res) {
        return res instanceof TLGen_messages_Messages_messages ? res.messages.size() : Math.max(res.count, res.messages.size());
    }

    /** Sends the requests at once, and gives their answers once they are all there. */
    private void send(List<TLMethod_messages_search> reqs, Utilities.Callback<TLGen_messages_Messages[]> onDone) {
        final int current = ++batch;
        final TLGen_messages_Messages[] answers = new TLGen_messages_Messages[reqs.size()];
        final int[] left = {answers.length};
        final String[] problem = {null};
        for (int i = 0; i < answers.length; i++) {
            final int index = i;
            requests.add(ConnectionsManager.getInstance(account).sendRequest(reqs.get(i), (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                if (current != batch) {
                    return;
                }
                if (response instanceof TLGen_messages_Messages) {
                    answers[index] = (TLGen_messages_Messages) response;
                } else {
                    final String text = error == null || error.text == null ? "" : error.text;
                    if (BuildVars.DEBUG_VERSION) {
                        android.util.Log.d("katcounts", "error " + text);
                    }
                    if (text.startsWith("FLOOD_WAIT_")) {
                        pausedUntil = Math.max(pausedUntil, System.currentTimeMillis() + Math.max(1, Utilities.parseInt(text)) * 1000L);
                    }
                    problem[0] = text;
                }
                if (--left[0] > 0) {
                    return;
                }
                requests.clear();
                if (problem[0] == null) {
                    errors = 0;
                    onDone.run(answers);
                    notifyListener();
                    next();
                } else if (pausedUntil > System.currentTimeMillis()) {
                    pace = SLOW_MS;
                    notifyListener();
                    next();
                } else if (++errors < MAX_ERRORS) {
                    AndroidUtilities.cancelRunOnUIThread(resume);
                    AndroidUtilities.runOnUIThread(resume, errors * 1500L);
                } else {
                    fail();
                }
            }), ConnectionsManager.RequestFlagFailOnServerErrors));
        }
    }

    private void fail() {
        failed = true;
        if (running == this) {
            running = null;
        }
        notifyListener();
    }

    private void notifyListener() {
        if (listener != null) {
            listener.run();
        }
        for (Runnable watcher : new ArrayList<>(watchers)) {
            watcher.run();
        }
    }

    private static int kindOf(TLRPC.Message message) {
        final TLRPC.MessageMedia media = message.media;
        if (message.action != null && !(message.action instanceof TLGen_MessageAction_messageActionEmpty)) {
            return OTHER;
        }
        if (media == null || media instanceof TLRPC.TL_messageMediaEmpty || media instanceof TLRPC.TL_messageMediaWebPage) {
            return TEXT;
        }
        if (media instanceof TLRPC.TL_messageMediaPhoto) {
            return PHOTO;
        }
        if (!(media instanceof TLRPC.TL_messageMediaDocument)) {
            return OTHER;
        }
        final TLRPC.Document document = media.document;
        if (document == null) {
            return media.voice ? VOICE : media.round ? ROUND : media.video ? VIDEO : FILE;
        }
        if (MessageObject.isStickerDocument(document) || MessageObject.isAnimatedStickerDocument(document, true) || MessageObject.isVideoStickerDocument(document)) {
            return STICKER;
        }
        if (MessageObject.isRoundVideoDocument(document)) {
            return ROUND;
        }
        if (MessageObject.isVoiceDocument(document)) {
            return VOICE;
        }
        if (MessageObject.isGifDocument(document)) {
            return GIF;
        }
        if (MessageObject.isVideoDocument(document)) {
            return VIDEO;
        }
        return MessageObject.isMusicDocument(document) ? MUSIC : FILE;
    }

    private void reset() {
        kinds = new int[KINDS];
        newest = oldest = oldestDate = searchDate = searchRead = 0;
        done = false;
        recent = null;
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("kat_message_counts", Context.MODE_PRIVATE);
    }

    /** "done,newest,oldest,oldestDate,kinds…" */
    private void parse(String text) {
        final String[] parts = text == null ? new String[0] : text.split(",");
        if (parts.length != 4 + KINDS) {
            return;
        }
        done = Utilities.parseInt(parts[0]) == 1;
        newest = Utilities.parseInt(parts[1]);
        oldest = Utilities.parseInt(parts[2]);
        oldestDate = Utilities.parseInt(parts[3]);
        newSearch();
        for (int i = 0; i < KINDS; i++) {
            kinds[i] = Utilities.parseInt(parts[4 + i]);
        }
    }

    private void save() {
        final SharedPreferences saved = prefs();
        final SharedPreferences.Editor editor = saved.edit();
        if (newest == 0) {
            editor.remove(key).apply();
            return;
        }
        if (saved.getAll().size() > 1000) {
            editor.clear();
        }
        editor.putString(key, text()).apply();
    }

    private String text() {
        final String[] parts = new String[4 + KINDS];
        parts[0] = done ? "1" : "0";
        parts[1] = String.valueOf(newest);
        parts[2] = String.valueOf(oldest);
        parts[3] = String.valueOf(oldestDate);
        for (int i = 0; i < KINDS; i++) {
            parts[4 + i] = String.valueOf(kinds[i]);
        }
        return TextUtils.join(",", parts);
    }
}
