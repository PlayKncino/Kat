package org.telegram.messenger;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.os.SystemClock;

import org.telegram.tgnet.ConnectionsManager;

/**
 * Kat: keeps the app awake and connected after a message is sent from @HeyKatAI's widget, until the bot answers (or
 * the widget stops waiting: KatBotWidgetFactory.WAIT_SECONDS). Without it Android may freeze the app, and the widget
 * would stay "thinking".
 */
public class KatBotWidgetJob extends JobService {

    private static final int ID = 74600;
    private Runnable tick;

    static void start(Context context) {
        try {
            final JobInfo.Builder job = new JobInfo.Builder(ID, new ComponentName(context, KatBotWidgetJob.class));
            if (Build.VERSION.SDK_INT >= 31) {
                job.setExpedited(true);
            } else {
                job.setOverrideDeadline(0);
            }
            ((JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE)).schedule(job.build());
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        ApplicationLoader.postInitApplication();
        final long start = SystemClock.elapsedRealtime();
        tick = () -> {
            final long time = SystemClock.elapsedRealtime() - start;
            if (time > 5000 && !KatBotWidgetFactory.waiting || time > (KatBotWidgetFactory.WAIT_SECONDS + 5) * 1000L) {
                tick = null;
                KatBotWidgetProvider.refreshAll(this);
                jobFinished(params, false);
                return;
            }
            ConnectionsManager.getInstance(KatBotWidgetProvider.account()).resumeNetworkMaybe();
            AndroidUtilities.runOnUIThread(tick, 1500);
        };
        tick.run();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        if (tick != null) {
            AndroidUtilities.cancelRunOnUIThread(tick);
            tick = null;
        }
        return false;
    }
}
