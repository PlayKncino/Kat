package org.telegram.messenger;

import org.json.JSONObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.util.ArrayList;

/**
 * Kat: «Eliminar inactivos» (the owner's request, 2026-12-30): who in a group wrote `max` messages or fewer in the last
 * `days` days (0: ever) is sanctioned — kicked, banned or muted — by @HeyKatAI. The bot can't read the history, so this
 * app counts: it lists the members, leaves out the staff, the bot's roles (moderators, free members), bots and, if asked,
 * who joined in the last `joinDays` days, and asks Telegram how many messages each one sent (one search each, paced: it
 * takes its time). Then it gives the list to the bot (hidden queries "kat:inactive …", lib/kat_messenger.js), which checks
 * that this user may do it (its own permission, given in the Mini App's «Staff») and applies it little by little.
 */
public class KatInactive {

    public static final String KICK = "kick", BAN = "ban", MUTE = "mute";

    public interface Progress {
        /** stage 0: listing members (n of total); 1: counting messages (n of total); 2: sending the list (n of total). */
        void onProgress(int stage, int n, int total);
    }

    public static class Found {
        public final TLGen_User user;
        public final int messages;

        Found(TLGen_User user, int messages) {
            this.user = user;
            this.messages = messages;
        }
    }

    public static class Result {
        public final ArrayList<Found> inactive = new ArrayList<>();
        public int checked;
        public String error;   // (a Telegram error, as when the members list is hidden)
    }

    private static final int PAGE = 200, MAX_MEMBERS = 10000;
    private static final long PACE_MS = 220;

    private final int account;
    private final TLGen_Chat chat;
    private final int max, days, joinDays;
    private final Progress progress;
    private boolean cancelled;
    private int now;

    public KatInactive(int account, TLGen_Chat chat, int max, int days, int joinDays, Progress progress) {
        this.account = account;
        this.chat = chat;
        this.max = max;
        this.days = days;
        this.joinDays = joinDays;
        this.progress = progress;
    }

