package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.replaceTags;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.KatDefaultChats;
import org.telegram.messenger.KatRoleBadges;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.CheckBoxCell;

import java.util.ArrayList;

/**
 * Kat: Ban, Kick, Mute and Warn in the menu of a group's message, for its staff: after a confirmation they send
 * @HeyKatAI's command in reply to the message. What each one may do is told by the bot (KatRoleBadges), which also
 * checks it again when it gets the command.
 */
public class KatModActions {

    public static final String BAN = "ban", KICK = "kick", MUTE = "mute", WARN = "warn";
    private static final String DELETE = "del";

    public interface Delegate {
        /** @param command the text to send in reply to the message */
        void onAction(String command, boolean deleteMessage);
    }

    /** Whether the user can't delete the message, but the bot's /del does it for them. */
    public static boolean canDeleteWithBot(int account, TLGen_Chat chat, MessageObject message) {
        return chat != null && message != null && message.messageOwner != null && message.getId() > 0
            && (message.messageOwner.action == null || message.messageOwner.action instanceof TLGen_MessageAction_messageActionEmpty)
            && !ChatObject.isChannelAndNotMegaGroup(chat) && !ChatObject.isMonoForum(chat) && ChatObject.canSendPlain(chat)
            && KatRoleBadges.hasBot(account, chat) && KatRoleBadges.canSanction(account, chat.id, DELETE);
    }

    /** Asks before deleting it with the bot; an album goes whole. */
    public static AlertDialog createDeletion(Context context, TLGen_Chat chat, MessageObject message, MessageObject.GroupedMessages group, Theme.ResourcesProvider resourcesProvider, Utilities.Callback<String> send) {
        final ArrayList<Integer> ids = new ArrayList<>();
        if (group != null && ChatObject.isChannel(chat)) {   // (in small groups the bot knows the messages by other ids)
            for (MessageObject other : group.messages) {
                ids.add(other.getId());
            }
        }
        final boolean album = ids.size() > 1;
        return new AlertDialog.Builder(context, resourcesProvider)
            .setTitle(getString(R.string.KatModDelete))
            .setMessage(album ? formatString(R.string.KatModDeleteAlbumInfo, String.valueOf(ids.size())) : getString(R.string.KatModDeleteInfo))
            .setPositiveButton(getString(R.string.Delete), (dialog, which) -> send.run("/" + DELETE + "@" + KatDefaultChats.BOT_USERNAME + (album ? " " + TextUtils.join(",", ids) : "")))
            .setNegativeButton(getString(R.string.Cancel), null)
            .create();
    }

    /** The actions this user may take on the author of a message, in the order they are shown. */
    public static ArrayList<String> actionsFor(int account, TLGen_Chat chat, TLGen_ChatFull info, MessageObject message) {
        final ArrayList<String> actions = new ArrayList<>();
        if (chat == null || message == null || message.messageOwner == null || message.isOut() || message.getId() <= 0
            || message.messageOwner.action != null && !(message.messageOwner.action instanceof TLGen_MessageAction_messageActionEmpty)
            || ChatObject.isChannelAndNotMegaGroup(chat) || ChatObject.isMonoForum(chat) || !ChatObject.canSendPlain(chat)
            || !KatRoleBadges.hasBot(account, chat)) {
            return actions;
        }
        final long author = message.getFromChatId();
        if (author == 0 || author == -chat.id || author == UserConfig.getInstance(account).getClientUserId() || author == KatDefaultChats.BOT_ID
            || info != null && info.linked_chat_id != 0 && author == -info.linked_chat_id) {
            return actions;
        }
        if (author > 0) {
            if (isAdmin(account, chat, info, author)) {
                return actions;
            }
            final boolean admin = chat.creator || chat.admin_rights != null;
            if (!admin && KatRoleBadges.knownRole(account, chat.id, author) == KatRoleBadges.MOD) {
                return actions;   // (a moderator can't act on another one)
            }
        }
        for (String action : new String[] { BAN, KICK, MUTE, WARN }) {
            // (the bot can only ban those who write as a channel)
            if ((author > 0 || BAN.equals(action)) && (ChatObject.canUserDoAdminAction(chat, ChatObject.ACTION_BLOCK_USERS) || KatRoleBadges.canSanction(account, chat.id, action))) {
                actions.add(action);
            }
        }
        return actions;
    }

