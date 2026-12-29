package org.telegram.ui.Components;

import static org.telegram.messenger.LocaleController.getString;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.StyleSpan;
import android.graphics.Typeface;
import android.util.LruCache;

import org.json.JSONObject;
import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.KatConfig;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_keyboard;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Backups of Kat's settings: a small JSON file, "Kat Messenger Settings dd-MM-yy.json".
 * A file is only read when it is small, and only known settings with true/false values are taken from it;
 * before applying, the user always sees what will change.
 */
public class KatSettingsBackup {

    public static final int MAX_SIZE = 16 * 1024;
    private static final String MARK = "kat_messenger_settings";
    private static final int FORMAT = 1;
    private static final Pattern NAME = Pattern.compile("^Kat Messenger Settings.*\\.json$", Pattern.CASE_INSENSITIVE);
    public static final String BUTTON_DATA = "kat:apply_settings";

    /** A backup that was read: the settings it has, and how many entries were left out. */
    public static class Backup {
        public final Map<String, Boolean> settings = new LinkedHashMap<>();
        /** The settings of {@link KatConfig#INTS} it has, already checked to be in range. */
        public final Map<String, Integer> ints = new LinkedHashMap<>();
        public int ignored;
        public long created;
    }

    public static String fileName() {
        return "Kat Messenger Settings " + new SimpleDateFormat("dd-MM-yy", Locale.US).format(new Date()) + ".json";
    }

    public static String toJson() throws Exception {
        final JSONObject settings = new JSONObject();
        for (Map.Entry<String, Boolean> e : KatConfig.getAll().entrySet()) {
            settings.put(e.getKey(), e.getValue());
        }
        for (String key : KatConfig.INTS.keySet()) {
            settings.put(key, KatConfig.getInt(key));
        }
        final JSONObject root = new JSONObject();
        root.put(MARK, FORMAT);
        root.put("app", BuildVars.BUILD_VERSION_STRING);
        root.put("created", System.currentTimeMillis() / 1000);
        root.put("settings", settings);
        return root.toString(2);
    }

