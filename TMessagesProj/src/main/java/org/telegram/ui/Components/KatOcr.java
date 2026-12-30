package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.TextPaint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;

import java.util.ArrayList;

/**
 * Kat: text in images (OCR), as the media viewer offers it — holding a photo, or a paused video, or its ⋮. On the
 * phone itself, with Google's text recognition (ML Kit through Google Play services: Latin script). Like a lens: all
 * the text found is highlighted on the image itself, and it is selected and copied there. Never for chats where
 * saving is restricted (the viewer checks it).
 * «Traducir» (the owner's request, 2026-12-30, as Lens does): each block of text, translated by Telegram (the same
 * messages.translateText of a message's «Translate», into the language chosen there), is painted over it on the image.
 */
public final class KatOcr {

    private KatOcr() {
    }

    private static TextRecognizer recognizer;

    private static TextRecognizer recognizer() {
        if (recognizer == null) {
            recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        }
        return recognizer;
    }

    /** The text of a bitmap (rotated by `rotation` degrees to be upright); null when it couldn't be read. */
    public static void recognize(Bitmap bitmap, int rotation, Utilities.Callback<Text> done) {
        if (bitmap == null || bitmap.isRecycled()) {
            done.run(null);
            return;
        }
        try {
            recognizer().process(InputImage.fromBitmap(bitmap, rotation))
                .addOnSuccessListener(done::run)
                .addOnFailureListener(e -> {
                    FileLog.e(e);
                    done.run(null);
                });
        } catch (Throwable e) {
            FileLog.e(e);
            done.run(null);
        }
    }

    /** Where the image is on screen, now: a matrix from the upright image's pixels to the overlay's. */
    public interface Placement {
        boolean get(Matrix out);
    }

    /**
     * The text found, over the image: every word highlighted; holding one (or dragging) selects, the handles stretch
     * the selection, and a bar over it copies. A tap outside the text, or back, closes it. It gets its touches from
     * the viewer (handleTouch), which sends it all of them while it's open.
     */
    @SuppressLint("ViewConstructor")
    public static class Overlay extends View {

        // A block of text as ML Kit found it (a paragraph): its words, and its translation once there is one.
        private static class Block {
            final RectF box = new RectF();
            int first, last;
            String text;
            String translated;
            android.text.StaticLayout layout;
            float layoutW = -1, layoutH = -1;
        }

        private static class Word {
            final RectF box;
            final String text;
            final int line;

            Word(RectF box, String text, int line) {
                this.box = box;
                this.text = text;
                this.line = line;
            }
        }

        private final ArrayList<Word> words = new ArrayList<>();
        private final ArrayList<Block> blocks = new ArrayList<>();
        private int translateState;   // 0: the original, 1: translating, 2: the translation shown
        private int selBlockStart = -1, selBlockEnd = -1;   // (with the translation: the blocks selected)
        private int tappedBlock = -1;
        private final RectF pillRect = new RectF();
        private final TextPaint trText = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint trBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private String pillNote;   // (a short note in the button, as "couldn't translate", for a moment)
        private final Placement placement;
        private final Utilities.Callback<String> onCopy;
        private final Runnable onClose;

        private final Matrix matrix = new Matrix();
        private final float[] lastValues = new float[9], values = new float[9];
        private final RectF tmp = new RectF(), union = new RectF();
        private final Paint dimPaint = new Paint(), wordPaint = new Paint(Paint.ANTI_ALIAS_FLAG),
            selPaint = new Paint(Paint.ANTI_ALIAS_FLAG), handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG),
            barPaint = new Paint(Paint.ANTI_ALIAS_FLAG), dividerPaint = new Paint();
        private final TextPaint barText = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final String copyText = LocaleController.getString(R.string.Copy), allText = LocaleController.getString(R.string.SelectAll);

