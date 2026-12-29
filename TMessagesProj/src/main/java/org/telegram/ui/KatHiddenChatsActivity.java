package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.KatChatLock;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.DialogCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;

/**
 * Chats ⋮ > Hidden chats (KatChatLock): the locked chats kept out of the chat list. It opens only after the code
 * (KatChatLock.openHidden), and while it is open its chats open without asking it again.
 */
public class KatHiddenChatsActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private final ArrayList<TLRPC.Dialog> dialogs = new ArrayList<>();
    private RecyclerListView listView;
    private Adapter adapter;
    private TextView emptyView;

    @Override
    public boolean onFragmentCreate() {
        getNotificationCenter().addObserver(this, NotificationCenter.dialogsNeedReload);
        getNotificationCenter().addObserver(this, NotificationCenter.updateInterfaces);
        reload();
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        getNotificationCenter().removeObserver(this, NotificationCenter.dialogsNeedReload);
        getNotificationCenter().removeObserver(this, NotificationCenter.updateInterfaces);
        KatChatLock.onClosed(this);
        super.onFragmentDestroy();
    }

    private void reload() {
        dialogs.clear();
        dialogs.addAll(KatChatLock.hiddenDialogs(currentAccount));
        if (adapter != null) adapter.notifyDataSetChanged();
        if (emptyView != null) emptyView.setVisibility(dialogs.isEmpty() ? View.VISIBLE : View.GONE);
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.dialogsNeedReload) {
            reload();
        } else if (id == NotificationCenter.updateInterfaces && listView != null) {
            final int mask = args.length > 0 && args[0] instanceof Integer ? (Integer) args[0] : 0;
            for (int i = 0; i < listView.getChildCount(); i++) {
                final View child = listView.getChildAt(i);
                if (child instanceof DialogCell) ((DialogCell) child).update(mask);
            }
        }
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(LocaleController.getString(R.string.KatHiddenChats));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) finishFragment();
            }
        });

        final FrameLayout frame = new FrameLayout(context);
        frame.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
        fragmentView = frame;

        listView = new RecyclerListView(context);
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        listView.setVerticalScrollBarEnabled(false);
        listView.setAdapter(adapter = new Adapter(context));
        listView.setOnItemClickListener((view, position) -> {
            if (position < 0 || position >= dialogs.size()) return;
            open(dialogs.get(position).id);
        });
        listView.setOnItemLongClickListener((view, position) -> {
            if (position < 0 || position >= dialogs.size()) return false;
            final long id = dialogs.get(position).id;
            ItemOptions.makeOptions(this, view)
                .add(R.drawable.msg_unarchive, LocaleController.getString(R.string.KatChatUnhide), () -> {
                    KatChatLock.setHidden(currentAccount, id, false);
                    BulletinFactory.of(this).createSimpleBulletin(R.raw.passcode_lock_close, LocaleController.getString(R.string.KatChatShown)).show();
                })
                .add(R.drawable.msg_permissions, LocaleController.getString(R.string.KatChatLockUnlockChat), () ->
                    KatChatLock.askUnlock(this, currentAccount, new long[]{id}, () ->
                        BulletinFactory.of(this).createSimpleBulletin(R.raw.passcode_lock_close, LocaleController.getString(R.string.KatChatLockUnlocked)).show()))
                .show();
            return true;
        });
        frame.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        emptyView = new TextView(context);
        emptyView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        emptyView.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(dp(32), 0, dp(32), 0);
        emptyView.setText(LocaleController.getString(R.string.KatHiddenChatsEmpty));
        emptyView.setVisibility(dialogs.isEmpty() ? View.VISIBLE : View.GONE);
        frame.addView(emptyView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        // (locked again meanwhile, as after a while out of the app: the list closes, the code is asked again to see it)
        if (!KatChatLock.isUnlocked()) {
            finishFragment(false);
            return;
        }
        KatChatLock.onOpened();
        reload();
    }

    private void open(long dialogId) {
        final Bundle args = new Bundle();
        if (DialogObject.isEncryptedDialog(dialogId)) {
            args.putInt("enc_id", DialogObject.getEncryptedChatId(dialogId));
        } else if (DialogObject.isUserDialog(dialogId)) {
            args.putLong("user_id", dialogId);
        } else {
            args.putLong("chat_id", -dialogId);
        }
        if (MessagesController.getInstance(currentAccount).checkCanOpenChat(args, this)) {
            presentFragment(new ChatActivity(args));
        }
    }

    private class Adapter extends RecyclerListView.SelectionAdapter {
        private final Context context;

        Adapter(Context context) {
            this.context = context;
        }

        @Override
        public int getItemCount() {
            return dialogs.size();
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return true;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            final DialogCell cell = new DialogCell(null, context, false, false, currentAccount, getResourceProvider());
            cell.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(cell);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            final DialogCell cell = (DialogCell) holder.itemView;
            cell.useSeparator = position != dialogs.size() - 1;
            cell.setDialog(dialogs.get(position), DialogsActivity.DIALOGS_TYPE_DEFAULT, 0);
        }
    }
}
