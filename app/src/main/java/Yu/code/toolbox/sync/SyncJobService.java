package Yu.code.toolbox.sync;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

/**
 * Periodic background sync. JobScheduler wakes the app under a network
 * constraint even when no activity is visible; this is deliberately a
 * six-hour cadence, with foreground sync and network recovery covering the
 * common cases.
 */
public final class SyncJobService extends JobService {
    public static final int JOB_ID = 4104;
    private static final long PERIOD_MS = 6L * 60L * 60L * 1000L;

    public static void schedule(Context context) {
        Context app = context.getApplicationContext();
        JobScheduler scheduler = (JobScheduler) app.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler == null) return;
        if (scheduler.getPendingJob(JOB_ID) != null) return;
        JobInfo job = new JobInfo.Builder(
                JOB_ID, new ComponentName(app, SyncJobService.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(PERIOD_MS)
                .setPersisted(true)
                .setBackoffCriteria(30_000L, JobInfo.BACKOFF_POLICY_LINEAR)
                .build();
        scheduler.schedule(job);
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        if (!CloudSyncManager.isLoggedIn(this)) return false;
        CloudSyncManager.syncNow(this, new CloudSyncManager.Callback() {
            @Override
            public void onSuccess(String message) {
                jobFinished(params, false);
            }

            @Override
            public void onError(String message) {
                // The next periodic run retries. Do not ask JobScheduler for
                // an immediate reschedule; repeated failures should stay on
                // the normal six-hour cadence.
                jobFinished(params, false);
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
