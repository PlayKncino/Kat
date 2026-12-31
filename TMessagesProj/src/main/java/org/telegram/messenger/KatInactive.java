package org.telegram.messenger;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Kat: «Eliminar inactivos» (the owner's request, 2026-12-30): who in a group wrote `max` messages or fewer in the last
 * `days` days (0: ever) is sanctioned — kicked, banned or muted — by @HeyKatAI. The bot can't read the history, so this
 * app counts: it lists the members (all but the group's staff, bots and this user) and asks Telegram how many messages
 * each one sent in the scanned period, with the dates of their last ones (one search each, paced: it takes its time).
 * Then it gives the list to the bot (hidden queries "kat:inactive …", lib/kat_messenger.js), which checks that this user
 * may do it (its own permission, given in the Mini App's «Staff») and applies it little by little.
 *
 * Since 2026-12-31 (the owner): a scan is this app's, not the screen's — it goes on after leaving it; it's kept on disk,
 * so if the app is closed it's paused and goes on the next time the app opens (unless it's too old); and everyone it
 * checked is kept with their count and the dates of their last messages, so changing the settings (how many, a shorter
 * period, who joined lately, the bot's roles) is worked out here, without asking Telegram again. The screen says how old
 * the data is and with which period it was taken.
 */
public class KatInactive {

    public static final String KICK = "kick", BAN = "ban", MUTE = "mute";

    public static final int STAGE_LIST = 0, STAGE_COUNT = 1, STAGE_DONE = 2;

    public interface Listener {
        /** Something of this scan changed: `state` true when it started, paused, ended or was dropped; false for progress. */
        void onScanChanged(KatInactive scan, boolean state);
    }

    public static class Found {
        public final TLGen_User user;
        public final int messages;

        Found(TLGen_User user, int messages) {
            this.user = user;
            this.messages = messages;
        }
    }

    /** What the data says for some settings. */
    public static class Evaluation {
        public final ArrayList<Found> inactive = new ArrayList<>();
        /** These settings need what this scan didn't take (a longer period, or more messages than it kept). */
        public boolean needsRescan;
        /** Some of them aren't loaded yet (they come from the local database). */
        public boolean waitingUsers;
    }

    private static class Member {
        final long id;
        final int joined;
        int count = -1;      // (-1: not counted yet, or its search failed: then never sanctioned)
        int[] dates;         // (newest first, at most `limit`)

        Member(long id, int joined) {
            this.id = id;
            this.joined = joined;
        }
    }

    private static final int PAGE = 200, MAX_MEMBERS = 10000, MIN_LIMIT = 21, MAX_LIMIT = 100, SAVE_EVERY = 40;
    private static final long PACE_MS = 220;
    /** A paused scan goes on only if it started less than this ago; a finished one is kept this long. */
    public static final long EXPIRE_PARTIAL_MS = 3 * 86400_000L, EXPIRE_MS = 30 * 86400_000L;

    private static final HashMap<String, KatInactive> scans = new HashMap<>();
    private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private static boolean resumed;

    public final int account;
    public final long chatId;
    private boolean channel;
    /** The period it counted (0: ever), how many dates it keeps of each one, and its time reference. */
    public int scanDays;
    private int limit, now;
    public long startedAt, finishedAt;
    public int stage;
    private int listOffset, listTotal, countIndex;
    public String error;   // (a Telegram error, as when the members list is hidden)
    private final ArrayList<Member> members = new ArrayList<>();
    private final java.util.HashSet<Long> memberIds = new java.util.HashSet<>();
    private boolean running, dropped, saving, saveAgain;
    private long lastProgress;

    private KatInactive(int account, long chatId) {
        this.account = account;
        this.chatId = chatId;
    }

    private static String key(int account, long chatId) {
        return account + "_" + chatId;
    }

    public static void addListener(Listener listener) {
        if (!listeners.contains(listener)) listeners.add(listener);
    }

    public static void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    private void notifyChanged(boolean state) {
        if (!state) {
            final long t = System.currentTimeMillis();
            if (t - lastProgress < 250) return;
            lastProgress = t;
        }
        for (Listener l : listeners) l.onScanChanged(this, state);
    }

    // ---- the scans ----

    /** This group's scan (running, paused or finished), from memory or disk; null if none, or it's too old. */
    public static KatInactive get(int account, long chatId) {
        final String k = key(account, chatId);
        KatInactive scan = scans.get(k);
        if (scan == null) {
            scan = load(file(account, chatId));
            if (scan != null && scan.account == account && scan.chatId == chatId) scans.put(k, scan);
            else scan = null;
        }
        if (scan != null && scan.expired()) {
            scan.drop();
            return null;
        }
        return scan;
    }

    /** A new scan of this group (the old one goes): it counts the last `days` days (0: ever), enough for `max`. */
    public static KatInactive start(int account, TLGen_Chat chat, int days, int max) {
        final KatInactive old = get(account, chat.id);
        if (old != null) old.drop();
        final KatInactive scan = new KatInactive(account, chat.id);
        scan.channel = ChatObject.isChannel(chat);
        scan.scanDays = days;
        scan.limit = Math.max(MIN_LIMIT, Math.min(MAX_LIMIT, max + 1));
        scan.now = ConnectionsManager.getInstance(account).getCurrentTime();
        scan.startedAt = System.currentTimeMillis();
        scan.stage = STAGE_LIST;
        scans.put(key(account, chat.id), scan);
        scan.running = true;
        scan.save();
        scan.notifyChanged(true);
        scan.step();
        return scan;
    }

    /** At the app's start: the scans the app was closed in the middle of go on. */
    public static void resumeAll() {
        if (resumed) return;
        resumed = true;
        Utilities.globalQueue.postRunnable(() -> {
            final File[] files = dir().listFiles();
            if (files == null) return;
            final ArrayList<KatInactive> pending = new ArrayList<>();
            for (File f : files) {
                final KatInactive scan = load(f);
                if (scan == null) {
                    f.delete();
                } else if (scan.expired() || !UserConfig.isValidAccount(scan.account) || !UserConfig.getInstance(scan.account).isClientActivated()) {
                    f.delete();
                } else if (scan.stage != STAGE_DONE && scan.error == null) {
                    pending.add(scan);
                }
            }
            AndroidUtilities.runOnUIThread(() -> {
                for (KatInactive scan : pending) {
                    final String k = key(scan.account, scan.chatId);
                    if (scans.containsKey(k)) continue;
                    scans.put(k, scan);
                    scan.resume();
                }
            });
        });
    }

    public boolean isRunning() {
        return running;
    }

    public boolean isFinished() {
        return stage == STAGE_DONE;
    }

    public boolean expired() {
        final long age = System.currentTimeMillis() - startedAt;
        return age > EXPIRE_MS || stage != STAGE_DONE && age > EXPIRE_PARTIAL_MS;
    }

    /** Its progress: [done, total] of its stage. */
    public int[] progress() {
        if (stage == STAGE_LIST) return new int[]{listOffset, Math.max(listOffset, listTotal)};
        return new int[]{countIndex, members.size()};
    }

    public int checkedCount() {
        return stage == STAGE_DONE ? members.size() : countIndex;
    }

    public void pause() {
        if (!running) return;
        running = false;
        save();
        notifyChanged(true);
    }

    public void resume() {
        if (running || stage == STAGE_DONE || dropped) return;
        running = true;
        notifyChanged(true);
        // (after a restart its chat and members may not be loaded yet: from the local database)
        final MessagesController controller = MessagesController.getInstance(account);
        final ArrayList<Long> missing = new ArrayList<>();
        for (int i = countIndex; i < members.size(); i++) {
            if (controller.getUser(members.get(i).id) == null) missing.add(members.get(i).id);
        }
        if (controller.getChat(chatId) != null && missing.isEmpty()) {
            step();
            return;
        }
        final MessagesStorage storage = MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(() -> {
            final TLGen_Chat chat = controller.getChat(chatId) == null ? storage.getChat(chatId) : null;
            final ArrayList<TLGen_User> users = new ArrayList<>();
            try {
                storage.getUsersInternal(missing, users);
            } catch (Exception e) {
                FileLog.e(e);
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (chat != null) controller.putChat(chat, true);
                controller.putUsers(users, true);
                step();
            });
        });
    }

    /** Forgets it, on disk too. */
    public void drop() {
        dropped = true;
        running = false;
        scans.remove(key(account, chatId));
        final File f = file(account, chatId);
        Utilities.globalQueue.postRunnable(f::delete);
        notifyChanged(true);
    }

    private void step() {
        if (!running || dropped) return;
        if (stage == STAGE_LIST) loadMembers();
        else if (stage == STAGE_COUNT) countNext();
    }

    private void fail(String text) {
        error = text;
        running = false;
        stage = STAGE_DONE;
        finishedAt = System.currentTimeMillis();
        save();
        notifyChanged(true);
    }

    // ---- the members ----

    private void loadMembers() {
        final MessagesController controller = MessagesController.getInstance(account);
        if (controller.getChat(chatId) == null && !channel) {
            fail("NO_MEMBERS");
            return;
        }
        if (!channel) {
            // a basic group: its members come with its full info
            final TLGen_ChatFull full = controller.getChatFull(chatId);
            if (full == null || full.participants == null) {
                fail("NO_MEMBERS");
                return;
            }
            for (TLRPC.ChatParticipant p : full.participants.participants) {
                if (p instanceof TLRPC.TL_chatParticipantCreator || p instanceof TLRPC.TL_chatParticipantAdmin) continue;
                consider(controller.getUser(p.user_id), p.date);
            }
            listOffset = listTotal = full.participants.participants.size();
            stage = STAGE_COUNT;
            save();
            notifyChanged(true);
            step();
            return;
        }
        final TLMethod_channels_getParticipants req = new TLMethod_channels_getParticipants();
        req.channel = controller.getInputChannel(chatId);
        req.filter = new TLGen_ChannelParticipantsFilter_channelParticipantsRecent();
        req.offset = listOffset;
        req.limit = PAGE;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!running || dropped) return;
            if (error != null && error.text != null && error.text.startsWith("FLOOD_WAIT_")) {
                AndroidUtilities.runOnUIThread(this::step, Math.max(1, Utilities.parseInt(error.text)) * 1000L);
                return;
            }
            if (!(response instanceof TLGen_channels_ChannelParticipants_channelParticipants)) {
                fail(error != null && error.text != null ? error.text : "NO_MEMBERS");
                return;
            }
            final TLGen_channels_ChannelParticipants_channelParticipants res = (TLGen_channels_ChannelParticipants_channelParticipants) response;
            controller.putUsers(res.users, false);
            controller.putChats(res.chats, false);
            // (kept in the local database too: after a restart they're shown from there)
            MessagesStorage.getInstance(account).putUsersAndChats(res.users, res.chats, true, true);
            for (TLRPC.ChannelParticipant p : res.participants) {
                // (a restricted member is still one: "Banned" with rights taken away, unless they left or can't see the group)
                if (p instanceof TLRPC.TL_channelParticipantCreator || p instanceof TLRPC.TL_channelParticipantAdmin || p instanceof TLRPC.TL_channelParticipantLeft) continue;
                if (p instanceof TLRPC.TL_channelParticipantBanned && (p.left || p.banned_rights == null || p.banned_rights.view_messages)) continue;
                final long id = MessageObject.getPeerId(p.peer);
                if (id <= 0) continue;
                consider(controller.getUser(id), p.date);
            }
            listOffset += res.participants.size();
            listTotal = Math.max(listOffset, res.count);
            notifyChanged(false);
            if (res.participants.isEmpty() || listOffset >= res.count || listOffset >= MAX_MEMBERS) {
                stage = STAGE_COUNT;
                save();
                notifyChanged(true);
            }
            AndroidUtilities.runOnUIThread(this::step, PACE_MS);
        }));
    }

    /** Everyone who could be sanctioned with some settings: not a bot, not this user, not the bot itself. */
    private void consider(TLGen_User user, int joinedAt) {
        if (user == null || user.bot || UserObject.isUserSelf(user) || user.id == KatDefaultChats.BOT_ID) return;
        if (!memberIds.add(user.id)) return;
        members.add(new Member(user.id, joinedAt));
    }

    // ---- their messages ----

    private void countNext() {
        if (countIndex >= members.size()) {
            stage = STAGE_DONE;
            running = false;
            finishedAt = System.currentTimeMillis();
            save();
            notifyChanged(true);
            return;
        }
        notifyChanged(false);
        final MessagesController controller = MessagesController.getInstance(account);
        final Member member = members.get(countIndex);
        final TLMethod_messages_search req = new TLMethod_messages_search();
        req.peer = controller.getInputPeer(-chatId);
        final TLGen_User user = controller.getUser(member.id);
        req.from_id = user != null ? controller.getInputPeer(user) : controller.getInputPeer(member.id);
        req.q = "";
        req.filter = new TLGen_MessagesFilter_inputMessagesFilterEmpty();
        req.limit = limit;
        // (a date of 1970 that changes, for "ever": Telegram repeats its answer to the same search for minutes — KatMessageCounts)
        req.min_date = scanDays > 0 ? now - scanDays * 86400 : 1 + (int) (System.currentTimeMillis() / 1000 % 1_000_000);
        final int index = countIndex;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!running || dropped || index != countIndex) return;
            if (error != null && error.text != null && error.text.startsWith("FLOOD_WAIT_")) {
                AndroidUtilities.runOnUIThread(this::step, Math.max(1, Utilities.parseInt(error.text)) * 1000L + 500);
                return;
            }
            if (response instanceof TLGen_messages_Messages) {
                final TLGen_messages_Messages res = (TLGen_messages_Messages) response;
                final int[] dates = new int[Math.min(limit, res.messages.size())];
                for (int i = 0; i < dates.length; i++) dates[i] = res.messages.get(i).date;
                member.dates = dates;
                member.count = res instanceof TLGen_messages_Messages_messages ? res.messages.size() : Math.max(res.count, res.messages.size());
            }
            // (one that failed stays uncounted: never sanctioned without knowing)
            countIndex++;
            if (countIndex % SAVE_EVERY == 0) save();
            AndroidUtilities.runOnUIThread(this::step, PACE_MS);
        }), ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    // ---- what it says ----

    /**
     * Who is inactive with these settings, worked out from what it took. `includeRoles`: the bot's moderators and free
     * members count too (the group's creator, cofounders and admins never).
     */
    public Evaluation evaluate(int max, int days, int joinDays, boolean includeRoles) {
        final Evaluation ev = new Evaluation();
        if (stage != STAGE_DONE || error != null) return ev;
        final int scanCutoff = scanDays > 0 ? now - scanDays * 86400 : 0;
        final int cutoff = days > 0 ? now - days * 86400 : 0;
        if (cutoff < scanCutoff) {
            ev.needsRescan = true;
            return ev;
        }
        final MessagesController controller = MessagesController.getInstance(account);
        ArrayList<Long> missing = null;
        for (Member m : members) {
            if (m.count < 0) continue;
            final int role = KatRoleBadges.knownRole(account, chatId, m.id);
            if (role == KatRoleBadges.CREATOR || role == KatRoleBadges.COFOUNDER || role == KatRoleBadges.ADMIN) continue;
            if ((role == KatRoleBadges.MOD || role == KatRoleBadges.FREE) && !includeRoles) continue;
            if (joinDays > 0 && m.joined > 0 && m.joined > now - joinDays * 86400) continue;
            int n;
            if (cutoff == scanCutoff) {
                n = m.count;
            } else {
                final int[] d = m.dates != null ? m.dates : new int[0];
                n = 0;
                for (int date : d) {
                    if (date >= cutoff) n++;
                }
                if (d.length < m.count && n == d.length) {
                    // (all it kept are in the period, and there are more: at least that many)
                    if (max >= d.length) {
                        ev.needsRescan = true;
                        continue;
                    }
                }
            }
            if (n > max) continue;
            final TLGen_User user = controller.getUser(m.id);
            if (user == null) {
                if (missing == null) missing = new ArrayList<>();
                missing.add(m.id);
                continue;
            }
            ev.inactive.add(new Found(user, n));
        }
        if (missing != null) {
            ev.waitingUsers = true;
            loadUsers(missing);
        }
        return ev;
    }

    private boolean loadingUsers;

    private void loadUsers(ArrayList<Long> ids) {
        if (loadingUsers) return;
        loadingUsers = true;
        final MessagesStorage storage = MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(() -> {
            final ArrayList<TLGen_User> users = new ArrayList<>();
            try {
                storage.getUsersInternal(ids, users);
            } catch (Exception e) {
                FileLog.e(e);
            }
            AndroidUtilities.runOnUIThread(() -> {
                MessagesController.getInstance(account).putUsers(users, true);
                if (users.size() < ids.size()) {
                    // (the rest aren't known here at all: they're dropped from the data, so as not to wait for them)
                    final java.util.HashSet<Long> found = new java.util.HashSet<>();
                    for (TLGen_User u : users) found.add(u.id);
                    for (int i = members.size() - 1; i >= 0; i--) {
                        if (ids.contains(members.get(i).id) && !found.contains(members.get(i).id)) members.remove(i);
                    }
                    save();
                }
                notifyChanged(true);
                loadingUsers = false;
            });
        });
    }

    // ---- on disk ----

    private static File dir() {
        final File d = new File(ApplicationLoader.getFilesDirFixed(), "kat_inactive");
        d.mkdirs();
        return d;
    }

    private static File file(int account, long chatId) {
        return new File(dir(), key(account, chatId) + ".json");
    }

    private void save() {
        if (dropped) return;
        if (saving) {
            saveAgain = true;
            return;
        }
        saving = true;
        // (a copy of the list: the scan goes on while it's written)
        final ArrayList<Member> copy = new ArrayList<>(members);
        final int ci = countIndex, st = stage, lo = listOffset, lt = listTotal;
        final long fin = finishedAt;
        final String err = error;
        Utilities.globalQueue.postRunnable(() -> {
            try {
                final JSONObject o = new JSONObject();
                o.put("v", 1).put("account", account).put("chat", chatId).put("channel", channel).put("days", scanDays).put("limit", limit)
                        .put("now", now).put("started", startedAt).put("finished", fin).put("stage", st).put("listOffset", lo)
                        .put("listTotal", lt).put("countIndex", ci);
                if (err != null) o.put("error", err);
                final JSONArray list = new JSONArray();
                for (Member m : copy) {
                    final JSONArray a = new JSONArray().put(m.id).put(m.joined).put(m.count);
                    if (m.dates != null) {
                        final JSONArray d = new JSONArray();
                        for (int date : m.dates) d.put(date);
                        a.put(d);
                    }
                    list.put(a);
                }
                o.put("members", list);
                final File f = file(account, chatId), tmp = new File(f.getPath() + ".tmp");
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    out.write(o.toString().getBytes(StandardCharsets.UTF_8));
                }
                if (!dropped) tmp.renameTo(f);
                else tmp.delete();
            } catch (Exception e) {
                FileLog.e(e);
            }
            AndroidUtilities.runOnUIThread(() -> {
                saving = false;
                if (saveAgain) {
                    saveAgain = false;
                    save();
                }
            });
        });
    }

    private static KatInactive load(File f) {
        if (!f.exists()) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            final byte[] b = new byte[(int) f.length()];
            int off = 0;
            while (off < b.length) {
                final int r = in.read(b, off, b.length - off);
                if (r < 0) break;
                off += r;
            }
            final JSONObject o = new JSONObject(new String(b, 0, off, StandardCharsets.UTF_8));
            if (o.optInt("v") != 1) return null;
            final KatInactive scan = new KatInactive(o.getInt("account"), o.getLong("chat"));
            scan.channel = o.optBoolean("channel");
            scan.scanDays = o.optInt("days");
            scan.limit = o.optInt("limit", MIN_LIMIT);
            scan.now = o.optInt("now");
            scan.startedAt = o.optLong("started");
            scan.finishedAt = o.optLong("finished");
            scan.stage = o.optInt("stage");
            scan.listOffset = o.optInt("listOffset");
            scan.listTotal = o.optInt("listTotal");
            scan.countIndex = o.optInt("countIndex");
            scan.error = o.has("error") ? o.optString("error") : null;
            final JSONArray list = o.optJSONArray("members");
            if (list != null) {
                for (int i = 0; i < list.length(); i++) {
                    final JSONArray a = list.getJSONArray(i);
                    final Member m = new Member(a.getLong(0), a.optInt(1));
                    m.count = a.optInt(2, -1);
                    final JSONArray d = a.optJSONArray(3);
                    if (d != null) {
                        m.dates = new int[d.length()];
                        for (int j = 0; j < d.length(); j++) m.dates[j] = d.getInt(j);
                    }
                    scan.members.add(m);
                    scan.memberIds.add(m.id);
                }
            }
            // (counted members past what was saved last are counted again)
            scan.countIndex = Math.min(scan.countIndex, scan.members.size());
            return scan;
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    // ---- to the bot ----

    /** Gives the list to the bot and starts it; `done` gets null when it started, else the bot's error (UI thread). */
    public static void send(int account, TLGen_Chat chat, String action, int max, int days, int joinDays, boolean includeRoles, ArrayList<Found> list, Utilities.Callback2<Integer, Integer> progress, Utilities.Callback<String> done) {
        final String chatId = KatRoleBadges.botChatId(chat);
        // (" 1" at the end: the bot's moderators and free members too; the bot spares them without it)
        KatWelcome.query(account, "kat:inactive " + chatId + " new " + action + " " + max + " " + days + " " + joinDays + " " + list.size() + (includeRoles ? " 1" : ""), answer -> {
            if (answer == null || answer.optInt("ok") != 1) {
                done.run(answer == null ? "NO_ANSWER" : answer.optString("error", "BAD"));
                return;
            }
            final String job = answer.optString("id");
            final ArrayList<String> chunks = new ArrayList<>();
            final String prefix = "kat:inactive " + chatId + " add " + job + " ";
            StringBuilder sb = new StringBuilder();
            for (Found f : list) {
                final String id = Long.toString(f.user.id, 36);
                if (prefix.length() + sb.length() + id.length() + 1 > 250) {
                    chunks.add(sb.toString());
                    sb = new StringBuilder();
                }
                if (sb.length() > 0) sb.append(',');
                sb.append(id);
            }
            if (sb.length() > 0) chunks.add(sb.toString());
            sendChunks(account, prefix, chunks, 0, list.size(), progress, error -> {
                if (error != null) {
                    done.run(error);
                    return;
                }
                KatWelcome.query(account, "kat:inactive " + chatId + " go " + job, go -> done.run(go != null && go.optInt("ok") == 1 ? null : go == null ? "NO_ANSWER" : go.optString("error", "BAD")));
            });
        });
    }

    private static void sendChunks(int account, String prefix, ArrayList<String> chunks, int index, int total, Utilities.Callback2<Integer, Integer> progress, Utilities.Callback<String> done) {
        if (index >= chunks.size()) {
            done.run(null);
            return;
        }
        KatWelcome.query(account, prefix + chunks.get(index), answer -> {
            if (answer == null || answer.optInt("ok") != 1) {
                done.run(answer == null ? "NO_ANSWER" : answer.optString("error", "BAD"));
                return;
            }
            if (progress != null) progress.run(answer.optInt("n"), total);
            AndroidUtilities.runOnUIThread(() -> sendChunks(account, prefix, chunks, index + 1, total, progress, done), 150);
        });
    }
}
