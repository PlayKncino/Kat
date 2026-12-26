package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;

/**
 * Kat: a row of big items floating over a button, without a panel behind them (as in "quick sticker reply"). They
 * pop up one after another; holding the button and sliding the finger over them enlarges the one under it, and lifting
 * the finger chooses it. Lifting it without having moved away leaves the row open, to tap one or close it by tapping
 * elsewhere. When the items don't fit, the row slides as the finger nears its edges. Used by {@link KatQuickPicker}
 * and by the options of the @HeyKatAI buttons.
 */
public class KatFloatRow {

    public static class Item {
        final View view;
        final String label;
        final Runnable action;

        public Item(View view, String label, Runnable action) {
            this.view = view;
            this.label = label;
            this.action = action;
        }
    }

    private final View anchor;
    private final int size, gap;
    private final ArrayList<Item> items;
    private final FrameLayout content;
    private final TextView labelView;
    /** Options (items with a name): the name stays under each one. */
    private final boolean captioned;
    private final ArrayList<TextView> captions = new ArrayList<>();
    private final int captionWidth, captionHeight;
    private final PopupWindow window;
    private final int rowWidth, startX, rowTop;
    private float scroll, maxScroll;
    private int hovered = -1;
    private boolean leftButton, tapMode;
    private final Runnable edgeScroller;
    private float lastRawX;
    /** Around the button over the screen blurred, instead of a row over it. */
    private boolean radial;
    private float[] baseY;
    // (around the button: each one's resting x, its name's, and the way out from the button)
    private float[] baseX, captionX, outX, outY;
    private float[] captionY;

