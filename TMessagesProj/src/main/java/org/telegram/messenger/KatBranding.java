package org.telegram.messenger;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Everything that makes the app "Kat", kept apart from Telegram's code so that upstream updates merge easily.
 */
public class KatBranding {

    /** The name "Telegram" as written in the language packs. */
    private static final String[] TELEGRAM = {"Telegram", "Телеграм", "تيليجرام", "تلگرام", "텔레그램"};

    /**
     * Strings where "Telegram" means this app. Anything about the service itself (accounts, Premium,
     * login codes sent to the official app, privacy and terms...) must keep saying Telegram.
     */
    private static final Set<Integer> APP_STRINGS = new HashSet<>(Arrays.asList(
            R.string.NoChats, R.string.Page1Title,
            R.string.NotificationHiddenName, R.string.NotificationHiddenChatName, R.string.SecretChatName,
            R.string.TelegramVersion, R.string.AppUpdate, R.string.AppUpdateBeta, R.string.UpdateTelegram,
            R.string.UpdateAppAlert, R.string.UnsupportedMedia2, R.string.StoryUnsupported,
            R.string.UnsupportedBlockMessage, R.string.UnsupportedMessageMessage,
            R.string.UnlockToUse, R.string.AppLocked, R.string.EnterYourPasscodeInfo, R.string.EnterYourTelegramPasscode,
            R.string.CreatePasscodeInfoPIN, R.string.CreatePasscodeInfoPassword, R.string.WalletAuthorizeTransactionPasscode,
            R.string.StorageUsageTelegram, R.string.StorageUsageTelegramLess, R.string.ClearTelegramCache,
            R.string.TelegramCacheSize, R.string.LocalDatabaseSize, R.string.LowDiskSpaceMessage,
            R.string.ClearingCacheDescription, R.string.SdCardAlert, R.string.SdCardErrorDescription,
            R.string.OptimizingTelegram, R.string.ImportImportingInfo, R.string.UpdateContactsMessage,
            R.string.ProfilePopupNotificationInfo, R.string.LiveLocationPausedText, R.string.IncomingCallsSystemSettingDescription,
            R.string.OpenInTelegramBrowser, R.string.BrowserSettingsCustomTabs, R.string.BrowserSettingsNoCustomTabsInfo,
            R.string.BrowserSettingsEnableInfo, R.string.BrowserSettingsCookiesInfo, R.string.BrowserExternalRestricted,
            R.string.CallViaTelegram, R.string.VideoCallViaTelegram, R.string.VoiceCallViaTelegram,
            R.string.VoipInCallBranding, R.string.VoipInVideoCallBranding, R.string.VoipInConferenceCallBranding,
            R.string.VoipInCallBrandingWithName, R.string.VoipInVideoCallBrandingWithName, R.string.VoipOutgoingCall,
            // permission prompts
            R.string.ContactsPermissionAlert, R.string.NotificationsPermissionAlertSubtitle, R.string.QRCodePermissionNoCameraWithHint,
            R.string.AllowReadCall, R.string.AllowReadCallAndLog, R.string.AllowReadCallLog, R.string.AllowFillNumber,
            R.string.PermissionStorageWithHint, R.string.PermissionNoAudioWithHint, R.string.PermissionNoBluetoothWithHint,
            R.string.PermissionNoAudioVideoWithHint, R.string.PermissionNoCameraWithHint, R.string.PermissionNoCameraMicVideo,
            R.string.PermissionNoLocation, R.string.PermissionNoLocationStory, R.string.PermissionNoLocationFriends,
            R.string.PermissionNoLocationNavigation, R.string.PermissionNoContactsSharing, R.string.PermissionNoContactsSaving,
            R.string.PermissionNoStorageAvatar, R.string.PermissionNoAudioStorageStory, R.string.PermissionDrawAboveOtherApps,
            R.string.PermissionDrawAboveOtherAppsGroupCall, R.string.PermissionXiaomiLockscreen, R.string.PermissionFSILockscreen,
            R.string.PermissionBackgroundLocation, R.string.VoipNeedMicPermissionWithHint,
            R.string.VoipNeedMicCameraPermissionWithHint, R.string.VoipNeedCameraPermission,
            R.string.BotLocationPermissionRequestDeniedApp, R.string.AgeVerificationNeedCameraPermission
    ));

    /** Applied on lookup, because the language packs downloaded from Telegram replace the bundled strings. */
    static String apply(String key, int res, String value) {
        if (value == null) {
            return null;
        }
        if (res == R.string.AppName || "AppName".equals(key)) {
            return "Kat";
        }
        if (res == R.string.AppNameBeta || "AppNameBeta".equals(key)) {
            return "Kat Beta";
        }
        if (res == 0 || !APP_STRINGS.contains(res)) {
            return value;
        }
        for (String name : TELEGRAM) {
            value = value.replace(name, "Kat");
        }
        return value;
    }

    /**
     * Kat's version code has two more digits, because Google Play wants a higher one in every update.
     * This is the one Telegram's own build would have.
     */
    public static int telegramCode(int versionCode) {
        return BuildConfig.TELEGRAM_VERSION_CODE * 10 + versionCode % 10;
    }

    private static String smsHash;

    /** SMS Retriever hash: depends on the package name and signing certificate, so it can't be hardcoded. */
    @SuppressWarnings("deprecation")
    static String smsHash(Context context) {
        if (smsHash == null) {
            try {
                PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNATURES);
                String source = context.getPackageName() + " " + info.signatures[0].toCharsString();
                byte[] digest = MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8));
                smsHash = Base64.encodeToString(Arrays.copyOf(digest, 9), Base64.NO_PADDING | Base64.NO_WRAP).substring(0, 11);
            } catch (Exception e) {
                FileLog.e(e);
                return "";
            }
        }
        return smsHash;
    }

    /**
     * "27 de Diciembre, 2026": the date on Kat's pictures (the top and the message counts), next to "Kat Messenger".
     * With dots (27.12.2026) it read like the app's version; this is the bot's way, with the month's name (a capital
     * in es and pt, as the owner wrote it).
     */
    public static String cardDate(long millis) {
        final java.util.Locale locale = LocaleController.getInstance().getCurrentLocale() != null ? LocaleController.getInstance().getCurrentLocale() : java.util.Locale.getDefault();
        String date;
        try {
            date = org.telegram.messenger.time.FastDateFormat.getInstance(LocaleController.getString(R.string.KatCardDate), locale).format(millis);
        } catch (Exception e) {
            FileLog.e(e);
            return LocaleController.getInstance().getFormatterYearMax().format(millis);
        }
        final String lang = locale.getLanguage();
        if ("es".equals(lang) || "pt".equals(lang)) {
            final int at = date.indexOf(" de ") + 4;
            if (at >= 4 && at < date.length()) {
                date = date.substring(0, at) + date.substring(at, at + 1).toUpperCase(locale) + date.substring(at + 1);
            }
        }
        return date;
    }
}
