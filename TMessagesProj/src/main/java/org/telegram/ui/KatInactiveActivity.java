package org.telegram.ui;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.TextView;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.KatInactive;
import org.telegram.messenger.KatRoleBadges;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;
import java.util.HashSet;

/**
 * Kat: a group's edit screen > «Eliminar inactivos» (KatInactive): the sanction, how many messages or fewer, since when
 * and whether to spare who joined lately; then Kat Messenger counts (it takes its time), shows who it found — each one can
 * be unticked — and, once confirmed, @HeyKatAI applies it. Only for who has its permission (KatRoleBadges.canSanction "inactive").
 */
public class KatInactiveActivity extends UniversalFragment {

    private static final int ID_KICK = 1, ID_BAN = 2, ID_MUTE = 3, ID_IGNORE = 10, ID_SCAN = 11, ID_APPLY = 12, ID_USER = 1000;
    private static final String[] ACTIONS = {KatInactive.KICK, KatInactive.BAN, KatInactive.MUTE};
    private static final int EVER = 91;   // (the period slider's last step: since always)

    private final long chatId;
    private int action, max, days, joinDays;
    private boolean ignoreNew;

    private KatInactive scan;
    private CharSequence progressText;
    private ArrayList<KatInactive.Found> found;
    private final HashSet<Long> excluded = new HashSet<>();
    private boolean sending;

    public KatInactiveActivity(long chatId) {
        this.chatId = chatId;
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("kat_inactive", 0);
    }

    @Override
    public boolean onFragmentCreate() {
        final SharedPreferences p = prefs();
        action = Math.max(0, Math.min(2, p.getInt("action", 0)));
        max = p.getInt("max", 3);
        days = p.getInt("days", 25);
        ignoreNew = p.getBoolean("ignoreNew", true);
        joinDays = p.getInt("joinDays", 7);
        return super.onFragmentCreate();
    }

    private void save() {
        prefs().edit().putInt("action", action).putInt("max", max).putInt("days", days).putBoolean("ignoreNew", ignoreNew).putInt("joinDays", joinDays).apply();
    }

