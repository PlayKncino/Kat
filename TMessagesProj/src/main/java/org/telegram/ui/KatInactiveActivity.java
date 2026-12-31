package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.KatInactive;
import org.telegram.messenger.KatRoleBadges;
import org.telegram.messenger.R;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;
import java.util.HashSet;

/**
 * Kat: a group's edit screen > «Eliminar inactivos» (KatInactive): the sanction, how many messages or fewer, since when,
 * whether to spare who joined lately and whether the bot's moderators and free members count too; then Kat Messenger
 * scans (it takes its time, and goes on if this screen is left: KatInactive), shows who it found — each one can be
 * unticked — and, once confirmed, @HeyKatAI applies it. Changing a setting after a scan is worked out from its data. The
 * numbers can be typed too (tapping their row). Only for who has its permission (KatRoleBadges.canSanction "inactive").
 */
public class KatInactiveActivity extends UniversalFragment implements KatInactive.Listener {

    private static final int ID_KICK = 1, ID_BAN = 2, ID_MUTE = 3, ID_IGNORE = 10, ID_SCAN = 11, ID_APPLY = 12, ID_ROLES = 13,
            ID_RESTART = 14, ID_EDIT_MAX = 20, ID_EDIT_DAYS = 21, ID_EDIT_JOIN = 22, ID_USER = 1000;
    private static final String[] ACTIONS = {KatInactive.KICK, KatInactive.BAN, KatInactive.MUTE};
    private static final int EVER = 91;   // (the period slider's last step: since always)
    private static final int SLIDE_MAX = 50, SLIDE_JOIN = 60, TYPE_MAX = 9999, TYPE_DAYS = 3650;
    /** Data older than this is shown with a warning. */
    private static final long OLD_MS = 30 * 60_000L;

    private final long chatId;
    private int action, max, days, joinDays;
    private boolean ignoreNew, includeRoles;

