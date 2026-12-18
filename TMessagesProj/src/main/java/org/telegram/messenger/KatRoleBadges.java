package org.telegram.messenger;

import android.util.LongSparseArray;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * Kat: the roles @HeyKatAI gives in a group (creator, co-founder, admin, moderator, free member), shown as a badge next
 * to the names. Asked with a hidden inline query to the bot, "kat:roles <chat id>": Telegram tells the bot who asks,
 * and the bot answers only to members of that group, and only if the group's admins left the badges on.
 */
public class KatRoleBadges {

    /** Who sees a Pro group's badge, as its admins chose in @HeyKatAI. */
    public static final int PRO_ALL = 0, PRO_STAFF = 1, PRO_NONE = 2;

    public static final int NONE = 0, CREATOR = 1, COFOUNDER = 2, ADMIN = 3, MOD = 4, FREE = 5;

    // Few queries (the owner's request): a group is asked about at most once every FRESH_MS (kept on the device, so
    // restarting the app doesn't ask again), after a failure once every RETRY_MS, and never twice within MIN_MS.
    private static final long FRESH_MS = 30 * 60_000L;
    private static final long RETRY_MS = 10 * 60_000L;
    private static final long MIN_MS = 5 * 60_000L;   // (Telegram itself keeps the bot's answer this long)

    public interface Listener {
        void onRolesChanged(long chatId);
    }

    private static class Entry {
        boolean on;
        boolean canEdit;
        boolean pro;        // this user sees the group's Pro badge
        boolean isPro;      // (only told to those who can edit) the group is Pro
        int proVisibility;  // (idem) who sees it: PRO_ALL, PRO_STAFF, PRO_NONE
        final HashMap<Long, Integer> roles = new HashMap<>();
        long fetchedAt;
        boolean loading;
        boolean known;
    }

    private static final LongSparseArray<Entry>[] cache = new LongSparseArray[UserConfig.MAX_ACCOUNT_COUNT];
    private static final ArrayList<Listener> listeners = new ArrayList<>();

    private static LongSparseArray<Entry> of(int account) {
        if (cache[account] == null) {
            cache[account] = new LongSparseArray<>();
        }
        return cache[account];
    }

