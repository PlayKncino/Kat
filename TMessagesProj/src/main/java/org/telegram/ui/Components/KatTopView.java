package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.KatGroupTop;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.Date;

/** Kat: a group's top (KatGroupTop): its rows, in KatTopSheet and in the picture to send. */
public class KatTopView extends View {

    public static final int[] PERIOD_NAMES = {R.string.KatCount24h, R.string.KatCount7d, R.string.KatCount30d, R.string.KatCountYear, R.string.KatCountTotal};
    private static final int ROW = 50;   // (dp)
    private static final int[] MEDALS = {0xFFF0AE1B, 0xFF98A3B0, 0xFFC77F4A};
    private static final int BLUE = 0xFF3D8BFF;

    /** Someone's row, drawn at any size: `u` is what a dp measures. */
    private static class Line {
        final KatGroupTop.Row row;
        final String name;
        final AvatarDrawable initials = new AvatarDrawable();
        final ImageReceiver photo;
        final TLObject peer;

        Line(KatGroupTop top, KatGroupTop.Row row, View parent) {
            this.row = row;
            final MessagesController controller = MessagesController.getInstance(top.account);
            final TLRPC.User user = row.id > 0 ? controller.getUser(row.id) : null;
            final TLRPC.Chat chat = row.id == -top.chat.id ? top.chat : row.id < 0 ? controller.getChat(-row.id) : null;
            photo = new ImageReceiver(parent);
            photo.setInvalidateAll(true);
            if (row.hidden) {
                peer = null;
                name = getString(R.string.KatTopAnonymous);
                initials.setInfo(0, name, null);
            } else {
                peer = user != null ? user : chat;
                name = user != null ? UserObject.getUserName(user) : chat != null ? chat.title : String.valueOf(row.id);
                if (user != null) {
                    initials.setInfo(top.account, user);
                } else if (chat != null) {
                    initials.setInfo(top.account, chat);
                } else {
                    initials.setInfo(row.id, name, null);
                }
            }
        }

        /** → whether there is a photo to wait for. */
        boolean load() {
            photo.onAttachedToWindow();
            final ImageLocation location = peer == null ? null : ImageLocation.getForUserOrChat(peer, ImageLocation.TYPE_SMALL);
            if (location == null) {
                return false;
            }
            photo.setImage(location, "100_100", null, null, null, 0, null, peer, 0);
            return !photo.hasBitmapImage();
        }
    }

    private static final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF rect = new RectF();

    private static void draw(Canvas canvas, Line line, int place, int max, float x, float y, float w, float u, int color) {
        final float middle = y + ROW * u / 2f;
        // its place
        textPaint.setTypeface(AndroidUtilities.bold());
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(14 * u);
        if (place < MEDALS.length) {
            paint.setShader(null);
            paint.setColor(MEDALS[place]);
            canvas.drawCircle(x + 14 * u, middle, 13 * u, paint);
            textPaint.setColor(0xFFFFFFFF);
        } else {
            textPaint.setColor(Theme.multAlpha(color, 0.55f));
        }
        canvas.drawText(String.valueOf(place + 1), x + 14 * u, middle + 5 * u, textPaint);
        // their photo
        final float cx = x + 54 * u, radius = 19 * u;
        final Bitmap face = line.photo.hasBitmapImage() ? line.photo.getBitmap() : null;
        if (face != null && !face.isRecycled()) {
            final BitmapShader shader = new BitmapShader(face, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            final Matrix matrix = new Matrix();
            final float scale = Math.max(radius * 2 / face.getWidth(), radius * 2 / face.getHeight());
            matrix.setScale(scale, scale);
            matrix.postTranslate(cx - face.getWidth() * scale / 2f, middle - face.getHeight() * scale / 2f);
            shader.setLocalMatrix(matrix);
            paint.setColor(Theme.multAlpha(color, 0.12f));   // (behind the ones with transparency)
            canvas.drawCircle(cx, middle, radius, paint);
            paint.setColor(0xFFFFFFFF);
            paint.setShader(shader);
            canvas.drawCircle(cx, middle, radius, paint);
            paint.setShader(null);
        } else {
            line.initials.setTextSize((int) (15 * u));
            line.initials.setRoundRadius((int) radius);
            line.initials.setBounds((int) (cx - radius), (int) (middle - radius), (int) (cx + radius), (int) (middle + radius));
            line.initials.draw(canvas);
        }
        // how many, and their name in what is left
        final float left = x + 82 * u, right = x + w;
        final String count = LocaleController.formatNumber(line.row.count, ' ');
        textPaint.setTextAlign(Paint.Align.RIGHT);
        textPaint.setColor(color);
        textPaint.setTextSize(15 * u);
        canvas.drawText(count, right, middle - u, textPaint);
        final float countWidth = textPaint.measureText(count);
        textPaint.setTextAlign(Paint.Align.LEFT);
        final CharSequence name = TextUtils.ellipsize(line.name.replace('\n', ' '), textPaint, Math.max(0, right - left - countWidth - 10 * u), TextUtils.TruncateAt.END);
        canvas.drawText(name, 0, name.length(), left, middle - u, textPaint);
        // and a bar, against the first one's
        final float top = middle + 8 * u, height = 6 * u;
        paint.setColor(Theme.multAlpha(color, 0.1f));
        rect.set(left, top, right, top + height);
        canvas.drawRoundRect(rect, height / 2, height / 2, paint);
        paint.setColor(place < MEDALS.length ? MEDALS[place] : BLUE);
        rect.right = left + Math.max(height, (right - left) * line.row.count / Math.max(1, max));
        canvas.drawRoundRect(rect, height / 2, height / 2, paint);
    }

    private final ArrayList<Line> lines = new ArrayList<>();
    private final int color;

    public KatTopView(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        color = Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider);
    }

