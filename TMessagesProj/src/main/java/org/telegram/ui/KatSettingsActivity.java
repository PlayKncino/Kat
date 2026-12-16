package org.telegram.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.View;

import org.telegram.messenger.KatConfig;
import org.telegram.messenger.KatDefaultChats;
import org.telegram.messenger.R;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

/** Settings > Kat Settings: everything that is Kat's own and not Telegram's. */
public class KatSettingsActivity extends UniversalFragment {

    private static final int ID_SAVED_MESSAGES = 1;
    private static final int ID_BOT = 2;
    private static final int ID_BOT_BUTTON = 3;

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
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_BOT_BUTTON) {
            KatConfig.setBotButtonInChats(!KatConfig.isBotButtonInChats()); // the chats read it when shown again
            listView.adapter.update(true);
            return;
        }
        if (item.id == ID_SAVED_MESSAGES) {
            KatConfig.setSavedMessagesOnTop(!KatConfig.isSavedMessagesOnTop());
        } else if (item.id == ID_BOT) {
            KatConfig.setBotOnTop(!KatConfig.isBotOnTop());
        } else {
            return;
        }
        KatDefaultChats.refreshAll();
        listView.adapter.update(true);
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
