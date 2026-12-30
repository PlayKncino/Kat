package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.HashSet;

/**
 * Kat: whether a user has infinite tokens in @HeyKatAI, for the "Tokens infinitos" tag on their profile (as a Pro group's,
 * the owner's request, 2026-12-30). Asked to the bot with the hidden query "kat:inf <id>" and remembered on the device:
 * shown at once the next time, asked again when it's old; if the bot doesn't answer, the last answer stays.
 */
public class KatInfiniteUsers {

    private static final long FRESH_MS = 30 * 60_000L;
    private static final long RETRY_MS = 5 * 60_000L;

    private static final HashMap<String, Long> askedAt = new HashMap<>();
    private static final HashSet<String> loading = new HashSet<>();

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("kat_inf_users", Context.MODE_PRIVATE);
    }

    /** What is known (without asking). */
    public static boolean isInfinite(int account, long userId) {
        return prefs().getBoolean("i" + account + "_" + userId, false);
    }

    /** Asks the bot if what is known is old; `changed` runs if the answer is another one (UI thread). */
    public static void request(int account, long userId, Runnable changed) {
        if (userId <= 0) {
            return;
        }
        final String key = account + "_" + userId;
        final long now = System.currentTimeMillis();
        final long saved = prefs().getLong("t" + key, 0);
        final Long asked = askedAt.get(key);
        if (loading.contains(key) || (now - saved >= 0 && now - saved < FRESH_MS) || (asked != null && now - asked >= 0 && now - asked < RETRY_MS)) {
            return;
        }
        loading.add(key);
        askedAt.put(key, now);
        final boolean before = isInfinite(account, userId);
        KatWelcome.query(account, "kat:inf " + userId, answer -> {
            loading.remove(key);
            if (answer == null || !answer.has("inf")) {
                return;
            }
            final boolean inf = answer.optInt("inf") == 1;
            prefs().edit().putBoolean("i" + key, inf).putLong("t" + key, System.currentTimeMillis()).apply();
            if (inf != before && changed != null) {
                changed.run();
            }
        });
    }
}
