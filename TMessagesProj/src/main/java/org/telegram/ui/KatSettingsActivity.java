package org.telegram.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.KatConfig;
import org.telegram.messenger.KatDefaultChats;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.KatSettingsBackup;
import org.telegram.ui.Components.KatSwipeActions;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;

/** Settings > Kat Settings: everything that is Kat's own and not Telegram's. */
public class KatSettingsActivity extends UniversalFragment {

    private static final int ID_SAVED_MESSAGES = 1;
    private static final int ID_BOT = 2;
    private static final int ID_BOT_BUTTON = 3;
    private static final int ID_NEXT_CHAT = 4;
    private static final int ID_EDGE_SWITCH = 63;
    private static final int ID_PROFILE_ID = 5;
    private static final int ID_STATUS_DOTS = 6;
    private static final int ID_BACKUP_SAVED = 7;
    private static final int ID_BACKUP_EXPORT = 8;
    private static final int ID_BACKUP_IMPORT = 9;
    private static final int ID_RESET = 10;
    private static final int ID_ROLE_BADGES = 11;

    private static final int ID_CAMERA_FRONT = 12;
    private static final int ID_CAMERA_REAR = 13;
    private static final int ID_CAMERA_LAST = 14;

    private static final int ID_INFO_ON_PHOTO = 15;
    private static final int ID_BOT_SETTINGS = 16;
    private static final int ID_KEEP_PLACE = 17;
    private static final int ID_BOOST_OFF = 18;
    private static final int ID_BOOST_ON = 19;
    private static final int ID_BOOST_EXTREME = 20;
    private static final int ID_UPLOAD_BOOST = 21;
    private static final int ID_SLOW_NETWORK = 22;
    private static final int ID_QUICK_STICKER = 23;
    private static final int ID_PHOTO_HD = 24;
    private static final int ID_VIDEO_NORMAL = 25;
    private static final int ID_VIDEO_HIGH = 26;
    private static final int ID_VIDEO_MAX = 27;
    private static final int ID_STICKER_TIME = 28;
    private static final int ID_STICKER_CHECKS = 29;
    private static final int ID_STICKER_REPLIES = 32;
    /** ID_CHATS_TAP + one of KatConfig.CHATS_TAP_*, ID_CHAT_TAP + one of KatConfig.CHAT_TAP_*. */
    private static final int ID_CHATS_TAP = 40;
    private static final int ID_CHAT_TAP = 50;
    private static final int ID_SWIPE_UP = 60;
    private static final int ID_SWIPE_DOWN = 61;
    private static final int ID_POLICIES = 62;
    private static final int ID_CHAT_LOCK = 64;
    private static final int ID_QUICK_REACTION = 65;