    private KatInactive scan;
    private KatInactive.Evaluation evaluation;
    private TextInfoPrivacyCell progressCell;
    private final HashSet<Long> excluded = new HashSet<>();
    private boolean sending;
    private CharSequence sendingText;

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
        includeRoles = p.getBoolean("includeRoles", false);
        scan = KatInactive.get(currentAccount, chatId);
        evaluate();
        KatInactive.addListener(this);
        return super.onFragmentCreate();
    }

    private void save() {
        prefs().edit().putInt("action", action).putInt("max", max).putInt("days", days).putBoolean("ignoreNew", ignoreNew)
                .putInt("joinDays", joinDays).putBoolean("includeRoles", includeRoles).apply();
    }

    @Override
    public void onFragmentDestroy() {
        // (the scan goes on: KatInactive keeps it)
        KatInactive.removeListener(this);
        AndroidUtilities.cancelRunOnUIThread(delayedUpdate);
        super.onFragmentDestroy();
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        progressCell = new TextInfoPrivacyCell(context, getResourceProvider());
        fragmentView = super.createView(context);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        // (No item animations here: the rows with numbers — the sliders, the counts, the notes under them, «Castigar a
        //  N» and the sending progress — count as new rows at each change, so the list faded them out and in: the
        //  flicker the owner saw when changing a setting or while sending. Without the animator they change in place.)
        listView.setItemAnimator(null);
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

    // ---- the scan ----

    @Override
    public void onScanChanged(KatInactive s, boolean state) {
        if (s.account != currentAccount || s.chatId != chatId) return;
        if (!state) {
            // (only the progress: its line is changed in place, without redrawing the list — that made it flicker)
            if (progressCell != null) progressCell.setText(progressText());
            return;
        }
        scan = KatInactive.get(currentAccount, chatId);
        evaluate();
        update();
    }

    private void evaluate() {
        evaluation = scan != null && scan.isFinished() && scan.error == null ? scan.evaluate(max, days, ignoreNew ? joinDays : 0, includeRoles) : null;
    }

    private CharSequence progressText() {
        if (scan == null) return getString(R.string.KatInactiveScanInfo);
        final int[] p = scan.progress();
        final CharSequence line = formatString(scan.stage == KatInactive.STAGE_LIST ? R.string.KatInactiveListing : R.string.KatInactiveCounting, p[0], p[1]);
        if (scan.isRunning()) return line + "\n\n" + getString(R.string.KatInactiveBackground);
        return formatString(R.string.KatInactivePaused, scan.checkedCount(), p[1], ago(scan.startedAt));
    }

    private void update() {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    private final Runnable delayedUpdate = this::update;

    private void changed(boolean now) {
        // (a setting changed: what was found is worked out again from the scan's data. The list is redrawn once the
        //  slider rests: redrawing it at each step would stop the finger's drag.)
        save();
        excluded.clear();
        evaluate();
        AndroidUtilities.cancelRunOnUIThread(delayedUpdate);
        if (now) update();
        else AndroidUtilities.runOnUIThread(delayedUpdate, 700);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(getString(R.string.KatInactiveAction)));
        items.add(UItem.asRadio(ID_KICK, getString(R.string.KatInactiveKick)).setChecked(action == 0).setEnabled(!sending));
        items.add(UItem.asRadio(ID_BAN, getString(R.string.KatInactiveBan)).setChecked(action == 1).setEnabled(!sending));
        items.add(UItem.asRadio(ID_MUTE, getString(R.string.KatInactiveMute)).setChecked(action == 2).setEnabled(!sending));
        items.add(UItem.asShadow(getString(R.string.KatInactiveActionInfo)));

        items.add(UItem.asButton(ID_EDIT_MAX, getString(R.string.KatInactiveMessages), String.valueOf(max)).setEnabled(!sending));
        items.add(UItem.asIntSlideView(1, 0, Math.min(max, SLIDE_MAX), SLIDE_MAX, v -> v >= SLIDE_MAX && max > SLIDE_MAX ? String.valueOf(max) : String.valueOf(v), v -> {
            if (v != max && !(v == SLIDE_MAX && max > SLIDE_MAX)) {
                max = v;
                changed(false);
            }
        }));
        items.add(UItem.asShadow(formatString(R.string.KatInactiveMessagesInfo, max) + " " + getString(R.string.KatInactiveTypeHint)));

        items.add(UItem.asButton(ID_EDIT_DAYS, getString(R.string.KatInactivePeriod), days == 0 ? "∞" : String.valueOf(days)).setEnabled(!sending));
        items.add(UItem.asIntSlideView(1, 1, days == 0 ? EVER : Math.min(days, EVER - 1), EVER, v -> v >= EVER ? "∞" : v == EVER - 1 && days >= EVER ? String.valueOf(days) : String.valueOf(v), v -> {
            final int d = v >= EVER ? 0 : v;
            if (d != days && !(v == EVER - 1 && days >= EVER)) {
                days = d;
                changed(false);
            }
        }));
        items.add(UItem.asShadow(days == 0 ? getString(R.string.KatInactivePeriodEver) : formatString(R.string.KatInactivePeriodDays, days)));

        items.add(UItem.asCheck(ID_IGNORE, getString(R.string.KatInactiveIgnoreNew)).setChecked(ignoreNew).setEnabled(!sending));
        if (ignoreNew) {
            items.add(UItem.asButton(ID_EDIT_JOIN, getString(R.string.KatInactiveJoinDays), String.valueOf(joinDays)).setEnabled(!sending));
            items.add(UItem.asIntSlideView(1, 1, Math.min(joinDays, SLIDE_JOIN), SLIDE_JOIN, v -> v >= SLIDE_JOIN && joinDays > SLIDE_JOIN ? String.valueOf(joinDays) : String.valueOf(v), v -> {
                if (v != joinDays && !(v == SLIDE_JOIN && joinDays > SLIDE_JOIN)) {
                    joinDays = v;
                    changed(false);
                }
            }));
        }
        items.add(UItem.asShadow(ignoreNew ? formatString(R.string.KatInactiveIgnoreNewInfo, joinDays) : getString(R.string.KatInactiveIgnoreNewOff)));

        items.add(UItem.asCheck(ID_ROLES, getString(R.string.KatInactiveRoles)).setChecked(includeRoles).setEnabled(!sending));
        items.add(UItem.asShadow(getString(includeRoles ? R.string.KatInactiveRolesOn : R.string.KatInactiveRolesOff)));

        final boolean running = scan != null && scan.isRunning();
        final boolean paused = scan != null && !scan.isRunning() && !scan.isFinished();
        if (running) {
            items.add(UItem.asButton(ID_SCAN, R.drawable.msg_round_pause_m, getString(R.string.KatInactivePause)).red());
            progressCell.setText(progressText());
            items.add(UItem.asCustomShadow(progressCell));
        } else if (paused) {
            items.add(UItem.asButton(ID_SCAN, R.drawable.msg_round_play_m, getString(R.string.KatInactiveResume)).accent().setEnabled(!sending));
            items.add(UItem.asButton(ID_RESTART, R.drawable.msg_retry, getString(R.string.KatInactiveRestart)).setEnabled(!sending));
            progressCell.setText(progressText());
            items.add(UItem.asCustomShadow(progressCell));
        } else {
            items.add(UItem.asButton(ID_SCAN, R.drawable.msg_search, getString(scan == null ? R.string.KatInactiveScan : R.string.KatInactiveScanAgain)).accent().setEnabled(!sending));
            items.add(UItem.asShadow(scan != null && scan.isFinished() ? dataAge() : getString(R.string.KatInactiveScanInfo)));
        }

        if (scan != null && scan.isFinished() && evaluation != null) {
            if (evaluation.needsRescan) {
                items.add(UItem.asShadow(getString(R.string.KatInactiveNeedsRescan)));
            } else if (evaluation.inactive.isEmpty()) {
                items.add(UItem.asShadow(getString(evaluation.waitingUsers ? R.string.Loading : R.string.KatInactiveNone)));
            } else {
                final ArrayList<KatInactive.Found> found = evaluation.inactive;
                final int chosen = chosenCount();
                items.add(UItem.asButton(ID_APPLY, R.drawable.msg_clear, sending ? getString(R.string.KatInactiveSending) : formatString(R.string.KatInactiveApply, chosen)).red().setEnabled(chosen > 0 && !sending));
                items.add(UItem.asShadow(sending && sendingText != null ? sendingText : getString(R.string.KatInactiveApplyInfo)));
                items.add(UItem.asHeader(formatString(R.string.KatInactiveFound, found.size())));
                for (int i = 0; i < found.size(); i++) {
                    final KatInactive.Found f = found.get(i);
                    items.add(UItem.asUserCheckbox(ID_USER + i, f.user).setChecked(!excluded.contains(f.user.id)).setEnabled(!sending));
                }
                items.add(UItem.asShadow(getString(R.string.KatInactiveFoundInfo)));
            }
        }
    }

    /** "Data taken 2 h ago, counting the messages of the last 25 days." (with a warning when it's old) */
    private CharSequence dataAge() {
        if (scan.error != null) return getString(R.string.KatInactiveMembersError);
        final CharSequence period = scan.scanDays > 0 ? formatString(R.string.KatInactiveDataDays, scan.scanDays) : getString(R.string.KatInactiveDataEver);
        final CharSequence text = formatString(R.string.KatInactiveDataAge, ago(scan.finishedAt), scan.checkedCount(), period);
        if (System.currentTimeMillis() - scan.finishedAt > OLD_MS) {
            return text + "\n\n" + getString(R.string.KatInactiveDataOld);
        }
        return text;
    }

    private static CharSequence ago(long at) {
        final long m = Math.max(0, System.currentTimeMillis() - at) / 60_000L;
        if (m < 1) return getString(R.string.KatAgoNow);
        if (m < 60) return formatString(R.string.KatAgoMinutes, (int) m);
        final long h = m / 60;
        if (h < 24) return formatString(R.string.KatAgoHours, (int) h);
        final long d = h / 24;
        return d == 1 ? getString(R.string.KatAgoDay) : formatString(R.string.KatAgoDays, (int) d);
    }

    private int chosenCount() {
        int n = 0;
        if (evaluation != null) {
            for (KatInactive.Found f : evaluation.inactive) {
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
            if (evaluation == null || item.id - ID_USER >= evaluation.inactive.size()) return;
            final long id = evaluation.inactive.get(item.id - ID_USER).user.id;
            if (!excluded.remove(id)) excluded.add(id);
            update();
            return;
        }
        switch (item.id) {
            case ID_KICK:
            case ID_BAN:
            case ID_MUTE:
                action = item.id - ID_KICK;
                save();
                update();
                break;
            case ID_IGNORE:
                ignoreNew = !ignoreNew;
                changed(true);
                break;
            case ID_ROLES:
                includeRoles = !includeRoles;
                changed(true);
                break;
            case ID_EDIT_MAX:
                typeNumber(getString(R.string.KatInactiveMessages), max, 0, TYPE_MAX, false, v -> max = v);
                break;
            case ID_EDIT_DAYS:
                typeNumber(getString(R.string.KatInactivePeriod), days, 0, TYPE_DAYS, true, v -> days = v);
                break;
            case ID_EDIT_JOIN:
                typeNumber(getString(R.string.KatInactiveJoinDays), joinDays, 1, TYPE_DAYS, false, v -> joinDays = v);
                break;
            case ID_SCAN:
                if (scan != null && scan.isRunning()) {
                    scan.pause();
                } else if (scan != null && !scan.isFinished()) {
                    scan.resume();
                } else {
                    startScan();
                }
                break;
            case ID_RESTART:
                startScan();
                break;
            case ID_APPLY:
                confirm();
                break;
        }
    }

    /** A dialog to type a number between `min` and `max` (with `ever`, 0 means "since always"). */
    private void typeNumber(CharSequence title, int value, int min, int maxValue, boolean ever, org.telegram.messenger.Utilities.Callback<Integer> set) {
        if (getParentActivity() == null) return;
        final Context context = getParentActivity();
        final EditTextBoldCursor edit = new EditTextBoldCursor(context);
        edit.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 18);
        edit.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        edit.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, getResourceProvider()));
        edit.setCursorColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        edit.setLineColors(Theme.getColor(Theme.key_dialogInputField, getResourceProvider()), Theme.getColor(Theme.key_dialogInputFieldActivated, getResourceProvider()), Theme.getColor(Theme.key_text_RedBold, getResourceProvider()));
        edit.setInputType(InputType.TYPE_CLASS_NUMBER);
        edit.setImeOptions(EditorInfo.IME_ACTION_DONE);
        edit.setSingleLine(true);
        edit.setGravity(Gravity.CENTER_VERTICAL);
        edit.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(String.valueOf(maxValue).length())});
        edit.setText(String.valueOf(value));
        edit.setSelection(edit.length());
        final TextView hint = new TextView(context);
        hint.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 14);
        hint.setTextColor(Theme.getColor(Theme.key_dialogTextGray3, getResourceProvider()));
        hint.setText(ever ? formatString(R.string.KatInactiveTypeRangeEver, maxValue) : formatString(R.string.KatInactiveTypeRange, min, maxValue));
        final android.widget.LinearLayout box = new android.widget.LinearLayout(context);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.addView(hint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 4, 24, 4));
        box.addView(edit, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40, 24, 4, 24, 8));
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(title);
        builder.setView(box);
        builder.setNegativeButton(getString(R.string.Cancel), null);
        builder.setPositiveButton(getString(R.string.OK), null);
        final AlertDialog dialog = builder.create();
        final Runnable apply = () -> {
            final int v = org.telegram.messenger.Utilities.parseInt(edit.getText().toString());
            if (edit.length() == 0 || v < min || v > maxValue) {
                AndroidUtilities.shakeViewSpring(edit, -6);
                return;
            }
            set.run(v);
            changed(true);
            dialog.dismiss();
        };
        dialog.setOnShowListener(d -> {
            final View ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (ok != null) ok.setOnClickListener(v -> apply.run());
            edit.requestFocus();
            AndroidUtilities.showKeyboard(edit);
        });
        edit.setOnEditorActionListener((v, a, e) -> {
            if (a == EditorInfo.IME_ACTION_DONE) {
                apply.run();
                return true;
            }
            return false;
        });
        showDialog(dialog);
    }

    private void startScan() {
        final TLGen_Chat chat = getMessagesController().getChat(chatId);
        if (chat == null) return;
        if (!KatRoleBadges.canSanction(currentAccount, chatId, "inactive")) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.error, getString(R.string.KatInactiveNoPerm)).show();
            return;
        }
        excluded.clear();
        scan = KatInactive.start(currentAccount, chat, days, max);
        evaluate();
        update();
    }

    private void confirm() {
        final int n = chosenCount();
        if (n == 0 || getParentActivity() == null) return;
        final int[] texts = {R.string.KatInactiveConfirmKick, R.string.KatInactiveConfirmBan, R.string.KatInactiveConfirmMute};
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(getString(R.string.KatInactiveConfirmTitle));
        CharSequence text = formatString(texts[action], n);
        if (scan != null && System.currentTimeMillis() - scan.finishedAt > OLD_MS) {
            text = text + "\n\n" + formatString(R.string.KatInactiveConfirmOld, ago(scan.finishedAt));
        }
        builder.setMessage(text);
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
        final TLGen_Chat chat = getMessagesController().getChat(chatId);
        if (chat == null || evaluation == null) return;
        final ArrayList<KatInactive.Found> list = new ArrayList<>();
        for (KatInactive.Found f : evaluation.inactive) {
            if (!excluded.contains(f.user.id)) list.add(f);
        }
        sending = true;
        sendingText = null;
        update();
        KatInactive.send(currentAccount, chat, ACTIONS[action], max, days, ignoreNew ? joinDays : 0, includeRoles, list, (n, total) -> {
            sendingText = formatString(R.string.KatInactiveSendingN, n, total);
            update();
        }, error -> {
            sending = false;
            sendingText = null;
            if (error == null) {
                // (the ones it was sent to are done with: the data goes, it no longer matches the group)
                excluded.clear();
                if (scan != null) scan.drop();
                scan = null;
                evaluation = null;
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
