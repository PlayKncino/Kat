package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.UserCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.LaunchActivity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;

/**
 * Kat: the "Mention" item of the text formatting menu. The selected text becomes a mention of a person,
 * chosen by typing their ID or by picking them from the suggestions (the members of the group, the person
 * of the private chat and the contacts that match what is typed).
 */
public class KatMentionDialog {

    public interface Callback {
        /** {@code known} is true when the app knows the person, so the mention can be a real one. */
        void run(long userId, boolean known);
    }

    private static final int MAX_SUGGESTIONS = 8;

    public static void show(Context context, Theme.ResourcesProvider resourcesProvider, Callback callback) {
        final int account = UserConfig.selectedAccount;
        final MessagesController controller = MessagesController.getInstance(account);
        TLGen_Chat chat = null;
        TLGen_ChatFull chatInfo = null;
        TLGen_User peerUser = null;
        final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
        if (fragment instanceof ChatActivity) {
            chat = ((ChatActivity) fragment).getCurrentChat();
            chatInfo = ((ChatActivity) fragment).getCurrentChatInfo();
            peerUser = ((ChatActivity) fragment).getCurrentUser();
        }
        final TLGen_Chat currentChat = chat;
        final TLGen_ChatFull currentInfo = chatInfo;
        final TLGen_User currentUser = peerUser;

        final AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(getString(R.string.KatMention));

        final LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);

