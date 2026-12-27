package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.KatConfig;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;

/**
 * The column of actions that appears when a message is slid to the reply icon and the finger rests there:
 * moving the finger up or down chooses the action above or below the reply icon, and letting go runs it.
 */
public class KatSwipeActions {

    /** How long the finger must rest past the reply icon before the column opens: a quick slide only replies. */
    public static final long HOLD_MS = 280;
    /** How far the finger must move up or down from where the column opened to choose the action there. */
    public static final int CHOOSE_DP = 34;
    /** Distance between the reply icon and the actions above and below it. */
    public static final int GAP_DP = 46;

    public static int iconOf(int action) {
        switch (action) {
            case KatConfig.SWIPE_FORWARD: return R.drawable.msg_forward;
            case KatConfig.SWIPE_FORWARD_NO_QUOTE: return R.drawable.kat_forward_no_quote;
            case KatConfig.SWIPE_COPY: return R.drawable.msg_copy;
            case KatConfig.SWIPE_SAVE: return R.drawable.msg_saved;
            case KatConfig.SWIPE_SELECT: return R.drawable.msg_select;
            case KatConfig.SWIPE_EDIT: return R.drawable.msg_edit;
            default: return 0;
        }
    }

    /** Short name, shown beside the column. */
    public static String labelOf(int action) {
        switch (action) {
            case KatConfig.SWIPE_FORWARD: return LocaleController.getString(R.string.Forward);
            case KatConfig.SWIPE_FORWARD_NO_QUOTE: return LocaleController.getString(R.string.KatForwardNoQuote);
            case KatConfig.SWIPE_COPY: return LocaleController.getString(R.string.Copy);
            case KatConfig.SWIPE_SAVE: return LocaleController.getString(R.string.KatSwipeSave);
            case KatConfig.SWIPE_SELECT: return LocaleController.getString(R.string.Select);
            case KatConfig.SWIPE_EDIT: return LocaleController.getString(R.string.Edit);
            default: return LocaleController.getString(R.string.KatSwipeNone);
        }
    }

    /** Longer name, for the settings. */
    public static String settingsLabelOf(int action) {
        return action == KatConfig.SWIPE_SAVE ? LocaleController.getString(R.string.KatSwipeSaveLong) : labelOf(action);
    }

    private final RectF rect = new RectF();
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selectedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Drawable upIcon, downIcon;
    private int upAction = -1, downAction = -1;
    private String label;
    private int labelAction = -1;

    private Drawable icon(int action) {
        final int res = iconOf(action);
        return res == 0 ? null : ApplicationLoader.applicationContext.getResources().getDrawable(res).mutate();
    }

    /**
     * Draws the column centered on the reply icon at (x, y). {@code slot} is -1 for the action above, 0 for reply and 1 for the
     * action below; {@code alpha} goes from 0 to 1 while it opens. The caller draws the reply icon itself afterwards.
     */
    public void draw(Canvas canvas, float x, float y, int up, int down, int slot, float alpha, Paint background, int textColor, Drawable replyIcon) {
        if (alpha <= 0 || up == KatConfig.SWIPE_NONE && down == KatConfig.SWIPE_NONE) {
            return;
        }
        if (up != upAction) {
            upAction = up;
            upIcon = icon(up);
        }
        if (down != downAction) {
            downAction = down;
            downIcon = icon(down);
        }
        final float half = dp(21) * (0.85f + 0.15f * alpha);
        final float gap = dp(GAP_DP) * (0.6f + 0.4f * alpha);
        rect.set(x - half, y - half - (up != KatConfig.SWIPE_NONE ? gap : 0), x + half, y + half + (down != KatConfig.SWIPE_NONE ? gap : 0));
        final int bgAlpha = background.getAlpha();
        background.setAlpha((int) (bgAlpha * alpha));
        canvas.drawRoundRect(rect, half, half, background);
        background.setAlpha(bgAlpha);

        selectedPaint.setColor(textColor);
        selectedPaint.setAlpha((int) (80 * alpha));
        canvas.drawCircle(x, y + slot * gap, dp(19), selectedPaint);
        final PorterDuffColorFilter filter = new PorterDuffColorFilter(textColor, PorterDuff.Mode.SRC_IN);
        if (replyIcon != null) {
            final int w = replyIcon.getIntrinsicWidth(), h = replyIcon.getIntrinsicHeight();
            final int oldAlpha = replyIcon.getAlpha();
            replyIcon.setAlpha((int) (255 * alpha));
            replyIcon.setBounds((int) (x - w / 2f), (int) (y - h / 2f), (int) (x + w / 2f), (int) (y + h / 2f));
            replyIcon.draw(canvas);
            replyIcon.setAlpha(oldAlpha);
        }
        drawIcon(canvas, upIcon, x, y - gap, alpha, filter);
        drawIcon(canvas, downIcon, x, y + gap, alpha, filter);
        lastX = x;
        lastY = y;
        lastHalf = half;
        lastGap = gap;
    }

    private float lastX, lastY, lastHalf, lastGap;

    /** Draws the name of the chosen action beside the column; called after the messages are drawn, so it stays above them. */
    public void drawLabel(Canvas canvas, int up, int down, int slot, float alpha, Paint background, int textColor) {
        if (alpha <= 0 || slot == 0) {
            return;
        }
        final float x = lastX, y = lastY, half = lastHalf, gap = lastGap;
        final int action = slot < 0 ? up : slot > 0 ? down : KatConfig.SWIPE_NONE;
        if (action != KatConfig.SWIPE_NONE) {
            if (action != labelAction) {
                labelAction = action;
                label = labelOf(action);
            }
            textPaint.setTextSize(dp(14));
            textPaint.setTypeface(AndroidUtilities.bold());
            textPaint.setColor(textColor);
            final float maxWidth = Math.max(dp(40), x - half - dp(40));
            final CharSequence text = TextUtils.ellipsize(label, textPaint, maxWidth, TextUtils.TruncateAt.END);
            final float w = textPaint.measureText(text, 0, text.length());
            final float cy = y + slot * gap;
            rect.set(x - half - dp(8) - w - dp(24), cy - dp(15), x - half - dp(8), cy + dp(15));
            labelPaint.setColor(0xE6262A30);
            labelPaint.setAlpha((int) (0xE6 * alpha));
            canvas.drawRoundRect(rect, dp(15), dp(15), labelPaint);
            textPaint.setColor(0xFFFFFFFF);
            textPaint.setAlpha((int) (255 * alpha));
            canvas.drawText(text, 0, text.length(), rect.left + dp(12), cy - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint);
        }
    }

    private static void drawIcon(Canvas canvas, Drawable icon, float cx, float cy, float alpha, PorterDuffColorFilter filter) {
        if (icon == null) {
            return;
        }
        final int s = dp(22);
        icon.setColorFilter(filter);
        icon.setAlpha((int) (255 * alpha));
        icon.setBounds((int) (cx - s / 2f), (int) (cy - s / 2f), (int) (cx + s / 2f), (int) (cy + s / 2f));
        icon.draw(canvas);
    }
}
