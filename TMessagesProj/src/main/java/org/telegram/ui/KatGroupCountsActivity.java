package org.telegram.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.View;

import org.telegram.messenger.KatRoleBadges;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

/**
 * A group's edit screen > Message counts: who may see and share the counts KatPeerInfoView shows, and the group's top (KatTopSheet). Kept by @HeyKatAI, so it
 * is the same for everyone (KatRoleBadges.setCountRules). It never limits the staff, nor one's own count.
 */
public class KatGroupCountsActivity extends UniversalFragment {

    private static final int ID_SEE = 10, ID_SHARE = 20, ID_OWN = 30, ID_TOP_SEE = 40, ID_TOP_SEND = 50;   // (+ KatRoleBadges.COUNTS_ALL…)
    private static final int[] NAMES = {R.string.KatCountsAll, R.string.KatCountsFree, R.string.KatProBadgeStaff};

    private long chatId;
    private final KatRoleBadges.Listener listener = id -> {
        if (id == this.chatId && listView != null) {
            listView.adapter.update(true);
        }
    };

    public KatGroupCountsActivity(long chatId) {
        this.chatId = chatId;
    }

    @Override
    public boolean onFragmentCreate() {
        KatRoleBadges.addListener(listener);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        KatRoleBadges.removeListener(listener);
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
        return getString(R.string.KatGroupCounts);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final int sees = KatRoleBadges.whoSeesCounts(currentAccount, chatId);
        final int shares = KatRoleBadges.whoSharesCounts(currentAccount, chatId);
        items.add(UItem.asHeader(getString(R.string.KatCountsSee)));
        for (int i = 0; i < NAMES.length; i++) {
            items.add(UItem.asRadio(ID_SEE + i, getString(NAMES[i])).setChecked(sees == i));
        }
        items.add(UItem.asShadow(getString(R.string.KatCountsSeeInfo)));
        items.add(UItem.asHeader(getString(R.string.KatCountsShare)));
        for (int i = 0; i < NAMES.length; i++) {
            items.add(UItem.asRadio(ID_SHARE + i, getString(NAMES[i])).setChecked(shares == i));
        }
        items.add(UItem.asShadow(getString(R.string.KatCountsShareInfo)));
        items.add(UItem.asCheck(ID_OWN, getString(R.string.KatCountsOwn)).setChecked(KatRoleBadges.isOwnCountShared(currentAccount, chatId)));
        items.add(UItem.asShadow(getString(R.string.KatCountsOwnInfo)));
        final int seesTop = KatRoleBadges.whoSeesTop(currentAccount, chatId);
        final int sendsTop = KatRoleBadges.whoSendsTop(currentAccount, chatId);
        items.add(UItem.asHeader(getString(R.string.KatTopSee)));
        for (int i = 0; i < NAMES.length; i++) {
            items.add(UItem.asRadio(ID_TOP_SEE + i, getString(NAMES[i])).setChecked(seesTop == i));
        }
        items.add(UItem.asShadow(getString(R.string.KatTopSeeInfo)));
        items.add(UItem.asHeader(getString(R.string.KatTopSend)));
        for (int i = 0; i < NAMES.length; i++) {
            items.add(UItem.asRadio(ID_TOP_SEND + i, getString(NAMES[i])).setChecked(sendsTop == i));
        }
        items.add(UItem.asShadow(getString(R.string.KatTopSendInfo)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final TLRPC.Chat chat = getMessagesController().getChat(chatId);
        if (item.id >= ID_TOP_SEE && item.id < ID_TOP_SEND + NAMES.length) {
            final boolean send = item.id >= ID_TOP_SEND;
            KatRoleBadges.setTopRules(currentAccount, chat, send ? KatRoleBadges.whoSeesTop(currentAccount, chatId) : item.id - ID_TOP_SEE, send ? item.id - ID_TOP_SEND : KatRoleBadges.whoSendsTop(currentAccount, chatId));
            listView.adapter.update(true);
            return;
        }
        int sees = KatRoleBadges.whoSeesCounts(currentAccount, chatId);
        int shares = KatRoleBadges.whoSharesCounts(currentAccount, chatId);
        boolean own = KatRoleBadges.isOwnCountShared(currentAccount, chatId);
        if (item.id >= ID_SEE && item.id < ID_SEE + NAMES.length) {
            sees = item.id - ID_SEE;
        } else if (item.id >= ID_SHARE && item.id < ID_SHARE + NAMES.length) {
            shares = item.id - ID_SHARE;
        } else if (item.id == ID_OWN) {
            own = !own;
        } else {
            return;
        }
        KatRoleBadges.setCountRules(currentAccount, chat, sees, shares, own);
        listView.adapter.update(true);
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
