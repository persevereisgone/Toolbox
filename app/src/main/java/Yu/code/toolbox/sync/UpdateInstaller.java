package Yu.code.toolbox.sync;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;

/**
 * Launches the system package installer for a downloaded APK. Android does not
 * allow a normal app to install packages silently: the first time, the user
 * must allow "install unknown apps" for Toolbox, then confirm the installation.
 */
public final class UpdateInstaller {
    private static final String PREFS = "app_update";
    private static final String KEY_PENDING_APK = "pending_apk";

    private UpdateInstaller() {
    }

    public static boolean canInstall(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true;
        return context.getPackageManager().canRequestPackageInstalls();
    }

    /**
     * @return true when the system installer was opened; false when the user
     * first has to grant the unknown-sources permission.
     */
    public static boolean install(Activity activity, File apk) {
        if (activity == null) return false;
        if (apk == null || !apk.exists()) {
            Toast.makeText(activity, "更新包不存在，请重新下载", Toast.LENGTH_SHORT).show();
            return false;
        }
        if (!canInstall(activity)) {
            prefs(activity).edit().putString(KEY_PENDING_APK, apk.getAbsolutePath()).apply();
            Toast.makeText(activity, "请允许 Toolbox 安装应用，返回后会自动继续", Toast.LENGTH_LONG).show();
            openUnknownSourcesSettings(activity);
            return false;
        }
        try {
            Uri uri = FileProvider.getUriForFile(
                    activity, activity.getPackageName() + ".fileprovider", apk);
            Intent intent = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
            prefs(activity).edit().remove(KEY_PENDING_APK).apply();
            return true;
        } catch (RuntimeException exception) {
            Toast.makeText(activity, "无法打开安装器，请稍后重试", Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    /** Called from Activity.onResume after the unknown-sources settings page. */
    public static void retryPending(Activity activity) {
        if (activity == null) return;
        SharedPreferences prefs = prefs(activity);
        String path = prefs.getString(KEY_PENDING_APK, "");
        if (path == null || path.isEmpty()) return;
        File apk = new File(path);
        if (!apk.exists()) {
            prefs.edit().remove(KEY_PENDING_APK).apply();
            return;
        }
        if (!canInstall(activity)) return;
        install(activity, apk);
    }

    private static void openUnknownSourcesSettings(Activity activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(intent);
        } catch (RuntimeException ignored) {
            Toast.makeText(activity, "请在系统设置中允许安装未知应用", Toast.LENGTH_LONG).show();
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
