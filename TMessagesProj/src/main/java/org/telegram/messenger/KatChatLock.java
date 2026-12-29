package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;

import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.PasscodeActivity;
import org.telegram.ui.ProfileActivity;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Locked chats (Kat Settings > Locked chats): the chats marked as locked open only after entering a code.
 * It works like Telegram's passcode (Settings > Privacy and Security > Passcode Lock), with its own code and options,
 * one for all locked chats. Once entered, the locked chats stay open until the auto-lock time.
 * Kept apart from KatConfig, so the settings backup and reset never carry it.
 */
public final class KatChatLock {

    private KatChatLock() {
    }

    private static final String PREFS = "kat_chat_lock";

    private static boolean loaded;
    private static String hash = "";
    private static byte[] salt = new byte[0];
    private static int type = SharedConfig.PASSCODE_TYPE_PIN;
    private static boolean fingerprint = true;
    /** Seconds away (out of the app, or with no locked chat open) after which the locked chats lock again; 0, at once. */
    private static int autoLockIn = 0;
    private static int badTries;
    private static long retryUntil;
    private static final HashSet<String> locked = new HashSet<>();
    /** Locked chats also kept out of the chat list: they are in ⋮ > Hidden chats (KatHiddenChatsActivity). */
    private static final HashSet<String> hidden = new HashSet<>();

