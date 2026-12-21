package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.utils.recorder.round.RoundVideoSession;
import org.telegram.utils.settings.SharedSettings;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Kat's own settings, shared by all the accounts on the device.
 * All of them are switches listed in {@link #DEFAULTS}: that list is what can be reset, exported and imported.
 */
public class KatConfig {

    public static final String SAVED_MESSAGES_ON_TOP = "saved_messages_on_top";
    public static final String BOT_ON_TOP = "bot_on_top";
    public static final String BOT_BUTTON_IN_CHATS = "bot_button_in_chats";
    public static final String PULL_TO_NEXT_CHAT = "pull_to_next_chat";
    public static final String ID_IN_PROFILES = "id_in_profiles";
    public static final String STATUS_DOTS = "status_dots";
    public static final String ROLE_BADGES = "role_badges";
    public static final String INFO_ON_PHOTO = "info_on_photo";

    /** Which camera opens to record a round video: the last one used, or always the same. Not a switch, so not in DEFAULTS. */
    public static final String ROUND_CAMERA = "round_camera";
    public static final int ROUND_CAMERA_LAST = 0, ROUND_CAMERA_FRONT = 1, ROUND_CAMERA_REAR = 2;

    /** Every setting with its default value, in the order they are shown. */
    public static final Map<String, Boolean> DEFAULTS = new LinkedHashMap<>();
    static {
        DEFAULTS.put(SAVED_MESSAGES_ON_TOP, true);
        DEFAULTS.put(BOT_ON_TOP, true);
        DEFAULTS.put(BOT_BUTTON_IN_CHATS, true);
        DEFAULTS.put(PULL_TO_NEXT_CHAT, true);
        DEFAULTS.put(ID_IN_PROFILES, true);
        DEFAULTS.put(STATUS_DOTS, true);
        DEFAULTS.put(ROLE_BADGES, true);
        DEFAULTS.put(INFO_ON_PHOTO, true);
    }

    private static volatile SharedPreferences preferences;

    private static SharedPreferences prefs() {
        if (preferences == null) {
            preferences = ApplicationLoader.applicationContext.getSharedPreferences("kat_config", Context.MODE_PRIVATE);
        }
        return preferences;
    }

    public static boolean get(String key) {
        final Boolean def = DEFAULTS.get(key);
        return prefs().getBoolean(key, def != null && def);
    }

    public static void set(String key, boolean value) {
        if (DEFAULTS.containsKey(key)) {
            prefs().edit().putBoolean(key, value).apply();
        }
    }

    /** The current value of every setting. */
    public static Map<String, Boolean> getAll() {
        final Map<String, Boolean> all = new LinkedHashMap<>();
        for (String key : DEFAULTS.keySet()) {
            all.put(key, get(key));
        }
        return all;
    }

    /** Applies known settings only; anything else in the map is ignored. */
    public static void setAll(Map<String, Boolean> values) {
        final SharedPreferences.Editor editor = prefs().edit();
        for (Map.Entry<String, Boolean> e : values.entrySet()) {
            if (DEFAULTS.containsKey(e.getKey()) && e.getValue() != null) {
                editor.putBoolean(e.getKey(), e.getValue());
            }
        }
        editor.apply();
        afterChange();
    }

    public static void resetAll() {
        final SharedPreferences.Editor editor = prefs().edit();
        for (String key : DEFAULTS.keySet()) {
            editor.remove(key);
        }
        editor.remove(ROUND_CAMERA);
        editor.apply();
        afterChange();
    }

    /** What has to be redone when several settings change at once. */
    private static void afterChange() {
        KatDefaultChats.refreshAll();
    }

    public static int getRoundCamera() {
        return prefs().getInt(ROUND_CAMERA, ROUND_CAMERA_LAST);
    }

    public static void setRoundCamera(int camera) {
        if (camera >= ROUND_CAMERA_LAST && camera <= ROUND_CAMERA_REAR) {
            prefs().edit().putInt(ROUND_CAMERA, camera).apply();
        }
    }

    /** The camera a new round video opens with. */
    public static RoundVideoSession.CameraFacing roundCameraToOpen() {
        switch (getRoundCamera()) {
            case ROUND_CAMERA_FRONT: return RoundVideoSession.CameraFacing.FRONT;
            case ROUND_CAMERA_REAR: return RoundVideoSession.CameraFacing.BACK;
            default: return SharedSettings.roundVideoLastCamera.get();
        }
    }

    public static boolean isSavedMessagesOnTop() {
        return get(SAVED_MESSAGES_ON_TOP);
    }

    public static boolean isBotOnTop() {
        return get(BOT_ON_TOP);
    }

    public static boolean isBotButtonInChats() {
        return get(BOT_BUTTON_IN_CHATS);
    }

    public static void setBotButtonInChats(boolean shown) {
        set(BOT_BUTTON_IN_CHATS, shown);
    }

    public static void setSavedMessagesOnTop(boolean onTop) {
        set(SAVED_MESSAGES_ON_TOP, onTop);
    }

    public static void setBotOnTop(boolean onTop) {
        set(BOT_ON_TOP, onTop);
    }

    /** Telegram's "release to go to the next unread chat", at the end of channels and topics. */
    public static boolean isPullToNextChat() {
        return get(PULL_TO_NEXT_CHAT);
    }

    public static void setPullToNextChat(boolean enabled) {
        set(PULL_TO_NEXT_CHAT, enabled);
    }

    public static boolean isIdInProfiles() {
        return get(ID_IN_PROFILES);
    }

    public static void setIdInProfiles(boolean shown) {
        set(ID_IN_PROFILES, shown);
    }

    /** The dot on the avatars that tells how recently someone was online. */
    public static boolean isStatusDots() {
        return get(STATUS_DOTS);
    }
}
