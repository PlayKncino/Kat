package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
import android.graphics.Paint;

import org.telegram.messenger.KatConfig;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.Theme;

/**
 * The dot on the bottom right of a user's avatar that tells how recently they were online:
 * green online, white recently, light grey some days ago, dark grey weeks ago, black long ago or blocked.
 */
public class KatStatusDot {

    public static final int NONE = 0, ONLINE = 1, RECENTLY = 2, DAYS = 3, WEEKS = 4, LONG_AGO = 5;

    private static final int DAY = 24 * 60 * 60;
    private static final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    static {
        stroke.setStyle(Paint.Style.STROKE);
    }

    /** The status of a user, or NONE when there is nothing to show (themselves, bots, Telegram's own accounts). */
    public static int of(int account, TLGen_User user) {
        if (user == null || user.self || user.bot || UserObject.isDeleted(user) || MessagesController.isSupportUser(user) || UserObject.isReplyUser(user) || UserObject.isAnonymous(user)) {
            return NONE;
        }
        final MessagesController controller = MessagesController.getInstance(account);
        if (controller.blockePeers.indexOfKey(user.id) >= 0) {
            return LONG_AGO;
        }
        final TLGen_UserStatus status = user.status;
        if (status == null || status instanceof TLGen_UserStatus_userStatusEmpty) {
            return LONG_AGO;
        }
        final int now = ConnectionsManager.getInstance(account).getCurrentTime();
        if (status.expires <= 0 && controller.onlinePrivacy.containsKey(user.id)) {
            return ONLINE;
        }
        if (status.expires > now) {
            return ONLINE;
        }
        if (status instanceof TLGen_UserStatus_userStatusRecently || status.expires == -100) {
            return RECENTLY;
        }
        if (status instanceof TLGen_UserStatus_userStatusLastWeek || status.expires == -101) {
            return DAYS;
        }
        if (status instanceof TLGen_UserStatus_userStatusLastMonth || status.expires == -102) {
            return WEEKS;
        }
        if (status.expires > 0) {
            // the exact time they were last seen
            final int ago = now - status.expires;
            if (ago < 3 * DAY) return RECENTLY;
            if (ago < 7 * DAY) return DAYS;
            if (ago < 30 * DAY) return WEEKS;
        }
        return LONG_AGO;
    }

    /** The status to draw, NONE when the dots are turned off. */
    public static int shown(int account, TLGen_User user) {
        return KatConfig.isStatusDots() ? of(account, user) : NONE;
    }

    public static int color(int status, Theme.ResourcesProvider resourcesProvider) {
        switch (status) {
            case ONLINE:
                return Theme.getColor(Theme.key_chats_onlineCircle, resourcesProvider);
            case RECENTLY:
                return 0xFFFFFFFF;
            case DAYS:
                return 0xFFC3C8CE;
            case WEEKS:
                return 0xFF7C838B;
            default:
                return 0xFF1B1D20;
        }
    }

    /**
     * Draws the dot centred on (cx, cy): a ring in the colour behind the avatar, then the dot itself with
     * a thin border, so that white is seen on light backgrounds and black on dark ones.
     */
    public static void draw(Canvas canvas, float cx, float cy, float radius, int status, int ringColor, float alpha, Theme.ResourcesProvider resourcesProvider) {
        if (status == NONE || alpha <= 0f) {
            return;
        }
        final int a = (int) (255 * Math.min(1f, alpha));
        if (ringColor != 0) {
            paint.setColor(ringColor);
            paint.setAlpha(a * paint.getAlpha() / 255);
            canvas.drawCircle(cx, cy, radius + dp(2), paint);
        }
        paint.setColor(color(status, resourcesProvider));
        paint.setAlpha(a);
        canvas.drawCircle(cx, cy, radius, paint);
        if (status != ONLINE) {
            final boolean dark = Theme.isCurrentThemeDark();
            stroke.setColor(dark ? 0x66FFFFFF : 0x40000000);
            stroke.setAlpha(a * stroke.getAlpha() / 255);
            stroke.setStrokeWidth(Math.max(1f, dp(1) * 0.75f));
            canvas.drawCircle(cx, cy, radius - stroke.getStrokeWidth() / 2f, stroke);
        }
    }
}
