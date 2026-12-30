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
    /** Sliding in from the right edge inside a chat shows the chats in a column, to switch to one (KatChatSwitcher). */
    public static final String EDGE_CHAT_SWITCH = "edge_chat_switch";
    public static final String ID_IN_PROFILES = "id_in_profiles";
    public static final String STATUS_DOTS = "status_dots";
    public static final String ROLE_BADGES = "role_badges";
    public static final String INFO_ON_PHOTO = "info_on_photo";
    public static final String KEEP_PLACE_ON_REPLY = "keep_place_on_reply";
    public static final String UPLOAD_BOOST = "upload_boost";
    public static final String SLOW_NETWORK = "slow_network";
    public static final String QUICK_STICKER_REPLY = "quick_sticker_reply";
    /** What a sticker shows beside it: its time, its ticks and its counter of replies. */
    public static final String STICKER_TIME = "sticker_time";
    public static final String STICKER_CHECKS = "sticker_checks";
    public static final String STICKER_REPLIES = "sticker_replies";
    /** The double tap's reaction where the chosen one isn't allowed: the chat's first one instead of nothing. */
    public static final String REACTION_FALLBACK = "reaction_fallback";

    /** Which camera opens to record a round video: the last one used, or always the same. Not a switch, so not in DEFAULTS. */
    public static final String ROUND_CAMERA = "round_camera";
    public static final int ROUND_CAMERA_LAST = 0, ROUND_CAMERA_FRONT = 1, ROUND_CAMERA_REAR = 2;

    /** How much faster files download: as Telegram does (0), with bigger and more parts (1), or as a Premium account (2). */
    public static final String DOWNLOAD_BOOST = "download_boost";
    public static final int BOOST_OFF = 0, BOOST_ON = 1, BOOST_EXTREME = 2;

    /** Stickers in chats, in percent of Telegram's size. */
    public static final String STICKER_SIZE = "sticker_size";
    public static final int STICKER_SIZE_MIN = 20, STICKER_SIZE_MAX = 200, STICKER_SIZE_STEP = 5;

    /** How much a sent video may keep of its quality: as Telegram (0), twice as much (1), or as the original (2). */
    /** Text in images (KatOcr): the least sureness, in percent, of what is taken as text. */
    public static final String OCR_CONFIDENCE = "ocr_confidence";
    public static final int OCR_CONFIDENCE_MIN = 0, OCR_CONFIDENCE_MAX = 90, OCR_CONFIDENCE_STEP = 10;

    public static final String VIDEO_QUALITY = "video_quality";
    public static final int VIDEO_NORMAL = 0, VIDEO_HIGH = 1, VIDEO_MAX = 2;

    /** What a tap on the button of @HeyKatAI does in the list of chats, and inside a chat (holding it shows all). */
    public static final String CHATS_TAP = "chats_tap";
    public static final int CHATS_TAP_APP = 0, CHATS_TAP_INLINE = 1, CHATS_TAP_CHAT = 2, CHATS_TAP_SETTINGS = 3;
    public static final String CHAT_TAP = "chat_tap";
    public static final int CHAT_TAP_INLINE = 0, CHAT_TAP_COUNT = 1, CHAT_TAP_TOP = 2, CHAT_TAP_APP = 3, CHAT_TAP_SETTINGS = 4;

    /** What sliding a message up or down does, once it reached the reply icon and the finger rested there a moment. */
    public static final String SWIPE_UP = "swipe_up";
    public static final String SWIPE_DOWN = "swipe_down";
    public static final int SWIPE_NONE = 0, SWIPE_FORWARD = 1, SWIPE_FORWARD_NO_QUOTE = 2, SWIPE_COPY = 3, SWIPE_SAVE = 4, SWIPE_SELECT = 5, SWIPE_EDIT = 6;

    /** The settings that are numbers: default, lowest and highest value. Backups and the reset use this list too. */
    public static final Map<String, int[]> INTS = new LinkedHashMap<>();
    static {
        INTS.put(ROUND_CAMERA, new int[]{ROUND_CAMERA_LAST, ROUND_CAMERA_LAST, ROUND_CAMERA_REAR});
        INTS.put(DOWNLOAD_BOOST, new int[]{BOOST_OFF, BOOST_OFF, BOOST_EXTREME});
        INTS.put(CHATS_TAP, new int[]{CHATS_TAP_APP, CHATS_TAP_APP, CHATS_TAP_SETTINGS});
        INTS.put(CHAT_TAP, new int[]{CHAT_TAP_INLINE, CHAT_TAP_INLINE, CHAT_TAP_SETTINGS});
        INTS.put(VIDEO_QUALITY, new int[]{VIDEO_NORMAL, VIDEO_NORMAL, VIDEO_MAX});
        INTS.put(STICKER_SIZE, new int[]{100, STICKER_SIZE_MIN, STICKER_SIZE_MAX});
        INTS.put(OCR_CONFIDENCE, new int[]{40, OCR_CONFIDENCE_MIN, OCR_CONFIDENCE_MAX});
        INTS.put(SWIPE_UP, new int[]{SWIPE_FORWARD, SWIPE_NONE, SWIPE_EDIT});
        INTS.put(SWIPE_DOWN, new int[]{SWIPE_COPY, SWIPE_NONE, SWIPE_EDIT});
    }

    /** Every setting with its default value, in the order they are shown. */
    public static final Map<String, Boolean> DEFAULTS = new LinkedHashMap<>();
    static {
        DEFAULTS.put(SAVED_MESSAGES_ON_TOP, true);
        DEFAULTS.put(BOT_ON_TOP, true);
        DEFAULTS.put(BOT_BUTTON_IN_CHATS, true);
        DEFAULTS.put(PULL_TO_NEXT_CHAT, true);
        DEFAULTS.put(EDGE_CHAT_SWITCH, true);
        DEFAULTS.put(ID_IN_PROFILES, false);
        DEFAULTS.put(STATUS_DOTS, true);
        DEFAULTS.put(ROLE_BADGES, true);
        DEFAULTS.put(INFO_ON_PHOTO, true);
        DEFAULTS.put(KEEP_PLACE_ON_REPLY, true);
        DEFAULTS.put(QUICK_STICKER_REPLY, true);
        DEFAULTS.put(STICKER_TIME, true);
        DEFAULTS.put(STICKER_CHECKS, true);
        DEFAULTS.put(STICKER_REPLIES, true);
        DEFAULTS.put(REACTION_FALLBACK, true);
        DEFAULTS.put(UPLOAD_BOOST, false);
        DEFAULTS.put(SLOW_NETWORK, false);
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

    /** A setting of {@link #INTS}, always within its range. */
    public static int getInt(String key) {
        final int[] d = INTS.get(key);
        if (d == null) {
            return 0;
        }
        final int v = prefs().getInt(key, d[0]);
        return v < d[1] || v > d[2] ? d[0] : v;
    }

    /** Sets a setting of {@link #INTS}; a value out of its range changes nothing. */
    public static void setInt(String key, int value) {
        final int[] d = INTS.get(key);
        if (d != null && value >= d[1] && value <= d[2]) {
            prefs().edit().putInt(key, value).apply();
            if (STICKER_SIZE.equals(key)) {
                stickerScale = value / 100f;
            }
        }
    }

    private static float stickerScale = -1;

    /** {@link #STICKER_SIZE} as a factor; read while drawing, so it is kept in memory. */
    public static float stickerScale() {
        if (stickerScale < 0) {
            stickerScale = getInt(STICKER_SIZE) / 100f;
        }
        return stickerScale;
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
        for (String key : INTS.keySet()) {
            editor.remove(key);
        }
        editor.apply();
        stickerScale = -1;
        afterChange();
    }

    /** What has to be redone when several settings change at once. */
    private static void afterChange() {
        KatDefaultChats.refreshAll();
    }

    public static int getRoundCamera() {
        return getInt(ROUND_CAMERA);
    }

    public static void setRoundCamera(int camera) {
        setInt(ROUND_CAMERA, camera);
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
