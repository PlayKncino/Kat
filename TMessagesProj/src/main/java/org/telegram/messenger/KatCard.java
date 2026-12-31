package org.telegram.messenger;

import android.net.Uri;
import android.util.Base64;

import org.json.JSONObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tlgen.*;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.HashMap;

/**
 * Kat: turns a picture made by the app (a message count's card) into an inline result of @HeyKatAI, so it's sent "via" the
 * bot. The picture goes to the bot's server as its Mini App would send it (with the data Telegram signs for this user), and
 * the bot leaves it prepared (its lib/kat_messenger.js, cardFromApp). Anything that fails gives null: it's sent as a photo.
 */
public class KatCard {

    private static final String ORIGIN = "https://35-208-252-87.sslip.io";   // (the bot's Mini App on its Google Cloud server since 2026-12-31)
    private static final long TIMEOUT_MS = 20_000L;

    /** What the picture's caption says: the top of the group ({@code period} as the bot calls it). */
    public static JSONObject captionOfTop(KatGroupTop top) {
        final JSONObject caption = new JSONObject();
        try {
            caption.put("k", "r").put("n", top.total).put("period", KatGroupTop.PERIODS[top.period]);
        } catch (Exception e) {
            FileLog.e(e);
        }
        return caption;
    }

    /** The same: how many messages someone has, or how many of each type. */
    public static JSONObject captionOfCount(TLGen_User user, TLGen_Chat chat, int total, boolean kinds) {
        final JSONObject caption = new JSONObject();
        try {
            caption.put("k", kinds ? "k" : "t").put("n", total)
                .put("id", user != null ? String.valueOf(user.id) : String.valueOf(KatRoleBadges.botChatId(chat)))
                .put("name", user != null ? UserObject.getUserName(user) : chat.title)
                .put("user", user != null ? UserObject.getPublicUsername(user) : ChatObject.getPublicUsername(chat));
        } catch (Exception e) {
            FileLog.e(e);
        }
        return caption;
    }

    /** The caption written by the app, for when the bot doesn't send it. */
    public static String captionText(JSONObject caption) {
        if (caption == null) {
            return null;
        }
        final String n = "**" + LocaleController.formatNumber(caption.optInt("n"), ' ') + "**";
        if ("r".equals(caption.optString("k"))) {
            final int period = KatGroupTop.periodOf(caption.optString("period"));
            return LocaleController.formatString(R.string.KatCaptionTop, LocaleController.getString(org.telegram.ui.Components.KatTopView.PERIOD_NAMES[Math.max(0, period)]), n);
        }
        final String name = caption.optString("name").replaceAll("[*_~|`\\[\\]]", "");
        return LocaleController.formatString("k".equals(caption.optString("k")) ? R.string.KatCaptionKinds : R.string.KatCaptionTotal, name, n);
    }

    /** `chat`: the group it goes to, null if none. `done` runs once, on the UI thread. */
    public static void prepare(int account, File picture, TLGen_Chat chat, boolean own, boolean top, JSONObject caption, Utilities.Callback<TLGen_messages_PreparedInlineMessage> done) {
        final boolean[] finished = new boolean[1];
        final Utilities.Callback<TLGen_messages_PreparedInlineMessage> finish = result -> AndroidUtilities.runOnUIThread(() -> {
            if (!finished[0]) {
                finished[0] = true;
                done.run(result);
            }
        });
        AndroidUtilities.runOnUIThread(() -> finish.run(null), TIMEOUT_MS);
        final JSONObject extra = new JSONObject();
        try {
            extra.put("cap", caption);
            if (chat != null) {
                extra.put("chat", KatRoleBadges.botChatId(chat));
                extra.put("own", own);
                extra.put("top", top);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        post(account, picture, "km_card", "card ", "", extra, answer -> {
            final String id = answer == null ? "" : answer.optString("id");
            final TLGen_User bot = MessagesController.getInstance(account).getUser(KatDefaultChats.BOT_ID);
            if (id.isEmpty() || bot == null) {
                finish.run(null);
                return;
            }
            final TLMethod_messages_getPreparedInlineMessage get = new TLMethod_messages_getPreparedInlineMessage();
            get.bot = MessagesController.getInstance(account).getInputUser(bot);
            get.id = id;
            ConnectionsManager.getInstance(account).sendRequest(get, (res, err) -> {
                finish.run(res instanceof TLGen_messages_PreparedInlineMessage ? (TLGen_messages_PreparedInlineMessage) res : null);
            });
        });
    }

    /** /mensajes' picture, for the bot to send it to the group (`job`: what it gave for it). `done` runs once, on the UI thread. */
    static void giveToBot(int account, File picture, String job, int total, JSONObject more, Utilities.Callback<Boolean> done) {
        final JSONObject extra = more != null ? more : new JSONObject();
        try {
            extra.put("t", job);
            extra.put("n", total);
        } catch (Exception e) {
            FileLog.e(e);
        }
        post(account, picture, "km_stats", "stats ", " " + job + " " + total, extra, answer -> AndroidUtilities.runOnUIThread(() -> done.run(answer != null && answer.optInt("ok") == 1)));
    }

    /** Posts the picture as the bot's Mini App would, signed (`before` + its hash + `after`). `done`: the answer, or null; on any thread. */
    private static void post(int account, File picture, String action, String before, String after, JSONObject extra, Utilities.Callback<JSONObject> done) {
        KatDefaultChats.withBot(account, bot -> {
            if (bot == null) {
                done.run(null);
                return;
            }
            final MessagesController controller = MessagesController.getInstance(account);
            final TLMethod_messages_requestMainWebView req = new TLMethod_messages_requestMainWebView();
            req.bot = controller.getInputUser(bot);
            req.peer = controller.getInputPeer(bot.id);
            req.platform = "android";
            ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
                if (!(response instanceof TLGen_WebViewResult)) {
                    done.run(null);
                    return;
                }
                final String url = ((TLGen_WebViewResult) response).url;
                Utilities.globalQueue.postRunnable(() -> done.run(upload(UserConfig.getInstance(account).getClientUserId(), url, picture, action, before, after, extra)));
            });
        });
    }

