package org.telegram.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.Html;
import android.view.View;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Kat: the privacy policies of Kat Messenger and of @HeyKatAI, in the app's language (es, en, ar, pt, ru or zh, else
 * en). They are in the app (assets/kat_policies, made by Tools/kat-policies.cjs), so they open before signing in and
 * without internet. Signing in accepts them, as the phone number's screen says; who was already signed in when they
 * came (13.4.6.6) accepts them once in a window on the chat list ({@link #check}).
 */
public class KatPoliciesActivity extends BaseFragment {

    /** Raised when the policies change in a way that should be accepted again. */
    private static final int VERSION = 2;
    private static final String[] LANGS = {"es", "en", "ar", "pt", "ru", "zh"};

    private WebView webView;

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("kat_policies", Context.MODE_PRIVATE);
    }

    /** Signing in (the phone number's screen tells it accepts them). */
    public static void accepted() {
        prefs().edit().putInt("accepted", VERSION).apply();
    }

    /** On the chat list: who hasn't accepted them yet is asked once (until they do). */
    public static void check(BaseFragment fragment) {
        if (fragment.getParentActivity() == null || prefs().getInt("accepted", 0) >= VERSION
                || !UserConfig.getInstance(fragment.getCurrentAccount()).isClientActivated() || fragment.getVisibleDialog() != null) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity());
        builder.setTitle(LocaleController.getString(R.string.KatPolicies));
        builder.setMessage(LocaleController.getString(R.string.KatPoliciesAcceptText));
        builder.setPositiveButton(LocaleController.getString(R.string.KatPoliciesAccept), (d, w) -> accepted());
        builder.setNeutralButton(LocaleController.getString(R.string.KatPoliciesSee), (d, w) -> fragment.presentFragment(new KatPoliciesActivity()));
        final AlertDialog dialog = builder.create();
        dialog.setCanceledOnTouchOutside(false);
        dialog.setCancelable(false);
        fragment.showDialog(dialog);
    }

    private static String lang() {
        String lang = "en";
        try {
            lang = LocaleController.getInstance().getCurrentLocale().getLanguage();
        } catch (Exception ignore) {
        }
        for (String l : LANGS) {
            if (l.equals(lang)) {
                return l;
            }
        }
        return "en";
    }

    private static String body(String lang) {
        try (InputStream in = ApplicationLoader.applicationContext.getAssets().open("kat_policies/" + lang + ".html")) {
            final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            final byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            FileLog.e(e);
            return "";
        }
    }

    private static String css(int color) {
        return String.format("#%06X", color & 0xFFFFFF);
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(LocaleController.getString(R.string.KatPolicies));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        final FrameLayout frame = new FrameLayout(context);
        frame.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        fragmentView = frame;

        final String lang = lang();
        final String body = body(lang);
        final String page = "<!DOCTYPE html><html dir=\"" + ("ar".equals(lang) ? "rtl" : "ltr") + "\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>"
                + "body{margin:0;padding:8px 18px 32px;font:15px/1.5 sans-serif;color:" + css(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText)) + ";background:" + css(Theme.getColor(Theme.key_windowBackgroundWhite)) + "}"
                + "a{color:" + css(Theme.getColor(Theme.key_windowBackgroundWhiteLinkText)) + ";word-break:break-word}"
                + "h1{font-size:21px;margin:18px 0 8px}h2{font-size:17px;margin:20px 0 6px}ul{padding-inline-start:20px}li{margin:4px 0}"
                + ".updated{color:" + css(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)) + ";font-size:13px}"
                + "nav{display:flex;gap:8px;padding:8px 0}nav a{flex:1;text-align:center;text-decoration:none;font-weight:600;padding:9px 4px;border-radius:18px;background:" + css(Theme.getColor(Theme.key_windowBackgroundGray)) + "}"
                + "#bot{border-top:1px solid " + css(Theme.getColor(Theme.key_divider)) + ";margin-top:28px}"
                + "</style></head><body><nav><a href=\"#kat\">Kat Messenger</a><a href=\"#bot\">@HeyKatAI</a></nav>" + body + "</body></html>";
        try {
            webView = new WebView(context);
            webView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            webView.getSettings().setJavaScriptEnabled(false);
            webView.setWebViewClient(new WebViewClient() {
                @Override
                public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    final String url = request.getUrl().toString();
                    if (url.startsWith("file:")) {
                        return false;   // (the two buttons on top: a place in the page)
                    }
                    if (getParentActivity() != null) {
                        Browser.openUrl(getParentActivity(), url);
                    }
                    return true;
                }
            });
            webView.loadDataWithBaseURL("file:///android_asset/kat_policies/", page, "text/html", "utf-8", null);
            frame.addView(webView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        } catch (Throwable e) {
            FileLog.e(e);   // (no WebView on this phone: the same text, plainer)
            final ScrollView scroll = new ScrollView(context);
            final TextView text = new TextView(context);
            text.setPadding(AndroidUtilities.dp(18), AndroidUtilities.dp(8), AndroidUtilities.dp(18), AndroidUtilities.dp(32));
            text.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            text.setLinkTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteLinkText));
            text.setText(Html.fromHtml(body));
            text.setMovementMethod(new AndroidUtilities.LinkMovementMethodMy());
            scroll.addView(text);
            frame.addView(scroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        }
        return fragmentView;
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        if (webView != null) {
            try {
                webView.destroy();
            } catch (Exception e) {
                FileLog.e(e);
            }
            webView = null;
        }
    }
}