        private int selStart = -1, selEnd = -1;
        private int mode;   // 0: nothing, 1: selecting from `anchor`, 2: moving the start handle, 3: the end one
        private int anchor;
        private boolean barShown;
        private final RectF barRect = new RectF(), copyRect = new RectF(), allRect = new RectF();
        private int pressedButton;   // 1: copy, 2: select all
        private boolean tapOutside, moved;
        private float downX, downY;
        private float appear;
        private boolean closing;

        public Overlay(Context context, Text text, Placement placement, Utilities.Callback<String> onCopy, Runnable onClose) {
            super(context);
            this.placement = placement;
            this.onCopy = onCopy;
            this.onClose = onClose;
            // (Kat settings > Text in images: how sure it must be)
            final float minConfidence = org.telegram.messenger.KatConfig.getInt(org.telegram.messenger.KatConfig.OCR_CONFIDENCE) / 100f;
            int line = 0;
            for (Text.TextBlock block : text.getTextBlocks()) {
                final int firstWord = words.size();
                for (Text.Line l : block.getLines()) {
                    for (Text.Element e : l.getElements()) {
                        final Rect r = e.getBoundingBox();
                        if (r == null || e.getText() == null || e.getText().isEmpty()) continue;
                        // (what it isn't sure of isn't text: a logo's eyes read as "oo", a drawing's lines…)
                        final float confidence = e.getConfidence();
                        if (confidence > 0 && confidence < minConfidence) continue;
                        words.add(new Word(new RectF(r), e.getText(), line));
                    }
                    line++;
                }
                if (words.size() > firstWord) {
                    final Block b = new Block();
                    b.first = firstWord;
                    b.last = words.size() - 1;
                    final StringBuilder sb = new StringBuilder();
                    for (int i = b.first; i <= b.last; i++) {
                        if (i > b.first) sb.append(' ');
                        sb.append(words.get(i).text);
                        if (i == b.first) b.box.set(words.get(i).box);
                        else b.box.union(words.get(i).box);
                    }
                    b.text = sb.toString();
                    blocks.add(b);
                }
            }
            trText.setColor(0xffffffff);
            trBgPaint.setColor(0xff1f2226);
            dimPaint.setColor(0xff000000);
            wordPaint.setColor(0xffffffff);
            selPaint.setColor(0xff3a9bff);
            handlePaint.setColor(0xff3a9bff);
            handlePaint.setStrokeWidth(dp(2));
            barPaint.setColor(0xf2262a30);
            dividerPaint.setColor(0x33ffffff);
            barText.setColor(0xffffffff);
            barText.setTextSize(dp(15));
            barText.setTypeface(AndroidUtilities.bold());
        }

        public boolean isEmpty() {
            return words.isEmpty();
        }

        /** Opened by holding (x, y): the word there is selected, and the finger, if still down, stretches it. */
        public void startAt(float x, float y, boolean fingerDown) {
            final int w = wordAt(x, y, true);
            if (w >= 0) {
                anchor = w;
                selStart = selEnd = w;
                mode = fingerDown ? 1 : 0;
                barShown = !fingerDown;
            } else {
                mode = 0;
                barShown = false;
            }
            tapOutside = false;
            moved = fingerDown;
            invalidate();
        }

        /** Opened from ⋮: all the text, selected. */
        public void selectAll() {
            if (translateState == 2) {
                if (blocks.isEmpty()) return;
                selBlockStart = 0;
                selBlockEnd = blocks.size() - 1;
                barShown = true;
                invalidate();
                return;
            }
            if (words.isEmpty()) return;
            selStart = 0;
            selEnd = words.size() - 1;
            barShown = true;
            invalidate();
        }

        public void close() {
            if (closing) return;
            closing = true;
            invalidate();
        }

        private boolean place() {
            matrix.reset();
            return placement.get(matrix);
        }

        private RectF screen(Word w) {
            matrix.mapRect(tmp, w.box);
            return tmp;
        }