    /** Unlocked until: nothing locked is open and the auto-lock time went by. */
    private static boolean unlocked;
    /** When the last locked chat closed, and when the app went to the background (elapsedRealtime); 0, not now. */
    private static long closedSince, pausedSince;

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        final SharedPreferences p = prefs();
        hash = p.getString("hash", "");
        final String s = p.getString("salt", "");
        salt = s.isEmpty() ? new byte[0] : android.util.Base64.decode(s, android.util.Base64.DEFAULT);
        type = p.getInt("type", SharedConfig.PASSCODE_TYPE_PIN);
        fingerprint = p.getBoolean("fingerprint", true);
        autoLockIn = p.getInt("autoLockIn", 0);
        badTries = p.getInt("badTries", 0);
        retryUntil = p.getLong("retryUntil", 0);
        locked.clear();
        final Set<String> set = p.getStringSet("locked", null);
        if (set != null) locked.addAll(set);
        hidden.clear();
        final Set<String> h = p.getStringSet("hidden", null);
        if (h != null) hidden.addAll(h);
        hidden.retainAll(locked);
    }

    private static void save() {
        prefs().edit()
            .putString("hash", hash)
            .putString("salt", salt.length == 0 ? "" : android.util.Base64.encodeToString(salt, android.util.Base64.DEFAULT))
            .putInt("type", type)
            .putBoolean("fingerprint", fingerprint)
            .putInt("autoLockIn", autoLockIn)
            .putInt("badTries", badTries)
            .putLong("retryUntil", retryUntil)
            .putStringSet("locked", new HashSet<>(locked))
            .putStringSet("hidden", new HashSet<>(hidden))
            .apply();
    }

    // ---------- the code ----------

    public static boolean hasPasscode() {
        load();
        return !hash.isEmpty();
    }

    public static int getType() {
        load();
        return type;
    }

    public static void setPasscode(String passcode, int passcodeType) {
        load();
        try {
            salt = new byte[16];
            Utilities.random.nextBytes(salt);
            hash = hashOf(passcode, salt);
        } catch (Exception e) {
            FileLog.e(e);
        }
        type = passcodeType;
        badTries = 0;
        retryUntil = 0;
        save();
    }

    private static String hashOf(String passcode, byte[] salt) {
        final byte[] passcodeBytes = passcode.getBytes(StandardCharsets.UTF_8);
        final byte[] bytes = new byte[32 + passcodeBytes.length];
        System.arraycopy(salt, 0, bytes, 0, 16);
        System.arraycopy(passcodeBytes, 0, bytes, 16, passcodeBytes.length);
        System.arraycopy(salt, 0, bytes, passcodeBytes.length + 16, 16);
        return Utilities.bytesToHex(Utilities.computeSHA256(bytes, 0, bytes.length));
    }

    /** Milliseconds to wait before another try, after several wrong ones (as Telegram's passcode). */
    public static long retryInMs() {
        load();
        return Math.max(0, retryUntil - System.currentTimeMillis());
    }

    /** Checks a code; a right one unlocks the locked chats. */
    public static boolean check(String passcode) {
        load();
        if (hash.isEmpty() || salt.length != 16) return false;
        final boolean ok = hash.equals(hashOf(passcode, salt));
        if (ok) {
            badTries = 0;
            retryUntil = 0;
            unlock();
        } else {
            badTries++;
            if (badTries >= 3) {
                retryUntil = System.currentTimeMillis() + Math.min(30000, (badTries - 2) * 5000L);
            }
        }
        save();
        return ok;
    }

    /** Turns it off: no code, and no chat locked any more. */
    public static void disable() {
        load();
        hash = "";
        salt = new byte[0];
        locked.clear();
        hidden.clear();
        unlocked = false;
        save();
        reloadDialogs();
    }

    public static boolean useFingerprint() {
        load();
        return fingerprint;
    }

    public static void setUseFingerprint(boolean value) {
        load();
        fingerprint = value;
        save();
    }

    public static int getAutoLockIn() {
        load();
        return autoLockIn;
    }

    public static void setAutoLockIn(int seconds) {
        load();
        autoLockIn = seconds;
        save();
    }

    // ---------- the chats ----------

    private static String key(int account, long dialogId) {
        return UserConfig.getInstance(account).getClientUserId() + "_" + dialogId;
    }

    public static boolean isLocked(int account, long dialogId) {
        load();
        return dialogId != 0 && !hash.isEmpty() && !locked.isEmpty() && locked.contains(key(account, dialogId));
    }

    public static void setLocked(int account, long dialogId, boolean value) {
        load();
        if (value) {
            // (who locks it is inside: it stays open until they leave it; with other chats locked, the code was asked first)
            if (locked.isEmpty() || isUnlocked()) unlock();
            locked.add(key(account, dialogId));
        } else {
            locked.remove(key(account, dialogId));
            hidden.remove(key(account, dialogId));
        }
        save();
        reloadDialogs();
    }

    // ---------- hidden chats ----------

    public static boolean isHidden(int account, long dialogId) {
        return isLocked(account, dialogId) && hidden.contains(key(account, dialogId));
    }

    /** Only a locked chat can be hidden. */
    public static void setHidden(int account, long dialogId, boolean value) {
        load();
        if (value && !locked.contains(key(account, dialogId))) return;
        if (value) hidden.add(key(account, dialogId)); else hidden.remove(key(account, dialogId));
        save();
        reloadDialogs();
    }

    public static boolean hasHidden() {
        load();
        return !hash.isEmpty() && !hidden.isEmpty();
    }

    /** The chat list without the hidden chats (the same list when there are none). */
    public static java.util.ArrayList<TLRPC.Dialog> withoutHidden(int account, java.util.ArrayList<TLRPC.Dialog> list) {
        if (list == null || !hasHidden()) return list;
        final String prefix = UserConfig.getInstance(account).getClientUserId() + "_";
        java.util.ArrayList<TLRPC.Dialog> out = null;
        for (int i = 0; i < list.size(); i++) {
            final TLRPC.Dialog d = list.get(i);
            if (d != null && hidden.contains(prefix + d.id)) {
                if (out == null) {
                    out = new java.util.ArrayList<>(list.size());
                    out.addAll(list.subList(0, i));
                }
            } else if (out != null) {
                out.add(d);
            }
        }
        return out == null ? list : out;
    }

    /** The hidden chats of this account, in the order of the chat list (the archive's after). */
    public static java.util.ArrayList<TLRPC.Dialog> hiddenDialogs(int account) {
        final java.util.ArrayList<TLRPC.Dialog> out = new java.util.ArrayList<>();
        if (!hasHidden()) return out;
        final MessagesController c = MessagesController.getInstance(account);
        for (int folder = 0; folder <= 1; folder++) {
            for (TLRPC.Dialog d : c.getDialogs(folder)) {
                if (d != null && !(d instanceof TLRPC.TL_dialogFolder) && isHidden(account, d.id)) out.add(d);
            }
        }
        return out;
    }

    // ---------- locking and unlocking from the app (a chat's ⋮, the chat list's selection) ----------

    /**
     * Asks to lock these chats, with the option to hide them (off by default); the first time, the code is created
     * first, and with other chats locked (and the code not entered), it is asked first. `done` after they're locked.
     */
    public static void askLock(BaseFragment from, int account, long[] dialogIds, Runnable done) {
        if (from == null || from.getParentActivity() == null || dialogIds == null || dialogIds.length == 0) return;
        final android.content.Context context = from.getParentActivity();
        final org.telegram.ui.ActionBar.Theme.ResourcesProvider rp = from.getResourceProvider();
        final android.widget.LinearLayout box = new android.widget.LinearLayout(context);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        final android.widget.TextView text = new android.widget.TextView(context);
        text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 16);
        text.setTextColor(org.telegram.ui.ActionBar.Theme.getColor(org.telegram.ui.ActionBar.Theme.key_dialogTextBlack, rp));
        text.setText(LocaleController.getString(dialogIds.length == 1 ? R.string.KatChatLockAskText : R.string.KatChatLockAskTextMany));
        box.addView(text, org.telegram.ui.Components.LayoutHelper.createLinear(-1, -2, 24, 4, 24, 8));
        final org.telegram.ui.Cells.CheckBoxCell hide = new org.telegram.ui.Cells.CheckBoxCell(context, 1, rp);
        hide.setBackground(org.telegram.ui.ActionBar.Theme.getSelectorDrawable(false));
        hide.setText(LocaleController.getString(R.string.KatChatLockHideOption), "", false, false);
        hide.setPadding(LocaleController.isRTL ? AndroidUtilities.dp(16) : AndroidUtilities.dp(8), 0, LocaleController.isRTL ? AndroidUtilities.dp(8) : AndroidUtilities.dp(16), 0);
        hide.setOnClickListener(v -> hide.setChecked(!hide.isChecked(), true));
        box.addView(hide, org.telegram.ui.Components.LayoutHelper.createLinear(-1, 48));
        new org.telegram.ui.ActionBar.AlertDialog.Builder(context, rp)
            .setTitle(dialogIds.length == 1 ? LocaleController.getString(R.string.KatChatLockLock) : LocaleController.formatString(R.string.KatChatLockLockMany, dialogIds.length))
            .setView(box)
            .setPositiveButton(LocaleController.getString(R.string.KatChatLockLockBtn), (d, w) -> lockNow(from, account, dialogIds, hide.isChecked(), done))
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .show();
    }

    private static void lockNow(BaseFragment from, int account, long[] ids, boolean hideThem, Runnable done) {
        final Runnable apply = () -> {
            for (long id : ids) {
                setLocked(account, id, true);
                if (hideThem) setHidden(account, id, true);
            }
            if (done != null) done.run();
        };
        if (!hasPasscode()) {
            final PasscodeActivity setup = PasscodeActivity.forChatLock(PasscodeActivity.TYPE_SETUP_CODE);
            setup.setOnOpenedSettings(apply);
            from.presentFragment(setup);
        } else if (lockedCount() > 0 && !isUnlocked()) {
            // (with other chats locked, locking these must not open them: the code first)
            from.presentFragment(PasscodeActivity.forChatLock(PasscodeActivity.TYPE_ENTER_CODE_TO_OPEN_CHAT).setOnUnlocked(code -> {
                apply.run();
                code.finishFragment();
            }));
        } else {
            apply.run();
        }
    }

    /** Removing the lock always asks for the code (even with the chat open). `done` after it's removed. */
    public static void askUnlock(BaseFragment from, int account, long[] dialogIds, Runnable done) {
        if (from == null || dialogIds == null || dialogIds.length == 0) return;
        from.presentFragment(PasscodeActivity.forChatLock(PasscodeActivity.TYPE_ENTER_CODE_TO_OPEN_CHAT)
            .setEnterInfo(LocaleController.getString(R.string.KatChatLockUnlockInfo))
            .setOnUnlocked(code -> {
                for (long id : dialogIds) setLocked(account, id, false);
                code.finishFragment();
                if (done != null) done.run();
            }));
    }

    /** ⋮ > Hidden chats: always after the code; inside, their chats open without asking it again. */
    public static void openHidden(BaseFragment from) {
        if (from == null || !hasPasscode()) return;
        from.presentFragment(PasscodeActivity.forChatLock(PasscodeActivity.TYPE_ENTER_CODE_TO_OPEN_CHAT)
            .setEnterInfo(LocaleController.getString(R.string.KatHiddenChatsEnterInfo))
            .setOnUnlocked(code -> code.presentFragment(new org.telegram.ui.KatHiddenChatsActivity(), true)));
    }

    public static int lockedCount() {
        load();
        return locked.size();
    }

    /** Whether this chat must not be shown now: it is locked and the code wasn't entered. */
    public static boolean needsUnlock(int account, long dialogId) {
        return isLocked(account, dialogId) && !isUnlocked();
    }

    /** Out of the app for less than this, the chats don't lock (as when picking a photo for the chat). */
    private static final int APP_AWAY_GRACE = 10;

    public static boolean isUnlocked() {
        if (unlocked) {
            final long now = SystemClock.elapsedRealtime();
            if (closedSince != 0 && now - closedSince >= autoLockIn * 1000L
                || pausedSince != 0 && now - pausedSince >= Math.max(autoLockIn, APP_AWAY_GRACE) * 1000L) {
                unlocked = false;
            }
        }
        return unlocked;
    }

    /** The fingerprint was right (on the code screen, KatChatLock's own option). */
    public static void unlockByFingerprint() {
        load();
        if (!hash.isEmpty() && fingerprint) unlock();
    }

    private static void unlock() {
        final boolean was = unlocked;
        unlocked = true;
        closedSince = 0;
        pausedSince = 0;
        if (!was) reloadDialogs();
    }

    /** The chat list shows (or hides) the last message of the locked chats. */
    private static final Runnable reloadDialogs = () -> {
        isUnlocked();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.dialogsNeedReload);
                // (the rows that stay are drawn again too)
                NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_ALL);
            }
        }
    };

    private static void reloadDialogs() {
        AndroidUtilities.cancelRunOnUIThread(reloadDialogs);
        AndroidUtilities.runOnUIThread(reloadDialogs);
    }

    /** The app went to the background: the time away counts from now. */
    public static void onAppPause() {
        if (unlocked && pausedSince == 0) {
            pausedSince = SystemClock.elapsedRealtime();
        }
    }

    /** Back in the app: they lock if it was away long enough (the open chat asks for the code, see checkShown). */
    public static void onAppResume() {
        final boolean was = unlocked;
        if (was != isUnlocked()) reloadDialogs();
        pausedSince = 0;
    }

    /** A locked chat (or its profile) closed: with none left open, the time starts. */
    public static void onClosed(BaseFragment fragment) {
        if (unlocked && closedSince == 0 && (fragment instanceof org.telegram.ui.KatHiddenChatsActivity || isLocked(fragment.getCurrentAccount(), dialogOf(fragment))) && !anyLockedOpen(fragment)) {
            closedSince = SystemClock.elapsedRealtime();
            AndroidUtilities.cancelRunOnUIThread(reloadDialogs);
            AndroidUtilities.runOnUIThread(reloadDialogs, autoLockIn * 1000L + 300);
        }
    }

    /** A locked chat opened while unlocked: they don't lock while one is open. */
    public static void onOpened() {
        if (isUnlocked()) closedSince = 0;
    }

    private static boolean anyLockedOpen(BaseFragment except) {
        final LaunchActivity a = LaunchActivity.instance;
        if (a == null) return false;
        return hasLocked(a.getActionBarLayout(), except) || hasLocked(a.getRightActionBarLayout(), except) || hasLocked(a.getLayersActionBarLayout(), except);
    }

    private static boolean hasLocked(INavigationLayout layout, BaseFragment except) {
        if (layout == null) return false;
        final List<BaseFragment> stack = layout.getFragmentStack();
        if (stack == null) return false;
        for (BaseFragment f : stack) {
            // (the hidden chats' list counts as a locked chat open: its chats open without the code again)
            if (f != except && f != null && (f instanceof org.telegram.ui.KatHiddenChatsActivity || isLocked(f.getCurrentAccount(), dialogOf(f)))) return true;
        }
        return false;
    }

    // ---------- opening them ----------

    /** The chat a chat or profile screen shows, from its arguments (before it is created). */
    public static long dialogOf(BaseFragment fragment) {
        if (!(fragment instanceof ChatActivity) && !(fragment instanceof ProfileActivity)) return 0;
        if (fragment instanceof ChatActivity && ((ChatActivity) fragment).getDialogId() != 0) {
            return ((ChatActivity) fragment).getDialogId();
        }
        final Bundle args = fragment.getArguments();
        if (args == null) return 0;
        if (args.getInt("enc_id", 0) != 0) return DialogObject.makeEncryptedDialogId(args.getInt("enc_id"));
        if (args.getLong("user_id", 0) != 0) {
            // (one's own profile is not Saved Messages)
            if (fragment instanceof ProfileActivity && args.getLong("user_id") == UserConfig.getInstance(fragment.getCurrentAccount()).getClientUserId()) return 0;
            return args.getLong("user_id");
        }
        if (args.getLong("chat_id", 0) != 0) return -args.getLong("chat_id");
        return 0;
    }

    public static boolean needsUnlock(BaseFragment fragment) {
        return fragment != null && needsUnlock(fragment.getCurrentAccount(), dialogOf(fragment));
    }

    /**
     * Called before a locked chat (or its profile) opens, when needsUnlock: it opens only after the code. Returns
     * whether the code screen was shown. A preview (holding a chat's photo) isn't shown at all.
     */
    public static boolean intercept(INavigationLayout layout, INavigationLayout.NavigationParams params) {
        final BaseFragment fragment = params.fragment;
        if (params.preview) return false;
        final BaseFragment last = layout.getLastFragment();
        if (last == null) return false;
        final BaseFragment under = params.removeLast ? last : null;
        last.presentFragment(PasscodeActivity.forChatLock(PasscodeActivity.TYPE_ENTER_CODE_TO_OPEN_CHAT).setOnUnlocked(code -> {
            if (under != null) under.removeSelfFromStack(true);
            code.presentFragment(fragment, true);
        }));
        return true;
    }

    /** The locked chat covered by the code screen (see checkShown), so that it isn't covered twice. */
    private static java.lang.ref.WeakReference<BaseFragment> covered;

    /** A locked chat on screen (as after coming back to the app): covered by the code, or closed if not entered. */
    public static void checkShown(BaseFragment fragment) {
        final long dialogId = dialogOf(fragment);
        if (!isLocked(fragment.getCurrentAccount(), dialogId)) return;
        if (isUnlocked()) {
            onOpened();
            return;
        }
        if (covered != null && covered.get() == fragment) return;
        if (fragment.getParentLayout() == null || fragment.getParentLayout().getLastFragment() != fragment) return;
        covered = new java.lang.ref.WeakReference<>(fragment);
        AndroidUtilities.runOnUIThread(() -> {
            if (fragment.isFinished || isUnlocked()) {
                covered = null;
                return;
            }
            fragment.presentFragment(PasscodeActivity.forChatLock(PasscodeActivity.TYPE_ENTER_CODE_TO_OPEN_CHAT)
                .setOnUnlocked(code -> {
                    covered = null;
                    code.finishFragment();
                })
                .setOnCancelled(() -> {
                    fragment.removeSelfFromStack(true);
                    covered = null;
                }), false, true);
        });
    }
}
