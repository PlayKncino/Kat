package org.telegram.ui.Cells;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.RecyclerListView;

/**
 * Small "123456 · DC 4" line shown centered above the profile info card in Kat.
 */
public class KatIdCell extends TextView implements Theme.Colorable {

    private final Theme.ResourcesProvider resourcesProvider;

    public KatIdCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        setSingleLine(true);
        setEllipsize(TextUtils.TruncateAt.END);
        setGravity(Gravity.CENTER);
        setPadding(dp(18), 0, dp(18), dp(5));
        setIncludeFontPadding(false);
        // drawn on the page background, above the card with the phone, bio...
        setTag(RecyclerListView.TAG_NOT_SECTION);
        updateColors();
    }

    public void set(long id, int dc) {
        setText(dc > 0 ? id + " · DC " + dc : String.valueOf(id));
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(dp(20), MeasureSpec.EXACTLY)
        );
    }

    @Override
    public void updateColors() {
        setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider));
    }

    /** Groups and channels use the Bot API form: -100… for channels and supergroups, -… for basic groups. */
    public static long getDisplayId(long userId, TLRPC.Chat chat) {
        if (chat == null) {
            return userId;
        }
        return ChatObject.isChannel(chat) ? -1000000000000L - chat.id : -chat.id;
    }

    /**
     * Telegram only tells the account's own data centre. For everybody else it is the one that stores
     * the profile photo, so it is unknown (0) when there is no visible photo.
     */
    public static int getDc(int account, TLRPC.User user, TLRPC.Chat chat) {
        if (chat != null) {
            return chat.photo != null ? chat.photo.dc_id : 0;
        }
        if (UserObject.isUserSelf(user)) {
            return ConnectionsManager.getInstance(account).getCurrentDatacenterId();
        }
        return user != null && user.photo != null ? user.photo.dc_id : 0;
    }
}