        /** The word at (x, y): only one under the finger (exact), or the nearest one. */
        private int wordAt(float x, float y, boolean exact) {
            if (!place()) return -1;
            int best = -1;
            float bestDist = Float.MAX_VALUE;
            final float slop = dp(10);
            for (int i = 0; i < words.size(); i++) {
                final RectF r = screen(words.get(i));
                final float dx = x < r.left ? r.left - x : x > r.right ? x - r.right : 0;
                final float dy = y < r.top ? r.top - y : y > r.bottom ? y - r.bottom : 0;
                // (a line counts more than a column: dragging along a line keeps to it)
                final float d = dx + dy * 3;
                if (exact && (dx > slop || dy > slop)) continue;
                if (d < bestDist) {
                    bestDist = d;
                    best = i;
                }
            }
            return best;
        }

        private String selectedText() {
            if (translateState == 2) {
                if (selBlockStart < 0) return "";
                final StringBuilder sb = new StringBuilder();
                for (int i = selBlockStart; i <= selBlockEnd; i++) {
                    final Block b = blocks.get(i);
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(b.translated != null ? b.translated : b.text);
                }
                return sb.toString();
            }
            if (selStart < 0 || selEnd < selStart) return "";
            final StringBuilder sb = new StringBuilder();
            for (int i = selStart; i <= selEnd; i++) {
                final Word w = words.get(i);
                if (i > selStart) sb.append(words.get(i - 1).line != w.line ? "\n" : " ");
                sb.append(w.text);
            }
            return sb.toString();
        }

        private boolean nearHandle(boolean start, float x, float y) {
            if (selStart < 0 || !place()) return false;
            final RectF r = screen(words.get(start ? selStart : selEnd));
            final float hx = start ? r.left : r.right, hy = r.bottom + dp(8);
            return Math.abs(x - hx) < dp(24) && Math.abs(y - hy) < dp(28);
        }

