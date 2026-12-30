package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.graphics.PathParser;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.KatMessageCounts;
import org.telegram.messenger.KatPlan;
import org.telegram.messenger.KatRoleBadges;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.KatIdCell;

import java.util.Date;

/**
 * Kat: who someone is in a group, under their photo when it is held in a chat (AvatarPreviewer): role badge, id, data
 * center, since when they are there, groups in common and how many messages they sent, also by type, with a bar that
 * fills with the color of each type while they are counted. Everything has its place from the start, so nothing moves
 * while the data arrives.
 */
public class KatPeerInfoView extends LinearLayout {

    /** What the chat does for the panel. */
    public interface Delegate {
        /** Pictures can be sent to this chat now. */
        boolean canSend();
        /** Sends the picture to this chat, or to Saved Messages. */
        void share(Bitmap picture, boolean toSaved, boolean own, org.json.JSONObject caption);
        /** The same with the top of the group (KatTopSheet). */
        void shareTop(Bitmap picture, boolean toSaved, org.json.JSONObject caption);
        /** Opens @HeyKatAI's store, where the infinite tokens are. */
        void openStore();
    }

    private static final int[] PERIODS = {KatMessageCounts.DAY, KatMessageCounts.WEEK, KatMessageCounts.MONTH, KatMessageCounts.YEAR, KatMessageCounts.TOTAL};
    private static final int[] PERIOD_NAMES = {R.string.KatCount24h, R.string.KatCount7d, R.string.KatCount30d, R.string.KatCountYear, R.string.KatCountTotal};
    // in the order of KatMessageCounts.TEXT…
    private static final int[] KIND_NAMES = {
        R.string.KatCountText, R.string.KatCountPhotos, R.string.KatCountVideos, R.string.KatCountGifs, R.string.KatCountStickers,
        R.string.KatCountVoice, R.string.KatCountRound, R.string.KatCountMusic, R.string.KatCountFiles, R.string.KatCountOther
    };
    private static final int[] KIND_COLORS = {
        0xFF3D8BFF, 0xFF2EB872, 0xFFF2702C, 0xFF9B7BF0, 0xFFF2A60C,
        0xFFE8568F, 0xFF1FB5CC, 0xFFEB5545, 0xFF5E6AD2, 0xFF8E8E93
    };
    // Material Design Icons (Apache 2.0), 24x24. (null: the word GIF)
    private static final String[] KIND_ICONS = {
        "M20,2H4A2,2 0 0,0 2,4V22L6,18H20A2,2 0 0,0 22,16V4A2,2 0 0,0 20,2M6,9H18V11H6V9M14,14H6V12H14V14M18,8H6V6H18V8Z",
        "M8.5,13.5L11,16.5L14.5,12L19,18H5L8.5,13.5M21,19V5C21,3.89 20.1,3 19,3H5A2,2 0 0,0 3,5V19A2,2 0 0,0 5,21H19A2,2 0 0,0 21,19Z",
        "M17,10.5V7A1,1 0 0,0 16,6H4A1,1 0 0,0 3,7V17A1,1 0 0,0 4,18H16A1,1 0 0,0 17,17V13.5L21,17.5V6.5L17,10.5Z",
        null,
        "M5.5,2C3.56,2 2,3.56 2,5.5V18.5C2,20.44 3.56,22 5.5,22H16L22,16V5.5C22,3.56 20.44,2 18.5,2H5.5M5.75,4H18.25A1.75,1.75 0 0,1 20,5.75V15H18.5C16.56,15 15,16.56 15,18.5V20H5.75A1.75,1.75 0 0,1 4,18.25V5.75A1.75,1.75 0 0,1 5.75,4Z",
        "M12,2A3,3 0 0,1 15,5V11A3,3 0 0,1 12,14A3,3 0 0,1 9,11V5A3,3 0 0,1 12,2M19,11C19,14.53 16.39,17.44 13,17.93V21H11V17.93C7.61,17.44 5,14.53 5,11H7A5,5 0 0,0 12,16A5,5 0 0,0 17,11H19Z",
        "M10,16.5V7.5L16,12L10,16.5M12,2A10,10 0 0,0 2,12A10,10 0 0,0 12,22A10,10 0 0,0 22,12A10,10 0 0,0 12,2Z",
        "M12,3V13.55C11.41,13.21 10.73,13 10,13A4,4 0 0,0 6,17A4,4 0 0,0 10,21A4,4 0 0,0 14,17V7H18V3H12Z",
        "M13,9V3.5L18.5,9H13M6,2C4.89,2 4,2.89 4,4V20A2,2 0 0,0 6,22H18A2,2 0 0,0 20,20V8L14,2H6Z",
        "M16,12A2,2 0 0,1 18,10A2,2 0 0,1 20,12A2,2 0 0,1 18,14A2,2 0 0,1 16,12M10,12A2,2 0 0,1 12,10A2,2 0 0,1 14,12A2,2 0 0,1 12,14A2,2 0 0,1 10,12M4,12A2,2 0 0,1 6,10A2,2 0 0,1 8,12A2,2 0 0,1 6,14A2,2 0 0,1 4,12Z"
    };
    private static final String ICON_ID = "M5.41,21L6.12,17H2.12L2.47,15H6.47L7.53,9H3.53L3.88,7H7.88L8.59,3H10.59L9.88,7H15.88L16.59,3H18.59L17.88,7H21.88L21.53,9H17.53L16.47,15H20.47L20.12,17H16.12L15.41,21H13.41L14.12,17H8.12L7.41,21H5.41M9.53,9L8.47,15H14.47L15.53,9H9.53Z";
    private static final String ICON_DC = "M4,1H20A1,1 0 0,1 21,2V6A1,1 0 0,1 20,7H4A1,1 0 0,1 3,6V2A1,1 0 0,1 4,1M4,9H20A1,1 0 0,1 21,10V14A1,1 0 0,1 20,15H4A1,1 0 0,1 3,14V10A1,1 0 0,1 4,9M4,17H20A1,1 0 0,1 21,18V22A1,1 0 0,1 20,23H4A1,1 0 0,1 3,22V18A1,1 0 0,1 4,17M5,3V5H7V3H5M5,11V13H7V11H5M5,19V21H7V19H5Z";
    private static final String ICON_JOINED = "M19,19H5V8H19V19M16,1V3H8V1H6V3H5C3.89,3 3,3.89 3,5V19A2,2 0 0,0 5,21H19A2,2 0 0,0 21,19V5C21,3.89 20.1,3 19,3H18V1H16M17,12H12V17H17V12Z";
    private static final String ICON_GROUPS = "M16,13C15.71,13 15.38,13 15.03,13.05C16.19,13.89 17,15 17,16.5V19H23V16.5C23,14.17 18.33,13 16,13M8,13C5.67,13 1,14.17 1,16.5V19H15V16.5C15,14.17 10.33,13 8,13M8,11A3,3 0 0,0 11,8A3,3 0 0,0 8,5A3,3 0 0,0 5,8A3,3 0 0,0 8,11M16,11A3,3 0 0,0 19,8A3,3 0 0,0 16,5A3,3 0 0,0 13,8A3,3 0 0,0 16,11Z";
    private static final String ICON_MEMBER = "M12,4A4,4 0 0,1 16,8A4,4 0 0,1 12,12A4,4 0 0,1 8,8A4,4 0 0,1 12,4M12,14C16.42,14 20,15.79 20,18V20H4V18C4,15.79 7.58,14 12,14Z";
    private static final String ICON_TAG = "M5.5,7A1.5,1.5 0 0,1 4,5.5A1.5,1.5 0 0,1 5.5,4A1.5,1.5 0 0,1 7,5.5A1.5,1.5 0 0,1 5.5,7M21.41,11.58L12.41,2.58C12.05,2.22 11.55,2 11,2H4C2.89,2 2,2.89 2,4V11C2,11.55 2.22,12.05 2.59,12.41L11.58,21.41C11.95,21.77 12.45,22 13,22C13.55,22 14.05,21.77 14.41,21.41L21.41,14.41C21.78,14.05 22,13.55 22,13C22,12.44 21.77,11.94 21.41,11.58Z";
    private static final String ICON_CHART = "M22,21H2V3H4V19H6V10H10V19H12V6H16V19H18V14H22V21Z";
    private static final String ICON_PAUSE = "M14,19H18V5H14M6,19H10V5H6V19Z";
    private static final String ICON_PLAY = "M8,5.14V19.14L19,12.14L8,5.14Z";
    private static final int GRAY = 0xFF8E8E93;

