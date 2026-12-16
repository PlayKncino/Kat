package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;

/** Kat's own settings, shared by all the accounts on the device. */
public class KatConfig {

    private static final String SAVED_MESSAGES_ON_TOP = "saved_messages_on_top";
    private static final String BOT_ON_TOP = "bot_on_top";

    private static final String BOT_BUTTON_IN_CHATS = "bot_button_in_chats";

    private static volatile SharedPreferences preferences;

    private static SharedPreferences prefs() {
        if (preferences == null) {
            preferences = ApplicationLoader.applicationContext.getSharedPreferences("kat_config", Context.MODE_PRIVATE);
        }
        return preferences;
    }

    public static boolean isSavedMessagesOnTop() {
        return prefs().getBoolean(SAVED_MESSAGES_ON_TOP, true);
    }

    public static boolean isBotOnTop() {
        return prefs().getBoolean(BOT_ON_TOP, true);
    }

    public static boolean isBotButtonInChats() {
        return prefs().getBoolean(BOT_BUTTON_IN_CHATS, true);
    }

    public static void setBotButtonInChats(boolean shown) {
        prefs().edit().putBoolean(BOT_BUTTON_IN_CHATS, shown).apply();
    }

    public static void setSavedMessagesOnTop(boolean onTop) {
        prefs().edit().putBoolean(SAVED_MESSAGES_ON_TOP, onTop).apply();
    }

    public static void setBotOnTop(boolean onTop) {
        prefs().edit().putBoolean(BOT_ON_TOP, onTop).apply();
    }
}