    public void set(KatGroupTop top) {
        clear();
        final StringBuilder text = new StringBuilder();
        for (KatGroupTop.Row row : top.rows) {
            final Line line = new Line(top, row, this);
            line.load();
            lines.add(line);
            text.append(lines.size()).append(". ").append(line.name).append(": ").append(row.count).append("\n");
        }
        setContentDescription(text);
        requestLayout();
        invalidate();
    }

    public void clear() {
        for (Line line : lines) {
            line.photo.onDetachedFromWindow();
        }
        lines.clear();
        requestLayout();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        for (Line line : lines) {
            line.photo.onDetachedFromWindow();
        }
    }

    private float touchedY;

    /** A row was pressed. */
    public void setOnRowClick(Utilities.Callback<KatGroupTop.Row> onClick) {
        setOnClickListener(v -> {
            final int place = (int) (touchedY / dp(ROW));
            if (place >= 0 && place < lines.size()) {
                onClick.run(lines.get(place).row);
            }
        });
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent event) {
        touchedY = event.getY();
        return super.onTouchEvent(event);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(ROW) * lines.size());
    }

    @Override
    protected void onDraw(Canvas canvas) {
        for (int i = 0; i < lines.size(); i++) {
            draw(canvas, lines.get(i), i, lines.get(0).row.count, getPaddingLeft(), i * dp(ROW), getWidth() - getPaddingLeft() - getPaddingRight(), dp(100) / 100f, color);
        }
    }

    /** The picture to send. `done` runs once, on the UI thread (null if it failed). */
    public static void picture(KatGroupTop top, Utilities.Callback<Bitmap> done) {
        final ArrayList<Line> lines = new ArrayList<>();
        final boolean[] drawn = new boolean[1];
        final Runnable finish = () -> {
            if (drawn[0]) {
                return;
            }
            drawn[0] = true;
            Bitmap picture = null;
            try {
                picture = paint(top, lines);
            } catch (Throwable e) {
                FileLog.e(e);
            }
            for (Line line : lines) {
                line.photo.onDetachedFromWindow();
            }
            done.run(picture);
        };
        // (the photos, as far as they come in a few seconds)
        final int[] waiting = {1};
        final Runnable step = () -> {
            if (--waiting[0] == 0) {
                finish.run();
            }
        };
        AndroidUtilities.runOnUIThread(finish, 6000);
        for (KatGroupTop.Row row : top.rows) {
            final Line line = new Line(top, row, null);
            lines.add(line);
            final boolean[] loaded = new boolean[1];
            line.photo.setDelegate((receiver, set, thumb, memCache) -> {
                if (set && !thumb && !loaded[0]) {
                    loaded[0] = true;
                    AndroidUtilities.runOnUIThread(step);
                }
            });
            waiting[0]++;
            if (!line.load() && !loaded[0]) {
                loaded[0] = true;
                waiting[0]--;
            }
        }
        AndroidUtilities.runOnUIThread(step);
    }

    /** The group, the period, the rows (in two columns if they are many) and Kat Messenger's mark. */
    private static Bitmap paint(KatGroupTop top, ArrayList<Line> lines) {
        final int columns = lines.size() > 10 ? 2 : 1;
        final int perColumn = (lines.size() + columns - 1) / columns;
        final int widthPx = columns == 2 ? 1280 : 1080;
        final float width = columns == 2 ? 820 : 440, u = widthPx / width;
        final float cardTop = 92, cardHeight = perColumn * ROW + 20, height = cardTop + cardHeight + 56;
        final Bitmap bitmap = Bitmap.createBitmap(widthPx, Math.round(height * u), Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        paint.setColor(0xFFFFFFFF);
        paint.setShader(new LinearGradient(0, 0, widthPx, bitmap.getHeight(), new int[]{0xFF4DA3FF, 0xFF2563EB, 0xFF1B3FB5}, null, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, widthPx, bitmap.getHeight(), paint);
        paint.setShader(null);
        final Drawable cat = ApplicationLoader.applicationContext.getResources().getDrawable(R.drawable.kat_bot).mutate();
        cat.setAlpha(28);
        cat.setBounds((int) ((width - 170) * u), (int) (-34 * u), (int) ((width + 30) * u), (int) (166 * u));
        cat.draw(canvas);

        textPaint.setTypeface(AndroidUtilities.bold());
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(0xFFFFFFFF);
        textPaint.setTextSize(22 * u);
        final CharSequence title = TextUtils.ellipsize(top.chat.title.replace('\n', ' '), textPaint, (width - 48) * u, TextUtils.TruncateAt.END);
        canvas.drawText(title, 0, title.length(), width * u / 2, 40 * u, textPaint);
        textPaint.setTextSize(15 * u);
        textPaint.setColor(0xE6FFFFFF);
        canvas.drawText(getString(R.string.KatTopTitle) + " · " + getString(PERIOD_NAMES[top.period]) + " · " + LocaleController.formatString(R.string.KatTopMessages, LocaleController.formatNumber(top.total, ' ')), width * u / 2, 68 * u, textPaint);

        paint.setColor(0xFFFFFFFF);
        rect.set(14 * u, cardTop * u, (width - 14) * u, (cardTop + cardHeight) * u);
        canvas.drawRoundRect(rect, 18 * u, 18 * u, paint);
        final float column = columns == 2 ? 360 : width - 28 - 36;
        for (int i = 0; i < lines.size(); i++) {
            final float x = 32 + i / perColumn * (column + 36);
            draw(canvas, lines.get(i), i, lines.get(0).row.count, x * u, (cardTop + 10 + i % perColumn * ROW) * u, column * u, u, 0xFF1C2733);
        }

        final Drawable logo = ApplicationLoader.applicationContext.getResources().getDrawable(R.drawable.kat_bot).mutate();
        final float foot = cardTop + cardHeight + 28;
        logo.setBounds((int) (20 * u), (int) ((foot - 14) * u), (int) (48 * u), (int) ((foot + 14) * u));
        logo.draw(canvas);
        textPaint.setTypeface(AndroidUtilities.bold());
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setColor(0xFFFFFFFF);
        textPaint.setTextSize(16 * u);
        canvas.drawText("Kat Messenger", 56 * u, (foot + 6) * u, textPaint);
        // (next to it: at the right, the message's time covers it)
        final float date = 56 * u + textPaint.measureText("Kat Messenger") + 10 * u;
        textPaint.setColor(0xCCFFFFFF);
        textPaint.setTextSize(14 * u);
        canvas.drawText(LocaleController.getInstance().getFormatterYearMax().format(new Date()), date, (foot + 5.5f) * u, textPaint);
        return bitmap;
    }
}