    @Override
    public void onFragmentDestroy() {
        if (scan != null) {
            scan.cancel();
        }
        super.onFragmentDestroy();
    }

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
        return getString(R.string.KatInactiveTitle);
    }

    private void update() {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    private final Runnable delayedUpdate = this::update;

    private void changed() {
        // (a setting changed: what was found no longer matches. The list is redrawn once the slider rests: redrawing it
        //  at each step would stop the finger's drag.)
        save();
        found = null;
        excluded.clear();
        org.telegram.messenger.AndroidUtilities.cancelRunOnUIThread(delayedUpdate);
        org.telegram.messenger.AndroidUtilities.runOnUIThread(delayedUpdate, 700);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final boolean busy = scan != null || sending;
        items.add(UItem.asHeader(getString(R.string.KatInactiveAction)));
        items.add(UItem.asRadio(ID_KICK, getString(R.string.KatInactiveKick)).setChecked(action == 0).setEnabled(!busy));
        items.add(UItem.asRadio(ID_BAN, getString(R.string.KatInactiveBan)).setChecked(action == 1).setEnabled(!busy));
        items.add(UItem.asRadio(ID_MUTE, getString(R.string.KatInactiveMute)).setChecked(action == 2).setEnabled(!busy));
        items.add(UItem.asShadow(getString(R.string.KatInactiveActionInfo)));

        items.add(UItem.asHeader(getString(R.string.KatInactiveMessages)));
        items.add(UItem.asIntSlideView(1, 0, max, 50, v -> String.valueOf(v), v -> {
            if (v != max) {
                max = v;
                changed();
            }
        }));
        items.add(UItem.asShadow(formatString(R.string.KatInactiveMessagesInfo, max)));

        items.add(UItem.asHeader(getString(R.string.KatInactivePeriod)));
        items.add(UItem.asIntSlideView(1, 1, days == 0 ? EVER : days, EVER, v -> v >= EVER ? "∞" : String.valueOf(v), v -> {
            final int d = v >= EVER ? 0 : v;
            if (d != days) {
                days = d;
                changed();
            }
        }));
        items.add(UItem.asShadow(days == 0 ? getString(R.string.KatInactivePeriodEver) : formatString(R.string.KatInactivePeriodDays, days)));

        items.add(UItem.asCheck(ID_IGNORE, getString(R.string.KatInactiveIgnoreNew)).setChecked(ignoreNew).setEnabled(!busy));
        if (ignoreNew) {
            items.add(UItem.asIntSlideView(1, 1, joinDays, 60, v -> String.valueOf(v), v -> {
                if (v != joinDays) {
                    joinDays = v;
                    changed();
                }
            }));
        }
        items.add(UItem.asShadow(ignoreNew ? formatString(R.string.KatInactiveIgnoreNewInfo, joinDays) : getString(R.string.KatInactiveIgnoreNewOff)));

        if (scan != null) {
            items.add(UItem.asButton(ID_SCAN, R.drawable.msg_cancel, getString(R.string.KatInactiveStop)).red());
            items.add(UItem.asShadow(progressText != null ? progressText : getString(R.string.KatInactiveScanInfo)));
        } else {
            items.add(UItem.asButton(ID_SCAN, R.drawable.msg_search, getString(found == null ? R.string.KatInactiveScan : R.string.KatInactiveScanAgain)).accent().setEnabled(!sending));
            items.add(UItem.asShadow(getString(R.string.KatInactiveScanInfo)));
        }

        if (found != null && scan == null) {
            if (found.isEmpty()) {
                items.add(UItem.asShadow(getString(R.string.KatInactiveNone)));
            } else {
                final int chosen = chosenCount();
                items.add(UItem.asButton(ID_APPLY, R.drawable.msg_clear, sending ? getString(R.string.KatInactiveSending) : formatString(R.string.KatInactiveApply, chosen)).red().setEnabled(chosen > 0 && !sending));
                items.add(UItem.asShadow(progressText != null && sending ? progressText : getString(R.string.KatInactiveApplyInfo)));
                items.add(UItem.asHeader(formatString(R.string.KatInactiveFound, found.size())));
                for (int i = 0; i < found.size(); i++) {
                    final KatInactive.Found f = found.get(i);
                    items.add(UItem.asUserCheckbox(ID_USER + i, f.user).setChecked(!excluded.contains(f.user.id)).setEnabled(!sending));
                }
                items.add(UItem.asShadow(getString(R.string.KatInactiveFoundInfo)));
            }
        }
    }

    private int chosenCount() {
        int n = 0;
        if (found != null) {
            for (KatInactive.Found f : found) {
                if (!excluded.contains(f.user.id)) n++;
            }
        }
        return n;
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (sending) {
            return;
        }
        if (item.id >= ID_USER) {
            if (found == null || item.id - ID_USER >= found.size()) return;
            final long id = found.get(item.id - ID_USER).user.id;
            if (!excluded.remove(id)) excluded.add(id);
            update();
            return;
        }
        switch (item.id) {
            case ID_KICK:
            case ID_BAN:
            case ID_MUTE:
                if (scan == null) {
                    action = item.id - ID_KICK;
                    save();
                    update();
                }
                break;
            case ID_IGNORE:
                if (scan == null) {
                    ignoreNew = !ignoreNew;
                    changed();
                    org.telegram.messenger.AndroidUtilities.cancelRunOnUIThread(delayedUpdate);
                    update();
                }
                break;
            case ID_SCAN:
                if (scan != null) {
                    scan.cancel();
                    scan = null;
                    progressText = null;
                    update();
                } else {
                    startScan();
                }
                break;
            case ID_APPLY:
                confirm();
                break;
        }
    }

    private void startScan() {
        final TLRPC.Chat chat = getMessagesController().getChat(chatId);
        if (chat == null) return;
        if (!KatRoleBadges.canSanction(currentAccount, chatId, "inactive")) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.error, getString(R.string.KatInactiveNoPerm)).show();
            return;
        }
        found = null;
        excluded.clear();
        progressText = null;
        final KatInactive[] self = new KatInactive[1];
        self[0] = new KatInactive(currentAccount, chat, max, days, ignoreNew ? joinDays : 0, (stage, n, total) -> {
            if (scan != self[0]) return;
            progressText = formatString(stage == 0 ? R.string.KatInactiveListing : R.string.KatInactiveCounting, n, total);
            update();
        });
        scan = self[0];
        update();
        scan.scan(result -> {
            if (scan != self[0]) return;
            scan = null;
            progressText = null;
            if (result == null) {
                update();
                return;
            }
            if (result.error != null) {
                BulletinFactory.of(this).createSimpleBulletin(R.raw.error, getString(R.string.KatInactiveMembersError)).show();
            } else {
                found = result.inactive;
            }
            update();
        });
    }

    private void confirm() {
        final int n = chosenCount();
        if (n == 0 || getParentActivity() == null) return;
        final int[] texts = {R.string.KatInactiveConfirmKick, R.string.KatInactiveConfirmBan, R.string.KatInactiveConfirmMute};
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(getString(R.string.KatInactiveConfirmTitle));
        builder.setMessage(formatString(texts[action], n));
        builder.setPositiveButton(getString(R.string.KatInactiveConfirmApply), (d, w) -> send());
        builder.setNegativeButton(getString(R.string.Cancel), null);
        final AlertDialog dialog = builder.create();
        showDialog(dialog);
        final TextView button = (TextView) dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (button != null) {
            button.setTextColor(Theme.getColor(Theme.key_text_RedBold));
        }
    }

    private void send() {
        final TLRPC.Chat chat = getMessagesController().getChat(chatId);
        if (chat == null || found == null) return;
        final ArrayList<KatInactive.Found> list = new ArrayList<>();
        for (KatInactive.Found f : found) {
            if (!excluded.contains(f.user.id)) list.add(f);
        }
        sending = true;
        progressText = null;
        update();
        KatInactive.send(currentAccount, chat, ACTIONS[action], max, days, ignoreNew ? joinDays : 0, list, (stage, n, total) -> {
            progressText = formatString(R.string.KatInactiveSendingN, n, total);
            update();
        }, error -> {
            sending = false;
            progressText = null;
            if (error == null) {
                found = null;
                excluded.clear();
                update();
                BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.KatInactiveStarted)).show();
                return;
            }
            update();
            final int text;
            switch (error) {
                case "NO_PERM":
                case "NOT_MEMBER":
                    text = R.string.KatInactiveNoPerm;
                    break;
                case "BOT_RIGHTS":
                    text = R.string.KatInactiveBotRights;
                    break;
                case "RUNNING":
                    text = R.string.KatInactiveRunning;
                    break;
                default:
                    text = R.string.KatInactiveSendError;
            }
            BulletinFactory.of(this).createSimpleBulletin(R.raw.error, getString(text)).show();
        });
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