    private final int account;
    private final TLGen_Chat group;
    private final TLGen_User user;   // one of the two
    private final TLGen_Chat chat;
    private final KatPeerInfoView original;   // (this one is for the picture to share: the same without buttons nor ids)
    private final Theme.ResourcesProvider resourcesProvider;
    private final KatMessageCounts counts;
    private final int textColor, accentColor;

    private final TextView[] periodValues = new TextView[PERIODS.length];
    private final View[] periodCells = new View[PERIODS.length];
    private boolean[] periodsHas;   // (KatGroupSpan: the periods the group has; null, all)
    private final TextView[] kindValues = new TextView[KatMessageCounts.KINDS];
    private final TextView byType, progress;
    private final BarView bar;
    private final LinearLayout kindsBox, askBox, confirmBox;   // (one of them is shown)
    private final TextView confirmText, confirmButton, cancelButton;
    private final ImageView pauseIcon;
    private final Drawable pauseDrawable, playDrawable;
    private final LinearLayout messages, shareBox;
    private final TextView hiddenText, sharePill, shareText, shareButton;
    private boolean confirming, sharing, asked;
    private boolean shareKinds = true;   // (the picture has the types too, when they are counted)
    private final LinearLayout shareKindsLine;
    private Delegate delegate;
    private Utilities.Callback0Return<Bitmap> photo;
    private final KatRoleBadges.Listener rolesListener = this::onRoles;
    private final Runnable rolesTimeout = () -> updateAccess(true);
    private TextView roleChip, rankChip, joinedValue, commonValue;
    private TLRPC.ChannelParticipant participant;
    private boolean notInGroup;
    private int participantRequest;   // (-1: answered)
    private final Runnable tick = this::updateCounts;

    public KatPeerInfoView(Context context, int account, TLGen_Chat group, TLGen_User user, TLGen_Chat chat, Theme.ResourcesProvider resourcesProvider, KatPeerInfoView original) {
        super(context);
        this.chat = chat;
        this.original = original;
        this.account = account;
        this.group = group;
        this.user = user;
        this.resourcesProvider = resourcesProvider;
        this.counts = KatMessageCounts.of(account, group, user != null ? user.id : -chat.id);
        textColor = Theme.getColor(Theme.key_actionBarDefaultSubmenuItem, resourcesProvider);
        accentColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader, resourcesProvider);

        setOrientation(VERTICAL);
        setPadding(dp(8 + 12), dp(8 + 12), dp(8 + 12), dp(8 + 10));

