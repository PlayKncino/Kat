package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.KatConfig;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.LaunchActivity;

import java.util.ArrayList;

/**
 * Kat: switching to another chat from inside a chat. Sliding a finger in from the right edge of the screen (the
 * back gesture, where the phone has one) shows the chats in a column along that edge, as the quick stickers do: moving
 * the finger up and down enlarges the one under it, and lifting it there opens that chat in place of this one. The
 * column scrolls while the finger rests near its top or bottom end. Lifting the finger anywhere else does what the
 * gesture did before: going back, or nothing.
 *
 * With the back gesture of Android 14 and later the column follows the progress of that gesture (see LaunchActivity);
 * without it (buttons, or older versions) the app watches the right edge itself ({@link #dispatchEdgeTouch}).
 */
@SuppressLint("ViewConstructor")
public class KatChatSwitcher extends FrameLayout {

    private static final int MAX = 100;
    private static final int SIZE = 52, GAP = 10;
    /** Before this, a released finger is a normal back gesture: the quick flick of going back never opens a chat. */
    private static final long ARM_DELAY = 260;

    private static KatChatSwitcher current;

    private final LaunchActivity activity;
    private final ChatActivity fragment;
    private final int account;
    private final ArrayList<Long> dialogs = new ArrayList<>();
    private final ArrayList<View> items = new ArrayList<>();
    /** The name of each chat, at its left: always there, and brighter on the one under the finger. */
    private final ArrayList<TextView> labels = new ArrayList<>();
    private static final float LABEL_IDLE = 0.6f;
    private static final int LABEL_GAP = 10;
    private final long shownAt = SystemClock.elapsedRealtime();
    private float scroll, fingerX = -1, fingerY = -1;
    private int hovered = -1;
    private boolean dismissed;

    // ---------- the back gesture (Android 14 and later) ----------

    /** The back gesture began: shows the column when it comes from the right edge of a chat. */
    public static void onBackStarted(LaunchActivity activity, float touchX, float touchY, boolean rightEdge) {
        if (current != null && rightEdge) {
            // (the app already showed it from the edge: now the gesture of the system carries it)
            current.backDriven = true;
            return;
        }
        dismissCurrent();
        if (rightEdge) {
            current = open(activity, touchY);
            if (current != null) {
                current.backDriven = true;
            }
        }
    }

    /**
     * The column is up, carried by the back gesture: the screen must not start its own back animation under it (the
     * chat sliding away, the chats list prepared behind). Cut short when a chat of the column opens, that animation left
     * the chats list shifted, with an empty strip at its right.
     */
    public static boolean isShowing() {
        return current != null && !current.dismissed;
    }

    public static void onBackProgressed(float touchX, float touchY) {
        if (current != null) {
            current.move(touchX, touchY);
        }
    }

    /**
     * The system cancels the back gesture when the finger is let go back near the edge, which is where the column is:
     * so a chat under the finger is opened anyway. Only near the edge itself, right of the column, nothing is chosen.
     */
    public static void onBackCancelled() {
        final KatChatSwitcher s = current;
        current = null;
        if (s != null) {
            s.release();
        }
    }

    /** The back gesture ended. True when the finger was on a chat and it was opened: then there's no going back. */
    public static boolean onBackInvoked() {
        final KatChatSwitcher s = current;
        current = null;
        return s != null && s.release();
    }

    // ---------- the right edge, seen by the app ----------

    /**
     * A touch that begins at the right edge of a chat is held back from the chat until it is clear what it is: sliding
     * in shows the column, anything else (a tap, scrolling) is then given to the chat as it was. So the message under
     * the edge isn't selected by a long press, nor answered by a swipe, while the gesture starts. Where the phone has
     * a back gesture, the system takes the touch a moment later and it goes on with {@link #onBackStarted}.
     */
    private static MotionEvent held;
    private static float edgeDownX, edgeDownY;
    /** Giving held touches to the chat: they don't come back here. */
    private static boolean passing;

    private boolean backDriven;

    private static int edgeWidth(ViewGroup root) {
        int width = dp(20);
        if (android.os.Build.VERSION.SDK_INT >= 29 && root.getRootWindowInsets() != null) {
            width = Math.max(width, root.getRootWindowInsets().getSystemGestureInsets().right);
        }
        return width;
    }

