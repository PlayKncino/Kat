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
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.KatSettingsBackup;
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
        items.add(UItem.asHeader(getString(R.string.KatSettingsChatList)));
        items.add(UItem.asCheck(ID_SAVED_MESSAGES, getString(R.string.KatSavedMessagesOnTop)).setChecked(KatConfig.isSavedMessagesOnTop()));
        items.add(UItem.asCheck(ID_BOT, getString(R.string.KatBotOnTop)).setChecked(KatConfig.isBotOnTop()));
        items.add(UItem.asShadow(getString(R.string.KatSettingsChatListInfo)));
        items.add(UItem.asHeader(getString(R.string.KatSettingsMessageField)));
        items.add(UItem.asCheck(ID_BOT_BUTTON, getString(R.string.KatBotButton)).setChecked(KatConfig.isBotButtonInChats()));
        items.add(UItem.asShadow(getString(R.string.KatBotButtonInfo)));
        items.add(UItem.asHeader(getString(R.string.KatRoundCamera)));
        items.add(UItem.asRadio(ID_CAMERA_FRONT, getString(R.string.KatRoundCameraFront)).setChecked(KatConfig.getRoundCamera() == KatConfig.ROUND_CAMERA_FRONT));
        items.add(UItem.asRadio(ID_CAMERA_REAR, getString(R.string.KatRoundCameraRear)).setChecked(KatConfig.getRoundCamera() == KatConfig.ROUND_CAMERA_REAR));
        items.add(UItem.asRadio(ID_CAMERA_LAST, getString(R.string.KatRoundCameraLast)).setChecked(KatConfig.getRoundCamera() == KatConfig.ROUND_CAMERA_LAST));
        items.add(UItem.asShadow(getString(R.string.KatRoundCameraInfo)));
        items.add(UItem.asHeader(getString(R.string.KatSettingsChats)));
        items.add(UItem.asCheck(ID_NEXT_CHAT, getString(R.string.KatPullToNextChat)).setChecked(KatConfig.isPullToNextChat()));
        items.add(UItem.asShadow(getString(R.string.KatPullToNextChatInfo)));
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
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        switch (item.id) {
            case ID_BOT_BUTTON:
                KatConfig.setBotButtonInChats(!KatConfig.isBotButtonInChats()); // the chats read it when shown again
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
