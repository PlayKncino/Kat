package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.KatGroupTop;
import org.telegram.messenger.KatMessageCounts;
import org.telegram.messenger.KatRoleBadges;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;

/** Kat: the top of a group (KatGroupTop), from the menu of @HeyKatAI's button: each period, and the buttons to send it. */
public class KatTopSheet extends BottomSheet {

    private final int account;
    private final TLRPC.Chat chat;
    private final KatPeerInfoView.Delegate delegate;
    private final TextView[] chips = new TextView[KatGroupTop.PERIODS.length];
    private final TextView status, retry, send;
    private final LineProgressView progress;
    private final KatTopView rows;
    private final LinearLayout buttons;
    private KatGroupTop top;
    private boolean shown, sharing;
    private final Runnable watcher = this::update;
    private final Runnable tick = this::update;
    private boolean closed;

    public KatTopSheet(BaseFragment fragment, TLRPC.Chat chat, KatPeerInfoView.Delegate delegate, Theme.ResourcesProvider resourcesProvider) {
        super(fragment.getParentActivity(), false, resourcesProvider);
        this.account = fragment.getCurrentAccount();
        this.chat = chat;
        this.delegate = delegate;
        final Context context = fragment.getParentActivity();
        final LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);

        final LinearLayout periods = new LinearLayout(context);
        for (int i = 0; i < chips.length; i++) {
            final int period = i;
            chips[i] = text(13, true);
            chips[i].setGravity(Gravity.CENTER);
            chips[i].setText(getString(KatTopView.PERIOD_NAMES[i]));
            chips[i].setOnClickListener(v -> choose(period));
            periods.addView(chips[i], LayoutHelper.createLinear(0, 34, 1f, i == 0 ? 0 : 4, 0, 0, 0));
        }
        content.addView(periods, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 34, 16, 4, 16, 0));

        status = text(14, false);
        status.setGravity(Gravity.CENTER);
        content.addView(status, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 20, 12, 20, 8));
        progress = new LineProgressView(context);
        progress.setProgressColor(getThemedColor(Theme.key_featuredStickers_addButton));
        progress.setBackColor(getThemedColor(Theme.key_dialogGrayLine));
        content.addView(progress, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 4, 20, 0, 20, 12));
        retry = button(R.string.Retry, true);
        retry.setOnClickListener(v -> choose(top.period));
        content.addView(retry, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 16, 4, 16, 8));

        rows = new KatTopView(context, resourcesProvider);
        rows.setPadding(dp(16), 0, dp(20), 0);
        rows.setOnRowClick(row -> {
            if (row.hidden || row.id == -chat.id) {
                return;
            }
            final android.os.Bundle args = new android.os.Bundle();
            args.putLong(row.id > 0 ? "user_id" : "chat_id", Math.abs(row.id));
            dismiss();
            fragment.presentFragment(new org.telegram.ui.ProfileActivity(args));
        });
        final ScrollView scroll = new ScrollView(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                // (the sheet doesn't reach the status bar; 250: the title, the periods and the buttons)
                final int most = AndroidUtilities.displaySize.y - AndroidUtilities.statusBarHeight - dp(250);
                final int given = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED ? most : Math.min(most, MeasureSpec.getSize(heightMeasureSpec));
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(Math.max(dp(120), given), MeasureSpec.AT_MOST));
            }

            @Override
            public boolean dispatchTouchEvent(android.view.MotionEvent event) {
                // (the sheet isn't dragged while the list can go on)
                if (canScrollVertically(-1) || canScrollVertically(1)) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                return super.dispatchTouchEvent(event);
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(rows);
        content.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        buttons = new LinearLayout(context);
        buttons.setOrientation(LinearLayout.VERTICAL);
        send = button(R.string.KatShareToGroup, true);
        send.setOnClickListener(v -> share(false));
        buttons.addView(send, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 16, 8, 16, 0));
        final TextView save = button(R.string.KatShareToSaved, false);
        save.setOnClickListener(v -> share(true));
        buttons.addView(save, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 16, 4, 16, 8));
        content.addView(buttons, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        setTitle(getString(R.string.KatTop), true);
        setCustomView(content);
        fixNavigationBarKey(Theme.key_dialogBackground);
        // (only the periods the group has: KatGroupSpan; counting starts once they are known)
        progress.setProgress(0, false);
        status.setText(getString(R.string.Loading));
        retry.setVisibility(View.GONE);
        buttons.setVisibility(View.GONE);
        final int wanted = Math.max(0, KatGroupTop.runningPeriod(account, chat.id));
        org.telegram.messenger.KatGroupSpan.get(account, chat, has -> {
            if (has != null) {
                for (int i = 0; i < chips.length; i++) {
                    chips[i].setVisibility(has[i] ? View.VISIBLE : View.GONE);
                }
            }
            if (!closed && top == null) {
                choose(org.telegram.messenger.KatGroupSpan.fit(has, wanted));
            }
        });
    }

    private TextView text(int size, boolean bold) {
        final TextView view = new TextView(getContext());
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        view.setTextColor(getThemedColor(Theme.key_dialogTextBlack));
        if (bold) {
            view.setTypeface(AndroidUtilities.bold());
            view.setMaxLines(1);
            view.setEllipsize(TextUtils.TruncateAt.END);
        }
        return view;
    }

    private TextView button(int label, boolean filled) {
        final TextView view = text(15, true);
        view.setText(getString(label));
        view.setGravity(Gravity.CENTER);
        final int color = getThemedColor(Theme.key_featuredStickers_addButton);
        view.setTextColor(filled ? getThemedColor(Theme.key_featuredStickers_buttonText) : color);
        view.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(22), filled ? color : 0, Theme.multAlpha(filled ? 0xFFFFFFFF : color, 0.2f)));
        return view;
    }

    private void choose(int period) {
        if (top != null) {
            top.unwatch(watcher, false);
        }
        final int color = getThemedColor(Theme.key_featuredStickers_addButton), textColor = getThemedColor(Theme.key_dialogTextBlack);
        for (int i = 0; i < chips.length; i++) {
            chips[i].setTextColor(i == period ? getThemedColor(Theme.key_featuredStickers_buttonText) : textColor);
            chips[i].setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(17), i == period ? color : Theme.multAlpha(textColor, 0.06f), Theme.multAlpha(textColor, 0.12f)));
        }
        shown = false;
        rows.clear();
        progress.setProgress(0, false);
        top = KatGroupTop.of(account, chat, period);
        top.watch(watcher);
    }

    private void update() {
        AndroidUtilities.cancelRunOnUIThread(tick);
        final int problem = top.problem();
        final boolean ready = top.isReady() && problem == KatGroupTop.OK;
        progress.setVisibility(ready || problem != KatGroupTop.OK ? View.GONE : View.VISIBLE);
        retry.setVisibility(problem == KatGroupTop.FAILED || problem == KatGroupTop.BUSY ? View.VISIBLE : View.GONE);
        buttons.setVisibility(ready && !top.rows.isEmpty() ? View.VISIBLE : View.GONE);
        send.setVisibility(KatRoleBadges.canSendTop(account, chat) && delegate.canSend() ? View.VISIBLE : View.GONE);
        if (problem != KatGroupTop.OK) {
            status.setText(problem == KatGroupTop.BUSY ? AndroidUtilities.replaceTags(LocaleController.formatString(R.string.KatCountBusy, KatMessageCounts.busyName()))
                : getString(problem == KatGroupTop.LIMIT ? R.string.KatTopLimit : R.string.KatStatsFailed));
        } else if (ready) {
            status.setText(top.rows.isEmpty() ? getString(R.string.KatTopEmpty) : LocaleController.formatString(R.string.KatTopGroup, LocaleController.formatNumber(top.total, ' ')));
            if (!shown) {
                shown = true;
                rows.set(top);
            }
        } else {
            final int wait = top.pausedFor();
            final String now = wait > 1 ? LocaleController.formatString(R.string.KatCountPaused, String.valueOf(wait)) : LocaleController.formatString(R.string.KatTopCounting, (int) (top.progress() * 100) + "%");
            status.setText(top.isBig() ? now + "\n" + getString(R.string.KatTopSlow) : now);
            progress.setProgress(top.progress(), true);
            AndroidUtilities.runOnUIThread(tick, 1000);
        }
    }

    private void share(boolean toSaved) {
        if (sharing || top == null) {
            return;
        }
        sharing = true;
        final KatGroupTop shared = top;
        KatTopView.picture(shared, picture -> {
            sharing = false;
            dismiss();
            if (picture != null) {
                delegate.shareTop(picture, toSaved, org.telegram.messenger.KatCard.captionOfTop(shared));
            }
        });
    }

    @Override
    public void dismissInternal() {
        AndroidUtilities.cancelRunOnUIThread(tick);
        closed = true;
        if (top != null) {
            top.unwatch(watcher, true);
        }
        super.dismissInternal();
    }
}