    private static void pass(ViewGroup root, MotionEvent e) {
        passing = true;
        try {
            root.dispatchTouchEvent(e);
        } finally {
            passing = false;
        }
    }

    private static void dropHeld() {
        if (held != null) {
            held.recycle();
            held = null;
        }
    }

    /** Called with every touch of the window. True when the touch was taken here, and the window must not handle it. */
    public static boolean dispatchEdgeTouch(LaunchActivity activity, ViewGroup root, MotionEvent e) {
        if (passing) {
            return false;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dropHeld();
                dismissCurrent();
                if (e.getX() >= root.getWidth() - edgeWidth(root) && chatOf(activity) != null) {
                    held = MotionEvent.obtain(e);
                    edgeDownX = e.getX();
                    edgeDownY = e.getY();
                    return true;
                }
                return false;
            case MotionEvent.ACTION_MOVE:
                if (current != null) {
                    if (!current.backDriven) {
                        current.move(e.getX(), e.getY());
                    }
                    return true;
                }
                if (held != null) {
                    final float dx = edgeDownX - e.getX(), dy = Math.abs(e.getY() - edgeDownY);
                    if (dx > dp(10) && dx > dy) {
                        current = open(activity, e.getY());
                        if (current != null) {
                            dropHeld();
                            current.move(e.getX(), e.getY());
                            return true;
                        }
                    }
                    if (current == null && (dy > dp(16) || dx < -dp(10) || dx > dp(10))) {
                        // not the gesture (or no chats to show): the chat gets the touch from its start
                        final MotionEvent down = held;
                        held = null;
                        pass(root, down);
                        down.recycle();
                        pass(root, e);
                    }
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP:
                if (held != null) {
                    // a tap at the edge: the chat gets it
                    final MotionEvent down = held;
                    held = null;
                    pass(root, down);
                    down.recycle();
                    pass(root, e);
                    return true;
                }
                if (current != null && !current.backDriven) {
                    final KatChatSwitcher s = current;
                    current = null;
                    s.move(e.getX(), e.getY());
                    s.release();
                    return true;
                }
                return false;
            case MotionEvent.ACTION_CANCEL:
                if (held != null) {
                    // (the system took the touch for its back gesture; the chat never had it)
                    dropHeld();
                    return true;
                }
                if (current != null && !current.backDriven) {
                    // the system took it: its back gesture carries the column on (onBackStarted), or it closes
                    final KatChatSwitcher s = current;
                    AndroidUtilities.runOnUIThread(() -> {
                        if (current == s && !s.backDriven) {
                            dismissCurrent();
                        }
                    }, 250);
                    return true;
                }
                return false;
        }
        return held != null || current != null;
    }

    // ---------- the column ----------

    private static ChatActivity chatOf(LaunchActivity activity) {
        if (!KatConfig.get(KatConfig.EDGE_CHAT_SWITCH) || AndroidUtilities.isTablet()) {
            return null;
        }
        final BaseFragment last = LaunchActivity.getLastFragment();
        if (!(last instanceof ChatActivity) || last.getParentActivity() != activity) {
            return null;
        }
        final ChatActivity chat = (ChatActivity) last;
        return chat.isInPreviewMode() || chat.getParentLayout() == null ? null : chat;
    }

    private static void dismissCurrent() {
        if (current != null) {
            current.dismiss();
            current = null;
        }
    }

    private static KatChatSwitcher open(LaunchActivity activity, float y) {
        final ChatActivity chat = chatOf(activity);
        if (chat == null) {
            return null;
        }
        final KatChatSwitcher s = new KatChatSwitcher(activity, chat);
        if (s.dialogs.isEmpty()) {
            return null;
        }
        final ViewGroup root = activity.getWindow() != null ? activity.getWindow().getDecorView().findViewById(android.R.id.content) : null;
        if (root == null) {
            return null;
        }
        s.addBlur(root);
        root.addView(s, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        s.fingerY = y;
        s.appear();
        return s;
    }

    private KatChatSwitcher(LaunchActivity activity, ChatActivity fragment) {
        super(activity);
        this.activity = activity;
        this.fragment = fragment;
        this.account = fragment.getCurrentAccount();
        setWillNotDraw(false);
        setClipChildren(false);

        final long here = fragment.getDialogId();
        final MessagesController controller = MessagesController.getInstance(account);
        for (TLGen_Dialog d : controller.getDialogs(0)) {
            if (dialogs.size() >= MAX) break;
            if (d == null || d.id == here || DialogObject.isFolderDialogId(d.id)) continue;
            if (org.telegram.messenger.KatChatLock.isHidden(account, d.id)) continue;   // (hidden chats: only in ⋮ > Hidden chats)
            if (peer(controller, d.id) == null) continue;
            dialogs.add(d.id);
        }

        final Context context = getContext();
        final Theme.ResourcesProvider rp = fragment.getResourceProvider();
        for (long id : dialogs) {
            items.add(createItem(context, controller, id, rp));
        }
        for (View v : items) {
            addView(v, new LayoutParams(dp(SIZE), dp(SIZE)));
        }

        for (View v : items) {
            final TextView label = new TextView(context);
            label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            label.setTypeface(AndroidUtilities.bold());
            label.setTextColor(Color.WHITE);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setMaxWidth(dp(200));
            label.setPadding(dp(12), dp(6), dp(12), dp(6));
            final GradientDrawable pill = new GradientDrawable();
            pill.setCornerRadius(dp(16));
            pill.setColor(0xCC000000);
            label.setBackground(pill);
            label.setText((String) v.getTag());
            label.setAlpha(0f);
            labels.add(label);
            addView(label, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private static TLObject peer(MessagesController controller, long id) {
        if (DialogObject.isEncryptedDialog(id)) {
            final TLRPC.EncryptedChat enc = controller.getEncryptedChat(DialogObject.getEncryptedChatId(id));
            return enc == null ? null : controller.getUser(enc.user_id);
        }
        return DialogObject.isUserDialog(id) ? controller.getUser(id) : controller.getChat(-id);
    }

    private View createItem(Context context, MessagesController controller, long id, Theme.ResourcesProvider rp) {
        final FrameLayout item = new FrameLayout(context);
        item.setClipChildren(false);
        final BackupImageView image = new BackupImageView(context);
        image.setRoundRadius(dp(SIZE / 2f));
        final AvatarDrawable avatar = new AvatarDrawable();
        final TLObject peer = peer(controller, id);
        if (peer instanceof TLGen_User && UserObject.isUserSelf((TLGen_User) peer)) {
            avatar.setAvatarType(AvatarDrawable.AVATAR_TYPE_SAVED);
            image.setImageDrawable(avatar);
        } else {
            avatar.setInfo(account, peer);
            image.setForUserOrChat(peer, avatar);
        }
        item.addView(image, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        item.setElevation(dp(4));
        item.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline outline) {
                outline.setOval(0, 0, v.getWidth(), v.getHeight());
            }
        });

        final TLGen_Dialog dialog = controller.dialogs_dict.get(id);
        final int unread = dialog == null ? 0 : dialog.unread_count;
        if (unread > 0) {
            final TextView badge = new TextView(context);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
            badge.setTypeface(AndroidUtilities.bold());
            badge.setTextColor(Color.WHITE);
            badge.setGravity(Gravity.CENTER);
            badge.setMinWidth(dp(20));
            badge.setPadding(dp(5), 0, dp(5), 0);
            badge.setText(unread > 99 ? "99+" : String.valueOf(unread));
            final GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(10));
            final boolean muted = controller.isDialogMuted(id, 0);
            bg.setColor(Theme.getColor(muted ? Theme.key_chats_unreadCounterMuted : Theme.key_chats_unreadCounter, rp));
            bg.setStroke(dp(2), Color.WHITE);
            badge.setBackground(bg);
            item.addView(badge, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 20, Gravity.TOP | Gravity.RIGHT, 0, -4, -6, 0));
        }
        item.setTag(nameOf(controller, id, peer));
        return item;
    }

    private static String nameOf(MessagesController controller, long id, TLObject peer) {
        if (peer instanceof TLGen_User) {
            final TLGen_User user = (TLGen_User) peer;
            if (UserObject.isUserSelf(user) && !DialogObject.isEncryptedDialog(id)) {
                return LocaleController.getString(R.string.SavedMessages);
            }
            return UserObject.getUserName(user);
        }
        return peer instanceof TLGen_Chat ? ((TLGen_Chat) peer).title : "";
    }

    // ---------- layout ----------

    private static final int EDGE_GAP = 52;

    private float columnCenterX() {
        // (away from the edge: between it and the column the finger can go back to cancel)
        return getWidth() - dp(EDGE_GAP + SIZE / 2f);
    }

    private float top() {
        return AndroidUtilities.statusBarHeight + dp(64);
    }

    private float bottom() {
        return getHeight() - AndroidUtilities.navigationBarHeight - dp(24);
    }

    private float contentHeight() {
        return items.size() * dp(SIZE + GAP) - dp(GAP);
    }

    private float maxScroll() {
        return Math.max(0, contentHeight() - (bottom() - top()));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        place();
    }

    private void place() {
        if (getWidth() == 0) return;
        final float cx = columnCenterX();
        // a short list sits centred where the finger is, a long one fills the edge from top to bottom
        float start = top() - scroll;
        final float free = bottom() - top() - contentHeight();
        if (free > 0) {
            start = Math.max(top(), Math.min(bottom() - contentHeight(), (fingerY < 0 ? (top() + bottom()) / 2 : fingerY) - contentHeight() / 2));
        }
        for (int i = 0; i < items.size(); i++) {
            final View v = items.get(i);
            // (by its place, not by translation: the animations move it a little from there)
            final int left = Math.round(cx - dp(SIZE) / 2f), topY = Math.round(start + i * dp(SIZE + GAP));
            v.setTranslationY(0);
            v.layout(left, topY, left + dp(SIZE), topY + dp(SIZE));
            // (only inside the column: not under the status bar nor over the bottom)
            final float y = v.getY();
            v.setVisibility(y < top() - dp(SIZE) / 2f || y + dp(SIZE) / 2f > bottom() + dp(SIZE) ? INVISIBLE : VISIBLE);
            final TextView label = labels.get(i);
            final int lw = label.getMeasuredWidth(), lh = label.getMeasuredHeight();
            final int lr = left - dp(LABEL_GAP), lt = Math.round(topY + dp(SIZE) / 2f - lh / 2f);
            label.layout(lr - lw, lt, lr, lt + lh);
            label.setVisibility(v.getVisibility());
        }
    }

    /** The name under the finger brightens and moves left with its chat, which grows (see updateHover). */
    private void updateLabels() {
        for (int i = 0; i < labels.size(); i++) {
            final boolean on = i == hovered;
            labels.get(i).animate().alpha(on ? 1f : LABEL_IDLE).translationX(on ? -(dp(SIZE) * 0.15f + dp(10)) : 0)
                .setStartDelay(0).setDuration(140).start();
        }
    }

    /** Behind the column, the screen as it was, blurred and a bit darker (as the options of a swiped message). */
    private android.widget.ImageView blur;

    private void addBlur(View root) {
        blur = new android.widget.ImageView(getContext());
        blur.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
        try {
            final int w = Math.max(1, root.getWidth() / 6), h = Math.max(1, root.getHeight() / 6);
            final android.graphics.Bitmap shot = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
            final Canvas canvas = new Canvas(shot);
            canvas.scale(w / (float) root.getWidth(), h / (float) root.getHeight());
            root.draw(canvas);
            org.telegram.messenger.Utilities.stackBlurBitmap(shot, Math.max(8, Math.max(w, h) / 60));
            blur.setImageBitmap(shot);
        } catch (Throwable ignore) {
        }
        blur.setColorFilter(Theme.isCurrentThemeDark() ? 0x66000000 : 0x40000000, android.graphics.PorterDuff.Mode.SRC_ATOP);
        blur.setAlpha(0f);
        addView(blur, 0, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** The blur comes a moment after the finger starts, and the chats over it, one after another. */
    private static final long APPEAR_DELAY = 90;

    private void appear() {
        if (blur != null) {
            blur.animate().alpha(1f).setStartDelay(APPEAR_DELAY).setDuration(180).start();
        }
        for (int i = 0; i < items.size(); i++) {
            final View v = items.get(i);
            v.setAlpha(0f);
            v.setScaleX(0.4f);
            v.setScaleY(0.4f);
            v.setTranslationX(dp(40));
            v.animate().alpha(1f).scaleX(1f).scaleY(1f).translationX(0).setStartDelay(APPEAR_DELAY + Math.min(i, 12) * 14L).setDuration(200)
                .setInterpolator(CubicBezierInterpolator.EASE_OUT_BACK).start();
            final View label = labels.get(i);
            label.setAlpha(0f);
            label.setTranslationX(dp(40));
            label.animate().alpha(LABEL_IDLE).translationX(0).setStartDelay(APPEAR_DELAY + Math.min(i, 12) * 14L).setDuration(200)
                .setInterpolator(CubicBezierInterpolator.EASE_OUT).start();
        }
    }

    // ---------- the finger ----------

    private void move(float x, float y) {
        if (dismissed) return;
        fingerX = x;
        fingerY = y;
        if (getWidth() == 0) return;
        if (maxScroll() > 0) {
            startAutoScroll();
        }
        updateHover();
    }

    private void updateHover() {
        int next = -1;
        if (SystemClock.elapsedRealtime() - shownAt >= ARM_DELAY && fingerX >= columnCenterX() - dp(SIZE + 24) && fingerX <= columnCenterX() + dp(SIZE / 2f + 12)) {
            for (int i = 0; i < items.size(); i++) {
                final View v = items.get(i);
                final float y = v.getY();
                if (fingerY >= y - dp(GAP) / 2f && fingerY < y + dp(SIZE) + dp(GAP) / 2f && y + dp(SIZE) > top() - dp(8) && y < bottom() + dp(8)) {
                    next = i;
                    break;
                }
            }
        }
        if (next != hovered) {
            if (hovered >= 0 && hovered < items.size()) {
                items.get(hovered).animate().alpha(1f).scaleX(1f).scaleY(1f).translationX(0).setStartDelay(0).setDuration(140).start();
            }
            hovered = next;
            if (hovered >= 0) {
                items.get(hovered).animate().alpha(1f).scaleX(1.3f).scaleY(1.3f).translationX(-dp(10)).setStartDelay(0).setDuration(140).start();
                try {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
                } catch (Exception ignore) {
                }
            }
            updateLabels();
        } else if (hovered < 0 && SystemClock.elapsedRealtime() - shownAt < ARM_DELAY) {
            // (not armed yet: looks again when it is, even if the finger stays still)
            removeCallbacks(rearm);
            postDelayed(rearm, ARM_DELAY);
        }
    }

    private final Runnable rearm = this::updateHover;

    private boolean autoScrolling;

    private void startAutoScroll() {
        if (autoScrolling) return;
        autoScrolling = true;
        postOnAnimation(autoScroll);
    }

    private final Runnable autoScroll = new Runnable() {
        private long last = SystemClock.elapsedRealtime();

        @Override
        public void run() {
            final long now = SystemClock.elapsedRealtime();
            final float dt = Math.min(48, now - last) / 1000f;
            last = now;
            if (dismissed) {
                autoScrolling = false;
                return;
            }
            final float zone = dp(96);
            float speed = 0;
            if (fingerY > bottom() - zone) {
                speed = (fingerY - (bottom() - zone)) / zone;
            } else if (fingerY < top() + zone) {
                speed = -((top() + zone) - fingerY) / zone;
            }
            speed = Math.max(-1.5f, Math.min(1.5f, speed));
            final float before = scroll;
            scroll = Math.max(0, Math.min(maxScroll(), scroll + speed * dp(900) * dt));
            if (scroll != before) {
                place();
                updateHover();
            }
            postOnAnimation(this);
        }
    };

    /** Opens the chat under the finger. False when the finger wasn't on one (then it only closes). */
    private boolean release() {
        final int chosen = hovered;
        if (chosen < 0 || chosen >= dialogs.size() || dismissed) {
            dismiss();
            return false;
        }
        final long id = dialogs.get(chosen);
        dismiss();
        final Bundle args = new Bundle();
        if (DialogObject.isEncryptedDialog(id)) {
            args.putInt("enc_id", DialogObject.getEncryptedChatId(id));
        } else if (DialogObject.isUserDialog(id)) {
            args.putLong("user_id", id);
        } else {
            args.putLong("chat_id", -id);
        }
        AndroidUtilities.runOnUIThread(() -> {
            if (fragment.getParentActivity() == null) return;
            if (MessagesController.getInstance(account).checkCanOpenChat(args, fragment)) {
                fragment.presentFragment(new ChatActivity(args), true);
            }
        }, 60);
        return true;
    }

    private void dismiss() {
        if (dismissed) return;
        dismissed = true;
        removeCallbacks(rearm);
        animate().alpha(0f).setDuration(140).withEndAction(() -> {
            if (getParent() instanceof ViewGroup) {
                ((ViewGroup) getParent()).removeView(this);
            }
        }).start();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return false;
    }
}