        final EditTextBoldCursor editText = new EditTextBoldCursor(context);
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        ThemeBind.textColor(editText, Theme.key_dialogTextBlack, resourcesProvider);
        editText.setHintText(getString(currentChat != null ? R.string.KatMentionHintGroup : R.string.KatMentionHint));
        ThemeBind.editHeaderHintColor(editText, Theme.key_windowBackgroundWhiteBlueHeader, resourcesProvider);
        editText.setSingleLine(true);
        editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editText.setTransformHintToHeader(true);
        ThemeBind.lineColors(editText, Theme.key_windowBackgroundWhiteInputField, Theme.key_windowBackgroundWhiteInputFieldActivated, Theme.key_text_RedRegular, resourcesProvider);
        editText.setBackgroundDrawable(null);
        editText.setPadding(0, 0, 0, 0);
        ThemeBind.editHandlesColor(editText, Theme.key_chat_TextSelectionCursor, resourcesProvider);
        // (like the box of Create link: the hint goes up over the text, so it needs room above)
        final FrameLayout editBox = new FrameLayout(context);
        editBox.addView(editText, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 64, Gravity.CENTER_VERTICAL, 24, 0, 24, 0));
        layout.addView(editBox, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 64));

        final LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        final ScrollView scrollView = new ScrollView(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(Math.min(dp(58 * 4.5f), Math.max(dp(1), AndroidUtilities.displaySize.y / 3)), MeasureSpec.AT_MOST));
            }
        };
        scrollView.addView(list);
        layout.addView(scrollView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));

        builder.setView(layout);
        builder.setNegativeButton(getString(R.string.Cancel), null);
        builder.setPositiveButton(getString(R.string.OK), null);
        final AlertDialog dialog = builder.create();

        final LinkedHashMap<Long, TLGen_User> remote = new LinkedHashMap<>();
        final int[] reqId = {0};
        final Runnable[] search = {null};

        final Runnable[] render = new Runnable[1];
        render[0] = () -> {
            final String query = editText.getText().toString().trim();
            final String q = query.toLowerCase(Locale.ROOT);
            final LinkedHashMap<Long, TLGen_User> found = new LinkedHashMap<>();
            if (currentUser != null && matches(currentUser, q)) {
                found.put(currentUser.id, currentUser);
            }
            if (currentInfo != null && currentInfo.participants != null && currentInfo.participants.participants != null) {
                for (TLRPC.ChatParticipant p : currentInfo.participants.participants) {
                    final TLGen_User u = controller.getUser(p.user_id);
                    if (u != null && matches(u, q)) {
                        found.put(u.id, u);
                    }
                }
            }
            for (TLGen_User u : remote.values()) {
                if (matches(u, q)) {
                    found.put(u.id, u);
                }
            }
            if (q.length() > 0) {
                for (TLGen_Contact c : ContactsController.getInstance(account).contacts) {
                    if (found.size() >= MAX_SUGGESTIONS * 2) {
                        break;
                    }
                    final TLGen_User u = controller.getUser(c.user_id);
                    if (u != null && matches(u, q)) {
                        found.put(u.id, u);
                    }
                }
            }
            list.removeAllViews();
            final long typedId = parseId(query);
            if (typedId != 0 && !found.containsKey(typedId)) {
                final TLGen_User u = controller.getUser(typedId);
                if (u != null) {
                    found.put(u.id, u);
                } else {
                    final UserCell cell = new UserCell(context, 6, 0, false, false, resourcesProvider);
                    final TLGen_User placeholder = new TLGen_User_user();
                    placeholder.id = typedId;
                    placeholder.first_name = String.valueOf(typedId);
                    cell.setData(placeholder, getString(R.string.KatMentionUseId), String.valueOf(typedId), 0, false);
                    cell.setBackground(Theme.getSelectorDrawable(false));
                    cell.setOnClickListener(v -> {
                        dialog.dismiss();
                        callback.run(typedId, false);
                    });
                    list.addView(cell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 58));
                }
            }
            int count = 0;
            for (TLGen_User u : found.values()) {
                if (count++ >= MAX_SUGGESTIONS) {
                    break;
                }
                final UserCell cell = new UserCell(context, 6, 0, false, false, resourcesProvider);
                final String username = UserObject.getPublicUsername(u);
                cell.setData(u, UserObject.getUserName(u), username != null ? "@" + username + " · " + u.id : String.valueOf(u.id), 0, false);
                cell.setBackground(Theme.getSelectorDrawable(false));
                cell.setOnClickListener(v -> {
                    dialog.dismiss();
                    callback.run(u.id, true);
                });
                list.addView(cell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 58));
            }
            scrollView.setVisibility(list.getChildCount() > 0 ? View.VISIBLE : View.GONE);
        };

        // in supergroups the members are not all known: they are asked for, by what is typed
        final boolean askMembers = ChatObject.isChannel(currentChat) && currentChat.megagroup;
        final Runnable loadMembers = () -> {
            if (!askMembers) {
                return;
            }
            if (reqId[0] != 0) {
                ConnectionsManager.getInstance(account).cancelRequest(reqId[0], true);
            }
            final String query = editText.getText().toString().trim();
            final TLMethod_channels_getParticipants req = new TLMethod_channels_getParticipants();
            req.channel = controller.getInputChannel(currentChat.id);
            req.filter = query.isEmpty() ? new TLGen_ChannelParticipantsFilter_channelParticipantsRecent() : new TLGen_ChannelParticipantsFilter_channelParticipantsSearch();
            req.filter.q = query;
            req.offset = 0;
            req.limit = 20;
            reqId[0] = ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                reqId[0] = 0;
                if (response instanceof TLGen_channels_ChannelParticipants_channelParticipants) {
                    final TLGen_channels_ChannelParticipants_channelParticipants res = (TLGen_channels_ChannelParticipants_channelParticipants) response;
                    controller.putUsers(res.users, false);
                    controller.putChats(res.chats, false);
                    remote.clear();
                    for (TLRPC.ChannelParticipant p : res.participants) {
                        if (p.peer instanceof TLGen_Peer_peerUser) {
                            final TLGen_User u = controller.getUser(MessageObject.getPeerId(p.peer));
                            if (u != null && !UserObject.isDeleted(u)) {
                                remote.put(u.id, u);
                            }
                        }
                    }
                    if (dialog.isShowing()) {
                        render[0].run();
                    }
                }
            }));
        };

        editText.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                render[0].run();
                if (search[0] != null) {
                    AndroidUtilities.cancelRunOnUIThread(search[0]);
                }
                search[0] = loadMembers;
                AndroidUtilities.runOnUIThread(loadMembers, 350);
            }
        });

        dialog.setOnShowListener(d -> {
            editText.requestFocus();
            AndroidUtilities.showKeyboard(editText);
            // OK uses the ID that was typed, or the only suggestion left
            final View ok = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
            if (ok != null) {
                ok.setOnClickListener(v -> {
                    final long id = parseId(editText.getText().toString().trim());
                    if (id != 0) {
                        dialog.dismiss();
                        callback.run(id, controller.getUser(id) != null);
                    } else if (list.getChildCount() == 1) {
                        list.getChildAt(0).performClick();
                    } else {
                        AndroidUtilities.shakeViewSpring(editText, -6);
                    }
                });
            }
        });
        dialog.setOnDismissListener(d -> {
            if (search[0] != null) {
                AndroidUtilities.cancelRunOnUIThread(search[0]);
            }
            if (reqId[0] != 0) {
                ConnectionsManager.getInstance(account).cancelRequest(reqId[0], true);
            }
        });
        render[0].run();
        loadMembers.run();
        dialog.show();
    }

    private static boolean matches(TLGen_User u, String q) {
        if (u == null || UserObject.isDeleted(u)) {
            return false;
        }
        if (q.isEmpty()) {
            return true;
        }
        if (q.startsWith("@")) {
            q = q.substring(1);
        }
        if (String.valueOf(u.id).startsWith(q)) {
            return true;
        }
        final String name = UserObject.getUserName(u).toLowerCase(Locale.ROOT);
        if (name.contains(q)) {
            return true;
        }
        final String username = UserObject.getPublicUsername(u);
        return username != null && username.toLowerCase(Locale.ROOT).startsWith(q);
    }

    /** The ID typed, or 0 when what is typed is not one. */
    static long parseId(String text) {
        if (TextUtils.isEmpty(text) || !text.matches("\\d{1,19}")) {
            return 0;
        }
        try {
            final long id = Long.parseLong(text);
            return id > 0 ? id : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