    private static final int REQUEST_IMPORT = 7301;

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        fragmentView = super.createView(context);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        // (back from Locked chats: on or off)
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(false);
        }
    }

    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.KatSettings);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asButton(ID_BOT_SETTINGS, R.drawable.msg_bot, getString(R.string.KatBotSettings)));
        items.add(UItem.asShadow(getString(R.string.KatBotSettingsInfo)));
        items.add(UItem.asHeader(getString(R.string.KatSettingsChatList)));
        items.add(UItem.asCheck(ID_SAVED_MESSAGES, getString(R.string.KatSavedMessagesOnTop)).setChecked(KatConfig.isSavedMessagesOnTop()));
        items.add(UItem.asCheck(ID_BOT, getString(R.string.KatBotOnTop)).setChecked(KatConfig.isBotOnTop()));
        items.add(UItem.asShadow(getString(R.string.KatSettingsChatListInfo)));
        items.add(UItem.asHeader(getString(R.string.KatSettingsMessageField)));
        items.add(UItem.asCheck(ID_BOT_BUTTON, getString(R.string.KatBotButton)).setChecked(KatConfig.isBotButtonInChats()));
        items.add(UItem.asShadow(getString(R.string.KatBotButtonInfo)));
        items.add(UItem.asHeader(getString(R.string.KatChatsTap)));
        final int chatsTap = KatConfig.getInt(KatConfig.CHATS_TAP);
        final int[] chatsTexts = {R.string.KatOptApp, R.string.KatOptAskIn, R.string.KatOptChat, R.string.KatToolsSettings};
        for (int i = 0; i < chatsTexts.length; i++) {
            items.add(UItem.asRadio(ID_CHATS_TAP + i, getString(chatsTexts[i])).setChecked(chatsTap == i));
        }
        items.add(UItem.asHeader(getString(R.string.KatChatTap)));
        final int chatTap = KatConfig.getInt(KatConfig.CHAT_TAP);
        final int[] chatTexts = {R.string.KatToolsInline, R.string.KatOptCount, R.string.KatOptTop, R.string.KatOptApp, R.string.KatToolsSettings};
        for (int i = 0; i < chatTexts.length; i++) {
            items.add(UItem.asRadio(ID_CHAT_TAP + i, getString(chatTexts[i])).setChecked(chatTap == i));
        }
        items.add(UItem.asShadow(getString(R.string.KatTapInfo)));
        items.add(UItem.asHeader(getString(R.string.KatRoundCamera)));
        items.add(UItem.asRadio(ID_CAMERA_FRONT, getString(R.string.KatRoundCameraFront)).setChecked(KatConfig.getRoundCamera() == KatConfig.ROUND_CAMERA_FRONT));
        items.add(UItem.asRadio(ID_CAMERA_REAR, getString(R.string.KatRoundCameraRear)).setChecked(KatConfig.getRoundCamera() == KatConfig.ROUND_CAMERA_REAR));
        items.add(UItem.asRadio(ID_CAMERA_LAST, getString(R.string.KatRoundCameraLast)).setChecked(KatConfig.getRoundCamera() == KatConfig.ROUND_CAMERA_LAST));
        items.add(UItem.asShadow(getString(R.string.KatRoundCameraInfo)));
        items.add(UItem.asButton(ID_CHAT_LOCK, R.drawable.msg_permissions, getString(R.string.KatChatLock),
            getString(org.telegram.messenger.KatChatLock.hasPasscode() ? R.string.PasswordOn : R.string.PasswordOff)));
        items.add(UItem.asShadow(getString(R.string.KatChatLockInfo)));
        items.add(UItem.asHeader(getString(R.string.KatSettingsChats)));
        items.add(UItem.asCheck(ID_NEXT_CHAT, getString(R.string.KatPullToNextChat)).setChecked(KatConfig.isPullToNextChat()));
        items.add(UItem.asShadow(getString(R.string.KatPullToNextChatInfo)));
        items.add(UItem.asCheck(ID_EDGE_SWITCH, getString(R.string.KatEdgeChatSwitch)).setChecked(KatConfig.get(KatConfig.EDGE_CHAT_SWITCH)));
        items.add(UItem.asShadow(getString(R.string.KatEdgeChatSwitchInfo)));
        items.add(UItem.asCheck(ID_KEEP_PLACE, getString(R.string.KatKeepPlaceOnReply)).setChecked(KatConfig.get(KatConfig.KEEP_PLACE_ON_REPLY)));
        items.add(UItem.asShadow(getString(R.string.KatKeepPlaceOnReplyInfo)));
        // (the same screen as Ajustes > Ajustes de chat > Stickers y emojis > Reacción rápida, with Kat's switch in it)
        items.add(UItem.asButton(ID_QUICK_REACTION, R.drawable.msg_reactions2, getString(R.string.KatQuickReaction)));
        items.add(UItem.asShadow(getString(R.string.KatQuickReactionInfo)));
        items.add(UItem.asHeader(getString(R.string.KatSwipeActions)));
        items.add(UItem.asButton(ID_SWIPE_UP, R.drawable.msg_go_up, getString(R.string.KatSwipeUp), KatSwipeActions.settingsLabelOf(KatConfig.getInt(KatConfig.SWIPE_UP))));
        items.add(UItem.asButton(ID_SWIPE_DOWN, R.drawable.msg_go_down, getString(R.string.KatSwipeDown), KatSwipeActions.settingsLabelOf(KatConfig.getInt(KatConfig.SWIPE_DOWN))));
        items.add(UItem.asShadow(getString(R.string.KatSwipeActionsInfo)));
        items.add(UItem.asHeader(getString(R.string.KatStickerSize)));
        final int step = KatConfig.STICKER_SIZE_STEP;
        items.add(UItem.asIntSlideView(1,
            KatConfig.STICKER_SIZE_MIN / step, KatConfig.getInt(KatConfig.STICKER_SIZE) / step, KatConfig.STICKER_SIZE_MAX / step,
            v -> (v * step) + "%",
            v -> KatConfig.setInt(KatConfig.STICKER_SIZE, v * step)));
        items.add(UItem.asShadow(getString(R.string.KatStickerSizeInfo)));
        items.add(UItem.asHeader(getString(R.string.KatStickerStatus)));
        items.add(UItem.asCheck(ID_STICKER_TIME, getString(R.string.KatStickerTime)).setChecked(KatConfig.get(KatConfig.STICKER_TIME)));
        items.add(UItem.asCheck(ID_STICKER_CHECKS, getString(R.string.KatStickerChecks)).setChecked(KatConfig.get(KatConfig.STICKER_CHECKS)));
        items.add(UItem.asCheck(ID_STICKER_REPLIES, getString(R.string.KatStickerReplies)).setChecked(KatConfig.get(KatConfig.STICKER_REPLIES)));
        items.add(UItem.asShadow(getString(R.string.KatStickerStatusInfo)));
        items.add(UItem.asCheck(ID_QUICK_STICKER, getString(R.string.KatQuickStickerReply)).setChecked(KatConfig.get(KatConfig.QUICK_STICKER_REPLY)));
        items.add(UItem.asShadow(getString(R.string.KatQuickStickerReplyInfo)));
        items.add(UItem.asHeader(getString(R.string.KatOcrConfidence)));
        final int ocrStep = KatConfig.OCR_CONFIDENCE_STEP;
        items.add(UItem.asIntSlideView(1,
            KatConfig.OCR_CONFIDENCE_MIN / ocrStep, KatConfig.getInt(KatConfig.OCR_CONFIDENCE) / ocrStep, KatConfig.OCR_CONFIDENCE_MAX / ocrStep,
            v -> (v * ocrStep) + "%",
            v -> KatConfig.setInt(KatConfig.OCR_CONFIDENCE, v * ocrStep)));
        items.add(UItem.asShadow(getString(R.string.KatOcrConfidenceInfo)));
        items.add(UItem.asHeader(getString(R.string.KatSendQuality)));
        items.add(UItem.asCheck(ID_PHOTO_HD, getString(R.string.KatPhotoHd)).setChecked(SharedConfig.photoHighQualityDefault));
        items.add(UItem.asShadow(getString(R.string.KatPhotoHdInfo)));
        items.add(UItem.asHeader(getString(R.string.KatVideoQuality)));
        final int video = KatConfig.getInt(KatConfig.VIDEO_QUALITY);
        items.add(UItem.asRadio(ID_VIDEO_NORMAL, getString(R.string.KatQualityNormal)).setChecked(video == KatConfig.VIDEO_NORMAL));
        items.add(UItem.asRadio(ID_VIDEO_HIGH, getString(R.string.KatQualityHigh)).setChecked(video == KatConfig.VIDEO_HIGH));
        items.add(UItem.asRadio(ID_VIDEO_MAX, getString(R.string.KatQualityMax)).setChecked(video == KatConfig.VIDEO_MAX));
        items.add(UItem.asShadow(getString(R.string.KatVideoQualityInfo)));
        items.add(UItem.asHeader(getString(R.string.KatDownloadBoost)));
        final int boost = KatConfig.getInt(KatConfig.DOWNLOAD_BOOST);
        items.add(UItem.asRadio(ID_BOOST_OFF, getString(R.string.KatOff)).setChecked(boost == KatConfig.BOOST_OFF));
        items.add(UItem.asRadio(ID_BOOST_ON, getString(R.string.KatOn)).setChecked(boost == KatConfig.BOOST_ON));
        items.add(UItem.asRadio(ID_BOOST_EXTREME, getString(R.string.KatBoostExtreme)).setChecked(boost == KatConfig.BOOST_EXTREME));
        items.add(UItem.asShadow(getString(R.string.KatDownloadBoostInfo)));
        items.add(UItem.asCheck(ID_UPLOAD_BOOST, getString(R.string.KatUploadBoost)).setChecked(KatConfig.get(KatConfig.UPLOAD_BOOST)));
        items.add(UItem.asCheck(ID_SLOW_NETWORK, getString(R.string.KatSlowNetwork)).setChecked(KatConfig.get(KatConfig.SLOW_NETWORK)));
        items.add(UItem.asShadow(getString(R.string.KatSlowNetworkInfo)));
        items.add(UItem.asHeader(getString(R.string.KatSettingsGroups)));
        items.add(UItem.asCheck(ID_ROLE_BADGES, getString(R.string.KatRoleBadges)).setChecked(KatConfig.get(KatConfig.ROLE_BADGES)));
        items.add(UItem.asShadow(getString(R.string.KatRoleBadgesInfo)));
        items.add(UItem.asCheck(ID_INFO_ON_PHOTO, getString(R.string.KatInfoOnPhoto)).setChecked(KatConfig.get(KatConfig.INFO_ON_PHOTO)));
        items.add(UItem.asShadow(getString(R.string.KatInfoOnPhotoInfo)));
        items.add(UItem.asHeader(getString(R.string.KatSettingsProfiles)));
        items.add(UItem.asCheck(ID_STATUS_DOTS, getString(R.string.KatStatusDots)).setChecked(KatConfig.isStatusDots()));
        items.add(UItem.asCheck(ID_PROFILE_ID, getString(R.string.KatIdInProfiles)).setChecked(KatConfig.isIdInProfiles()));
        items.add(UItem.asShadow(getString(R.string.KatSettingsProfilesInfo)));
        items.add(UItem.asHeader(getString(R.string.KatBackup)));
        items.add(UItem.asButton(ID_BACKUP_SAVED, R.drawable.msg_saved, getString(R.string.KatBackupToSaved)));
        items.add(UItem.asButton(ID_BACKUP_EXPORT, R.drawable.msg_download, getString(R.string.KatBackupExport)));
        items.add(UItem.asButton(ID_BACKUP_IMPORT, R.drawable.msg_openin, getString(R.string.KatBackupImport)));
        items.add(UItem.asShadow(getString(R.string.KatBackupInfo)));
        items.add(UItem.asButton(ID_RESET, R.drawable.msg_reset, getString(R.string.KatResetSettings)).red());
        items.add(UItem.asShadow(getString(R.string.KatResetSettingsInfo)));
        items.add(UItem.asButton(ID_POLICIES, R.drawable.msg_policy, getString(R.string.KatPolicies)));
        items.add(UItem.asShadow(getString(R.string.KatPoliciesInfo)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id >= ID_CHATS_TAP && item.id <= ID_CHATS_TAP + KatConfig.CHATS_TAP_SETTINGS) {
            KatConfig.setInt(KatConfig.CHATS_TAP, item.id - ID_CHATS_TAP);
            listView.adapter.update(true);
            return;
        }
        if (item.id >= ID_CHAT_TAP && item.id <= ID_CHAT_TAP + KatConfig.CHAT_TAP_SETTINGS) {
            KatConfig.setInt(KatConfig.CHAT_TAP, item.id - ID_CHAT_TAP);
            listView.adapter.update(true);
            return;
        }
        if (item.id == ID_SWIPE_UP || item.id == ID_SWIPE_DOWN) {
            final String key = item.id == ID_SWIPE_UP ? KatConfig.SWIPE_UP : KatConfig.SWIPE_DOWN;
            final int current = KatConfig.getInt(key);
            final ItemOptions o = ItemOptions.makeOptions(this, view);
            for (int a = KatConfig.SWIPE_NONE; a <= KatConfig.SWIPE_EDIT; a++) {
                final int action = a;
                final int icon = KatSwipeActions.iconOf(action);
                o.addChecked(current == action, icon == 0 ? R.drawable.msg_cancel : icon, KatSwipeActions.settingsLabelOf(action), () -> {
                    KatConfig.setInt(key, action);
                    listView.adapter.update(true);
                });
            }
            o.setGravity(android.view.Gravity.RIGHT).show();
            return;
        }
        switch (item.id) {
            case ID_BOT_SETTINGS:
                KatDefaultChats.openBotSettings(currentAccount, this);
                return;
            case ID_KEEP_PLACE:
            case ID_QUICK_STICKER:
            case ID_UPLOAD_BOOST:
            case ID_SLOW_NETWORK: {
                final String key = item.id == ID_KEEP_PLACE ? KatConfig.KEEP_PLACE_ON_REPLY : item.id == ID_QUICK_STICKER ? KatConfig.QUICK_STICKER_REPLY
                    : item.id == ID_UPLOAD_BOOST ? KatConfig.UPLOAD_BOOST : KatConfig.SLOW_NETWORK;
                KatConfig.set(key, !KatConfig.get(key));
                break;
            }
            case ID_STICKER_TIME:
            case ID_STICKER_CHECKS:
            case ID_STICKER_REPLIES: {
                final String key = item.id == ID_STICKER_TIME ? KatConfig.STICKER_TIME : item.id == ID_STICKER_CHECKS ? KatConfig.STICKER_CHECKS : KatConfig.STICKER_REPLIES;
                KatConfig.set(key, !KatConfig.get(key));
                break;
            }
            case ID_PHOTO_HD:
                SharedConfig.photoHighQualityDefault = !SharedConfig.photoHighQualityDefault;
                MessagesController.getGlobalMainSettings().edit().putBoolean("photoHighQualityDefault", SharedConfig.photoHighQualityDefault).apply();
                break;
            case ID_VIDEO_NORMAL:
            case ID_VIDEO_HIGH:
            case ID_VIDEO_MAX:
                KatConfig.setInt(KatConfig.VIDEO_QUALITY, item.id == ID_VIDEO_NORMAL ? KatConfig.VIDEO_NORMAL : item.id == ID_VIDEO_HIGH ? KatConfig.VIDEO_HIGH : KatConfig.VIDEO_MAX);
                break;
            case ID_BOOST_OFF:
                KatConfig.setInt(KatConfig.DOWNLOAD_BOOST, KatConfig.BOOST_OFF);
                break;
            case ID_BOOST_ON:
                KatConfig.setInt(KatConfig.DOWNLOAD_BOOST, KatConfig.BOOST_ON);
                break;
            case ID_BOOST_EXTREME:
                KatConfig.setInt(KatConfig.DOWNLOAD_BOOST, KatConfig.BOOST_EXTREME);
                break;
            case ID_BOT_BUTTON:
                KatConfig.setBotButtonInChats(!KatConfig.isBotButtonInChats()); // the chats read it when shown again
                break;
            case ID_EDGE_SWITCH:
                KatConfig.set(KatConfig.EDGE_CHAT_SWITCH, !KatConfig.get(KatConfig.EDGE_CHAT_SWITCH));
                break;
            case ID_NEXT_CHAT:
                KatConfig.setPullToNextChat(!KatConfig.isPullToNextChat());
                break;
            case ID_PROFILE_ID:
                KatConfig.setIdInProfiles(!KatConfig.isIdInProfiles());
                break;
            case ID_ROLE_BADGES:
                KatConfig.set(KatConfig.ROLE_BADGES, !KatConfig.get(KatConfig.ROLE_BADGES));
                break;
            case ID_INFO_ON_PHOTO:
                KatConfig.set(KatConfig.INFO_ON_PHOTO, !KatConfig.get(KatConfig.INFO_ON_PHOTO));
                break;
            case ID_CAMERA_FRONT:
                KatConfig.setRoundCamera(KatConfig.ROUND_CAMERA_FRONT);
                break;
            case ID_CAMERA_REAR:
                KatConfig.setRoundCamera(KatConfig.ROUND_CAMERA_REAR);
                break;
            case ID_CAMERA_LAST:
                KatConfig.setRoundCamera(KatConfig.ROUND_CAMERA_LAST);
                break;
            case ID_STATUS_DOTS:
                KatConfig.set(KatConfig.STATUS_DOTS, !KatConfig.isStatusDots());
                break;
            case ID_SAVED_MESSAGES:
                KatConfig.setSavedMessagesOnTop(!KatConfig.isSavedMessagesOnTop());
                KatDefaultChats.refreshAll();
                break;
            case ID_BOT:
                KatConfig.setBotOnTop(!KatConfig.isBotOnTop());
                KatDefaultChats.refreshAll();
                break;
            case ID_BACKUP_SAVED:
                if (KatSettingsBackup.sendToSavedMessages(currentAccount)) {
                    BulletinFactory.of(this).createSimpleBulletin(R.raw.saved_messages, getString(R.string.KatBackupSentToSaved)).show();
                } else {
                    BulletinFactory.of(this).createErrorBulletin(getString(R.string.UnknownError)).show();
                }
                return;
            case ID_BACKUP_EXPORT:
                exportToFile();
                return;
            case ID_BACKUP_IMPORT:
                pickFile();
                return;
            case ID_RESET:
                askReset();
                return;
            case ID_POLICIES:
                presentFragment(new KatPoliciesActivity());
                return;
            case ID_CHAT_LOCK:
                presentFragment(PasscodeActivity.determineChatLockFragment());
                return;
            case ID_QUICK_REACTION:
                presentFragment(new ReactionsDoubleTapManageActivity());
                return;
            default:
                return;
        }
        listView.adapter.update(true);
    }

    private void exportToFile() {
        try {
            final File file = KatSettingsBackup.write();
            MediaController.saveFile(file.getAbsolutePath(), getParentActivity(), 2, file.getName(), "application/json", uri -> AndroidUtilities.runOnUIThread(() ->
                BulletinFactory.of(this).createSimpleBulletin(R.raw.ic_download, AndroidUtilities.replaceTags(getString(R.string.KatBackupExported))).show()));
        } catch (Exception e) {
            FileLog.e(e);
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.UnknownError)).show();
        }
    }

    private void pickFile() {
        try {
            final Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain", "application/octet-stream"});
            startActivityForResult(intent, REQUEST_IMPORT);
        } catch (Exception e) {
            FileLog.e(e);
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.UnknownError)).show();
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_IMPORT || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        final Uri uri = data.getData();
        Utilities.globalQueue.postRunnable(() -> {
            KatSettingsBackup.Backup backup = null;
            try (InputStream in = ApplicationLoader.applicationContext.getContentResolver().openInputStream(uri)) {
                if (in != null) {
                    backup = KatSettingsBackup.read(in);
                }
            } catch (Throwable e) {
                FileLog.e(e);
            }
            final KatSettingsBackup.Backup result = backup;
            AndroidUtilities.runOnUIThread(() -> {
                if (result == null) {
                    BulletinFactory.of(this).createErrorBulletin(getString(R.string.KatBackupInvalid)).show();
                } else {
                    KatSettingsBackup.showApplyDialog(this, result, () -> listView.adapter.update(true));
                }
            });
        });
    }

    /** Two confirmations: the second one says again that it cannot be undone. */
    private void askReset() {
        final AlertDialog first = new AlertDialog.Builder(getParentActivity(), getResourceProvider())
            .setTitle(getString(R.string.KatResetSettings))
            .setMessage(getString(R.string.KatResetSettingsAsk))
            .setPositiveButton(getString(R.string.KatResetSettingsContinue), (d, w) -> {
                final AlertDialog second = new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                    .setTitle(getString(R.string.KatResetSettingsSure))
                    .setMessage(getString(R.string.KatResetSettingsAsk2))
                    .setPositiveButton(getString(R.string.KatResetSettingsDo), (d2, w2) -> {
                        KatConfig.resetAll();
                        listView.adapter.update(true);
                        BulletinFactory.of(this).createSimpleBulletin(R.raw.done, getString(R.string.KatResetSettingsDone)).show();
                    })
                    .setNegativeButton(getString(R.string.Cancel), null)
                    .create();
                showDialog(second);
                final View button = second.getButton(DialogInterface.BUTTON_POSITIVE);
                if (button instanceof TextView) {
                    ((TextView) button).setTextColor(Theme.getColor(Theme.key_text_RedBold));
                }
            })
            .setNegativeButton(getString(R.string.Cancel), null)
            .create();
        showDialog(first);
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