    /** Whether this user may send bots' inline results here: the group may have them off, for everyone or for this user. */
    public static boolean canSendInline(TLGen_Chat chat) {
        return ChatObject.hasAdminRights(chat) || ChatObject.isIgnoredChatRestrictionsForBoosters(chat)
            || !(chat.default_banned_rights != null && chat.default_banned_rights.send_inline || chat.banned_rights != null && chat.banned_rights.send_inline);
    }

    /** What SendMessagesHelper needs to send it as the bot's result. */
    public static HashMap<String, String> params(TLGen_messages_PreparedInlineMessage prepared) {
        final HashMap<String, String> params = new HashMap<>();
        params.put("id", prepared.result.id);
        params.put("query_id", "" + prepared.query_id);
        params.put("bot", "" + KatDefaultChats.BOT_ID);
        params.put("bot_name", KatDefaultChats.BOT_USERNAME);
        return params;
    }

    private static JSONObject upload(long userId, String webUrl, File picture, String action, String before, String after, JSONObject body) {
        HttpURLConnection connection = null;
        try {
            String fragment = Uri.parse(webUrl).getEncodedFragment();
            final String initData = fragment == null ? null : Uri.parse("https://kat/?" + fragment).getQueryParameter("tgWebAppData");
            if (initData == null) {
                return null;
            }
            final String image;
            try (InputStream in = new FileInputStream(picture)) {
                image = Base64.encodeToString(read(in), Base64.NO_WRAP);
            }
            final StringBuilder hash = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(image.getBytes("UTF-8"))) {
                hash.append(String.format(java.util.Locale.US, "%02x", b & 0xff));
            }
            final String[] signed = KatWelcome.signed(userId, before + hash + after).split(" ");
            if (signed.length < 4) {
                return null;
            }
            body.put("action", action);
            body.put("image", image);
            body.put("ts", signed[signed.length - 2]);
            body.put("sig", signed[signed.length - 1]);
            connection = (HttpURLConnection) new URL(ORIGIN + "/api/app").openConnection();
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(15000);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Authorization", "TMA " + Base64.encodeToString(initData.getBytes("UTF-8"), Base64.NO_WRAP));
            connection.getOutputStream().write(body.toString().getBytes("UTF-8"));
            if (connection.getResponseCode() != 200) {
                FileLog.d("kat card: http " + connection.getResponseCode());
                return null;
            }
            JSONObject answer = new JSONObject(new String(read(connection.getInputStream()), "UTF-8"));
            if (answer.optJSONObject("result") != null) {
                answer = answer.optJSONObject("result");
            }
            if (answer.has("error")) {
                FileLog.d("kat card: " + answer.optString("error"));
            }
            return answer;
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static byte[] read(InputStream in) throws java.io.IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] buffer = new byte[16 * 1024];
        int n;
        while ((n = in.read(buffer)) > 0) {
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }
}