        // who
        final TextView name = text(18, true, false);
        name.setText(Emoji.replaceEmoji(user != null ? UserObject.getUserName(user) : chat.title, name.getPaint().getFontMetricsInt(), false));
        addView(name, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 2, 0, 2, 0));
        final TextView subtitle = text(13, false, true);
        final String username = user != null ? UserObject.getPublicUsername(user) : ChatObject.getPublicUsername(chat);
        final String status = original != null ? original.joinedText() : user == null || UserObject.isDeleted(user) ? null
            : UserObject.isUserSelf(user) ? getString(R.string.Online)
            : !user.bot ? LocaleController.formatUserStatus(account, user)
            : user.bot_active_users > 0 ? LocaleController.formatPluralStringComma("BotUsers", user.bot_active_users, ',') : getString(R.string.Bot);
        final String at = TextUtils.isEmpty(username) ? null : "\u200E@" + username;
        final String sub = at == null ? status : TextUtils.isEmpty(status) ? at : at + " · " + status;
        subtitle.setText(sub);
        subtitle.setVisibility(TextUtils.isEmpty(sub) ? View.GONE : View.VISIBLE);
        addView(subtitle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 2, 2, 2, 0));
        if (user != null) {
            final LinearLayout chips = line();
            roleChip = chip();
            rankChip = chip();
            rankChip.setVisibility(View.GONE);
            add(chips, roleChip, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 26));
            add(chips, rankChip, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 26, LocaleController.isRTL ? 0 : 6, 0, LocaleController.isRTL ? 6 : 0, 0));
            chips.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
            addView(chips, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 26, 0, 8, 0, 0));
        }

        // their data
        final String id = String.valueOf(KatIdCell.getDisplayId(user != null ? user.id : 0, chat));
        final int dc = KatIdCell.getDc(account, user, chat);
        if (original == null) {
        LinearLayout tiles = line();
        final TextView idValue = tile(tiles, ICON_ID, 0xFF3D8BFF, R.string.KatInfoId, true);
        idValue.setText("\u200E" + id);
        ((View) idValue.getParent().getParent()).setOnClickListener(v -> {
            if (AndroidUtilities.addToClipboard(id)) {
                Toast.makeText(getContext(), getString(R.string.TextCopied), Toast.LENGTH_SHORT).show();
            }
        });
        if (user != null) {
            joinedValue = tile(tiles, ICON_JOINED, 0xFF2EB872, R.string.KatInfoJoined, false);
            addView(tiles, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40, 0, 9, 0, 0));
            tiles = line();
            if (!UserObject.isUserSelf(user)) {
                commonValue = tile(tiles, ICON_GROUPS, 0xFF9B7BF0, R.string.KatInfoCommonGroups, true);
                commonValue.setText("…");
                setUserFull(MessagesController.getInstance(account).getUserFull(user.id));
            }
        }
        tile(tiles, ICON_DC, 0xFFF2702C, R.string.KatInfoDc, tiles.getChildCount() == 0).setText(dc > 0 ? "DC " + dc : "—");
        addView(tiles, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40, 0, user != null ? 5 : 9, 0, 0));
        } else {
            participant = original.participant;
            participantRequest = original.participantRequest;
            notInGroup = original.notInGroup;
        }
        if (user != null) {
            updateMember();
        }

        // their messages
        final TextView title = text(14, true, false);
        title.setTextColor(accentColor);
        title.setText(getString(R.string.KatInfoMessages));
        addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 2, 10, 2, 0));
        hiddenText = text(13, false, true);
        hiddenText.setSingleLine(false);
        hiddenText.setEllipsize(null);
        hiddenText.setText(getString(R.string.KatCountHidden));
        hiddenText.setVisibility(GONE);
        addView(hiddenText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 2, 6, 2, 4));
        messages = new LinearLayout(context);
        messages.setOrientation(VERTICAL);
        addView(messages, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        final LinearLayout periods = line();
        for (int i = 0; i < PERIODS.length; i++) {
            final boolean total = PERIODS[i] == KatMessageCounts.TOTAL;
            final LinearLayout cell = new LinearLayout(context);
            cell.setOrientation(VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setBackground(Theme.createRoundRectDrawable(dp(10), Theme.multAlpha(total ? accentColor : textColor, total ? 0.14f : 0.05f)));
            periodValues[i] = text(14, true, false);
            periodValues[i].setGravity(Gravity.CENTER);
            final TextView label = text(11, false, true);
            label.setGravity(Gravity.CENTER);
            label.setText(getString(PERIOD_NAMES[i]));
            if (total) {
                periodValues[i].setTextColor(accentColor);
                label.setTextColor(accentColor);
            }
            cell.addView(periodValues[i], LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            cell.addView(label, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));
            add(periods, cell, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f, i == 0 ? 0 : 3, 0, i == PERIODS.length - 1 ? 0 : 3, 0));
            periodCells[i] = cell;
        }
        if (original != null) {
            showPeriods(original.periodsHas);
        } else {
            org.telegram.messenger.KatGroupSpan.get(account, group, this::showPeriods);
        }
        messages.addView(periods, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40, 0, 7, 0, 0));

        askBox = line();
        askBox.setPadding(dp(8), 0, dp(6), 0);
        askBox.setBackground(Theme.createRoundRectDrawable(dp(10), Theme.multAlpha(textColor, 0.05f)));
        final ImageView askIcon = new ImageView(context);
        askIcon.setImageDrawable(new IconDrawable(ICON_CHART, accentColor, Theme.multAlpha(accentColor, 0.16f), dp(28), false));
        final LinearLayout askTexts = new LinearLayout(context);
        askTexts.setOrientation(VERTICAL);
        final TextView askTitle = text(13, true, false);
        askTitle.setText(getString(R.string.KatCountByType));
        final TextView askInfo = text(11, false, true);
        askInfo.setText(getString(R.string.KatCountByTypeInfo));
        askTexts.addView(askTitle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        askTexts.addView(askInfo, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));
        add(askBox, askIcon, LayoutHelper.createLinear(28, 28));
        add(askBox, askTexts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 8, 0, 8, 0));
        add(askBox, button(R.string.KatCountStart, true, v -> {
            final int messages = counts.get(KatMessageCounts.TOTAL);
            if (messages > 0 && messages <= 1000 && !counts.isOverLimit() && !counts.isBusy() && KatPlan.isInfinite(account)) {
                counts.countKinds();   // (a few seconds: nothing to warn about)
                return;
            }
            confirming = true;
            updateCounts();
        }), LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32));
        messages.addView(askBox, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 46, 0, 8, 0, 2));

        confirmBox = new LinearLayout(context);
        confirmBox.setOrientation(VERTICAL);
        confirmBox.setPadding(dp(12), dp(10), dp(8), dp(8));
        confirmBox.setBackground(Theme.createRoundRectDrawable(dp(10), Theme.multAlpha(accentColor, 0.1f)));
        confirmText = text(13, false, false);
        confirmText.setSingleLine(false);
        confirmText.setEllipsize(null);
        confirmText.setLineSpacing(dp(2), 1f);
        confirmBox.addView(confirmText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 4, 0));
        final LinearLayout buttons = line();
        buttons.setGravity(LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT);
        cancelButton = button(R.string.Cancel, false, v -> {
            confirming = false;
            updateCounts();
        });
        add(buttons, cancelButton, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32));
        confirmButton = button(R.string.KatCountStart, true, v -> {
            if (!KatPlan.isInfinite(account)) {
                if (delegate != null) {
                    delegate.openStore();
                }
                return;
            }
            confirming = false;
            counts.countKinds();
        });
        add(buttons, confirmButton, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32, 4, 0, 4, 0));
        confirmBox.addView(buttons, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 32, 0, 8, 0, 0));
        messages.addView(confirmBox, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 2));

        kindsBox = new LinearLayout(context);
        kindsBox.setOrientation(VERTICAL);
        messages.addView(kindsBox, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        shareBox = new LinearLayout(context);
        shareBox.setOrientation(VERTICAL);
        shareBox.setPadding(dp(12), dp(10), dp(12), dp(6));
        shareBox.setBackground(Theme.createRoundRectDrawable(dp(10), Theme.multAlpha(accentColor, 0.1f)));
        shareText = text(13, false, false);
        shareText.setSingleLine(false);
        shareText.setEllipsize(null);
        shareText.setLineSpacing(dp(2), 1f);
        shareBox.addView(shareText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        shareKindsLine = line();
        final TextView shareKindsText = text(14, false, false);
        shareKindsText.setText(getString(R.string.KatShareKinds));
        final Switch shareKindsSwitch = new Switch(context, resourcesProvider);
        shareKindsSwitch.setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked, Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite);
        shareKindsSwitch.setChecked(shareKinds, false);
        add(shareKindsLine, shareKindsText, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 0, 0, 8, 0));
        add(shareKindsLine, shareKindsSwitch, LayoutHelper.createLinear(37, 20));
        shareKindsLine.setOnClickListener(v -> {
            shareKinds = !shareKinds;
            shareKindsSwitch.setChecked(shareKinds, true);
        });
        shareBox.addView(shareKindsLine, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, 0, 4, 0, 0));
        shareButton = button(R.string.KatShareToGroup, true, v -> share(false));
        shareBox.addView(shareButton, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, 0, 8, 0, 0));
        final TextView saveButton = button(R.string.KatShareToSaved, false, v -> share(true));
        saveButton.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(16), Theme.multAlpha(accentColor, 0.14f), Theme.multAlpha(accentColor, 0.25f)));
        shareBox.addView(saveButton, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, 0, 6, 0, 0));
        shareBox.addView(button(R.string.Cancel, false, v -> {
            sharing = false;
            updateCounts();
        }), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 32, 0, 4, 0, 0));
        messages.addView(shareBox, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 2));
        final LinearLayout state = line();
        pauseDrawable = new IconDrawable(ICON_PAUSE, accentColor, Theme.multAlpha(accentColor, 0.16f), dp(20), true);
        playDrawable = new IconDrawable(ICON_PLAY, 0xFFFFFFFF, accentColor, dp(20), true);
        pauseIcon = new ImageView(context);
        add(state, pauseIcon, LayoutHelper.createLinear(20, 20, LocaleController.isRTL ? 6 : 0, 0, LocaleController.isRTL ? 0 : 6, 0));
        state.setOnClickListener(v -> {
            if (counts.isCounting()) {
                counts.pause();
            } else if (!counts.isComplete()) {
                if (counts.isOverLimit() || counts.isBusy()) {
                    confirming = true;
                    updateCounts();
                    return;
                }
                counts.countKinds();
            }
        });
        byType = text(12, false, true);
        progress = text(12, true, true);
        progress.setGravity(LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT);
        add(state, byType, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
        add(state, progress, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 8, 0, 8, 0));
        sharePill = button(R.string.KatCountShare, true, v -> {
            sharing = true;
            updateCounts();
        });
        kindsBox.addView(state, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 24, 2, 5, LocaleController.isRTL ? 2 : -6, 0));
        bar = new BarView(context);
        kindsBox.addView(bar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 8, 0, 4, 0, 2));

        LinearLayout kinds = null;
        for (int i = 0; i < kindValues.length; i++) {
            if (i % 5 == 0) {
                kinds = line();
                kindsBox.addView(kinds, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 7, 0, 0));
            }
            final LinearLayout cell = new LinearLayout(context);
            cell.setOrientation(VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            final ImageView icon = new ImageView(context);
            icon.setImageDrawable(new IconDrawable(KIND_ICONS[i], 0xFFFFFFFF, KIND_COLORS[i], dp(26), true));
            kindValues[i] = text(13, true, false);
            kindValues[i].setGravity(Gravity.CENTER);
            final TextView label = text(10, false, true);
            label.setGravity(Gravity.CENTER);
            label.setText(getString(KIND_NAMES[i]));
            cell.addView(icon, LayoutHelper.createLinear(26, 26));
            cell.addView(kindValues[i], LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));
            cell.addView(label, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 1, 0, 0));
            add(kinds, cell, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 1, 0, 1, 0));
        }
        messages.addView(sharePill, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 38, 0, 10, 0, 2));
        updateCounts();
    }

    public void setDelegate(Delegate delegate, Utilities.Callback0Return<Bitmap> photo) {
        this.delegate = delegate;
        this.photo = photo;
        updateCounts();
    }

    private boolean isMine() {
        return user != null && UserObject.isUserSelf(user);
    }

    private void onRoles(long chatId) {
        if (chatId == group.id) {
            updateAccess(false);
            if (user != null) {
                updateMember();
            }
        }
    }

    /** Asks the counts, unless the group's admins keep them from this user (their own are always theirs). */
    private void updateAccess(boolean timeout) {
        removeCallbacks(rolesTimeout);
        if (!isMine() && !ChatObject.hasAdminRights(group) && !timeout && KatRoleBadges.isAsking(account, group)) {
            postDelayed(rolesTimeout, 4000);
            return;
        }
        final boolean allowed = isMine() || KatRoleBadges.canSeeCounts(account, group);
        messages.setVisibility(allowed ? VISIBLE : GONE);
        hiddenText.setVisibility(allowed ? GONE : VISIBLE);
        if (allowed && !asked) {
            asked = true;
            counts.start(this::updateCounts);
            KatPlan.refresh(account, () -> {
                if (asked) {
                    counts.start(this::updateCounts);   // (the types, now that it's known)
                }
            });
        } else if (!allowed && asked) {
            asked = false;
            counts.stop();
        }
        updateCounts();
    }

    private String joinedText() {
        final CharSequence date = joinedValue == null ? "" : joinedValue.getText();
        return date.length() < 4 ? null : getString(R.string.KatInfoJoined) + ": " + date;
    }

    private void share(boolean toSaved) {
        if (delegate == null) {
            return;
        }
        try {
            final Bitmap picture = createPicture();
            sharing = false;
            delegate.share(picture, toSaved, isMine(), org.telegram.messenger.KatCard.captionOfCount(user, chat, counts.get(KatMessageCounts.TOTAL), shareKinds && counts.isComplete()));
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    /** The card to share: the group, their photo, who they are and their messages, with Kat Messenger's mark. */
    private Bitmap createPicture() {
        final Context context = getContext();
        final int width = dp(380);
        final Drawable cat = context.getResources().getDrawable(R.drawable.kat_bot).mutate();
        final LinearLayout card = new LinearLayout(context) {
            @Override
            protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                cat.setAlpha(28);
                cat.setBounds(getWidth() - dp(170), -dp(30), getWidth() + dp(40), dp(180));
                cat.draw(canvas);
                cat.setBounds(-dp(50), dp(40), dp(90), dp(180));
                cat.draw(canvas);
            }
        };
        card.setOrientation(VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(14), dp(16), dp(14), dp(14));
        card.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF4DA3FF, 0xFF2563EB, 0xFF1B3FB5}));

        final TextView title = text(16, true, false);
        title.setTextColor(0xFFFFFFFF);
        title.setGravity(Gravity.CENTER);
        title.setText(Emoji.replaceEmoji(group.title, title.getPaint().getFontMetricsInt(), false));
        card.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 10, 0, 10, 0));

        final ImageView avatar = new ImageView(context);
        final Bitmap face = photo == null ? null : photo.run();
        if (face != null && !face.isRecycled()) {
            avatar.setImageDrawable(new CircleDrawable(face));
        } else {
            final AvatarDrawable initials = new AvatarDrawable();
            if (user != null) {
                initials.setInfo(account, user);
            } else {
                initials.setInfo(account, chat);
            }
            initials.setTextSize(dp(36));
            initials.setRoundRadius(dp(48));
            avatar.setImageDrawable(initials);
        }
        final android.widget.FrameLayout ring = new android.widget.FrameLayout(context);
        ring.setBackground(Theme.createRoundRectDrawable(dp(51), 0xFFFFFFFF));
        ring.addView(avatar, LayoutHelper.createFrame(96, 96, Gravity.CENTER));
        card.addView(ring, LayoutHelper.createLinear(102, 102, 0, 12, 0, 12));

        final KatPeerInfoView info = new KatPeerInfoView(context, account, group, user, chat, resourcesProvider, this);
        info.setPadding(dp(16), dp(14), dp(16), dp(14));
        info.setBackground(Theme.createRoundRectDrawable(dp(18), Theme.getColor(Theme.key_actionBarDefaultSubmenuBackground, resourcesProvider) | 0xFF000000));
        card.addView(info, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final LinearLayout mark = line();
        final ImageView logo = new ImageView(context);
        logo.setImageResource(R.drawable.kat_bot);
        final TextView app = text(16, true, false);
        app.setTextColor(0xFFFFFFFF);
        app.setText("Kat Messenger");
        final TextView date = text(13, false, false);
        date.setTextColor(0xCCFFFFFF);
        date.setText(org.telegram.messenger.KatBranding.cardDate(System.currentTimeMillis()));
        mark.addView(logo, LayoutHelper.createLinear(26, 26));
        mark.addView(app, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 8, 0, 8, 0));
        mark.addView(date, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
        app.setGravity(Gravity.LEFT);
        card.addView(mark, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 26, 4, 14, 4, 0));

        card.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        card.layout(0, 0, width, card.getMeasuredHeight());
        final float scale = 1080f / width;
        final Bitmap bitmap = Bitmap.createBitmap(1080, Math.round(card.getMeasuredHeight() * scale), Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        canvas.scale(scale, scale);
        card.draw(canvas);
        return bitmap;
    }

    private static class CircleDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final BitmapShader shader;
        private final int width, height;

        CircleDrawable(Bitmap bitmap) {
            width = bitmap.getWidth();
            height = bitmap.getHeight();
            shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            paint.setShader(shader);
        }

        @Override
        public void draw(Canvas canvas) {
            final Rect b = getBounds();
            final float scale = Math.max(b.width() / (float) width, b.height() / (float) height);
            final Matrix matrix = new Matrix();
            matrix.setScale(scale, scale);
            matrix.postTranslate(b.exactCenterX() - width * scale / 2f, b.exactCenterY() - height * scale / 2f);
            shader.setLocalMatrix(matrix);
            canvas.drawCircle(b.exactCenterX(), b.exactCenterY(), Math.min(b.width(), b.height()) / 2f, paint);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private TextView text(int size, boolean bold, boolean gray) {
        final TextView view = new TextView(getContext());
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        view.setMaxLines(1);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setIncludeFontPadding(false);
        view.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        if (bold) {
            view.setTypeface(AndroidUtilities.bold());
        }
        view.setTextColor(Theme.multAlpha(textColor, gray ? 0.6f : 1f));
        return view;
    }

    private TextView button(int label, boolean filled, View.OnClickListener onClick) {
        final TextView view = text(13, true, false);
        view.setText(getString(label));
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(14), 0, dp(14), 0);
        final int color = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider);
        view.setTextColor(filled ? Theme.getColor(Theme.key_featuredStickers_buttonText, resourcesProvider) : accentColor);
        view.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(16), filled ? color : 0, Theme.multAlpha(filled ? 0xFFFFFFFF : accentColor, 0.2f)));
        view.setOnClickListener(onClick);
        return view;
    }

    private LinearLayout line() {
        final LinearLayout line = new LinearLayout(getContext());
        line.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        line.setGravity(Gravity.CENTER_VERTICAL);
        return line;
    }

    /** The first one added goes at the start: at the right in right-to-left languages. */
    private static void add(LinearLayout line, View view, LinearLayout.LayoutParams params) {
        line.addView(view, LocaleController.isRTL ? 0 : -1, params);
    }

    private TextView chip() {
        final TextView view = text(13, true, false);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setPadding(dp(5), 0, dp(10), 0);
        view.setCompoundDrawablePadding(dp(5));
        view.setMaxWidth(dp(190));
        return view;
    }

    private void setChip(TextView view, CharSequence text, Drawable icon, int color) {
        view.setText(text);
        view.setTextColor(color);
        view.setBackground(Theme.createRoundRectDrawable(dp(13), Theme.multAlpha(color, 0.15f)));
        view.setCompoundDrawablesWithIntrinsicBounds(icon, null, null, null);
    }

    private TextView tile(LinearLayout line, String icon, int color, int label, boolean first) {
        final LinearLayout tile = line();
        tile.setPadding(dp(8), 0, dp(8), 0);
        tile.setBackground(Theme.createRoundRectDrawable(dp(10), Theme.multAlpha(textColor, 0.05f)));
        final ImageView image = new ImageView(getContext());
        image.setImageDrawable(new IconDrawable(icon, color, Theme.multAlpha(color, 0.16f), dp(28), false));
        final LinearLayout texts = new LinearLayout(getContext());
        texts.setOrientation(VERTICAL);
        final TextView value = text(13, true, false);
        final TextView name = text(11, false, true);
        name.setText(getString(label));
        texts.addView(value, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        texts.addView(name, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));
        add(tile, image, LayoutHelper.createLinear(28, 28));
        add(tile, texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, LocaleController.isRTL ? 0 : 8, 0, LocaleController.isRTL ? 8 : 0, 0));
        final boolean left = first != LocaleController.isRTL;
        add(line, tile, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f, left ? 0 : 3, 0, left ? 3 : 0, 0));
        return value;
    }

    public void setUserFull(TLGen_UserFull full) {
        if (commonValue != null && full != null) {
            commonValue.setText(String.valueOf(full.common_chats_count));
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        KatRoleBadges.addListener(rolesListener);
        updateAccess(false);
        askParticipant(null);
    }

    private void askParticipant(Runnable done) {
        if (user != null && ChatObject.isChannel(group) && participantRequest == 0) {
            final TLMethod_channels_getParticipant req = new TLMethod_channels_getParticipant();
            req.channel = MessagesController.getInputChannel(group);
            req.participant = MessagesController.getInputPeer(user);
            participantRequest = ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                participantRequest = -1;
                if (response instanceof TLGen_channels_ChannelParticipant) {
                    participant = ((TLGen_channels_ChannelParticipant) response).participant;
                    notInGroup = participant instanceof TLRPC.TL_channelParticipantLeft || participant instanceof TLRPC.TL_channelParticipantBanned && participant.left;
                } else if (error != null && "USER_NOT_PARTICIPANT".equals(error.text)) {
                    notInGroup = true;
                }
                updateMember();
                if (done != null) {
                    done.run();
                }
            }));
        } else if (done != null) {
            done.run();
        }
    }

    /** The picture to share without the panel: of who is already counted. `done` runs once, on the UI thread (null if it failed). */
    public static void draw(int account, TLGen_Chat group, TLGen_User user, TLGen_Chat chat, boolean kinds, Utilities.Callback<Bitmap> done) {
        final KatPeerInfoView view = new KatPeerInfoView(ApplicationLoader.applicationContext, account, group, user, chat, null, null);
        view.shareKinds = kinds;
        final ImageReceiver face = new ImageReceiver();
        final int[] waiting = {3};
        final boolean[] drawn = new boolean[1];
        final Runnable finish = () -> {
            if (drawn[0]) {
                return;
            }
            drawn[0] = true;
            Bitmap picture = null;
            try {
                view.photo = () -> face.hasBitmapImage() ? face.getBitmap() : null;
                picture = view.createPicture();
            } catch (Throwable e) {
                FileLog.e(e);
            }
            face.onDetachedFromWindow();
            done.run(picture);
        };
        final Runnable step = () -> {
            if (--waiting[0] == 0) {
                finish.run();
            }
        };
        // (their role, and their photo in good size: as far as they come in a few seconds)
        AndroidUtilities.runOnUIThread(finish, 6000);
        org.telegram.messenger.KatGroupSpan.get(account, group, has -> {
            view.showPeriods(has);
            step.run();
        });
        view.askParticipant(step);
        final ImageLocation location = ImageLocation.getForUserOrChat(user != null ? user : chat, ImageLocation.TYPE_BIG);
        if (location == null) {
            step.run();
            return;
        }
        final boolean[] loaded = new boolean[1];
        face.setDelegate((receiver, set, thumb, memCache) -> {
            if (set && !thumb && !loaded[0]) {
                loaded[0] = true;
                AndroidUtilities.runOnUIThread(step);
            }
        });
        face.onAttachedToWindow();
        face.setImage(location, "288_288", null, null, null, 0, null, user != null ? user : chat, 0);
    }

    /** Only the periods the group has (a period longer than it, or with no message in it, isn't shown). */
    private void showPeriods(boolean[] has) {
        periodsHas = has;
        for (int i = 0; i < periodCells.length; i++) {
            periodCells[i].setVisibility(has == null || has[i] ? VISIBLE : GONE);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(tick);
        removeCallbacks(rolesTimeout);
        KatRoleBadges.removeListener(rolesListener);
        asked = false;
        counts.stop();
        if (participantRequest > 0) {
            ConnectionsManager.getInstance(account).cancelRequest(participantRequest, true);
            participantRequest = 0;
        }
    }

    private void updateMember() {
        boolean creator = false, admin = false, known;
        String rank = null;
        int date = 0;
        if (ChatObject.isChannel(group)) {
            known = participantRequest == -1;
            if (participant != null) {
                creator = participant instanceof TLRPC.TL_channelParticipantCreator;
                admin = participant instanceof TLRPC.TL_channelParticipantAdmin;
                rank = participant.rank;
                date = participant.date;
            }
        } else {
            known = true;
            final TLGen_ChatFull full = MessagesController.getInstance(account).getChatFull(group.id);
            if (full != null && full.participants != null) {
                notInGroup = true;
                for (TLRPC.ChatParticipant p : full.participants.participants) {
                    if (p.user_id == user.id) {
                        notInGroup = false;
                        creator = p instanceof TLRPC.TL_chatParticipantCreator;
                        admin = p instanceof TLRPC.TL_chatParticipantAdmin;
                        rank = p.rank;
                        date = p.date;
                        break;
                    }
                }
            }
        }
        int role = KatRoleBadges.knownRole(account, group.id, user.id);
        if (role == KatRoleBadges.NONE) {
            role = creator ? KatRoleBadges.CREATOR : admin ? KatRoleBadges.ADMIN : KatRoleBadges.NONE;
        }
        if (!notInGroup && role != KatRoleBadges.NONE) {
            setChip(roleChip, KatRoleBadges.nameOf(role), new KatRoleBadgeSpan.BadgeDrawable(role).setSize(dp(18)), KatRoleBadgeSpan.colorOf(role));
        } else {
            setChip(roleChip, getString(notInGroup ? R.string.KatInfoNotMember : R.string.KatInfoMember), new IconDrawable(ICON_MEMBER, 0xFFFFFFFF, GRAY, dp(18), true), GRAY);
            roleChip.setAlpha(known ? 1f : 0.5f);
        }
        if (role != KatRoleBadges.NONE) {
            roleChip.setAlpha(1f);
        }
        if (!notInGroup && !TextUtils.isEmpty(rank)) {
            rankChip.setVisibility(View.VISIBLE);
            setChip(rankChip, Emoji.replaceEmoji(rank, rankChip.getPaint().getFontMetricsInt(), false), new IconDrawable(ICON_TAG, 0xFFFFFFFF, 0xFF1FB5CC, dp(18), true), 0xFF1FB5CC);
        } else {
            rankChip.setVisibility(View.GONE);
        }
        if (joinedValue == null) {
            return;
        }
        joinedValue.setText(!known ? "…" : date > 0 && !notInGroup ? LocaleController.getInstance().getFormatterYearMax().format(new Date(date * 1000L)) : "—");
    }

    private void updateCounts() {
        removeCallbacks(tick);
        for (int i = 0; i < PERIODS.length; i++) {
            show(periodValues[i], counts.get(PERIODS[i]));
        }
        for (int i = 0; i < kindValues.length; i++) {
            final int value = counts.kind(i);
            show(kindValues[i], value);
            ((View) kindValues[i].getParent()).setAlpha(value > 0 ? 1f : 0.4f);
        }
        final int total = counts.get(KatMessageCounts.TOTAL);
        // the types: the question, the warning, or the numbers
        final boolean infinite = KatPlan.isInfinite(account);
        final boolean has = counts.hasKinds() && (infinite || counts.isCounting()) && (original == null || original.shareKinds && counts.isComplete());
        final boolean canShare = original == null && delegate != null && total > 0 && counts.hasPeriods();
        sharing &= canShare;
        sharePill.setVisibility(canShare && !sharing && !confirming ? VISIBLE : GONE);
        shareBox.setVisibility(sharing ? VISIBLE : GONE);
        if (sharing) {
            shareKindsLine.setVisibility(has && counts.isComplete() ? VISIBLE : GONE);
            final boolean allowed = KatRoleBadges.canShareCounts(account, group, isMine());
            shareText.setText(getString(allowed ? R.string.KatShareText : R.string.KatShareNotAllowed));
            shareButton.setVisibility(allowed && delegate.canSend() ? VISIBLE : GONE);
        }
        final boolean busy = counts.isBusy();
        final boolean limited = busy || counts.isOverLimit();
        if (has && !limited) {
            confirming = false;   // (@HeyKatAI had it)
        }
        kindsBox.setVisibility(has && total != 0 && !sharing && !confirming ? VISIBLE : GONE);
        confirmBox.setVisibility(confirming && total != 0 ? VISIBLE : GONE);
        askBox.setVisibility(original == null && !has && !confirming && !sharing && total != 0 ? VISIBLE : GONE);
        if (confirming) {
            confirmText.setText(!infinite ? getString(R.string.KatCountInfinite) : busy ? AndroidUtilities.replaceTags(LocaleController.formatString(R.string.KatCountBusy, KatMessageCounts.busyName())) : limited ? getString(R.string.KatCountLimit) : AndroidUtilities.replaceTags(LocaleController.formatString(R.string.KatCountConfirm, total > 0 ? number(Math.max(0, total - counts.read())) : "…")));
            confirmButton.setVisibility(limited && infinite ? GONE : VISIBLE);
            confirmButton.setText(getString(infinite ? R.string.KatCountStart : R.string.KatCountGetInfinite));
            cancelButton.setText(getString(limited && infinite ? R.string.OK : R.string.Cancel));
        }
        // how far it has got, until every message is read
        final boolean whole = counts.isDone() && !counts.isBehind();
        final boolean counting = counts.isCounting();
        final int read = total > 0 ? Math.min(counts.read(), total) : 0;
        final int wait = counting ? counts.pausedFor() : 0;
        byType.setText(wait > 0 ? LocaleController.formatString(R.string.KatCountPaused, String.valueOf(wait)) : getString(counting ? R.string.KatCountCounting : whole ? R.string.KatCountByType : R.string.KatCountStopped));
        progress.setText(total <= 0 || whole ? "" : LocaleController.formatString(R.string.KatCountProgress, number(read), number(total)) + " · " + (int) (read * 100L / total) + "%");
        pauseIcon.setVisibility(whole ? GONE : VISIBLE);
        pauseIcon.setImageDrawable(counting ? pauseDrawable : playDrawable);
        bar.update(counts, total);
        setKeepScreenOn(counting);
        if (wait > 0) {
            postDelayed(tick, 1000);
        }
    }

    private static String number(int value) {
        return LocaleController.formatNumber(value, ' ');
    }

    private void show(TextView view, int value) {
        view.setText(value == KatMessageCounts.UNKNOWN ? (counts.isFailed() ? "—" : "…") : number(value));
    }

    /** Each type with its color, as long as its part of the total: while counting, the empty rest is what is left. */
    private class BarView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();
        private final RectF rect = new RectF();
        private final float[] target = new float[KatMessageCounts.KINDS];
        private final float[] shown = new float[KatMessageCounts.KINDS];
        private boolean counting, first = true;
        private long last;

        BarView(Context context) {
            super(context);
        }

        void update(KatMessageCounts counts, int total) {
            // (once complete it is always full, even if some were deleted meanwhile)
            final int whole = counts.isDone() ? counts.read() : Math.max(total, counts.read());
            for (int i = 0; i < target.length; i++) {
                target[i] = whole <= 0 ? 0 : Math.max(0, counts.kind(i)) / (float) whole;
                if (first && !counts.isCounting()) {
                    shown[i] = target[i];
                }
            }
            first = false;
            counting = counts.isCounting() && !counts.isDone();
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            clip.rewind();
            rect.set(0, 0, w, h);
            clip.addRoundRect(rect, h / 2f, h / 2f, Path.Direction.CW);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final long now = android.os.SystemClock.uptimeMillis();
            final float k = Math.min(1f, Math.min(50, now - last) / 160f);
            last = now;
            final int w = getWidth(), h = getHeight();
            canvas.save();
            canvas.clipPath(clip);
            if (LocaleController.isRTL) {
                canvas.scale(-1, 1, w / 2f, 0);
            }
            paint.setColor(Theme.multAlpha(textColor, 0.1f));
            canvas.drawRect(0, 0, w, h, paint);
            if (counting) {
                // a soft light goes along what is left
                final float x = (now % 1400) / 1400f * (w + dp(80)) - dp(80);
                paint.setColor(Theme.multAlpha(accentColor, 0.18f));
                rect.set(x, 0, x + dp(80), h);
                canvas.drawRoundRect(rect, h / 2f, h / 2f, paint);
            }
            float left = 0;
            boolean moving = false;
            for (int i = 0; i < target.length; i++) {
                shown[i] += (target[i] - shown[i]) * k;
                if (Math.abs(target[i] - shown[i]) > 0.0005f) {
                    moving = true;
                } else {
                    shown[i] = target[i];
                }
                final float width = shown[i] * w;
                if (width <= 0) {
                    continue;
                }
                paint.setColor(KIND_COLORS[i]);
                canvas.drawRect(left, 0, left + Math.max(0.5f, width - (width > dp(3) ? dpf2(1) : 0)), h, paint);
                left += width;
            }
            canvas.restore();
            if (moving || counting) {
                postInvalidateOnAnimation();
            }
        }
    }

    /** An icon on a circle, or on a rounded square. */
    private static class IconDrawable extends Drawable {
        private final Paint back = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glyph = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final boolean word, round;
        private final int size;

        IconDrawable(String icon, int color, int background, int size, boolean round) {
            this.size = size;
            this.round = round;
            this.word = icon == null;
            back.setColor(background);
            glyph.setColor(color);
            if (word) {
                glyph.setTypeface(AndroidUtilities.bold());
                glyph.setTextAlign(Paint.Align.CENTER);
                glyph.setTextSize(size * 0.38f);
                return;
            }
            try {
                path.set(PathParser.createPathFromPathData(icon));
            } catch (Exception ignore) {
            }
            path.setFillType(Path.FillType.EVEN_ODD);
            final Matrix matrix = new Matrix();
            final float side = size * 0.58f;
            matrix.setScale(side / 24f, side / 24f);
            matrix.postTranslate((size - side) / 2f, (size - side) / 2f);
            path.transform(matrix);
        }

        @Override
        public void draw(Canvas canvas) {
            final Rect b = getBounds();
            canvas.save();
            canvas.translate(b.exactCenterX() - size / 2f, b.exactCenterY() - size / 2f);
            final float radius = round ? size / 2f : size * 0.3f;
            canvas.drawRoundRect(0, 0, size, size, radius, radius, back);
            if (word) {
                canvas.drawText("GIF", size / 2f, size / 2f - (glyph.ascent() + glyph.descent()) / 2f, glyph);
            } else {
                canvas.drawPath(path, glyph);
            }
            canvas.restore();
        }

        @Override
        public int getIntrinsicWidth() {
            return size;
        }

        @Override
        public int getIntrinsicHeight() {
            return size;
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