    public static void addListener(Listener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public static void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /** Whether the badges are shown in a group (the bot is there and its admins left them on). */
    public static boolean isOn(int account, long chatId) {
        final Entry e = of(account).get(chatId);
        return e != null && e.on;
    }

    /** Whether the user may switch the badges of a group (creator, or admin who can change its info). */
    public static boolean canEdit(int account, long chatId) {
        final Entry e = of(account).get(chatId);
        return e != null && e.canEdit;
    }

    /**
     * Whether the Pro badge goes on the group's photo for this user. Only what is known on the device: it is asked when
     * the group is opened, so the chat list never sends queries.
     */
    public static boolean showsPro(int account, long chatId) {
        if (chatId <= 0) {
            return false;
        }
        final Entry e = load(account, chatId);
        return e.pro;
    }

    /** For those who can edit: whether the group is Pro, and who sees its badge. */
    public static boolean isPro(int account, long chatId) {
        final Entry e = of(account).get(chatId);
        return e != null && e.isPro;
    }

    public static int proVisibility(int account, long chatId) {
        final Entry e = of(account).get(chatId);
        return e == null ? PRO_ALL : e.proVisibility;
    }

    /** Changes who sees the Pro badge (the bot checks the right to change the group's info). */
    public static void setProVisibility(int account, TLRPC.Chat chat, int visibility) {
        if (chat == null || visibility < PRO_ALL || visibility > PRO_NONE) {
            return;
        }
        final Entry e = load(account, chat.id);
        e.proVisibility = visibility;
        send(account, chat, "kat:probadge " + botChatId(chat) + " " + visibility, e);
    }

    public static boolean isKnown(int account, long chatId) {
        final Entry e = of(account).get(chatId);
        return e != null && e.known;
    }

    /** The badge of a user in a group, asking the bot when it isn't known or is old (UI thread). */
    public static int roleOf(int account, TLRPC.Chat chat, long userId) {
        if (chat == null || !KatConfig.get(KatConfig.ROLE_BADGES) || ChatObject.isChannelAndNotMegaGroup(chat)) {
            return NONE;
        }
        final Entry e = entry(account, chat, false);
        if (e == null || !e.on) {
            return NONE;
        }
        final Integer role = e.roles.get(userId);
        return role == null ? NONE : role;
    }

    /** Asks the bot again if what is known is old, or always with `force`. */
    public static void request(int account, TLRPC.Chat chat, boolean force) {
        entry(account, chat, force);
    }

    private static Entry entry(int account, TLRPC.Chat chat, boolean force) {
        if (chat == null) {
            return null;
        }
        final Entry e = load(account, chat.id);
        final long now = System.currentTimeMillis();
        final long age = now - e.fetchedAt;
        if (!e.loading && (e.fetchedAt == 0 || age < 0 || age > (force ? MIN_MS : e.known ? FRESH_MS : RETRY_MS))) {
            send(account, chat, "kat:roles " + botChatId(chat), e);
        }
        return e;
    }

    /** What is known of a group: in memory, else kept on the device (without asking). */
    private static Entry load(int account, long chatId) {
        final LongSparseArray<Entry> map = of(account);
        Entry e = map.get(chatId);
        if (e == null) {
            e = new Entry();
            map.put(chatId, e);
            final android.content.SharedPreferences saved = prefs();
            final String key = account + "_" + chatId;
            final String text = saved.getString("j" + key, null);
            if (text != null) {
                apply(e, text);
                e.fetchedAt = saved.getLong("t" + key, 0);
            }
        }
        return e;
    }

    /** Turns the badges of a group on or off (the bot checks the right to change its info). */
    public static void setOn(int account, TLRPC.Chat chat, boolean on) {
        if (chat == null) {
            return;
        }
        final Entry e = load(account, chat.id);
        e.on = on;
        send(account, chat, "kat:badges " + botChatId(chat) + " " + (on ? 1 : 0), e);
    }

    /** The group's id as the Bot API writes it. */
    private static String botChatId(TLRPC.Chat chat) {
        return ChatObject.isChannel(chat) ? "-100" + chat.id : "-" + chat.id;
    }

    private static void send(int account, TLRPC.Chat chat, String query, Entry e) {
        e.loading = true;
        final MessagesController controller = MessagesController.getInstance(account);
        final TLRPC.User bot = controller.getUser(KatDefaultChats.BOT_ID);
        if (bot == null) {
            // the bot isn't known yet on this device: it is looked up once, then asked
            controller.getUserNameResolver().resolve(KatDefaultChats.BOT_USERNAME, id -> {
                if (id != null && controller.getUser(KatDefaultChats.BOT_ID) != null) {
                    e.loading = false;
                    send(account, chat, query, e);
                } else {
                    failed(e);
                }
            });
            return;
        }
        final TLRPC.TL_messages_getInlineBotResults req = new TLRPC.TL_messages_getInlineBotResults();
        req.bot = controller.getInputUser(bot);
        req.peer = controller.getInputPeer(-chat.id);
        req.query = query;
        req.offset = "";
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!(response instanceof TLRPC.messages_BotResults)) {
                failed(e);
                return;
            }
            final TLRPC.messages_BotResults results = (TLRPC.messages_BotResults) response;
            final StringBuilder json = new StringBuilder();
            for (TLRPC.BotInlineResult result : results.results) {
                if (result.id != null && result.id.startsWith("kat_roles") && result.send_message != null && result.send_message.message != null) {
                    json.append(result.send_message.message);
                }
            }
            apply(e, json.toString());
            prefs().edit().putString("j" + account + "_" + chat.id, json.toString()).putLong("t" + account + "_" + chat.id, e.fetchedAt).apply();
            for (Listener listener : new ArrayList<>(listeners)) {
                listener.onRolesChanged(chat.id);
            }
        }));
    }

    private static void failed(Entry e) {
        e.loading = false;
        if (!e.known) {
            e.fetchedAt = System.currentTimeMillis();
        } else {
            e.fetchedAt = System.currentTimeMillis() - FRESH_MS + RETRY_MS;   // keeps what it knew, asks again later
        }
    }

    private static android.content.SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("kat_role_badges", android.content.Context.MODE_PRIVATE);
    }

    /** {"on":1,"edit":1,"pro":1,"isPro":1,"pv":0,"c":[id],"f":[ids],"a":[ids],"m":[ids],"r":[ids]} */
    private static void apply(Entry e, String text) {
        e.loading = false;
        e.fetchedAt = System.currentTimeMillis();
        e.roles.clear();
        e.on = false;
        e.canEdit = false;
        e.pro = false;
        e.isPro = false;
        e.proVisibility = PRO_ALL;
        if (text.isEmpty() || text.length() > 64 * 1024) {
            e.known = true;
            return;
        }
        try {
            final JSONObject root = new JSONObject(text);
            e.on = root.optInt("on", 0) == 1;
            e.canEdit = root.optInt("edit", 0) == 1;
            e.pro = root.optInt("pro", 0) == 1;
            e.isPro = root.optInt("isPro", 0) == 1;
            e.proVisibility = Math.max(PRO_ALL, Math.min(PRO_NONE, root.optInt("pv", PRO_ALL)));
            put(e, root.optJSONArray("r"), FREE);
            put(e, root.optJSONArray("m"), MOD);
            put(e, root.optJSONArray("a"), ADMIN);
            put(e, root.optJSONArray("f"), COFOUNDER);
            put(e, root.optJSONArray("c"), CREATOR);
            e.known = true;
        } catch (Exception ex) {
            FileLog.e(ex);
        }
    }

    private static void put(Entry e, JSONArray ids, int role) {
        if (ids == null) {
            return;
        }
        for (int i = 0; i < ids.length() && i < 5000; i++) {
            final long id = ids.optLong(i, 0);
            if (id > 0) {
                e.roles.put(id, role);
            }
        }
    }

    public static String emojiOf(int role) {
        switch (role) {
            case CREATOR: return "👑";
            case COFOUNDER: return "⭐";
            case ADMIN: return "👮";
            case MOD: return "🛡️";
            case FREE: return "🕊️";
            default: return null;
        }
    }

    public static String nameOf(int role) {
        switch (role) {
            case CREATOR: return LocaleController.getString(R.string.KatRoleCreator);
            case COFOUNDER: return LocaleController.getString(R.string.KatRoleCofounder);
            case ADMIN: return LocaleController.getString(R.string.KatRoleAdmin);
            case MOD: return LocaleController.getString(R.string.KatRoleMod);
            case FREE: return LocaleController.getString(R.string.KatRoleFree);
            default: return "";
        }
    }

    public static String meaningOf(int role) {
        switch (role) {
            case CREATOR: return LocaleController.getString(R.string.KatRoleCreatorInfo);
            case COFOUNDER: return LocaleController.getString(R.string.KatRoleCofounderInfo);
            case ADMIN: return LocaleController.getString(R.string.KatRoleAdminInfo);
            case MOD: return LocaleController.getString(R.string.KatRoleModInfo);
            case FREE: return LocaleController.getString(R.string.KatRoleFreeInfo);
            default: return "";
        }
    }
}
