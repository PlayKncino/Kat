package org.telegram.ui.Components;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;

import androidx.core.graphics.PathParser;

/**
 * Kat: the Pro badge: the rocket of a Pro group's "Grupo Pro" tag in its info (moved there from the photo, 2026-12-18) (the owner's request, 2026-12-17): a white rocket on an
 * orange circle (like "🚀 Pro" in @HeyKatAI's Mini App), with a ring of the background's color around it. Who sees it
 * is the group admins' choice, answered by the bot (KatRoleBadges.showsPro).
 */
public class KatProBadge {

    // Material Design Icons "rocket" (Apache 2.0), 24x24.
    private static final String ROCKET = "M2.81,14.12L5.64,11.29L8.17,10.79C11.39,6.41 17.55,4.22 19.78,4.22C19.78,6.45 17.59,12.61 13.21,15.83L12.71,18.36L9.88,21.19L9.17,17.66C7.76,17.66 7.76,17.66 7.05,16.95C6.34,16.24 6.34,16.24 6.34,14.83L2.81,14.12M5.64,16.95L7.05,18.36L4.39,21.03H2.97V19.61L5.64,16.95M4.22,15.54L5.46,15.71L3,18.16V16.74L4.22,15.54M8.29,18.54L8.46,19.78L7.26,21H5.84L8.29,18.54M13,9.5A1.5,1.5 0 0,0 11.5,11A1.5,1.5 0 0,0 13,12.5A1.5,1.5 0 0,0 14.5,11A1.5,1.5 0 0,0 13,9.5Z";
    private static final int TOP = 0xFFFFB13D, BOTTOM = 0xFFFF6A3D;

    private static Path source;
    private static final Path path = new Path();
    private static final Matrix matrix = new Matrix();
    private static final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint circle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint glyph = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static float shaderTop = Float.NaN, shaderBottom = Float.NaN;

    /** Centered on (cx, cy), `radius` the orange circle's, with a ring `border` wide of `ringColor` around it. */
    public static void draw(Canvas canvas, float cx, float cy, float radius, float border, int ringColor, float alpha) {
        if (source == null) {
            try {
                source = PathParser.createPathFromPathData(ROCKET);
                source.setFillType(Path.FillType.EVEN_ODD);
            } catch (Exception e) {
                source = new Path();
            }
            glyph.setColor(0xFFFFFFFF);
        }
        final int a = (int) (255 * Math.max(0f, Math.min(1f, alpha)));
        if (a == 0) {
            return;
        }
        if (border > 0) {
            ring.setColor(ringColor);
            ring.setAlpha(a * android.graphics.Color.alpha(ringColor) / 255);
            canvas.drawCircle(cx, cy, radius + border, ring);
        }
        if (shaderTop != cy - radius || shaderBottom != cy + radius) {
            shaderTop = cy - radius;
            shaderBottom = cy + radius;
            circle.setShader(new LinearGradient(0, shaderTop, 0, shaderBottom, TOP, BOTTOM, Shader.TileMode.CLAMP));
        }
        circle.setAlpha(a);
        canvas.drawCircle(cx, cy, radius, circle);
        final float icon = radius * 2f * 0.64f;
        matrix.setScale(icon / 24f, icon / 24f);
        matrix.postTranslate(cx - icon / 2f, cy - icon / 2f);
        source.transform(matrix, path);
        path.setFillType(Path.FillType.EVEN_ODD);
        glyph.setAlpha(a);
        canvas.drawPath(path, glyph);
    }

    /** The badge as a Drawable, size px big (for the note shown when the "Grupo Pro" tag is tapped). */
    public static class BadgeDrawable extends android.graphics.drawable.Drawable {
        private final int size;

        public BadgeDrawable(int size) {
            this.size = size;
        }

        @Override
        public void draw(Canvas canvas) {
            final android.graphics.Rect b = getBounds();
            KatProBadge.draw(canvas, b.exactCenterX(), b.exactCenterY(), Math.min(b.width(), b.height()) / 2f, 0, 0, 1f);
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
        public void setColorFilter(android.graphics.ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }
}