    /** @param size each item's side, in dp */
    public KatFloatRow(View anchor, ArrayList<Item> items, int size, Theme.ResourcesProvider resourcesProvider) {
        this.anchor = anchor;
        this.items = items;
        this.size = dp(size);
        boolean named = false;
        for (Item item : items) {
            named |= item.label != null;
        }
        captioned = named;
        this.gap = captioned ? dp(22) : dp(6);
        captionWidth = this.size + this.gap - dp(4);
        captionHeight = captioned ? dp(40) : 0;
        final Context context = anchor.getContext();
        final int screen = AndroidUtilities.displaySize.x;
        rowWidth = items.size() * this.size + (items.size() - 1) * gap;

        final int[] at = new int[2];
        anchor.getLocationInWindow(at);
        final float center = at[0] + anchor.getWidth() / 2f;
        // from the button towards the wider side of the screen
        final boolean towardsRight = center < screen / 2f;
        final int margin = dp(10);
        int x = towardsRight ? (int) (center - this.size / 2f) : (int) (center + this.size / 2f) - rowWidth;
        x = Math.max(margin, Math.min(x, screen - margin - rowWidth));
        if (rowWidth > screen - margin * 2) {
            x = margin;
            maxScroll = rowWidth - (screen - margin * 2);
            scroll = towardsRight ? 0 : maxScroll;
        }
        startX = x;

        content = new FrameLayout(context) {
            @SuppressLint("ClickableViewAccessibility")
            @Override
            public boolean onTouchEvent(MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_UP) {
                    final int i = indexAt(event.getRawX(), event.getRawY());
                    if (i >= 0) {
                        choose(i);
                    } else {
                        dismiss();
                    }
                }
                return true;
            }
        };
        final int labelHeight = captioned ? 0 : dp(34);
        rowTop = labelHeight + dp(44); // (room for the label and for the item that rises and grows, with its shadow)
        if (captioned) {
            for (Item item : items) {
                final TextView caption = new TextView(context);
                caption.setText(item.label);
                caption.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10);
                caption.setTypeface(AndroidUtilities.bold());
                // only the text, light with a soft shadow: it reads on any background
                caption.setTextColor(0xFFFFFFFF);
                caption.setShadowLayer(dp(3), 0, dp(1), 0xAA000000);
                caption.setGravity(Gravity.CENTER);
                caption.setMaxLines(2);
                caption.setEllipsize(TextUtils.TruncateAt.END);
                caption.setPadding(dp(2), dp(1), dp(2), dp(1));
                caption.setAlpha(0f);
                content.addView(caption, new FrameLayout.LayoutParams(captionWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP));
                captions.add(caption);
            }
        }
        for (int i = 0; i < items.size(); i++) {
            final View v = items.get(i).view;
            content.addView(v, new FrameLayout.LayoutParams(this.size, this.size, Gravity.LEFT | Gravity.TOP));
            v.setScaleX(0f);
            v.setScaleY(0f);
            v.setPivotY(this.size);
            v.setPivotX(this.size / 2f);
        }
        labelView = new TextView(context);
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        labelView.setTextColor(Theme.getColor(Theme.key_actionBarDefaultSubmenuItem, resourcesProvider));
        labelView.setSingleLine(true);
        labelView.setEllipsize(TextUtils.TruncateAt.END);
        labelView.setMaxWidth(screen - dp(32));
        labelView.setPadding(dp(12), dp(6), dp(12), dp(6));
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(Theme.getColor(Theme.key_actionBarDefaultSubmenuBackground, resourcesProvider));
        labelView.setBackground(bg);
        labelView.setElevation(dp(3));
        labelView.setAlpha(0f);
        content.addView(labelView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP));
        layoutItems();

        window = new PopupWindow(content, screen, rowTop + this.size + dp(6) + captionHeight);
        window.setTouchable(false);
        window.setFocusable(false);
        window.setClippingEnabled(false);
        window.setBackgroundDrawable(new ColorDrawable(0));
        window.setAnimationStyle(0);
        // (however it closes — a tap outside closes it by itself — the blur and the rest go with it)
        window.setOnDismissListener(this::dismiss);

        edgeScroller = new Runnable() {
            @Override
            public void run() {
                if (!window.isShowing() || maxScroll <= 0 || leftButton && tapMode) {
                    return;
                }
                // (the button may be at the edge itself: while the finger is still on it, nothing moves nor is chosen)
                if (fingerOnButton(lastRawY)) {
                    AndroidUtilities.runOnUIThread(this, 16);
                    return;
                }
                final float zone = dp(56);
                float d = 0;
                if (lastRawX < zone) d = -(zone - lastRawX) / zone * dp(14);
                else if (lastRawX > AndroidUtilities.displaySize.x - zone) d = (lastRawX - (AndroidUtilities.displaySize.x - zone)) / zone * dp(14);
                if (d != 0) {
                    scroll = Math.max(0, Math.min(maxScroll, scroll + d));
                    layoutItems();
                    updateHover(lastRawX, lastRawY);
                }
                AndroidUtilities.runOnUIThread(this, 16);
            }
        };
    }

    private float[] captionY() {
        if (captionY == null) {
            captionY = new float[Math.max(1, captions.size())];
        }
        return captionY;
    }

    /** The options open around the button, with what is behind blurred (for a button with room around it). */
    private boolean blurBehind;
    private PopupWindow veil;

    /** In a row too, what is behind blurred (the button sharp on top). */
    public KatFloatRow blurBehind() {
        blurBehind = true;
        return this;
    }

    // The screen under `anchor`'s window, small and blurred (and a bit darker), as a picture of the whole of it.
    private android.widget.ImageView blurredScreen(View root) {
        final android.widget.ImageView backdrop = new android.widget.ImageView(anchor.getContext());
        backdrop.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
        try {
            final int w = Math.max(1, root.getWidth() / 6), h = Math.max(1, root.getHeight() / 6);
            final android.graphics.Bitmap shot = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
            final android.graphics.Canvas canvas = new android.graphics.Canvas(shot);
            canvas.scale(w / (float) root.getWidth(), h / (float) root.getHeight());
            root.draw(canvas);
            org.telegram.messenger.Utilities.stackBlurBitmap(shot, Math.max(8, Math.max(w, h) / 60));
            backdrop.setImageBitmap(shot);
        } catch (Throwable ignore) {
        }
        backdrop.setColorFilter(Theme.isCurrentThemeDark() ? 0x66000000 : 0x40000000, android.graphics.PorterDuff.Mode.SRC_ATOP);
        return backdrop;
    }

    // A sharp picture of the button, to put again over the blur.
    private android.widget.ImageView buttonPicture() {
        final android.widget.ImageView button = new android.widget.ImageView(anchor.getContext());
        try {
            final android.graphics.Bitmap picture = android.graphics.Bitmap.createBitmap(Math.max(1, anchor.getWidth()), Math.max(1, anchor.getHeight()), android.graphics.Bitmap.Config.ARGB_8888);
            anchor.draw(new android.graphics.Canvas(picture));
            button.setImageBitmap(picture);
        } catch (Throwable ignore) {
        }
        return button;
    }

    // (a row: the blur in a window of its own under the row's, the whole screen; a tap on it, once the finger is up, closes)
    private void showVeil() {
        final View root = anchor.getRootView();
        final FrameLayout layout = new FrameLayout(anchor.getContext());
        final android.widget.ImageView backdrop = blurredScreen(root);
        layout.addView(backdrop, new FrameLayout.LayoutParams(root.getWidth(), root.getHeight(), Gravity.LEFT | Gravity.TOP));
        final android.widget.ImageView button = buttonPicture();
        layout.addView(button, new FrameLayout.LayoutParams(anchor.getWidth(), anchor.getHeight(), Gravity.LEFT | Gravity.TOP));
        veilBackdrop = backdrop;
        veilButton = button;
        layout.setOnClickListener(v -> dismiss());
        layout.setAlpha(0f);
        veil = new PopupWindow(layout, root.getWidth(), root.getHeight());
        veil.setTouchable(false);
        veil.setClippingEnabled(false);
        veil.showAtLocation(anchor, Gravity.LEFT | Gravity.TOP, 0, 0);
        layout.post(() -> {
            final int[] c = new int[2], a = new int[2], r = new int[2];
            layout.getLocationOnScreen(c);
            anchor.getLocationOnScreen(a);
            root.getLocationOnScreen(r);
            backdrop.setX(r[0] - c[0]);
            backdrop.setY(r[1] - c[1]);
            button.setX(a[0] - c[0]);
            button.setY(a[1] - c[1]);
            layout.animate().alpha(1f).setDuration(180).start();
        });
    }

    public KatFloatRow around() {
        radial = true;
        maxScroll = 0;
        scroll = 0;
        return this;
    }

    private void layoutItems() {
        if (baseY == null) {
            baseY = new float[items.size()];
        }
        for (int i = 0; i < items.size(); i++) {
            final View v = items.get(i).view;
            v.setX(startX - scroll + i * (size + gap));
            v.setY(rowTop);
            baseY[i] = rowTop;
            if (i < captions.size()) {
                final TextView caption = captions.get(i);
                caption.setX(Math.max(dp(4), Math.min(v.getX() + size / 2f - captionWidth / 2f, AndroidUtilities.displaySize.x - captionWidth - dp(4))));
                caption.setY(rowTop + size + dp(6));
                captionY()[i] = rowTop + size + dp(6);
            }
        }
    }

    // The one open now: closed when its screen goes (left, covered, the app in the background) — KatFloatRow.dismissOpen()
    private static KatFloatRow open;
    private final View.OnAttachStateChangeListener anchorGone = new View.OnAttachStateChangeListener() {
        @Override
        public void onViewAttachedToWindow(View v) {
        }

        @Override
        public void onViewDetachedFromWindow(View v) {
            dismiss();
        }
    };

    /** Closes the options open now, if any (when their screen is left). */
    public static void dismissOpen() {
        if (open != null) {
            open.dismiss();
        }
    }

    /** Over this view too when it is shown above the button (the message being replied to, over the field). */
    private View above;
    private int shownY = Integer.MIN_VALUE;
    private android.widget.ImageView veilBackdrop, veilButton;

    public KatFloatRow above(View view) {
        above = view;
        return this;
    }

    // (a row's height on screen: over the button, and over what is shown above it)
    private int rowY() {
        final int[] at = new int[2];
        anchor.getLocationInWindow(at);
        int top = at[1];
        if (above != null && above.isShown() && above.getHeight() > 0) {
            above.getLocationInWindow(at);
            top = Math.min(top, at[1]);
        }
        return top - window.getHeight();
    }

    private final Runnable refreshVeil = () -> {
        if (veil != null && veilBackdrop != null) {
            final android.widget.ImageView fresh = blurredScreen(KatFloatRow.this.anchor.getRootView());
            veilBackdrop.setImageDrawable(fresh.getDrawable());
        }
    };

    // (the button moves — the keyboard closes, a reply shows — and the row goes with it)
    private final android.view.ViewTreeObserver.OnPreDrawListener follow = () -> {
        if (!radial && KatFloatRow.this.window.isShowing()) {
            final int y = rowY();
            if (y != shownY) {
                shownY = y;
                KatFloatRow.this.window.update(0, y, -1, -1);
                if (veil != null && veilButton != null) {
                    final int[] a = new int[2], c = new int[2];
                    KatFloatRow.this.anchor.getLocationOnScreen(a);
                    ((View) veilButton.getParent()).getLocationOnScreen(c);
                    veilButton.setX(a[0] - c[0]);
                    veilButton.setY(a[1] - c[1]);
                    AndroidUtilities.cancelRunOnUIThread(refreshVeil);
                    AndroidUtilities.runOnUIThread(refreshVeil, 250);
                }
            }
        }
        return true;
    };

    public void show() {
        if (open != null && open != this) {
            open.dismiss();
        }
        open = this;
        anchor.addOnAttachStateChangeListener(anchorGone);
        if (radial) {
            showAround();
            return;
        }
        if (blurBehind) {
            showVeil();
        }
        shownY = rowY();
        window.showAtLocation(anchor, Gravity.LEFT | Gravity.TOP, 0, shownY);
        anchor.getViewTreeObserver().addOnPreDrawListener(follow);
        for (int i = 0; i < items.size(); i++) {
            final View v = items.get(i).view;
            v.animate().scaleX(1f).scaleY(1f).setStartDelay(i * 28L).setDuration(260).setInterpolator(new android.view.animation.OvershootInterpolator(1.6f)).start();
            // (in a row the names are always there: only around the button do they wait for the finger)
            if (i < captions.size()) {
                captions.get(i).animate().alpha(1f).setStartDelay(120 + i * 28L).setDuration(180).start();
            }
        }
        anchor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        if (maxScroll > 0) {
            AndroidUtilities.runOnUIThread(edgeScroller, 16);
        }
    }

    private void showAround() {
        final View root = anchor.getRootView();
        final Context context = anchor.getContext();
        // what is behind, blurred (the button itself is put again on top, sharp)
        final android.widget.ImageView backdrop = blurredScreen(root);
        backdrop.setAlpha(0f);
        content.addView(backdrop, 0, new FrameLayout.LayoutParams(root.getWidth(), root.getHeight(), Gravity.LEFT | Gravity.TOP));
        final android.widget.ImageView button = buttonPicture();
        content.addView(button, 1, new FrameLayout.LayoutParams(anchor.getWidth(), anchor.getHeight(), Gravity.LEFT | Gravity.TOP));
        labelView.setVisibility(View.GONE);

        window.setWidth(root.getWidth());
        window.setHeight(root.getHeight());
        window.showAtLocation(anchor, Gravity.LEFT | Gravity.TOP, 0, 0);
        anchor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        content.post(() -> {
            final int[] c = new int[2], a = new int[2], r = new int[2];
            content.getLocationOnScreen(c);
            anchor.getLocationOnScreen(a);
            root.getLocationOnScreen(r);
            backdrop.setX(r[0] - c[0]);
            backdrop.setY(r[1] - c[1]);
            button.setX(a[0] - c[0]);
            button.setY(a[1] - c[1]);
            final float cx = a[0] - c[0] + anchor.getWidth() / 2f, cy = a[1] - c[1] + anchor.getHeight() / 2f;
            // a quarter of a circle, from above the button towards the wider side
            radialX = cx;
            radialY = cy;
            radialLeft = cx > content.getWidth() / 2f;
            for (TextView caption : captions) {
                caption.getLayoutParams().width = dp(100);
                caption.requestLayout();
            }
            // close to the button while the finger is held (no names but the one under it)
            placeRadial(dp(84), false);
            final int n = items.size();
            backdrop.animate().alpha(1f).setDuration(180).start();
            for (int i = 0; i < n; i++) {
                items.get(i).view.animate().scaleX(1f).scaleY(1f).setStartDelay(40 + i * 35L).setDuration(260).setInterpolator(new android.view.animation.OvershootInterpolator(1.6f)).start();
            }
            // (the finger was lifted before they had their places: now they move to where they wait to be tapped)
            if (tapMode) {
                spreadForTap();
            }
        });
    }

    private float radialX, radialY;
    private boolean radialLeft;

    // Puts the options on an arc of `radius` around the button (a bit more than a quarter of a circle, from above it towards
    // the wider side), their names under them.
    private void placeRadial(float radius, boolean animate) {
        final int n = items.size();
        final int cw = dp(100);
        // The arc starts above the button, unless that one (or its name, centered under it) would touch the screen's edge:
        // then it turns away from the edge just enough (counting how far the chosen one moves out while the finger is on it).
        final float reach = radius + (tapMode ? 0 : dp(30));
        final float room = radialLeft ? content.getWidth() - dp(6) - cw / 2f - radialX : radialX - dp(6) - cw / 2f;
        // (from straight up, towards the side the arc goes to: there x moves by reach * cos(angle) away from the edge)
        final double start = room >= 0 ? 90 : Math.min(140, Math.toDegrees(Math.acos(Math.max(-1, room / reach))));
        final double span = Math.min(110, 205 - start);
        for (int i = 0; i < n; i++) {
            final double from = n == 1 ? start : start + span * i / (n - 1);
            final double degrees = radialLeft ? from : 180 - from;
            final double angle = Math.toRadians(degrees);
            final float x = radialX + (float) (radius * Math.cos(angle)), y = radialY - (float) (radius * Math.sin(angle));
            final View v = items.get(i).view;
            v.setPivotY(size / 2f);
            baseY[i] = y - size / 2f;
            if (baseX == null) {
                baseX = new float[n];
                captionX = new float[n];
                outX = new float[n];
                outY = new float[n];
            }
            baseX[i] = x - size / 2f;
            outX[i] = (float) Math.cos(angle);
            outY[i] = (float) -Math.sin(angle);
            if (animate) {
                v.animate().x(x - size / 2f).y(y - size / 2f).scaleX(1f).scaleY(1f).setStartDelay(i * 25L).setDuration(260).setInterpolator(new android.view.animation.OvershootInterpolator(1.2f)).start();
            } else {
                v.setX(x - size / 2f);
                v.setY(y - size / 2f);
            }
            if (i < captions.size()) {
                final TextView caption = captions.get(i);
                caption.setGravity(Gravity.CENTER);
                caption.setMaxLines(2);
                caption.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10);
                if (caption.getLayoutParams().width != cw) {
                    caption.getLayoutParams().width = cw;
                    caption.requestLayout();
                }
                captionX[i] = Math.max(dp(6), Math.min(x - cw / 2f, content.getWidth() - cw - dp(6)));
                caption.setX(captionX[i]);
                captionY()[i] = y + size / 2f + dp(4);
                caption.setY(captionY()[i]);
            }
        }
    }

    public boolean isShowing() {
        return window.isShowing();
    }

    private int indexAt(float rawX, float rawY) {
        final int[] at = new int[2];
        content.getLocationOnScreen(at);
        if (radial) {
            int best = -1;
            float bestD = Float.MAX_VALUE;
            for (int i = 0; i < items.size(); i++) {
                final View v = items.get(i).view;
                final float x0 = baseX != null ? baseX[i] : v.getX();
                final float dx = rawX - (at[0] + x0 + size / 2f), dy = rawY - (at[1] + baseY[i] + size / 2f);
                float d = (float) Math.sqrt(dx * dx + dy * dy);
                if (i == hovered && baseX != null) {
                    // (the one chosen has moved out: where it is now counts too)
                    final float mx = dx - outX[i] * dp(30), my = dy - outY[i] * dp(30);
                    d = Math.min(d, (float) Math.sqrt(mx * mx + my * my));
                }
                if (d < bestD) {
                    bestD = d;
                    best = i;
                }
            }
            return bestD <= size * 0.9f ? best : -1;
        }
        if (rawY >= 0 && (rawY < at[1] + rowTop - dp(24) || rawY > at[1] + rowTop + size + dp(10) + captionHeight)) {
            return -1;
        }
        int best = -1;
        float bestD = Float.MAX_VALUE;
        for (int i = 0; i < items.size(); i++) {
            final View v = items.get(i).view;
            final float d = Math.abs(rawX - (at[0] + v.getX() + size / 2f));
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return bestD <= (size + gap) / 2f ? best : -1;
    }

    /** The finger of the button's touch moved (screen coordinates). */
    public void move(float rawX, float rawY) {
        move(rawX, rawY, Float.NaN, Float.NaN);
    }

    private float lastRawY = Float.NaN, lastLocalX = Float.NaN, lastLocalY = Float.NaN;

    /**
     * The finger of the button's touch moved: screen coordinates, and the same point in the button's own coordinates
     * (those are what decide whether the finger is still on the button: the button's place on the screen can be
     * reported differently while it moves, as with a Mini App minimized under the field).
     */
    public void move(float rawX, float rawY, float localX, float localY) {
        lastRawX = rawX;
        lastRawY = rawY;
        lastLocalX = localX;
        lastLocalY = localY;
        final boolean outside;
        if (!Float.isNaN(localY)) {
            outside = localY < -dp(6) || localX < -dp(12) || localX > anchor.getWidth() + dp(12) || radial && localY > anchor.getHeight() + dp(12);
        } else {
            final int[] a = new int[2];
            anchor.getLocationOnScreen(a);
            outside = rawY < a[1] - dp(6) || rawX < a[0] - dp(12) || rawX > a[0] + anchor.getWidth() + dp(12) || radial && rawY > a[1] + anchor.getHeight() + dp(12);
        }
        if (outside) {
            leftButton = true;
        }
        updateHover(rawX, rawY);
    }

    // (in a row: the finger is on the button — or below its top — rather than up among the options)
    private boolean fingerOnButton(float rawY) {
        if (!Float.isNaN(lastLocalY)) {
            return lastLocalY >= -dp(6);
        }
        if (Float.isNaN(rawY)) {
            return true;
        }
        final int[] a = new int[2];
        anchor.getLocationOnScreen(a);
        return rawY >= a[1] - dp(6);
    }

    private void updateHover(float rawX, float rawY) {
        final int[] a = new int[2];
        anchor.getLocationOnScreen(a);
        // (while on the button itself nothing is chosen: lifting the finger there keeps the row open)
        if (radial) {
            final float dx = !Float.isNaN(lastLocalX) ? lastLocalX - anchor.getWidth() / 2f : rawX - (a[0] + anchor.getWidth() / 2f);
            final float dy = !Float.isNaN(lastLocalY) ? lastLocalY - anchor.getHeight() / 2f : rawY - (a[1] + anchor.getHeight() / 2f);
            setHovered(Math.sqrt(dx * dx + dy * dy) < Math.max(anchor.getWidth(), anchor.getHeight()) / 2f + dp(4) ? -1 : indexAt(rawX, rawY));
            return;
        }
        if (fingerOnButton(rawY)) {
            setHovered(-1);
            return;
        }
        // (the button's top as the finger sees it)
        final float buttonTop = !Float.isNaN(lastLocalY) ? rawY - lastLocalY : a[1];
        final int next = indexAt(rawX, Math.min(rawY, buttonTop - dp(20)));
        setHovered(next);
    }

    private void setHovered(int next) {
        if (next == hovered) {
            return;
        }
        if (hovered >= 0) {
            if (radial && baseX != null) {
                items.get(hovered).view.animate().scaleX(1f).scaleY(1f).x(baseX[hovered]).y(baseY[hovered]).setStartDelay(0).setDuration(140).start();
            } else {
                items.get(hovered).view.animate().scaleX(1f).scaleY(1f).y(baseY[hovered]).setStartDelay(0).setDuration(140).start();
            }
            if (radial && hovered < captions.size()) {
                if (tapMode) {
                    captions.get(hovered).animate().alpha(0f).x(captionX[hovered]).y(captionY()[hovered]).setStartDelay(0).setDuration(120).start();
                } else {
                    captions.get(hovered).animate().alpha(0f).setStartDelay(0).setDuration(100).start();
                }
            }
        }
        hovered = next;
        if (hovered >= 0) {
            final Item item = items.get(hovered);
            // its name, only while the finger is on it (below it, clear of it grown)
            // around the button it also moves out a little, away from the others, to make room for its name
            final float dx = radial && baseX != null ? outX[hovered] * dp(30) : 0, dy = radial && baseX != null ? outY[hovered] * dp(30) : 0;
            if (radial && !tapMode && baseX != null && hovered < captions.size()) {
                // while the finger is held, beside it (on the side away from the button), where the finger doesn't cover it
                // and clear of the others; under them only once they wait to be tapped
                final TextView caption = captions.get(hovered);
                caption.setGravity((radialLeft ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
                // (as wide as its name, on one line, and bigger: beside it there is room)
                caption.setMaxLines(1);
                caption.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                final int w = (int) Math.ceil(caption.getPaint().measureText(String.valueOf(caption.getText()))) + caption.getPaddingLeft() + caption.getPaddingRight() + dp(2);
                caption.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                final int h = caption.getMeasuredHeight();
                caption.getLayoutParams().width = w;
                caption.layout(0, 0, w, h);
                caption.requestLayout();
                final float half = size * 1.45f / 2f;
                final float cx = baseX[hovered] + dx + size / 2f, cy = baseY[hovered] + dy + size / 2f;
                final float x = radialLeft ? cx - half - dp(6) - w : cx + half + dp(6);
                caption.animate().cancel();
                caption.setX(Math.max(dp(4), Math.min(x, content.getWidth() - w - dp(4))));
                caption.setY(cy - h / 2f);
                caption.setAlpha(0f);
                caption.animate().alpha(1f).setStartDelay(60).setDuration(120).start();
            } else if (radial && hovered < captions.size()) {
                final TextView caption = captions.get(hovered);
                caption.setX(captionX[hovered]);
                caption.setY(captionY()[hovered]);
                caption.animate().alpha(1f).x(Math.max(dp(6), Math.min(captionX[hovered] + dx, content.getWidth() - caption.getWidth() - dp(6)))).y(captionY()[hovered] + dy + dp(12)).setStartDelay(0).setDuration(140).start();
            }
            if (radial && baseX != null) {
                item.view.animate().scaleX(1.45f).scaleY(1.45f).x(baseX[hovered] + dx).y(baseY[hovered] + dy).setStartDelay(0).setDuration(140).start();
            } else {
                item.view.animate().scaleX(1.45f).scaleY(1.45f).y(baseY[hovered] - dp(16)).setStartDelay(0).setDuration(140).start();
            }
            item.view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
            if (item.label != null && !captioned) {
                labelView.setText(item.label);
                labelView.measure(View.MeasureSpec.makeMeasureSpec(AndroidUtilities.displaySize.x, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                final float cx = item.view.getX() + size / 2f;
                labelView.setX(Math.max(dp(8), Math.min(cx - labelView.getMeasuredWidth() / 2f, AndroidUtilities.displaySize.x - dp(8) - labelView.getMeasuredWidth())));
                labelView.setY(0);
                labelView.animate().alpha(1f).setDuration(120).start();
            }
        } else {
            labelView.animate().alpha(0f).setDuration(120).start();
        }
    }

    /**
     * The finger of the button's touch was lifted: chooses the item under it. Lifted without having left the button, the
     * row stays open to be tapped; returns whether it is still open.
     */
    public boolean release() {
        AndroidUtilities.cancelRunOnUIThread(edgeScroller);
        if (hovered >= 0) {
            choose(hovered);
            return false;
        }
        if (!leftButton) {
            tapMode = true;
            // (around the button their places are known only once shown: lifted at once, they move when they get them)
            if (!radial || baseX != null) {
                spreadForTap();
            }
            window.setTouchable(true);
            if (veil != null) {
                veil.setTouchable(true);
                veil.update();
            }
            // (and Back closes them, not the screen under them)
            window.setFocusable(true);
            window.update();
            content.setClickable(true);
            return true;
        }
        dismiss();
        return false;
    }

    // To tap one, without a finger passing over them: all their names; around the button, they move away to make room.
    private void spreadForTap() {
        if (radial) {
            placeRadial(dp(items.size() > 3 ? 150 : 120), true);
        }
        for (int i = 0; radial && i < captions.size(); i++) {
            captions.get(i).animate().cancel();
            captions.get(i).setAlpha(0f);
            captions.get(i).animate().alpha(1f).setStartDelay(150 + i * 25L).setDuration(180).start();
        }
    }

    private void choose(int i) {
        final Item item = items.get(i);
        dismiss();
        if (item.action != null) {
            item.action.run();
        }
    }

    public void dismiss() {
        AndroidUtilities.cancelRunOnUIThread(edgeScroller);
        hovered = -1;
        if (open == this) {
            open = null;
        }
        anchor.removeOnAttachStateChangeListener(anchorGone);
        anchor.getViewTreeObserver().removeOnPreDrawListener(follow);
        AndroidUtilities.cancelRunOnUIThread(refreshVeil);
        try {
            window.dismiss();
            if (veil != null) {
                veil.dismiss();
                veil = null;
            }
        } catch (Exception ignore) {
        }
    }

    /** A round button with an icon, for rows of options. */
    /** Colors of the option bubbles (from light, above, to dark, below). */
    public static final int BLUE = 0, GREEN = 1, ORANGE = 2, GOLD = 3, GREY = 4, VIOLET = 5;
    private static final int[][] GRADIENTS = {
        {0xFF5BC0FF, 0xFF2156D9},
        {0xFF5FDB8F, 0xFF1E9E55},
        {0xFFFFB55C, 0xFFF06A0F},
        {0xFFFFD95A, 0xFFE89B00},
        {0xFFA9B4C6, 0xFF5D697D},
        {0xFFB08CFF, 0xFF6A3FE0},
    };

    public static View iconBubble(Context context, int icon, Theme.ResourcesProvider resourcesProvider) {
        return iconBubble(context, icon, BLUE);
    }

    /**
     * A round button with a colored emoji (as the role badges), on the color of the menus tinted with `color`, with light
     * from above, a bright edge and a shadow of its color.
     */
    public static View emojiBubble(Context context, String emoji, int color, Theme.ResourcesProvider resourcesProvider) {
        final android.widget.ImageView view = pictureBubble(context, color, resourcesProvider);
        view.setPadding(dp(12), dp(12), dp(12), dp(12));
        final android.graphics.drawable.Drawable picture = org.telegram.messenger.Emoji.getEmojiBigDrawable(emoji);
        if (picture != null) {
            view.setImageDrawable(picture);
            // (the emoji pictures arrive a moment later)
            for (int delay : new int[] {100, 300, 700, 1500}) {
                view.postDelayed(view::invalidate, delay);
            }
        }
        return view;
    }

    /** A round button with an icon of several colors (kat_ic_*), as the role badges, in the same kind of bubble. */
    public static View colorIconBubble(Context context, int icon, int color, Theme.ResourcesProvider resourcesProvider) {
        final android.widget.ImageView view = pictureBubble(context, color, resourcesProvider);
        view.setPadding(dp(11), dp(11), dp(11), dp(11));
        view.setImageResource(icon);
        return view;
    }

    private static android.widget.ImageView pictureBubble(Context context, int color, Theme.ResourcesProvider resourcesProvider) {
        final int[] colors = GRADIENTS[Math.max(0, Math.min(GRADIENTS.length - 1, color))];
        final int surface = Theme.getColor(Theme.key_actionBarDefaultSubmenuBackground, resourcesProvider);
        final android.widget.ImageView view = new android.widget.ImageView(context);
        view.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        final GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {
            androidx.core.graphics.ColorUtils.blendARGB(surface, colors[0], 0.22f),
            androidx.core.graphics.ColorUtils.blendARGB(surface, colors[1], 0.38f)
        });
        base.setShape(GradientDrawable.OVAL);
        final GradientDrawable gloss = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0x66FFFFFF, 0x00FFFFFF, 0x00000000, 0x1A000000});
        gloss.setShape(GradientDrawable.OVAL);
        final GradientDrawable edge = new GradientDrawable();
        edge.setShape(GradientDrawable.OVAL);
        edge.setColor(0);
        edge.setStroke(Math.max(1, dp(1.5f)), androidx.core.graphics.ColorUtils.setAlphaComponent(colors[1], 0x88));
        view.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[] {base, gloss, edge}));
        view.setElevation(dp(8));
        view.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline outline) {
                outline.setOval(0, 0, v.getWidth(), v.getHeight());
            }
        });
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            view.setOutlineSpotShadowColor(colors[1]);
            view.setOutlineAmbientShadowColor(colors[1]);
        }
        return view;
    }

    /** A round button with a white icon on a colored gradient, a light edge and a shadow of its color. */
    public static View iconBubble(Context context, int icon, int color) {
        final int[] colors = GRADIENTS[Math.max(0, Math.min(GRADIENTS.length - 1, color))];
        final android.widget.ImageView view = new android.widget.ImageView(context);
        view.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        view.setImageResource(icon);
        view.setColorFilter(new android.graphics.PorterDuffColorFilter(0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN));
        final GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        base.setShape(GradientDrawable.OVAL);
        // light from above and a thin bright edge: it looks round instead of flat
        final GradientDrawable gloss = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0x55FFFFFF, 0x00FFFFFF, 0x00000000, 0x22000000});
        gloss.setShape(GradientDrawable.OVAL);
        final GradientDrawable edge = new GradientDrawable();
        edge.setShape(GradientDrawable.OVAL);
        edge.setColor(0);
        edge.setStroke(Math.max(1, dp(1.5f)), 0x66FFFFFF);
        view.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[] {base, gloss, edge}));
        view.setElevation(dp(8));
        view.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline outline) {
                outline.setOval(0, 0, v.getWidth(), v.getHeight());
            }
        });
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            view.setOutlineSpotShadowColor(colors[1]);
            view.setOutlineAmbientShadowColor(colors[1]);
        }
        return view;
    }

    /**
     * Helps a button use a row: call it from the button's OnTouchListener. A long press shows the row made by
     * `factory` (null: nothing to show), and the touch then moves and chooses in it.
     */
    public static class Holder {
        private final View button;
        private final java.util.function.Supplier<KatFloatRow> factory;
        private KatFloatRow row;
        private boolean active;
        private float downX, downY;
        private final Runnable longPress = this::open;

        public Holder(View button, java.util.function.Supplier<KatFloatRow> factory) {
            this.button = button;
            this.factory = factory;
        }

        private void open() {
            row = factory.get();
            if (row == null) {
                return;
            }
            active = true;
            button.setPressed(false);
            if (button.getParent() != null) {
                button.getParent().requestDisallowInterceptTouchEvent(true);
            }
            row.show();
        }

        /** @return true when the touch belongs to the row (the button must not see it) */
        public boolean onTouch(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    active = false;
                    if (row != null && row.isShowing()) {
                        row.dismiss();
                    }
                    downX = e.getRawX();
                    downY = e.getRawY();
                    AndroidUtilities.runOnUIThread(longPress, android.view.ViewConfiguration.getLongPressTimeout());
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (active) {
                        row.move(e.getRawX(), e.getRawY(), e.getX(), e.getY());
                        return true;
                    }
                    if (Math.abs(e.getRawX() - downX) > dp(12) || Math.abs(e.getRawY() - downY) > dp(12)) {
                        AndroidUtilities.cancelRunOnUIThread(longPress);
                    }
                    return false;
                case MotionEvent.ACTION_UP:
                    AndroidUtilities.cancelRunOnUIThread(longPress);
                    if (active) {
                        active = false;
                        row.release();
                        button.setPressed(false);
                        return true;
                    }
                    return false;
                case MotionEvent.ACTION_CANCEL:
                    AndroidUtilities.cancelRunOnUIThread(longPress);
                    if (active) {
                        active = false;
                        row.dismiss();
                        return true;
                    }
                    return false;
            }
            return active;
        }
    }
}