    /** Writes the current settings to a new file in the cache, named as a backup. */
    public static File write() throws Exception {
        final File dir = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "kat_backup");
        dir.mkdirs();
        final File file = new File(dir, fileName());
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(toJson().getBytes(StandardCharsets.UTF_8));
        }
        return file;
    }

    /** Reads a backup, or returns null when it is not one (too big, not JSON, without the mark, nothing usable). */
    public static Backup read(InputStream in) {
        try {
            final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            final byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) != -1) {
                bytes.write(buffer, 0, n);
                if (bytes.size() > MAX_SIZE) {
                    return null;
                }
            }
            final JSONObject root = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            if (root.optInt(MARK, 0) != FORMAT) {
                return null;
            }
            final JSONObject settings = root.optJSONObject("settings");
            if (settings == null) {
                return null;
            }
            final Backup backup = new Backup();
            backup.created = root.optLong("created", 0);
            for (java.util.Iterator<String> it = settings.keys(); it.hasNext(); ) {
                final String key = it.next();
                final Object value = settings.opt(key);
                if (KatConfig.DEFAULTS.containsKey(key) && value instanceof Boolean) {
                    backup.settings.put(key, (Boolean) value);
                } else if (KatConfig.INTS.containsKey(key) && value instanceof Integer
                    && (Integer) value >= KatConfig.INTS.get(key)[1] && (Integer) value <= KatConfig.INTS.get(key)[2]) {
                    backup.ints.put(key, (Integer) value);
                } else {
                    backup.ignored++;
                }
            }
            return backup.settings.isEmpty() && backup.ints.isEmpty() ? null : backup;
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    public static Backup read(File file) {
        if (file == null || !file.exists() || file.length() > MAX_SIZE) {
            return null;
        }
        try (FileInputStream in = new FileInputStream(file)) {
            return read(in);
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    /** Sends a new backup to the account's Saved Messages. */
    public static boolean sendToSavedMessages(int account) {
        try {
            final File file = write();
            final long self = UserConfig.getInstance(account).getClientUserId();
            SendMessagesHelper.prepareSendingDocument(AccountInstance.getInstance(account), file.getAbsolutePath(), file.getAbsolutePath(), null,
                getString(R.string.KatBackupCaption), "application/json", self, null, null, null, null, null, true, 0, null, null, false);
            return true;
        } catch (Throwable e) {
            FileLog.e(e);
            return false;
        }
    }

    // ---------- the button on backup files in chats ----------

    private static final LruCache<String, Boolean> checked = new LruCache<>(64);

    /** The document of a message, when it is named and sized like a backup. */
    public static TLRPC.Document backupDocument(MessageObject message) {
        if (message == null || message.messageOwner == null || message.type != MessageObject.TYPE_FILE) {
            return null;
        }
        final TLRPC.Document document = message.getDocument();
        if (document == null || document.size <= 0 || document.size > MAX_SIZE) {
            return null;
        }
        final String name = FileLoader.getDocumentFileName(document);
        return name != null && NAME.matcher(name).matches() ? document : null;
    }

    /** The downloaded file of a backup message, or null while it is not downloaded. */
    public static File downloadedFile(int account, MessageObject message) {
        if (backupDocument(message) == null) {
            return null;
        }
        File file = null;
        if (!TextUtils.isEmpty(message.messageOwner.attachPath)) {
            file = new File(message.messageOwner.attachPath);
        }
        if (file == null || !file.exists()) {
            file = FileLoader.getInstance(account).getPathToMessage(message.messageOwner);
        }
        return file != null && file.exists() ? file : null;
    }

    /**
     * Adds an "Apply settings" button to a downloaded backup file. It is only in memory, on this device:
     * nothing is sent. Messages that already have buttons are left alone.
     */
    public static void decorate(int account, MessageObject message) {
        final File file = downloadedFile(account, message);
        if (file == null || message.messageOwner.reply_markup != null) {
            return;
        }
        final String key = file.getAbsolutePath() + ":" + file.length() + ":" + file.lastModified();
        Boolean valid = checked.get(key);
        if (valid == null) {
            valid = read(file) != null;
            checked.put(key, valid);
        }
        if (!valid) {
            return;
        }
        final TL_keyboard.TL_inlineButtonTypeCallback type = new TL_keyboard.TL_inlineButtonTypeCallback();
        type.data = BUTTON_DATA.getBytes(StandardCharsets.UTF_8);
        final TL_keyboard.TL_keyboardInlineButton button = new TL_keyboard.TL_keyboardInlineButton();
        button.text = getString(R.string.KatBackupApply);
        button.type = type;
        final TL_keyboard.TL_keyboardInlineButtonRow row = new TL_keyboard.TL_keyboardInlineButtonRow();
        row.buttons.add(button);
        final TLRPC.TL_replyInlineMarkup markup = new TLRPC.TL_replyInlineMarkup();
        markup.rows.add(row);
        message.messageOwner.reply_markup = markup;
        message.messageOwner.flags |= TLRPC.MESSAGE_FLAG_HAS_MARKUP;
        message.measureInlineBotButtons();
    }

    public static boolean isApplyButton(TL_keyboard.KeyboardButtonProto button) {
        if (button == null || !(button.getType() instanceof TL_keyboard.TL_inlineButtonTypeCallback)) {
            return false;
        }
        final byte[] data = ((TL_keyboard.TL_inlineButtonTypeCallback) button.getType()).data;
        return data != null && BUTTON_DATA.equals(new String(data, StandardCharsets.UTF_8));
    }

    // ---------- applying ----------

    public static int nameOf(String key) {
        switch (key) {
            case KatConfig.SAVED_MESSAGES_ON_TOP: return R.string.KatSavedMessagesOnTop;
            case KatConfig.BOT_ON_TOP: return R.string.KatBotOnTop;
            case KatConfig.BOT_BUTTON_IN_CHATS: return R.string.KatBotButton;
            case KatConfig.PULL_TO_NEXT_CHAT: return R.string.KatPullToNextChat;
            case KatConfig.EDGE_CHAT_SWITCH: return R.string.KatEdgeChatSwitch;
            case KatConfig.ID_IN_PROFILES: return R.string.KatIdInProfiles;
            case KatConfig.STATUS_DOTS: return R.string.KatStatusDots;
            case KatConfig.ROLE_BADGES: return R.string.KatRoleBadges;
            case KatConfig.INFO_ON_PHOTO: return R.string.KatInfoOnPhoto;
            case KatConfig.KEEP_PLACE_ON_REPLY: return R.string.KatKeepPlaceOnReply;
            case KatConfig.QUICK_STICKER_REPLY: return R.string.KatQuickStickerReply;
            case KatConfig.UPLOAD_BOOST: return R.string.KatUploadBoost;
            case KatConfig.SLOW_NETWORK: return R.string.KatSlowNetwork;
            case KatConfig.ROUND_CAMERA: return R.string.KatRoundCamera;
            case KatConfig.DOWNLOAD_BOOST: return R.string.KatDownloadBoost;
            case KatConfig.STICKER_SIZE: return R.string.KatStickerSize;
            case KatConfig.OCR_CONFIDENCE: return R.string.KatOcrConfidence;
        }
        return 0;
    }

    /** Shows every setting of the backup with its current and new value, and applies them only if the user agrees. */
    public static void showApplyDialog(BaseFragment fragment, Backup backup, Runnable onApplied) {
        if (fragment == null || fragment.getParentActivity() == null || backup == null) {
            return;
        }
        final Map<String, Boolean> current = KatConfig.getAll();
        final SpannableStringBuilder text = new SpannableStringBuilder();
        int changes = 0;
        for (Map.Entry<String, Boolean> e : backup.settings.entrySet()) {
            final int name = nameOf(e.getKey());
            if (name == 0) {
                continue;
            }
            final boolean now = Boolean.TRUE.equals(current.get(e.getKey()));
            final boolean next = e.getValue();
            if (text.length() > 0) {
                text.append("\n\n");
            }
            final int start = text.length();
            text.append(getString(name));
            if (now != next) {
                changes++;
                text.setSpan(new StyleSpan(Typeface.BOLD), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                text.append("\n").append(onOff(now)).append("  →  ").append(onOff(next));
            } else {
                text.append("\n").append(onOff(next)).append(" · ").append(getString(R.string.KatBackupNoChange));
            }
        }
        for (Map.Entry<String, Integer> e : backup.ints.entrySet()) {
            final int name = nameOf(e.getKey());
            if (name == 0) {
                continue;
            }
            final int now = KatConfig.getInt(e.getKey());
            final int next = e.getValue();
            if (text.length() > 0) {
                text.append("\n\n");
            }
            final int start = text.length();
            text.append(getString(name));
            if (now != next) {
                changes++;
                text.setSpan(new StyleSpan(Typeface.BOLD), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                text.append("\n").append(valueName(e.getKey(), now)).append("  →  ").append(valueName(e.getKey(), next));
            } else {
                text.append("\n").append(valueName(e.getKey(), now)).append(" · ").append(getString(R.string.KatBackupNoChange));
            }
        }
        if (backup.ignored > 0) {
            text.append("\n\n").append(LocaleControllerHelper.ignored(backup.ignored));
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
        builder.setTitle(getString(R.string.KatBackupApplyTitle));
        builder.setMessage(text);
        if (changes == 0) {
            builder.setPositiveButton(getString(R.string.OK), null);
        } else {
            builder.setPositiveButton(getString(R.string.KatBackupApply), (d, w) -> {
                KatConfig.setAll(backup.settings);
                for (Map.Entry<String, Integer> e : backup.ints.entrySet()) {
                    KatConfig.setInt(e.getKey(), e.getValue());
                }
                if (onApplied != null) {
                    onApplied.run();
                }
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, getString(R.string.KatBackupApplied)).show();
            });
            builder.setNegativeButton(getString(R.string.Cancel), null);
        }
        fragment.showDialog(builder.create());
    }

    /** How a value of {@link KatConfig#INTS} reads in the list. */
    public static String valueName(String key, int value) {
        switch (key) {
            case KatConfig.ROUND_CAMERA:
                return getString(value == KatConfig.ROUND_CAMERA_FRONT ? R.string.KatRoundCameraFront : value == KatConfig.ROUND_CAMERA_REAR ? R.string.KatRoundCameraRear : R.string.KatRoundCameraLast);
            case KatConfig.DOWNLOAD_BOOST:
                return getString(value == KatConfig.BOOST_EXTREME ? R.string.KatBoostExtreme : value == KatConfig.BOOST_ON ? R.string.KatOn : R.string.KatOff);
            case KatConfig.STICKER_SIZE:
            case KatConfig.OCR_CONFIDENCE:
                return value + "%";
        }
        return String.valueOf(value);
    }

    private static String onOff(boolean value) {
        return getString(value ? R.string.KatOn : R.string.KatOff);
    }

    private static class LocaleControllerHelper {
        static String ignored(int count) {
            return org.telegram.messenger.LocaleController.formatString(R.string.KatBackupIgnored, count);
        }
    }

    /** From a backup message in a chat: reads the downloaded file again and asks to apply it. */
    public static void applyFromMessage(BaseFragment fragment, MessageObject message) {
        final File file = downloadedFile(fragment.getCurrentAccount(), message);
        final Backup backup = read(file);
        if (backup == null) {
            BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.KatBackupInvalid)).show();
            return;
        }
        showApplyDialog(fragment, backup, null);
    }
}
