package Yu.code.toolbox.sync;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import java.io.File;

import Yu.code.toolbox.BuildConfig;
import Yu.code.toolbox.R;

/**
 * Checks /content/version and offers an in-app download + system install flow.
 * Forced updates cannot be dismissed; optional updates are shown once per
 * version.
 */
public final class AppUpdateManager {
    private static final String PREFS = "app_update";
    private static final String KEY_LAST_CHECK_AT = "last_check_at";
    private static final String KEY_LAST_PROMPTED_CODE = "last_prompted_code";
    private static final String KEY_LAST_PROMPTED_AT = "last_prompted_at";
    private static final long CHECK_INTERVAL_MS = 30 * 60 * 1000L;
    private static final long FORCE_PROMPT_INTERVAL_MS = 10 * 60 * 1000L;

    private AppUpdateManager() {
    }

    public static void check(Activity activity) {
        check(activity, false);
    }

    public interface CheckListener {
        void onResult(String message);
    }

    /**
     * Manual "check for updates" entry point. It bypasses the 30-minute
     * throttle and the once-per-version prompt suppression, and always reports
     * a result to the caller so the user gets feedback even when up to date.
     */
    public static void checkNow(Activity activity, CheckListener listener) {
        if (activity == null || activity.isFinishing()) return;
        Context appContext = activity.getApplicationContext();
        SharedPreferences prefs = prefs(appContext);
        long now = System.currentTimeMillis();
        prefs.edit().putLong(KEY_LAST_CHECK_AT, now).apply();

        AppContentRepository.checkVersion(appContext, BuildConfig.VERSION_CODE, info -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            if (info == null) {
                if (listener != null) listener.onResult("检查更新失败，请检查网络后重试");
                return;
            }
            if (!info.updateAvailable) {
                if (listener != null) listener.onResult("当前已是最新版本");
                return;
            }
            if (TextUtils.isEmpty(info.downloadUrl)) {
                if (listener != null) listener.onResult("发现新版本，但下载地址暂未配置");
                return;
            }
            prefs.edit()
                    .putInt(KEY_LAST_PROMPTED_CODE, info.versionCode)
                    .putLong(KEY_LAST_PROMPTED_AT, now)
                    .apply();
            if (listener != null) listener.onResult("发现新版本 " + info.versionName);
            showDialog(activity, info);
        });
    }

    public static void check(Activity activity, boolean force) {
        if (activity == null || activity.isFinishing()) return;
        Context appContext = activity.getApplicationContext();
        SharedPreferences prefs = prefs(appContext);
        long now = System.currentTimeMillis();
        if (!force && now - prefs.getLong(KEY_LAST_CHECK_AT, 0L) < CHECK_INTERVAL_MS) {
            return;
        }
        prefs.edit().putLong(KEY_LAST_CHECK_AT, now).apply();

        AppContentRepository.checkVersion(appContext, BuildConfig.VERSION_CODE, info -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            if (info == null || !info.updateAvailable || TextUtils.isEmpty(info.downloadUrl)) {
                return;
            }
            if (!shouldPrompt(info.forceUpdate, info.versionCode,
                    prefs.getInt(KEY_LAST_PROMPTED_CODE, 0),
                    prefs.getLong(KEY_LAST_PROMPTED_AT, 0L), now)) {
                return;
            }
            prefs.edit()
                    .putInt(KEY_LAST_PROMPTED_CODE, info.versionCode)
                    .putLong(KEY_LAST_PROMPTED_AT, now)
                    .apply();
            showDialog(activity, info);
        });
    }

    static boolean shouldPrompt(boolean force, int latestCode, int lastPromptedCode,
                                long lastPromptedAt, long now) {
        if (force) {
            return lastPromptedCode != latestCode
                    || now - lastPromptedAt > FORCE_PROMPT_INTERVAL_MS;
        }
        return lastPromptedCode != latestCode;
    }

    private static void showDialog(Activity activity, CloudApiClient.VersionInfo info) {
        String title = info.forceUpdate ? "需要更新 Toolbox" : "发现新版本";
        StringBuilder message = new StringBuilder();
        if (!TextUtils.isEmpty(info.notes)) {
            message.append(info.notes.trim());
        }
        if (message.length() > 0) message.append("\n\n");
        message.append("当前版本：").append(BuildConfig.VERSION_NAME)
                .append("\n最新版本：").append(info.versionName)
                .append("\n\n更新包会在应用内下载，下载完成后打开系统安装界面。");

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage(message.toString())
                .setPositiveButton("立即更新", (dialog, which) -> startDownload(activity, info));
        if (!info.forceUpdate) {
            builder.setNegativeButton("以后再说", null);
        } else {
            builder.setCancelable(false);
        }
        builder.show();
    }

    private static void startDownload(Activity activity, CloudApiClient.VersionInfo info) {
        View content = LayoutInflater.from(activity)
                .inflate(R.layout.dialog_update_progress, null, false);
        ProgressBar progressBar = content.findViewById(R.id.update_progress);
        TextView progressText = content.findViewById(R.id.update_progress_text);

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(info.forceUpdate ? "正在下载必要更新" : "正在下载更新")
                .setView(content)
                .setCancelable(!info.forceUpdate);
        final boolean[] canceled = {false};
        if (!info.forceUpdate) {
            builder.setNegativeButton("取消", (dialog, which) -> {
                canceled[0] = true;
                UpdateDownloader.cancel();
            });
        }
        AlertDialog downloadDialog = builder.create();
        downloadDialog.setOnCancelListener(dialog -> {
            canceled[0] = true;
            UpdateDownloader.cancel();
        });
        downloadDialog.show();

        UpdateDownloader.download(activity, info, new UpdateDownloader.Listener() {
            @Override
            public void onProgress(int percent) {
                if (canceled[0] || activity.isFinishing() || activity.isDestroyed()) return;
                progressBar.setProgress(Math.max(0, Math.min(100, percent)));
                progressText.setText("正在下载更新… " + percent + "%");
            }

            @Override
            public void onComplete(File apk) {
                if (canceled[0]) return;
                if (downloadDialog.isShowing()) downloadDialog.dismiss();
                if (activity.isFinishing() || activity.isDestroyed()) return;
                showInstallDialog(activity, info, apk);
            }

            @Override
            public void onError(String message) {
                if (canceled[0]) return;
                if (downloadDialog.isShowing()) downloadDialog.dismiss();
                if (activity.isFinishing() || activity.isDestroyed()) return;
                AlertDialog.Builder error = new AlertDialog.Builder(activity)
                        .setTitle("更新下载失败")
                        .setMessage(message)
                        .setPositiveButton("重试", (dialog, which) -> startDownload(activity, info));
                if (!info.forceUpdate) error.setNegativeButton("取消", null);
                else error.setCancelable(false);
                error.show();
            }
        });
    }

    private static void showInstallDialog(Activity activity, CloudApiClient.VersionInfo info,
                                          File apk) {
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle("更新已下载")
                .setMessage("Toolbox " + info.versionName + " 已下载完成。\n\n"
                        + "点击安装后，系统会询问是否允许安装应用；首次需要允许 Toolbox 安装未知应用。")
                .setPositiveButton("安装", (dialog, which) -> {
                    if (!UpdateInstaller.install(activity, apk)) {
                        Toast.makeText(activity,
                                "授权后返回应用会自动继续安装", Toast.LENGTH_LONG).show();
                    }
                });
        if (!info.forceUpdate) {
            builder.setNegativeButton("稍后", null);
        } else {
            builder.setCancelable(false);
        }
        builder.show();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