    public void cancel() {
        cancelled = true;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    /** Lists and counts (UI thread); `done` gets the result, or null if cancelled. */
    public void scan(Utilities.Callback<Result> done) {
        now = ConnectionsManager.getInstance(account).getCurrentTime();
        final Result result = new Result();
        final ArrayList<TLGen_User> candidates = new ArrayList<>();
        loadMembers(0, candidates, result, () -> {
            if (cancelled) {
                done.run(null);
                return;
            }
            if (result.error != null) {
                done.run(result);
                return;
            }
            count(candidates, 0, result, done);
        });
    }

    // ---- the members ----

    private void loadMembers(int offset, ArrayList<TLGen_User> out, Result result, Runnable done) {
        if (cancelled) {
            done.run();
            return;
        }
        final MessagesController controller = MessagesController.getInstance(account);
        if (!ChatObject.isChannel(chat)) {
            // a basic group: its members come with its full info
            final TLGen_ChatFull full = controller.getChatFull(chat.id);
            if (full == null || full.participants == null) {
                result.error = "NO_MEMBERS";
                done.run();
                return;
            }
            for (TLRPC.ChatParticipant p : full.participants.participants) {
                if (p instanceof TLRPC.TL_chatParticipantCreator || p instanceof TLRPC.TL_chatParticipantAdmin) continue;
                consider(controller.getUser(p.user_id), p.date, out);
            }
            done.run();
            return;
        }
        final TLMethod_channels_getParticipants req = new TLMethod_channels_getParticipants();
        req.channel = controller.getInputChannel(chat.id);
        req.filter = new TLGen_ChannelParticipantsFilter_channelParticipantsRecent();
        req.offset = offset;
        req.limit = PAGE;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (cancelled) {
                done.run();
                return;
            }
            if (error != null && error.text != null && error.text.startsWith("FLOOD_WAIT_")) {
                AndroidUtilities.runOnUIThread(() -> loadMembers(offset, out, result, done), Math.max(1, Utilities.parseInt(error.text)) * 1000L);
                return;
            }
            if (!(response instanceof TLGen_channels_ChannelParticipants_channelParticipants)) {
                result.error = error != null && error.text != null ? error.text : "NO_MEMBERS";
                done.run();
                return;
            }
            final TLGen_channels_ChannelParticipants_channelParticipants res = (TLGen_channels_ChannelParticipants_channelParticipants) response;
            controller.putUsers(res.users, false);
            controller.putChats(res.chats, false);
            for (TLRPC.ChannelParticipant p : res.participants) {
                // (a restricted member is still one: "Banned" with rights taken away, unless they left or can't see the group)
                if (p instanceof TLRPC.TL_channelParticipantCreator || p instanceof TLRPC.TL_channelParticipantAdmin || p instanceof TLRPC.TL_channelParticipantLeft) continue;
                if (p instanceof TLRPC.TL_channelParticipantBanned && (p.left || p.banned_rights == null || p.banned_rights.view_messages)) continue;
                final long id = MessageObject.getPeerId(p.peer);
                if (id <= 0) continue;
                consider(controller.getUser(id), p.date, out);
            }
            final int next = offset + res.participants.size();
            if (progress != null) progress.onProgress(0, next, Math.max(next, res.count));
            if (res.participants.isEmpty() || next >= res.count || next >= MAX_MEMBERS) {
                result.checked = next;
                done.run();
            } else {
                AndroidUtilities.runOnUIThread(() -> loadMembers(next, out, result, done), PACE_MS);
            }
        }));
    }

    /** A member who may be sanctioned: not a bot, not this user, not of the bot's roles, not new (if asked). */
    private void consider(TLGen_User user, int joinedAt, ArrayList<TLGen_User> out) {
        if (user == null || user.bot || UserObject.isUserSelf(user) || user.id == KatDefaultChats.BOT_ID) return;
        final int role = KatRoleBadges.knownRole(account, chat.id, user.id);
        if (role != KatRoleBadges.NONE) return;   // (creator, cofounder, admin, mod, free member: the bot spares them anyway)
        if (joinDays > 0 && joinedAt > 0 && joinedAt > now - joinDays * 86400) return;
        out.add(user);
    }

    // ---- their messages ----

    private void count(ArrayList<TLGen_User> users, int index, Result result, Utilities.Callback<Result> done) {
        if (cancelled) {
            done.run(null);
            return;
        }
        if (index >= users.size()) {
            if (!ChatObject.isChannel(chat)) result.checked = users.size();
            done.run(result);
            return;
        }
        if (progress != null) progress.onProgress(1, index, users.size());
        final MessagesController controller = MessagesController.getInstance(account);
        final TLGen_User user = users.get(index);
        final TLMethod_messages_search req = new TLMethod_messages_search();
        req.peer = controller.getInputPeer(-chat.id);
        req.from_id = controller.getInputPeer(user.id);
        req.q = "";
        req.filter = new TLGen_MessagesFilter_inputMessagesFilterEmpty();
        req.limit = 1;
        // (a date of 1970 that changes, for "ever": Telegram repeats its answer to the same search for minutes — KatMessageCounts)
        req.min_date = days > 0 ? now - days * 86400 : 1 + now % 1_000_000;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (cancelled) {
                done.run(null);
                return;
            }
            if (error != null && error.text != null && error.text.startsWith("FLOOD_WAIT_")) {
                AndroidUtilities.runOnUIThread(() -> count(users, index, result, done), Math.max(1, Utilities.parseInt(error.text)) * 1000L + 500);
                return;
            }
            if (response instanceof TLGen_messages_Messages) {
                final TLGen_messages_Messages res = (TLGen_messages_Messages) response;
                final int n = res instanceof TLGen_messages_Messages_messages ? res.messages.size() : Math.max(res.count, res.messages.size());
                if (n <= max) {
                    result.inactive.add(new Found(user, n));
                }
            }
            // (one that failed is left out: never sanctioned without knowing)
            AndroidUtilities.runOnUIThread(() -> count(users, index + 1, result, done), PACE_MS);
        }), ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    // ---- to the bot ----

    /** Gives the list to the bot and starts it; `done` gets null when it started, else the bot's error (UI thread). */
    public static void send(int account, TLGen_Chat chat, String action, int max, int days, int joinDays, ArrayList<Found> list, Progress progress, Utilities.Callback<String> done) {
        final String chatId = KatRoleBadges.botChatId(chat);
        KatWelcome.query(account, "kat:inactive " + chatId + " new " + action + " " + max + " " + days + " " + joinDays + " " + list.size(), answer -> {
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

    private static void sendChunks(int account, String prefix, ArrayList<String> chunks, int index, int total, Progress progress, Utilities.Callback<String> done) {
        if (index >= chunks.size()) {
            done.run(null);
            return;
        }
        KatWelcome.query(account, prefix + chunks.get(index), answer -> {
            if (answer == null || answer.optInt("ok") != 1) {
                done.run(answer == null ? "NO_ANSWER" : answer.optString("error", "BAD"));
                return;
            }
            if (progress != null) progress.onProgress(2, answer.optInt("n"), total);
            AndroidUtilities.runOnUIThread(() -> sendChunks(account, prefix, chunks, index + 1, total, progress, done), 150);
        });
    }
}
