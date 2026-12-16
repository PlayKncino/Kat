package org.telegram.messenger;

import android.os.SystemClock;
import android.util.SparseArray;

import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;

import java.util.ArrayList;

/**
 * Keeps Saved Messages and the Kat bot at the top of the main chat list, as if they were pinned, even when there is no
 * conversation with them yet. It only changes the list on this device: nothing is pinned, sent or started on the server.
 * They cannot be unpinned; turned off in Kat Settings they are normal chats, so one that was never used is not listed.
 */
public class KatDefaultChats {

    public static final String BOT_USERNAME = "HeyKatAI";
    /** Checked after resolving the username, in case it ever changes hands. */
    public static final long BOT_ID = 658983819L;
    private static final long RETRY_DELAY = 60_000;

    private static final long[] nextBotLoad = new long[UserConfig.MAX_ACCOUNT_COUNT];

    /** Called at the end of the sorting, on the lists just built. */
    static void apply(int account, MessagesController controller, SparseArray<ArrayList<TLRPC.Dialog>> dialogsByFolder) {
        if (!UserConfig.getInstance(account).isClientActivated()) {
            return;
        }
        ArrayList<TLRPC.Dialog> main = dialogsByFolder.get(0);
        if ((main == null || main.isEmpty()) && !controller.isDialogsEndReached(0)) {
            return; // the chats are still loading
        }
        if (main == null) {
            main = new ArrayList<>();
            dialogsByFolder.put(0, main);
        }
        // each one goes to the top, so the last placed is the first shown
        place(controller, main, BOT_ID, KatConfig.isBotOnTop());
        place(controller, main, UserConfig.getInstance(account).getClientUserId(), KatConfig.isSavedMessagesOnTop());
        if (KatConfig.isBotOnTop() && controller.getUser(BOT_ID) == null) {
            loadBot(account, controller);
        }
    }

    private static void place(MessagesController controller, ArrayList<TLRPC.Dialog> main, long id, boolean onTop) {
        if (!onTop || controller.getUser(id) == null) {
            return;
        }
        TLRPC.Dialog dialog = controller.dialogs_dict.get(id);
        if (dialog == null) {
            dialog = new TLRPC.TL_dialog();
            dialog.id = id;
            dialog.notify_settings = new TLRPC.TL_peerNotifySettings();
            dialog.peer = new TLRPC.TL_peerUser();
            dialog.peer.user_id = id;
        } else if (dialog.folder_id != 0) {
            return; // the user archived it
        }
        for (int i = main.size() - 1; i >= 0; i--) {
            if (main.get(i).id == id) {
                main.remove(i);
            }
        }
        final boolean hasArchive = !main.isEmpty() && main.get(0) instanceof TLRPC.TL_dialogFolder;
        main.add(hasArchive ? 1 : 0, dialog);
    }

    /** Whether the chat has its fixed place at the top of the main list. */
    public static boolean isTop(int account, long id) {
        final boolean top = id == BOT_ID && KatConfig.isBotOnTop()
            || id != 0 && id == UserConfig.getInstance(account).getClientUserId() && KatConfig.isSavedMessagesOnTop();
        if (!top) {
            return false;
        }
        final TLRPC.Dialog dialog = MessagesController.getInstance(account).dialogs_dict.get(id);
        return dialog == null || dialog.folder_id == 0;
    }

    /** A row at the top without a real conversation behind: it can be opened, but not pinned, archived, deleted... */
    public static boolean isPlaceholder(int account, long id) {
        return isTop(account, id) && MessagesController.getInstance(account).dialogs_dict.get(id) == null;
    }

    public static String getPlaceholderText(long id) {
        return LocaleController.getString(id == BOT_ID ? R.string.KatBotInfo : R.string.SavedMessagesInfo);
    }

    public static void refresh(int account) {
        MessagesController.getInstance(account).sortDialogs(null);
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload);
    }

    public static void refreshAll() {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                refresh(a);
            }
        }
    }

    /** The mini app of the bot, or its chat if it has none. */
    public static void openBotApp(int account, BaseFragment fragment) {
        final MessagesController controller = MessagesController.getInstance(account);
        final TLRPC.User bot = controller.getUser(BOT_ID);
        if (bot != null && !bot.min) {
            controller.openApp(bot, fragment.getClassGuid());
        } else {
            controller.openByUserName(BOT_USERNAME, fragment, 1);
        }
    }

    private static void loadBot(int account, MessagesController controller) {
        final long now = SystemClock.elapsedRealtime();
        if (now < nextBotLoad[account]) {
            return;
        }
        nextBotLoad[account] = now + RETRY_DELAY;
        final MessagesStorage storage = MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(() -> {
            final TLRPC.User cached = storage.getUser(BOT_ID);
            AndroidUtilities.runOnUIThread(() -> {
                if (cached != null && !cached.min) {
                    controller.putUser(cached, true);
                    refresh(account);
                } else if (UserConfig.getInstance(account).isClientActivated()) {
                    controller.getUserNameResolver().resolve(BOT_USERNAME, id -> {
                        if (id != null && id == BOT_ID && controller.getUser(BOT_ID) != null) {
                            refresh(account);
                        }
                    });
                }
            });
        });
    }
}
