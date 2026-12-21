package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.SystemClock;

import org.json.JSONObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

/**
 * Kat: @HeyKatAI's welcome when signing in to Kat Messenger (first time or again), and the notes of an update when the
 * app is opened after one (never right after signing in). The app only asks, with hidden inline queries the user
 * doesn't see ("kat:hello new|login <version>", "kat:changes <version>"); the bot writes in its private chat. Opening
 * the app sends nothing. If the account never started the bot, it can't write first: then it's started with
 * "/start kmhello", which sends the welcome.
 */
public class KatWelcome {

    private static final long CHECK_GAP_MS = 60_000L;
    private static final long ALIVE_GAP_MS = 24 * 3600_000L;   // "kat:alive": the app is in use (a waiting gift, @HeyKatAI)   // (a failed ask is tried again later, not on every screen)
    private static final long[] lastCheck = new long[UserConfig.MAX_ACCOUNT_COUNT];
    private static final boolean[] busy = new boolean[UserConfig.MAX_ACCOUNT_COUNT];

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("kat_welcome", Context.MODE_PRIVATE);
    }

    /** Signed in (`signup`: with a new account): welcomed at the next check; this version's notes aren't sent. */
    public static void onLogin(int account, long userId, boolean signup) {
        prefs().edit()
                .putString("p" + userId, signup ? "new" : "login")
                .putLong("c" + userId, versionCode())
                .apply();
        lastCheck[account] = 0;
    }

    /** On the chat list: a welcome still to ask for, or an update's notes (UI thread). */
    public static void check(int account) {
        final UserConfig config = UserConfig.getInstance(account);
        if (!config.isClientActivated() || busy[account] || KatBotAccount.is(account)) {
            return;
        }
        final long now = SystemClock.elapsedRealtime();
        if (lastCheck[account] != 0 && now - lastCheck[account] < CHECK_GAP_MS) {
            return;
        }
        lastCheck[account] = now;
        final long userId = config.getClientUserId();
        final SharedPreferences prefs = prefs();
        final String version = versionName();
        final long code = versionCode();
        final String pending = prefs.getString("p" + userId, null);
        if (pending != null) {
            ask(account, signed(userId, "hello " + pending + " " + version), answer -> {
                if (answer == null) {
                    return;   // (no answer: asked again later)
                }
                if (answer.optInt("start", 0) == 1) {
                    final TLRPC.User bot = MessagesController.getInstance(account).getUser(KatDefaultChats.BOT_ID);
                    if (bot != null) {
                        MessagesController.getInstance(account).sendBotStart(bot, "kmhello");
                    }
                }
                prefs().edit().remove("p" + userId).apply();
            });
            return;
        }
        final long seen = prefs.getLong("c" + userId, -1);
        if (seen >= code) {
            final long alive = prefs.getLong("a" + userId, 0);
            final long wall = System.currentTimeMillis();
            if (wall - alive > ALIVE_GAP_MS || wall < alive) {
                ask(account, signed(userId, "alive " + version), answer -> {
                    if (answer != null) {
                        prefs().edit().putLong("a" + userId, System.currentTimeMillis()).apply();
                    }
                });
            }
            return;
        }
        ask(account, "kat:changes " + version, answer -> {
            if (answer != null) {
                prefs().edit().putLong("c" + userId, code).apply();
            }
        });
    }

    private static void ask(int account, String query, Utilities.Callback<JSONObject> done) {
        busy[account] = true;
        query(account, query, answer -> {
            busy[account] = false;
            done.run(answer);
        });
    }

    /** A hidden inline query to the bot, and the data it answers; null if none. */
    static void query(int account, String query, Utilities.Callback<JSONObject> done) {
        if (KatBotAccount.is(account)) {
            done.run(null);   // (bots can't use other bots)
            return;
        }
        KatDefaultChats.withBot(account, bot -> {
            if (bot == null) {
                done.run(null);
                return;
            }
            final MessagesController controller = MessagesController.getInstance(account);
            final TLRPC.TL_messages_getInlineBotResults req = new TLRPC.TL_messages_getInlineBotResults();
            req.bot = controller.getInputUser(bot);
            req.peer = controller.getInputPeer(bot.id);
            req.query = query;
            req.offset = "";
            ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                JSONObject answer = null;
                if (response instanceof TLRPC.messages_BotResults) {
                    for (TLRPC.BotInlineResult result : ((TLRPC.messages_BotResults) response).results) {
                        if ("kat_km0".equals(result.id) && result.send_message != null && result.send_message.message != null) {
                            try {
                                answer = new JSONObject(result.send_message.message);
                            } catch (Exception e) {
                                FileLog.e(e);
                            }
                        }
                    }
                }
                done.run(answer);
            }));
        });
    }

    /**
     * "kat:<body> <time> <signature>": the signature (HMAC-SHA256 with the key shared with the bot, KAT_BRIDGE_KEY in
     * local.properties) shows the bot it's this app asking; without the key, the query goes unsigned.
     */
    static String signed(long userId, String body) {
        final String key = BuildConfig.KAT_BRIDGE_KEY;
        if (key == null || key.isEmpty()) {
            return "kat:" + body;
        }
        try {
            final String ts = String.valueOf(System.currentTimeMillis() / 1000);
            final javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(key.getBytes("UTF-8"), "HmacSHA256"));
            final byte[] sum = mac.doFinal((userId + "|" + body + "|" + ts).getBytes("UTF-8"));
            final StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                hex.append(String.format(java.util.Locale.US, "%02x", sum[i] & 0xff));
            }
            return "kat:" + body + " " + ts + " " + hex;
        } catch (Exception e) {
            FileLog.e(e);
            return "kat:" + body;
        }
    }

    /** The app's version as the bot knows it ("13.4.6.0"). */
    public static String versionName() {
        try {
            final PackageInfo info = ApplicationLoader.applicationContext.getPackageManager().getPackageInfo(ApplicationLoader.applicationContext.getPackageName(), 0);
            final java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\d{1,3}(\\.\\d{1,3}){1,3}").matcher(info.versionName == null ? "" : info.versionName);
            if (m.find()) {
                return m.group();
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return BuildVars.BUILD_VERSION_STRING;
    }

    private static long versionCode() {
        try {
            final PackageInfo info = ApplicationLoader.applicationContext.getPackageManager().getPackageInfo(ApplicationLoader.applicationContext.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }
}
