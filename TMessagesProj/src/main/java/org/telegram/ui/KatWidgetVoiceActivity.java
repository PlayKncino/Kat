package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.KatDefaultChats;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.ui.ActionBar.Theme;

/**
 * Kat: the microphone of @HeyKatAI's widget (KatBotWidgetProvider): records a voice message right away and sends it
 * to the bot's chat, without opening the app. "Enviar" sends, "Cancelar" (or back) throws it away.
 */
public class KatWidgetVoiceActivity extends Activity implements NotificationCenter.NotificationCenterDelegate {

    private static final int REQUEST_MIC = 7301;

    private int account;
    private int guid;
    private boolean recording;
    private boolean done;
    private long startedAt;
    private TextView timer;
    private TextView status;
    private View dot;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (recording && timer != null) {
                final int seconds = (int) ((SystemClock.elapsedRealtime() - startedAt) / 1000);
                timer.setText(AndroidUtilities.formatShortDuration(seconds));
                dot.setAlpha(seconds % 2 == 0 ? 1f : 0.35f);
                AndroidUtilities.runOnUIThread(this, 500);
            }
        }
    };

    private boolean asking;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ApplicationLoader.postInitApplication();
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        account = getIntent().getIntExtra("currentAccount", UserConfig.selectedAccount);
        if (!UserConfig.getInstance(account).isClientActivated()) {
            finish();
            return;
        }
        guid = ConnectionsManager.generateClassGuid();
        buildView();
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            asking = true;   // (the system's dialog isn't the user leaving)
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_MIC);
        } else {
            start();
        }
    }

    private void buildView() {
        final Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(0x66000000));

        final FrameLayout root = new FrameLayout(this);
        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(20), dp(20), dp(20), dp(14));
        final GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.getColor(Theme.key_dialogBackground));
        bg.setCornerRadius(dp(24));
        card.setBackground(bg);

        status = new TextView(this);
        status.setTextColor(Theme.getColor(Theme.key_dialogTextGray2));
        status.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        status.setText(LocaleController.getString(R.string.KatBotWidgetRecording));
        card.addView(status, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        final LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        dot = new View(this);
        final GradientDrawable red = new GradientDrawable();
        red.setShape(GradientDrawable.OVAL);
        red.setColor(0xFFEF4444);
        dot.setBackground(red);
        row.addView(dot, new LinearLayout.LayoutParams(dp(14), dp(14)));
        timer = new TextView(this);
        timer.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        timer.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 34);
        timer.setText("0:00");
        final LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tp.leftMargin = dp(12);
        row.addView(timer, tp);
        final LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rp.topMargin = dp(10);
        rp.bottomMargin = dp(16);
        card.addView(row, rp);

        final LinearLayout buttons = new LinearLayout(this);
        buttons.addView(button(LocaleController.getString(R.string.Cancel), false, v -> cancel()), new LinearLayout.LayoutParams(0, dp(46), 1f));
        final LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        sp.leftMargin = dp(10);
        buttons.addView(button(LocaleController.getString(R.string.Send), true, v -> send()), sp);
        card.addView(buttons, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        final FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        cp.leftMargin = cp.rightMargin = dp(12);
        cp.bottomMargin = dp(24);
        root.addView(card, cp);
        root.setOnClickListener(v -> { });   // (a tap beside the card does nothing: Cancelar or Enviar decide)
        setContentView(root);
        window.setLayout(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);   // (after the content: a floating theme would shrink it)
        window.setGravity(Gravity.BOTTOM);
    }

    private TextView button(String text, boolean primary, View.OnClickListener click) {
        final TextView b = new TextView(this);
        b.setGravity(Gravity.CENTER);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        b.setTypeface(AndroidUtilities.bold());
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        if (primary) {
            bg.setColor(Theme.getColor(Theme.key_featuredStickers_addButton));
            b.setTextColor(Theme.getColor(Theme.key_featuredStickers_buttonText));
        } else {
            bg.setColor(Theme.multAlpha(Theme.getColor(Theme.key_dialogTextBlack), 0.08f));
            b.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        }
        b.setBackground(bg);
        b.setOnClickListener(click);
        return b;
    }

    private void start() {
        final NotificationCenter center = NotificationCenter.getInstance(account);
        center.addObserver(this, NotificationCenter.recordStarted);
        center.addObserver(this, NotificationCenter.recordStartError);
        center.addObserver(this, NotificationCenter.audioDidSent);
        center.addObserver(this, NotificationCenter.audioRecordTooShort);
        KatDefaultChats.withBot(account, bot -> {
            if (bot == null || isFinishing()) {
                failed();
                return;
            }
            MediaController.getInstance().startRecording(account, KatDefaultChats.BOT_ID, null, null, null, guid, true, null, 0, null);
        });
    }

    private void send() {
        if (done) {
            return;
        }
        done = true;
        if (recording) {
            recording = false;
            MediaController.getInstance().stopRecording(1, true, 0, false, 0);
            keepAwake(account);
            status.setText(LocaleController.getString(R.string.KatBotWidgetSending));
            AndroidUtilities.runOnUIThread(this::finish, 1500);   // (if no answer comes)
        } else {
            finish();
        }
    }

    // In the background the connection sleeps: kept awake a little while, @HeyKatAI's answer reaches the widget at once.
    private static void keepAwake(int account) {
        final org.telegram.tgnet.ConnectionsManager connections = org.telegram.tgnet.ConnectionsManager.getInstance(account);
        connections.setAppPaused(false, false);
        AndroidUtilities.runOnUIThread(() -> {
            if (org.telegram.messenger.ApplicationLoader.mainInterfacePaused) {
                connections.setAppPaused(true, false);
            }
        }, 60_000);
    }

    private void cancel() {
        if (!done && recording) {
            MediaController.getInstance().stopRecording(0, false, 0, false, 0);
        }
        done = true;
        recording = false;
        finish();
    }

    private void failed() {
        Toast.makeText(this, LocaleController.getString(R.string.KatBotWidgetMicError), Toast.LENGTH_SHORT).show();
        finish();
    }

    @Override
    public void didReceivedNotification(int id, int acc, Object... args) {
        if (args.length == 0 || !(args[0] instanceof Integer) || (Integer) args[0] != guid) {
            return;
        }
        if (id == NotificationCenter.recordStarted) {
            recording = true;
            startedAt = SystemClock.elapsedRealtime();
            AndroidUtilities.runOnUIThread(tick);
        } else if (id == NotificationCenter.recordStartError) {
            failed();
        } else if (id == NotificationCenter.audioDidSent) {
            finish();
        } else if (id == NotificationCenter.audioRecordTooShort) {
            Toast.makeText(this, LocaleController.getString(R.string.KatBotWidgetTooShort), Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_MIC) {
            asking = false;
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                start();
            } else {
                Toast.makeText(this, LocaleController.getString(R.string.KatBotWidgetNoMic), Toast.LENGTH_LONG).show();
                finish();
            }
        }
    }

    @Override
    public void onBackPressed() {
        cancel();
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (asking) {
            return;
        }
        cancel();   // (leaving it — home — throws the recording away: nothing is sent without "Enviar")
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        AndroidUtilities.cancelRunOnUIThread(tick);
        if (!done && recording) {
            MediaController.getInstance().stopRecording(0, false, 0, false, 0);
        }
        final NotificationCenter center = NotificationCenter.getInstance(account);
        center.removeObserver(this, NotificationCenter.recordStarted);
        center.removeObserver(this, NotificationCenter.recordStartError);
        center.removeObserver(this, NotificationCenter.audioDidSent);
        center.removeObserver(this, NotificationCenter.audioRecordTooShort);
    }
}
