package org.telegram.ui.Components;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.KatDefaultChats;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.ChatRightsEditActivity;

/**
 * The row of a group's edit screen that opens the Kat bot's settings for that group. When the bot is not in the group,
 * or is not an administrator there, it suggests adding or promoting it, with Telegram's own administrator screen.
 */
public class KatGroupBotCell extends TextCell {

    private static final int STATE_UNKNOWN = 0;
    private static final int STATE_ABSENT = 1;
    private static final int STATE_MEMBER = 2;
    private static final int STATE_ADMIN = 3;

    private final BaseFragment fragment;
    private final int account;
    private long chatId;
    private int state = STATE_UNKNOWN;
    private int lastCheck;
    private boolean openWhenChecked;

    public KatGroupBotCell(Context context, BaseFragment fragment, long chatId) {
        super(context);
        this.fragment = fragment;
        this.account = fragment.getCurrentAccount();
        this.chatId = chatId;
        heightDp = 56;
        setTextAndIcon(getString(R.string.KatBotSettings), R.drawable.kat_bot, false);
        setOnClickListener(v -> {
            if (state == STATE_UNKNOWN) {
                openWhenChecked = true;
                check();
            } else {
                open();
            }
        });
    }

    public static boolean isAvailable(TLGen_Chat chat) {
        return ChatObject.hasAdminRights(chat) && !ChatObject.isChannelAndNotMegaGroup(chat) && !ChatObject.isCommunity(chat);
    }

    /** The group gets a new id when it becomes a supergroup, which can happen with the screen open. */
    public void setChatId(long newChatId) {
        if (chatId != newChatId) {
            chatId = newChatId;
            check();
        }
    }

    /** Asks whether the bot is in the group; the row keeps what it knew meanwhile. */
    public void check() {
        final int check = ++lastCheck;
        final TLGen_Chat chat = getChat();
        if (!isAvailable(chat)) {
            return;
        }
        if (!ChatObject.isChannel(chat)) {
            setInfo(MessagesController.getInstance(account).getChatFull(chatId));
            return;
        }
        KatDefaultChats.withBot(account, bot -> {
            if (check != lastCheck) {
                return;
            }
            if (bot == null) {
                setState(STATE_UNKNOWN);
                return;
            }
            final TLMethod_channels_getParticipant req = new TLMethod_channels_getParticipant();
            req.channel = MessagesController.getInputChannel(chat);
            req.participant = MessagesController.getInputPeer(bot);
            ConnectionsManager.getInstance(account).sendRequest(req, (res, err) -> AndroidUtilities.runOnUIThread(() -> {
                if (check != lastCheck) {
                    return;
                }
                if (res instanceof TLGen_channels_ChannelParticipant) {
                    setState(stateOf(((TLGen_channels_ChannelParticipant) res).participant));
                } else {
                    setState(err != null && "USER_NOT_PARTICIPANT".equals(err.text) ? STATE_ABSENT : STATE_UNKNOWN);
                }
            }));
        });
    }

    /** Basic groups: their members come with the group's info. */
    public void setInfo(TLGen_ChatFull info) {
        if (ChatObject.isChannel(getChat())) {
            return;
        }
        if (info == null || info.participants == null || info.participants instanceof TLGen_ChatParticipants_chatParticipantsForbidden) {
            setState(STATE_UNKNOWN);
            return;
        }
        int newState = STATE_ABSENT;
        for (int i = 0; i < info.participants.participants.size(); i++) {
            final TLRPC.ChatParticipant participant = info.participants.participants.get(i);
            if (participant.user_id == KatDefaultChats.BOT_ID) {
                newState = participant instanceof TLRPC.TL_chatParticipantAdmin ? STATE_ADMIN : STATE_MEMBER;
                break;
            }
        }
        setState(newState);
    }

    private static int stateOf(TLRPC.ChannelParticipant participant) {
        if (participant instanceof TLRPC.TL_channelParticipantAdmin) {
            return STATE_ADMIN;
        }
        if (participant == null || participant instanceof TLRPC.TL_channelParticipantLeft || participant.left
                || participant.banned_rights != null && participant.banned_rights.view_messages) {
            return STATE_ABSENT;
        }
        return STATE_MEMBER;
    }

    private void setState(int newState) {
        state = newState;
        if (state == STATE_ABSENT) {
            setSubtitle(getString(R.string.KatGroupBotAdd));
        } else if (state == STATE_MEMBER) {
            setSubtitle(getString(R.string.KatGroupBotPromote));
        } else {
            setSubtitle(null);
        }
        if (openWhenChecked) {
            openWhenChecked = false;
            open();
        }
    }

    private void open() {
        if (fragment.getParentActivity() == null || !fragment.isLastFragment()) {
            return;
        }
        final TLGen_Chat chat = getChat();
        if (state == STATE_ADMIN || state == STATE_UNKNOWN) { // not known (no connection): the mini app tells
            KatDefaultChats.openBotGroupSettings(account, fragment, chat);
            return;
        }
        final boolean absent = state == STATE_ABSENT;
        final boolean canPromote = ChatObject.canAddAdmins(chat);
        final AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), fragment.getResourceProvider());
        builder.setTitle(getString(R.string.KatBotSettings));
        if (canPromote) {
            builder.setMessage(getString(absent ? R.string.KatGroupBotAddText : R.string.KatGroupBotPromoteText));
            builder.setPositiveButton(getString(absent ? R.string.KatGroupBotAddButton : R.string.KatGroupBotPromoteButton), (d, w) -> promote(absent));
            builder.setNegativeButton(getString(R.string.Cancel), null);
        } else {
            builder.setMessage(getString(absent ? R.string.KatGroupBotAskAddText : R.string.KatGroupBotAskPromoteText));
            builder.setPositiveButton(getString(R.string.OK), null);
        }
        if (!absent) { // its settings already work
            builder.setNeutralButton(getString(R.string.KatGroupBotOpenAnyway), (d, w) -> KatDefaultChats.openBotGroupSettings(account, fragment, getChat()));
        }
        fragment.showDialog(builder.create());
    }

    private void promote(boolean adding) {
        KatDefaultChats.withBot(account, bot -> {
            if (bot == null || fragment.getParentActivity() == null || !fragment.isLastFragment()) {
                return;
            }
            final ChatRightsEditActivity rights = new ChatRightsEditActivity(bot.id, chatId, null, null, null, "", ChatRightsEditActivity.TYPE_ADMIN, true, adding, null);
            rights.setDelegate(new ChatRightsEditActivity.ChatRightsEditActivityDelegate() {
                @Override
                public void didSetRights(int rights, TLRPC.TL_chatAdminRights rightsAdmin, TLRPC.TL_chatBannedRights rightsBanned, String rank) {
                    check();
                }

                @Override
                public void didChangeOwner(TLGen_User user) {}
            });
            fragment.presentFragment(rights);
        });
    }

    private TLGen_Chat getChat() {
        return MessagesController.getInstance(account).getChat(chatId);
    }
}
