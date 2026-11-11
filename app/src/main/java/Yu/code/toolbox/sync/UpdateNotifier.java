package Yu.code.toolbox.sync;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.text.TextUtils;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import Yu.code.toolbox.MainActivity;
import Yu.code.toolbox.R;

/**
 * Local notification used when a background update check finds a newer APK.
 *
 * <p>This is not a remote push service: Android wakes the update job
 * periodically, then this notification opens the in-app download flow.</p>
 */
public final class UpdateNotifier {
    public static final String EXTRA_OPEN_UPDATE = "open_update";
    public static final String EXTRA_VERSION_CODE = "update_version_code";
    public static final String EXTRA_VERSION_NAME = "update_version_name";
    public static final String EXTRA_DOWNLOAD_URL = "update_download_url";
    public static final String EXTRA_NOTES = "update_notes";
    public static final String EXTRA_FORCE = "update_force";

    private static final String CHANNEL_ID = "toolbox_updates";
    private static final String PREFS = "app_update";
    private static final String KEY_NOTIFIED_CODE = "notified_code";
    private static final int NOTIFICATION_ID = 4102;

    private UpdateNotifier() {
    }

    public static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        NotificationChannel existing = manager.getNotificationChannel(CHANNEL_ID);
        if (existing != null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "应用更新", NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription("发现 Toolbox 新版本时提醒");
        channel.setShowBadge(true);
        manager.createNotificationChannel(channel);
    }

    public static void notifyAvailable(Context context, CloudApiClient.VersionInfo info) {
        if (info == null || !info.updateAvailable || TextUtils.isEmpty(info.downloadUrl)) {
            return;
        }
        Context appContext = context.getApplicationContext();
        if (!canNotify(appContext)) return;

        SharedPreferences prefs = prefs(appContext);
        if (prefs.getInt(KEY_NOTIFIED_CODE, 0) == info.versionCode) return;
        prefs.edit().putInt(KEY_NOTIFIED_CODE, info.versionCode).apply();

        ensureChannel(appContext);
        Intent intent = new Intent(appContext, MainActivity.class)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_OPEN_UPDATE, true)
                .putExtra(EXTRA_VERSION_CODE, info.versionCode)
                .putExtra(EXTRA_VERSION_NAME, info.versionName)
                .putExtra(EXTRA_DOWNLOAD_URL, info.downloadUrl)
                .putExtra(EXTRA_NOTES, info.notes)
                .putExtra(EXTRA_FORCE, info.forceUpdate);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                appContext, NOTIFICATION_ID, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String notes = info.notes == null ? "" : info.notes.trim();
        if (notes.length() > 160) notes = notes.substring(0, 157) + "…";
        String text = notes.isEmpty()
                ? "点击查看新版本并直接更新"
                : notes.replace('\n', ' ');
        String title = "Toolbox " + info.versionName + " 已发布";

        NotificationCompat.Builder builder = new NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_update_notification)
                .setContentTitle(info.forceUpdate ? title + "（必须更新）" : title)
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pendingIntent)
                .setPriority(info.forceUpdate
                        ? NotificationCompat.PRIORITY_HIGH
                        : NotificationCompat.PRIORITY_DEFAULT);

        try {
            NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID, builder.build());
        } catch (SecurityException ignored) {
            // POST_NOTIFICATIONS may have been revoked; the foreground check
            // still shows the update dialog.
        }
    }

    public static boolean canNotify(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
