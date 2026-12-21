package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ReplacementSpan;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.PathParser;

import org.telegram.messenger.KatRoleBadges;

/** Kat: the role badge from @HeyKatAI next to a name (after the boosts): a white icon on a circle of the role's color. */
public class KatRoleBadgeSpan extends ReplacementSpan {

    public final int role;
    private final BadgeDrawable drawable;
    private final int size = dp(16);
    private int gap = dp(4);

    public KatRoleBadgeSpan(int role) {
        this.role = role;
        this.drawable = new BadgeDrawable(role);
    }

    public static CharSequence of(int role) {
        final SpannableString text = new SpannableString("\u2060");
        text.setSpan(new KatRoleBadgeSpan(role), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    /** Right after a word (no boosts between them): more room, so that it doesn't touch it. */
    public void afterText() {
        gap = dp(7);
    }

    public int getWidth() {
        return gap + size;
    }

    @Override
    public int getSize(@NonNull Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
        return getWidth();
    }

    @Override
    public void draw(@NonNull Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, @NonNull Paint paint) {
        final int left = (int) x + gap;
        final int cy = (top + bottom) / 2;
        drawable.setBounds(left, cy - size / 2, left + size, cy + size / 2);
        drawable.draw(canvas);
    }

    // Material Design Icons (Apache 2.0), 24x24.
    private static final String CROWN = "M5,16L3,5L8.5,10L12,4L15.5,10L21,5L19,16H5M19,19C19,19.6 18.6,20 18,20H6C5.4,20 5,19.6 5,19V18H19V19Z";
    private static final String STAR = "M12,17.27L18.18,21L16.54,13.97L22,9.24L14.81,8.62L12,2L9.19,8.62L2,9.24L7.45,13.970L5.82,21L12,17.27Z";
    private static final String SHIELD = "M12,1L3,5V11C3,16.55 6.84,21.74 12,23C17.16,21.74 21,16.550 21,11V5L12,1Z";
    private static final String GAVEL = "M2.3,20.28L11.9,10.68L10.5,9.26L9.78,9.97C9.39,10.36 8.76,10.36 8.37,9.97L7.66,9.26C7.27,8.87 7.27,8.24 7.66,7.85L13.32,2.19C13.71,1.8 14.34,1.8 14.73,2.19L15.44,2.9C15.83,3.29 15.83,3.92 15.44,4.31L14.73,5L16.15,6.43C16.54,6.04 17.17,6.04 17.56,6.43C17.95,6.82 17.95,7.46 17.56,7.85L18.97,9.26L19.68,8.55C20.07,8.16 20.71,8.16 21.1,8.55L21.8,9.26C22.19,9.65 22.19,10.29 21.8,10.68L16.15,16.33C15.76,16.72 15.12,16.72 14.73,16.33L14.03,15.63C13.63,15.24 13.63,14.6 14.03,14.21L14.73,13.5L13.32,12.09L3.71,21.7C3.32,22.09 2.69,22.09 2.3,21.7C1.91,21.31 1.91,20.67 2.3,20.28M20,19A2,2 0 0,1 22,21V22H12V21A2,2 0 0,1 14,19H20Z";
    private static final String FEATHER = "M22,2C22,2 14.36,1.63 8.34,9.88C3.72,16.21 2,22 2,22L3.94,21C5.38,18.5 6.13,17.47 7.54,16C10.07,16.74 12.71,16.65 15,14C13,13.44 11.4,13.57 9.04,13.81C11.69,12 13.5,11.6 16,12L17,10C15.2,9.66 14,9.63 12.22,10.04C14.19,8.65 15.56,7.87 18,8L19.21,6.07C17.65,5.96 16.71,6.13 14.92,6.57C16.53,5.11 18,4.5 20.14,4.19C20.14,4.19 21.45,2.840 22,2Z";

    public static int colorOf(int role) {
        switch (role) {
            case KatRoleBadges.CREATOR: return 0xFFF2A60C;
            case KatRoleBadges.COFOUNDER: return 0xFFF2702C;
            case KatRoleBadges.ADMIN: return 0xFF3D8BFF;
            case KatRoleBadges.MOD: return 0xFF2EB872;
            case KatRoleBadges.FREE: return 0xFF9B7BF0;
            default: return 0xFF8E8E93;
        }
    }

    private static String pathOf(int role) {
        switch (role) {
            case KatRoleBadges.CREATOR: return CROWN;
            case KatRoleBadges.COFOUNDER: return STAR;
            case KatRoleBadges.ADMIN: return SHIELD;
            case KatRoleBadges.MOD: return GAVEL;
            default: return FEATHER;
        }
    }

    /** The badge as a drawable of any size (also for the explanation shown when it is tapped). */
    public static class BadgeDrawable extends Drawable {
        private final Paint circle = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glyph = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path source;
        private final Path path = new Path();
        private final Matrix matrix = new Matrix();
        private int intrinsic = dp(16);

        public BadgeDrawable(int role) {
            circle.setColor(colorOf(role));
            glyph.setColor(0xFFFFFFFF);
            Path p;
            try {
                p = PathParser.createPathFromPathData(pathOf(role));
            } catch (Exception e) {
                p = new Path();
            }
            source = p;
        }

        public BadgeDrawable setSize(int size) {
            intrinsic = size;
            return this;
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            final Rect b = getBounds();
            final float size = Math.min(b.width(), b.height());
            final float cx = b.exactCenterX(), cy = b.exactCenterY();
            canvas.drawCircle(cx, cy, size / 2f, circle);
            final float icon = size * 0.62f;
            matrix.setScale(icon / 24f, icon / 24f);
            matrix.postTranslate(cx - icon / 2f, cy - icon / 2f);
            source.transform(matrix, path);
            canvas.drawPath(path, glyph);
        }

        @Override
        public int getIntrinsicWidth() {
            return intrinsic;
        }

        @Override
        public int getIntrinsicHeight() {
            return intrinsic;
        }

        @Override
        public void setAlpha(int alpha) {
            circle.setAlpha(alpha);
            glyph.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