        public void handleTouch(MotionEvent ev) {
            if (closing) return;
            final float x = ev.getX(), y = ev.getY();
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    downX = x;
                    downY = y;
                    moved = false;
                    tapOutside = false;
                    pressedButton = 0;
                    mode = 0;
                    tappedBlock = -1;
                    if (!pillRect.isEmpty() && pillRect.contains(x, y)) {
                        pressedButton = 3;
                    } else if (barShown && copyRect.contains(x, y)) {
                        pressedButton = 1;
                    } else if (barShown && !allRect.isEmpty() && allRect.contains(x, y)) {
                        pressedButton = 2;
                    } else if (translateState == 2) {
                        tappedBlock = blockAt(x, y);
                        tapOutside = tappedBlock < 0;
                    } else if (nearHandle(true, x, y)) {
                        mode = 2;
                    } else if (nearHandle(false, x, y)) {
                        mode = 3;
                    } else {
                        final int w = wordAt(x, y, true);
                        if (w >= 0) {
                            mode = 1;
                            anchor = w;
                        } else {
                            tapOutside = true;
                        }
                    }
                    break;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (!moved && Math.hypot(x - downX, y - downY) > AndroidUtilities.touchSlop) moved = true;
                    if (!moved || mode == 0) break;
                    final int w = wordAt(x, y, false);
                    if (w < 0) break;
                    final int s = selStart, e = selEnd;
                    if (mode == 1) {
                        selStart = Math.min(anchor, w);
                        selEnd = Math.max(anchor, w);
                    } else if (mode == 2) {
                        selStart = Math.min(w, selEnd);
                    } else {
                        selEnd = Math.max(w, selStart);
                    }
                    if (s != selStart || e != selEnd) {
                        try {
                            performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE);
                        } catch (Exception ignore) {}
                    }
                    barShown = false;
                    invalidate();
                    break;
                }
                case MotionEvent.ACTION_UP: {
                    if (pressedButton != 0) {
                        if (pressedButton == 1 && copyRect.contains(x, y)) {
                            onCopy.run(selectedText());
                            close();
                        } else if (pressedButton == 2 && allRect.contains(x, y)) {
                            selectAll();
                        } else if (pressedButton == 3 && pillRect.contains(x, y)) {
                            toggleTranslation();
                        }
                    } else if (tappedBlock >= 0 && !moved) {
                        selBlockStart = selBlockEnd = tappedBlock;
                        barShown = true;
                    } else if (tapOutside && !moved) {
                        close();
                    } else if (mode == 1 && !moved) {
                        // (a tap on a word: just that word)
                        selStart = selEnd = anchor;
                        barShown = true;
                    } else if (mode != 0) {
                        barShown = selStart >= 0;
                    }
                    mode = 0;
                    pressedButton = 0;
                    invalidate();
                    break;
                }
                case MotionEvent.ACTION_CANCEL: {
                    mode = 0;
                    pressedButton = 0;
                    barShown = translateState == 2 ? selBlockStart >= 0 : selStart >= 0;
                    invalidate();
                    break;
                }
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            appear = closing ? Math.max(0, appear - 0.12f) : Math.min(1, appear + 0.1f);
            if (closing && appear <= 0) {
                post(onClose);
                return;
            }
            final boolean placed = place();
            matrix.getValues(values);
            boolean changed = false;
            for (int i = 0; i < 9; i++) {
                if (values[i] != lastValues[i]) changed = true;
                lastValues[i] = values[i];
            }
            dimPaint.setAlpha((int) (0x55 * appear));
            canvas.drawRect(0, 0, getWidth(), getHeight(), dimPaint);
            if (placed && translateState == 2) {
                drawTranslation(canvas);
            } else if (placed) {
                final float pad = dp(2), radius = dp(4);
                union.setEmpty();
                for (int i = 0; i < words.size(); i++) {
                    final RectF r = screen(words.get(i));
                    r.inset(-pad, -pad);
                    final boolean sel = selStart >= 0 && i >= selStart && i <= selEnd;
                    if (sel) {
                        selPaint.setAlpha((int) (0x77 * appear));
                        canvas.drawRoundRect(r, radius, radius, selPaint);
                        if (union.isEmpty()) union.set(r);
                        else union.union(r);
                    } else {
                        wordPaint.setAlpha((int) (0x44 * appear));
                        canvas.drawRoundRect(r, radius, radius, wordPaint);
                    }
                }
                if (selStart >= 0) {
                    handlePaint.setAlpha((int) (0xff * appear));
                    drawHandle(canvas, new RectF(screen(words.get(selStart))), true);
                    drawHandle(canvas, new RectF(screen(words.get(selEnd))), false);
                    if (barShown) drawBar(canvas);
                }
            }
            if (!barShown) {
                copyRect.setEmpty();
                allRect.setEmpty();
            }
            drawPill(canvas);
            if (changed || appear < 1 || closing || translateState == 1) postInvalidateOnAnimation();
        }

        private int blockAt(float x, float y) {
            if (!place()) return -1;
            for (int i = 0; i < blocks.size(); i++) {
                matrix.mapRect(tmp, blocks.get(i).box);
                tmp.inset(-dp(6), -dp(6));
                if (tmp.contains(x, y)) return i;
            }
            return -1;
        }

        /** «Traducir» / «Ver original»: asks Telegram once, then switches between the two. */
        private void toggleTranslation() {
            if (translateState == 1) return;
            selStart = selEnd = -1;
            selBlockStart = selBlockEnd = -1;
            barShown = false;
            if (translateState == 2) {
                translateState = 0;
                invalidate();
                return;
            }
            boolean all = !blocks.isEmpty();
            for (Block b : blocks) all &= b.translated != null;
            if (all) {
                translateState = 2;
                invalidate();
                return;
            }
            translateState = 1;
            pillNote = null;
            invalidate();
            translateFrom(0);
        }

        // (in requests of 20 blocks)
        private void translateFrom(int start) {
            final int account = org.telegram.messenger.UserConfig.selectedAccount;
            final org.telegram.tgnet.TLRPC.TL_messages_translateText req = new org.telegram.tgnet.TLRPC.TL_messages_translateText();
            req.flags |= 2;
            final int end = Math.min(blocks.size(), start + 20);
            for (int i = start; i < end; i++) {
                final org.telegram.tgnet.TLRPC.TL_textWithEntities t = new org.telegram.tgnet.TLRPC.TL_textWithEntities();
                t.text = blocks.get(i).text;
                req.text.add(t);
            }
            req.to_lang = org.telegram.messenger.TranslateController.normalizeLanguage(TranslateAlert2.getToLanguage());
            org.telegram.tgnet.ConnectionsManager.getInstance(account).sendRequest(req, (res, err) -> AndroidUtilities.runOnUIThread(() -> {
                if (closing) return;
                if (res instanceof org.telegram.tgnet.TLRPC.TL_messages_translateResult && ((org.telegram.tgnet.TLRPC.TL_messages_translateResult) res).result.size() == end - start) {
                    final ArrayList<org.telegram.tgnet.TLRPC.TL_textWithEntities> result = ((org.telegram.tgnet.TLRPC.TL_messages_translateResult) res).result;
                    for (int i = start; i < end; i++) {
                        final org.telegram.tgnet.TLRPC.TL_textWithEntities t = result.get(i - start);
                        blocks.get(i).translated = t != null && t.text != null ? t.text : blocks.get(i).text;
                        blocks.get(i).layout = null;
                    }
                    if (end < blocks.size()) {
                        translateFrom(end);
                        return;
                    }
                    translateState = 2;
                } else {
                    translateState = 0;
                    pillNote = LocaleController.getString(R.string.KatOcrTranslateFailed);
                    postDelayed(() -> { pillNote = null; invalidate(); }, 2500);
                }
                invalidate();
            }));
        }

        /** Each block covered by its translation, the text made to fit the block (as Lens). */
        private void drawTranslation(Canvas canvas) {
            union.setEmpty();
            final float radius = dp(4);
            for (int i = 0; i < blocks.size(); i++) {
                final Block b = blocks.get(i);
                matrix.mapRect(tmp, b.box);
                tmp.inset(-dp(3), -dp(2));
                final float w = Math.max(dp(16), tmp.width()), h = Math.max(dp(10), tmp.height());
                if (b.layout == null || Math.abs(b.layoutW - w) > 1 || Math.abs(b.layoutH - h) > 1) {
                    b.layoutW = w;
                    b.layoutH = h;
                    b.layout = fit(b.translated != null ? b.translated : b.text, w, h, b.last - b.first + 1, lines(b));
                }
                final float th = Math.max(h, b.layout.getHeight());
                final boolean sel = selBlockStart >= 0 && i >= selBlockStart && i <= selBlockEnd;
                trBgPaint.setAlpha((int) (0xf0 * appear));
                canvas.drawRoundRect(tmp.left, tmp.top, tmp.left + w, tmp.top + th, radius, radius, trBgPaint);
                if (sel) {
                    selPaint.setAlpha((int) (0x66 * appear));
                    canvas.drawRoundRect(tmp.left, tmp.top, tmp.left + w, tmp.top + th, radius, radius, selPaint);
                    final RectF r = new RectF(tmp.left, tmp.top, tmp.left + w, tmp.top + th);
                    if (union.isEmpty()) union.set(r);
                    else union.union(r);
                }
                canvas.save();
                canvas.translate(tmp.left, tmp.top + Math.max(0, (h - b.layout.getHeight()) / 2f));
                b.layout.getPaint().setAlpha((int) (0xff * appear));
                b.layout.draw(canvas);
                canvas.restore();
            }
            if (selBlockStart >= 0 && barShown) drawBar(canvas);
        }

        private int lines(Block b) {
            int n = 1;
            for (int i = b.first + 1; i <= b.last; i++) if (words.get(i).line != words.get(i - 1).line) n++;
            return n;
        }

        // The text in a box w × h: the size of the original lines at first, smaller until it fits (or it's small).
        private android.text.StaticLayout fit(String text, float w, float h, int wordCount, int lineCount) {
            float size = Math.min(dp(30), Math.max(dp(9), h / lineCount * 0.78f));
            android.text.StaticLayout layout;
            while (true) {
                final TextPaint p = new TextPaint(trText);
                p.setTextSize(size);
                layout = new android.text.StaticLayout(text, p, (int) Math.ceil(w), android.text.Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false);
                if (layout.getHeight() <= h * 1.05f || size <= dp(8)) break;
                size *= 0.9f;
            }
            return layout;
        }

        // The «Traducir» button, under the text (it stays while the text is shown).
        private void drawPill(Canvas canvas) {
            if (blocks.isEmpty() || closing) {
                pillRect.setEmpty();
                return;
            }
            final String label = pillNote != null ? pillNote : LocaleController.getString(translateState == 1 ? R.string.KatOcrTranslating : translateState == 2 ? R.string.KatOcrShowOriginal : R.string.KatOcrTranslate);
            final float hp = dp(20), h = dp(40);
            final float w = barText.measureText(label) + hp * 2;
            final float left = (getWidth() - w) / 2f, top = getHeight() - dp(150);
            pillRect.set(left, top, left + w, top + h);
            barPaint.setAlpha((int) (0xf2 * appear));
            canvas.drawRoundRect(pillRect, h / 2f, h / 2f, barPaint);
            barText.setAlpha((int) ((translateState == 1 ? 0x99 : 0xff) * appear));
            canvas.drawText(label, left + hp, top + h / 2f - (barText.descent() + barText.ascent()) / 2f, barText);
        }

        private void drawHandle(Canvas canvas, RectF word, boolean start) {
            final float x = start ? word.left - dp(2) : word.right + dp(2);
            canvas.drawLine(x, word.top - dp(2), x, word.bottom + dp(4), handlePaint);
            canvas.drawCircle(x, word.bottom + dp(9), dp(6), handlePaint);
        }

        private void drawBar(Canvas canvas) {
            final boolean all = translateState == 2 ? selBlockStart == 0 && selBlockEnd == blocks.size() - 1 : selStart == 0 && selEnd == words.size() - 1;
            final float hp = dp(18), h = dp(40);
            final float copyW = barText.measureText(copyText) + hp * 2;
            final float allW = all ? 0 : barText.measureText(allText) + hp * 2;
            final float w = copyW + allW;
            float left = union.centerX() - w / 2f;
            left = Math.max(dp(12), Math.min(getWidth() - dp(12) - w, left));
            float top = union.top - dp(22) - h;
            if (top < dp(90)) top = union.bottom + dp(26);
            if (top + h > getHeight() - dp(24)) top = Math.max(dp(90), union.centerY() - h / 2f);
            barRect.set(left, top, left + w, top + h);
            barPaint.setAlpha((int) (0xf2 * appear));
            canvas.drawRoundRect(barRect, h / 2f, h / 2f, barPaint);
            copyRect.set(left, top, left + copyW, top + h);
            final float ty = top + h / 2f - (barText.descent() + barText.ascent()) / 2f;
            barText.setAlpha((int) (0xff * appear));
            canvas.drawText(copyText, left + hp, ty, barText);
            if (!all) {
                allRect.set(left + copyW, top, left + w, top + h);
                dividerPaint.setAlpha((int) (0x33 * appear));
                canvas.drawRect(left + copyW, top + dp(10), left + copyW + 1, top + h - dp(10), dividerPaint);
                canvas.drawText(allText, left + copyW + hp, ty, barText);
            } else {
                allRect.setEmpty();
            }
        }
    }
}
