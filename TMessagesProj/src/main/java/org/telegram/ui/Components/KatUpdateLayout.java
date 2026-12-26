package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.KatUpdates;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.IUpdateLayout;

/** Kat: the bar at the bottom of the main screen when there is a newer Kat Messenger ({@link KatUpdates}). */
public class KatUpdateLayout extends IUpdateLayout {

    private FrameLayout updateLayout;
    private RadialProgress2 icon;
    private AnimatedTextView textView;

    private final Activity activity;
    private final ViewGroup container;

    public KatUpdateLayout(Activity activity, ViewGroup container) {
        super(activity, container);
        this.activity = activity;
        this.container = container;
    }

    @Override
    public void updateFileProgress(Object[] args) {
        if (textView != null && KatUpdates.getState() == KatUpdates.DOWNLOADING) {
            icon.setProgress(KatUpdates.getProgress(), true);
            textView.setText(LocaleController.formatString(R.string.KatUpdateDownloading, (int) (KatUpdates.getProgress() * 100)), true);
        }
    }

    @Override
    public void createUpdateUI(int currentAccount) {
        if (container == null || updateLayout != null) {
            return;
        }
        updateLayout = new FrameLayout(activity);
        updateLayout.setVisibility(View.INVISIBLE);
        updateLayout.setTranslationY(dp(44));
        updateLayout.setBackground(Theme.getSelectorDrawable(0x40ffffff, false));
        container.addView(updateLayout, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 44, Gravity.LEFT | Gravity.BOTTOM));
        updateLayout.setOnClickListener(v -> {
            // (to update, first what the new version brings, when known)
            final String[] notes = KatUpdates.getState() == KatUpdates.AVAILABLE ? KatUpdates.getNotes() : null;
            if (notes != null) {
                showNotes(notes);
            } else {
                KatUpdates.onClick(activity);
            }
        });

        textView = new AnimatedTextView(activity, true, true, true) {
            @Override
            protected void onDraw(Canvas canvas) {
                canvas.save();
                canvas.translate(dp(15), 0);
                super.onDraw(canvas);
                canvas.translate((getMeasuredWidth() - width()) / 2f - dp(30), dp(11));
                icon.draw(canvas);
                canvas.restore();
            }

            @Override
            protected boolean verifyDrawable(@NonNull Drawable who) {
                return super.verifyDrawable(who);
            }
        };
        textView.setTextSize(dp(15));
        textView.setTypeface(AndroidUtilities.bold());
        textView.setTextColor(0xffffffff);
        textView.setGravity(Gravity.CENTER);
        updateLayout.addView(textView, LayoutHelper.createFrameMatchParent());

        icon = new RadialProgress2(textView);
        icon.setColors(0xffffffff, 0xffffffff, Theme.getColor(Theme.key_featuredStickers_addButton), Theme.getColor(Theme.key_featuredStickers_addButton));
        icon.setProgressRect(0, 0, dp(22), dp(22));
        icon.setCircleRadius(dp(11));
        icon.setAsMini();
    }

    // What is new in the version found, with the button to update.
    private void showNotes(String[] notes) {
        final org.telegram.ui.ActionBar.BottomSheet sheet = new org.telegram.ui.ActionBar.BottomSheet(activity, false);
        final android.widget.LinearLayout layout = new android.widget.LinearLayout(activity);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
        layout.setPadding(dp(22), dp(20), dp(22), dp(12));

        final android.widget.TextView title = new android.widget.TextView(activity);
        title.setText(LocaleController.getString(R.string.KatUpdateWhatsNew));
        title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 20);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        layout.addView(title);

        final String version = KatUpdates.getNewVersion();
        if (version != null) {
            final android.widget.TextView subtitle = new android.widget.TextView(activity);
            subtitle.setText(LocaleController.formatString(R.string.KatUpdateVersion, version));
            subtitle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 14);
            subtitle.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
            layout.addView(subtitle, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 8));
        }

        for (String note : notes) {
            if (note == null || note.trim().isEmpty()) {
                continue;
            }
            final android.widget.TextView line = new android.widget.TextView(activity);
            final android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(note.trim());
            text.setSpan(new android.text.style.BulletSpan(dp(10), Theme.getColor(Theme.key_featuredStickers_addButton)), 0, text.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            line.setText(text);
            line.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 15);
            line.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
            line.setLineSpacing(dp(2), 1f);
            layout.addView(line, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 0));
        }

        final org.telegram.ui.Stories.recorder.ButtonWithCounterView button = new org.telegram.ui.Stories.recorder.ButtonWithCounterView(activity, null);
        button.setText(LocaleController.getString(R.string.KatUpdateNow), false);
        button.setOnClickListener(v -> {
            sheet.dismiss();
            KatUpdates.onClick(activity);
        });
        layout.addView(button, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0, 22, 0, 0));

        final android.widget.ScrollView scroll = new android.widget.ScrollView(activity);
        scroll.addView(layout);
        sheet.setCustomView(scroll);
        sheet.show();
    }

    @Override
    public void updateAppUpdateViews(int currentAccount, boolean animated) {
        if (container == null) {
            return;
        }
        final int state = KatUpdates.getState();
        if (state != KatUpdates.NONE) {
            createUpdateUI(currentAccount);
            if (state == KatUpdates.DOWNLOADED) {
                icon.setIcon(MediaActionDrawable.ICON_UPDATE, true, animated);
                textView.setText(LocaleController.getString(R.string.KatUpdateRestart), animated);
            } else if (state == KatUpdates.DOWNLOADING) {
                icon.setIcon(MediaActionDrawable.ICON_EMPTY, true, animated);
                icon.setProgress(KatUpdates.getProgress(), animated);
                textView.setText(LocaleController.formatString(R.string.KatUpdateDownloading, (int) (KatUpdates.getProgress() * 100)), animated);
            } else {
                icon.setIcon(MediaActionDrawable.ICON_DOWNLOAD, true, animated);
                textView.setText(LocaleController.getString(R.string.KatUpdateAvailable), animated);
            }
            if (updateLayout.getTag() != null) {
                return;
            }
            updateLayout.setVisibility(View.VISIBLE);
            updateLayout.setTag(1);
            // (the bar under it makes room for it)
            container.requestLayout();
            if (animated) {
                updateLayout.animate().translationY(0).setInterpolator(CubicBezierInterpolator.EASE_OUT).setListener(null).setDuration(180).start();
            } else {
                updateLayout.setTranslationY(0);
            }
        } else {
            if (updateLayout == null || updateLayout.getTag() == null) {
                return;
            }
            updateLayout.setTag(null);
            if (animated) {
                updateLayout.animate().translationY(dp(44)).setInterpolator(CubicBezierInterpolator.EASE_OUT).setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        if (updateLayout.getTag() == null) {
                            updateLayout.setVisibility(View.INVISIBLE);
                            container.requestLayout();
                        }
                    }
                }).setDuration(180).start();
            } else {
                updateLayout.setTranslationY(dp(44));
                updateLayout.setVisibility(View.INVISIBLE);
                container.requestLayout();
            }
        }
    }
}
