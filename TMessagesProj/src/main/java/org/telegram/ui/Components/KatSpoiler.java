package org.telegram.ui.Components;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;

/**
 * Kat: hides a piece of text under a spoiler, as in messages: a tap on it shows it. Used for the user's own phone
 * number, so that it doesn't leak in a screenshot. Only a {@link org.telegram.ui.Components.spoilers.SpoilersTextView}
 * draws it.
 */
public class KatSpoiler {

    /** The whole text under a spoiler. */
    public static CharSequence of(CharSequence text) {
        if (TextUtils.isEmpty(text)) {
            return text;
        }
        final SpannableStringBuilder s = new SpannableStringBuilder(text);
        s.setSpan(span(), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    /** Only the first appearance of part under a spoiler. */
    public static CharSequence of(CharSequence text, String part) {
        if (TextUtils.isEmpty(text) || TextUtils.isEmpty(part)) {
            return text;
        }
        final int start = text.toString().indexOf(part);
        if (start < 0) {
            return text;
        }
        final SpannableStringBuilder s = new SpannableStringBuilder(text);
        s.setSpan(span(), start, start + part.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    private static TextStyleSpan span() {
        final TextStyleSpan.TextStyleRun run = new TextStyleSpan.TextStyleRun();
        run.flags = TextStyleSpan.FLAG_STYLE_SPOILER;
        return new TextStyleSpan(run);
    }
}
