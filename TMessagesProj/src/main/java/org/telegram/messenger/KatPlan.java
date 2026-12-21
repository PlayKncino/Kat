package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Kat: whether this account has infinite tokens in @HeyKatAI (what some of Kat's tools are for: the message count by type).
 * Asked to the bot and remembered, so it is known at once the next time; if the bot doesn't answer, the last answer stays.
 */
public class KatPlan {

    private static final long FRESH_MS = 10 * 60_000L;

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("kat_plan", Context.MODE_PRIVATE);
    }

    private static long user(int account) {
        return UserConfig.getInstance(account).getClientUserId();
    }

    public static boolean isInfinite(int account) {
        final long until = prefs().getLong("until" + user(account), -1);   // (-1: no; 0: without end)
        return until == 0 || until > System.currentTimeMillis() / 1000;
    }

    /** Asks again if it is time; `changed` runs if the answer is another one (UI thread). */
    public static void refresh(int account, Runnable changed) {
        final long user = user(account);
        final boolean before = isInfinite(account);
        final long at = System.currentTimeMillis() - prefs().getLong("at" + user, 0);
        if (before && at >= 0 && at < FRESH_MS) {
            return;
        }
        KatWelcome.query(account, "kat:plan", answer -> {
            if (answer == null || !answer.has("inf")) {
                return;
            }
            prefs().edit()
                .putLong("until" + user, answer.optInt("inf") == 1 ? answer.optLong("until") : -1)
                .putLong("at" + user, System.currentTimeMillis())
                .apply();
            if (isInfinite(account) != before) {
                changed.run();
            }
        });
    }
}