    private static boolean canDelete(int account, TLGen_Chat chat) {
        return ChatObject.canUserDoAdminAction(chat, ChatObject.ACTION_DELETE_MESSAGES) || KatRoleBadges.canSanction(account, chat.id, DELETE);
    }

    private static boolean isAdmin(int account, TLGen_Chat chat, TLGen_ChatFull info, long userId) {
        if (MessagesController.getInstance(account).getAdminInChannel(userId, chat.id) != null) {
            return true;
        }
        if (info != null && info.participants != null && !ChatObject.isChannel(chat)) {
            for (TLRPC.ChatParticipant participant : info.participants.participants) {
                if (participant.user_id == userId) {
                    return participant instanceof TLRPC.TL_chatParticipantAdmin || participant instanceof TLRPC.TL_chatParticipantCreator;
                }
            }
        }
        return false;
    }

    /** The actions side by side: an icon with its name below. */
    public static LinearLayout createRow(Context context, ArrayList<String> actions, Theme.ResourcesProvider resourcesProvider, Utilities.Callback<String> onClick) {
        final LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setMinimumWidth(dp(200));
        row.setPadding(dp(4), dp(4), dp(4), dp(4));
        for (String action : actions) {
            final LinearLayout button = new LinearLayout(context);
            button.setOrientation(LinearLayout.VERTICAL);
            button.setGravity(Gravity.CENTER);
            button.setBackground(Theme.createRadSelectorDrawable(Theme.getColor(Theme.key_dialogButtonSelector, resourcesProvider), 8, 8));
            button.setContentDescription(nameOf(action));

            final ImageView icon = new ImageView(context);
            icon.setScaleType(ImageView.ScaleType.CENTER);
            icon.setImageResource(iconOf(action));
            icon.setColorFilter(new android.graphics.PorterDuffColorFilter(Theme.getColor(Theme.key_actionBarDefaultSubmenuItemIcon, resourcesProvider), android.graphics.PorterDuff.Mode.SRC_IN));
            button.addView(icon, LayoutHelper.createLinear(24, 24, Gravity.CENTER_HORIZONTAL));

            final TextView name = new TextView(context);
            name.setText(nameOf(action));
            name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            name.setTextColor(Theme.getColor(Theme.key_actionBarDefaultSubmenuItem, resourcesProvider));
            name.setGravity(Gravity.CENTER);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            button.addView(name, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 3, 0, 0));

            button.setOnClickListener(v -> onClick.run(action));
            row.addView(button, LayoutHelper.createLinear(0, 54, 1f));
        }
        return row;
    }

    private static final int REASON_MAX = 200;
    private static final String DEFAULT_TIME = "", FOREVER = "perm", OTHER_TIME = "?";

    /** The times offered, as the bot reads them. The first one: what the group set in the bot's settings. */
    private static String[] timesOf(String action) {
        switch (action) {
            case BAN: return new String[] { DEFAULT_TIME, "1d", "7d", "30d", FOREVER, OTHER_TIME };
            case MUTE: return new String[] { DEFAULT_TIME, "10m", "1h", "1d", "7d", FOREVER, OTHER_TIME };
            default: return new String[0];
        }
    }

    private static String nameOfTime(String time) {
        switch (time) {
            case DEFAULT_TIME: return getString(R.string.KatModTimeDefault);
            case FOREVER: return getString(R.string.KatModTimeForever);
            case OTHER_TIME: return getString(R.string.KatModTimeOther);
            case "10m": return LocaleController.formatPluralString("Minutes", 10);
            case "1h": return LocaleController.formatPluralString("Hours", 1);
            case "1d": return LocaleController.formatPluralString("Days", 1);
            case "7d": return LocaleController.formatPluralString("Days", 7);
            default: return LocaleController.formatPluralString("Days", 30);
        }
    }

    /** "7d", "1h30m"…, or null if the bot wouldn't understand it. */
    private static String parseTime(CharSequence typed) {
        final String time = typed.toString().toLowerCase(java.util.Locale.US).replaceAll("\\s+", "");
        return time.matches("(?:\\d{1,4}[mhdw]){1,4}") && time.matches(".*[1-9].*") ? time : null;
    }

    /** The reason, in one line; the bot isn't let to take its first word for a time or a person. */
    private static String reasonOf(CharSequence typed) {
        final String reason = typed.toString().trim().replaceAll("\\s+", " ");
        return reason.isEmpty() ? "" : reason.matches("(?is)(?:[\\d@+-]|perm\\b).*") ? " - " + reason : " " + reason;
    }

    private static TextView label(Context context, int text, Theme.ResourcesProvider resourcesProvider) {
        final TextView label = new TextView(context);
        label.setText(getString(text));
        label.setTypeface(org.telegram.messenger.AndroidUtilities.bold());
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        label.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader, resourcesProvider));
        return label;
    }

    private static EditTextBoldCursor field(Context context, String hint, int max, Theme.ResourcesProvider resourcesProvider) {
        final EditTextBoldCursor field = new EditTextBoldCursor(context);
        field.setBackground(null);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        field.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, resourcesProvider));
        field.setHint(hint);
        field.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, resourcesProvider));
        field.setHandlesColor(Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, resourcesProvider));
        field.setLineColors(Theme.getColor(Theme.key_windowBackgroundWhiteInputField, resourcesProvider), Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, resourcesProvider), Theme.getColor(Theme.key_text_RedRegular, resourcesProvider));
        field.setFilters(new android.text.InputFilter[] { new android.text.InputFilter.LengthFilter(max) });
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setPadding(0, dp(6), 0, dp(8));
        return field;
    }

    /** Puts its children one after another, in as many lines as they need. */
    private static class ChipsLayout extends android.view.ViewGroup {
        private static final int GAP = 6;

        ChipsLayout(Context context) {
            super(context);
        }

        private int place(int width, boolean layout) {
            final boolean rtl = LocaleController.isRTL;
            int x = 0, y = 0, line = 0;
            for (int i = 0; i < getChildCount(); i++) {
                final android.view.View child = getChildAt(i);
                final int w = child.getMeasuredWidth();
                if (x > 0 && x + w > width) {
                    x = 0;
                    y += line + dp(GAP);
                }
                line = child.getMeasuredHeight();
                if (layout) {
                    final int left = rtl ? width - x - w : x;
                    child.layout(left, y, left + w, y + line);
                }
                x += w + dp(GAP);
            }
            return y + line;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            final int width = MeasureSpec.getSize(widthMeasureSpec);
            for (int i = 0; i < getChildCount(); i++) {
                getChildAt(i).measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(dp(32), MeasureSpec.EXACTLY));
            }
            setMeasuredDimension(width, place(width, false));
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            place(r - l, true);
        }
    }

    /** Asks before doing it: for how long (a ban or a mute), why, and whether to delete the message too (for those who may). */
    public static AlertDialog createConfirmation(Context context, int account, TLGen_Chat chat, MessageObject message, String action, Theme.ResourcesProvider resourcesProvider, Delegate delegate) {
        final String name = DialogObject.getName(account, message.getFromChatId());
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(nameOf(action));
        builder.setMessage(replaceTags(formatString(questionOf(action), name.replace("**", ""))));

        final LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        final String[] times = timesOf(action);
        final String[] time = { DEFAULT_TIME };
        final TextView[] chips = new TextView[times.length];
        final EditTextBoldCursor other = field(context, "30m, 2h, 7d, 1w", 16, resourcesProvider);
        if (times.length > 0 && message.getFromChatId() > 0) {   // (a channel is banned for good)
            layout.addView(label(context, R.string.KatModTime, resourcesProvider), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 8, 24, 8));
            final ChipsLayout row = new ChipsLayout(context);
            final int color = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider), textColor = Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider);
            final Runnable paint = () -> {
                for (int i = 0; i < chips.length; i++) {
                    final boolean chosen = times[i].equals(time[0]);
                    chips[i].setTextColor(chosen ? Theme.getColor(Theme.key_featuredStickers_buttonText, resourcesProvider) : textColor);
                    chips[i].setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(16), chosen ? color : Theme.multAlpha(textColor, 0.06f), Theme.multAlpha(textColor, 0.12f)));
                    chips[i].setSelected(chosen);
                }
                other.setVisibility(OTHER_TIME.equals(time[0]) ? android.view.View.VISIBLE : android.view.View.GONE);
            };
            for (int i = 0; i < times.length; i++) {
                final String value = times[i];
                chips[i] = new TextView(context);
                chips[i].setText(nameOfTime(value));
                chips[i].setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                chips[i].setSingleLine(true);
                chips[i].setGravity(Gravity.CENTER);
                chips[i].setPadding(dp(13), 0, dp(13), 0);
                chips[i].setOnClickListener(v -> {
                    time[0] = value;
                    paint.run();
                    if (OTHER_TIME.equals(value)) {
                        other.requestFocus();
                        org.telegram.messenger.AndroidUtilities.showKeyboard(other);
                    }
                });
                row.addView(chips[i]);
            }
            layout.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 0, 24, 4));
            other.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            other.setTextDirection(android.view.View.TEXT_DIRECTION_LTR);
            layout.addView(other, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 0, 24, 4));
            paint.run();
        }
        final EditTextBoldCursor reason = field(context, getString(R.string.KatModReason), REASON_MAX, resourcesProvider);
        reason.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | android.text.InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        layout.addView(reason, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 4, 24, 8));

        final CheckBoxCell[] box = new CheckBoxCell[1];
        if (canDelete(account, chat)) {
            box[0] = new CheckBoxCell(context, 1, resourcesProvider);
            box[0].setBackground(Theme.getSelectorDrawable(false));
            box[0].setText(getString(R.string.KatModDeleteToo), "", false, false);
            box[0].setPadding(LocaleController.isRTL ? dp(16) : dp(8), 0, LocaleController.isRTL ? dp(8) : dp(16), 0);
            box[0].setOnClickListener(v -> box[0].setChecked(!box[0].isChecked(), true));
            layout.addView(box[0], LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }
        builder.setView(layout);
        builder.setPositiveButton(nameOf(action), (dialog, which) -> {
            final String typed = OTHER_TIME.equals(time[0]) ? parseTime(other.getText()) : time[0];
            if (typed == null) {
                org.telegram.messenger.AndroidUtilities.shakeViewSpring(other, 4);
                other.requestFocus();
                return;
            }
            org.telegram.messenger.AndroidUtilities.hideKeyboard(reason);
            dialog.dismiss();
            final boolean delete = box[0] != null && box[0].isChecked();
            // (/dban, /dkick… delete the message too; with the bot's name, so that no other bot of the group obeys it)
            delegate.onAction("/" + (delete ? "d" : "") + action + "@" + KatDefaultChats.BOT_USERNAME + (typed.isEmpty() ? "" : " " + typed) + reasonOf(reason.getText()), delete);
        });
        builder.setNegativeButton(getString(R.string.Cancel), (dialog, which) -> {
            org.telegram.messenger.AndroidUtilities.hideKeyboard(reason);
            dialog.dismiss();
        });
        final AlertDialog dialog = builder.create();
        dialog.setDismissDialogByButtons(false);
        return dialog;
    }

    private static int iconOf(String action) {
        switch (action) {
            case BAN: return R.drawable.msg_block2;
            case KICK: return R.drawable.msg_user_remove;
            case MUTE: return R.drawable.msg_voice_muted;
            default: return R.drawable.kat_mod_warn;
        }
    }

    private static String nameOf(String action) {
        switch (action) {
            case BAN: return getString(R.string.KatModBan);
            case KICK: return getString(R.string.KatModKick);
            case MUTE: return getString(R.string.KatModMute);
            default: return getString(R.string.KatModWarn);
        }
    }

    private static int questionOf(String action) {
        switch (action) {
            case BAN: return R.string.KatModBanInfo;
            case KICK: return R.string.KatModKickInfo;
            case MUTE: return R.string.KatModMuteInfo;
            default: return R.string.KatModWarnInfo;
        }
    }
}
