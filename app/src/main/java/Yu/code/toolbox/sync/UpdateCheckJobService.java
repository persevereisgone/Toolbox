package Yu.code.toolbox.sync;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;

import java.io.IOException;

import Yu.code.toolbox.BuildConfig;

/**
 * Periodic background update check. JobScheduler is used instead of a push
 * provider so the app has no Firebase/JPush dependency and works on devices
 * without Google Play services.
 */
public class UpdateCheckJobService extends JobService {
    public static final int JOB_ID = 4103;
    private static final long CHECK_INTERVAL_MS = 60 * 60 * 1000L;

    private Thread worker;

    public static void schedule(Context context) {
        Context appContext = context.getApplicationContext();
        JobScheduler scheduler = (JobScheduler) appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler == null) return;
        try {
            if (scheduler.getPendingJob(JOB_ID) != null) return;
            JobInfo job = new JobInfo.Builder(
                    JOB_ID,
                    new ComponentName(appContext, UpdateCheckJobService.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .setPeriodic(CHECK_INTERVAL_MS)
                    .build();
            scheduler.schedule(job);
        } catch (RuntimeException ignored) {
            // A vendor ROM may restrict JobScheduler; the on-resume check still
            // covers the foreground case.
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        if (worker != null && worker.isAlive()) return true;
        worker = new Thread(() -> {
            try {
                CloudSession session = new CloudSession(getApplicationContext());
                CloudApiClient.VersionInfo info = new CloudApiClient().checkVersion(
                        session.getBaseUrl(), BuildConfig.VERSION_CODE);
                if (info != null && info.updateAvailable && info.downloadUrl != null
                        && !info.downloadUrl.isEmpty()) {
                    UpdateNotifier.notifyAvailable(getApplicationContext(), info);
                }
            } catch (IOException | RuntimeException ignored) {
                // A background check must never crash the app.
            } finally {
                worker = null;
                jobFinished(params, false);
            }
        }, "toolbox-update-check");
        worker.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        if (worker != null) worker.interrupt();
        worker = null;
        return true;
    }
}
