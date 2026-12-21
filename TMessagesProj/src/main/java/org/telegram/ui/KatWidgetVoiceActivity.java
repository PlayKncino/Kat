package org.telegram.ui;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.view.Window;
import android.widget.Toast;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.KatBotWidgetProvider;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;

import java.util.ArrayList;

/**
 * Kat: the microphone of @HeyKatAI's widget (KatBotWidgetProvider). It opens Android's own voice typing; what it
 * writes goes to the widget's field (added to what was there). Nothing is sent: tapping the field opens the chat
 * with that text in it, to change and send it there.
 */
public class KatWidgetVoiceActivity extends Activity {

    private static final int REQUEST_SPEECH = 7301;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ApplicationLoader.postInitApplication();
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (savedInstanceState != null) {
            return;   // (already asking: the answer comes to onActivityResult)
        }
        final Intent speech = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        speech.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        speech.putExtra(RecognizerIntent.EXTRA_PROMPT, LocaleController.getString(R.string.KatBotWidgetSpeak));
        try {
            final String language = LocaleController.getInstance().getCurrentLocale().toLanguageTag();
            speech.putExtra(RecognizerIntent.EXTRA_LANGUAGE, language);
        } catch (Exception e) {
            FileLog.e(e);
        }
        try {
            startActivityForResult(speech, REQUEST_SPEECH);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, LocaleController.getString(R.string.KatBotWidgetNoVoiceTyping), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_SPEECH && resultCode == RESULT_OK && data != null) {
            final ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (results != null && !results.isEmpty()) {
                KatBotWidgetProvider.addDraft(this, results.get(0));
            }
        }
        finish();
    }
}
