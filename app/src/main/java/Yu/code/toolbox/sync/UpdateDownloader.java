package Yu.code.toolbox.sync;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import Yu.code.toolbox.BuildConfig;

/**
 * Downloads the release APK into the app cache and validates that it is the
 * expected package/version before the installer is launched.
 */
public final class UpdateDownloader {
    public interface Listener {
        void onProgress(int percent);

        void onComplete(File apk);

        void onError(String message);
    }

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static volatile HttpURLConnection currentConnection;
    private static volatile Future<?> currentTask;

    private UpdateDownloader() {
    }

    public static boolean isRunning() {
        return RUNNING.get();
    }

    public static void download(Context context, CloudApiClient.VersionInfo info,
                                Listener listener) {
        if (info == null || info.downloadUrl == null || info.downloadUrl.isEmpty()) {
            if (listener != null) listener.onError("更新地址无效，请稍后重试");
            return;
        }
        if (info.versionCode <= 0) {
            if (listener != null) listener.onError("更新版本信息无效，请稍后重试");
            return;
        }
        if (!RUNNING.compareAndSet(false, true)) {
            if (listener != null) listener.onError("更新正在下载，请稍候");
            return;
        }
        Context appContext = context.getApplicationContext();
        currentTask = EXECUTOR.submit(() -> {
            File tempFile = null;
            try {
                File directory = new File(appContext.getCacheDir(), "updates");
                if (!directory.exists() && !directory.mkdirs()) {
                    throw new IOException("无法创建下载目录");
                }
                tempFile = new File(directory, "toolbox-" + info.versionCode + ".apk.tmp");
                File targetFile = new File(directory, "toolbox-" + info.versionCode + ".apk");
                HttpURLConnection connection = (HttpURLConnection) new URL(info.downloadUrl).openConnection();
                currentConnection = connection;
                connection.setConnectTimeout(20_000);
                connection.setReadTimeout(30_000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", "Toolbox-Android/" + BuildConfig.VERSION_NAME);
                connection.connect();
                int status = connection.getResponseCode();
                if (status < 200 || status >= 300) {
                    throw new IOException("HTTP " + status);
                }
                long total = connection.getContentLengthLong();
                if (total > 200L * 1024 * 1024) {
                    throw new IOException("更新包过大");
                }
                try (InputStream input = connection.getInputStream();
                     FileOutputStream output = new FileOutputStream(tempFile)) {
                    byte[] buffer = new byte[16 * 1024];
                    long received = 0;
                    int read;
                    int lastPercent = -1;
                    while ((read = input.read(buffer)) != -1) {
                        if (Thread.currentThread().isInterrupted()) {
                            throw new IOException("下载已取消");
                        }
                        output.write(buffer, 0, read);
                        received += read;
                        if (total > 0) {
                            int percent = (int) Math.min(100, received * 100 / total);
                            if (percent != lastPercent) {
                                lastPercent = percent;
                                postProgress(listener, percent);
                            }
                        }
                    }
                    output.flush();
                    if (total > 0 && received != total) {
                        throw new IOException("更新包不完整");
                    }
                } finally {
                    connection.disconnect();
                    currentConnection = null;
                }

                validateApk(appContext, tempFile, info);
                if (targetFile.exists() && !targetFile.delete()) {
                    throw new IOException("无法替换旧更新包");
                }
                if (!tempFile.renameTo(targetFile)) {
                    throw new IOException("无法保存更新包");
                }
                tempFile = null;
                postComplete(listener, targetFile);
            } catch (Exception exception) {
                if (tempFile != null && tempFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    tempFile.delete();
                }
                String message = exception.getMessage();
                if (message == null || message.isEmpty()) message = "下载失败，请检查网络后重试";
                postError(listener, message);
            } finally {
                if (currentConnection != null) {
                    currentConnection.disconnect();
                    currentConnection = null;
                }
                RUNNING.set(false);
                currentTask = null;
            }
        });
    }

    public static void cancel() {
        Future<?> task = currentTask;
        if (task != null) task.cancel(true);
        HttpURLConnection connection = currentConnection;
        if (connection != null) connection.disconnect();
    }

    private static void validateApk(Context context, File file,
                                    CloudApiClient.VersionInfo info) throws IOException {
        PackageManager packageManager = context.getPackageManager();
        PackageInfo archive = packageManager.getPackageArchiveInfo(file.getAbsolutePath(), 0);
        if (archive == null) {
            throw new IOException("更新包无效");
        }
        if (!context.getPackageName().equals(archive.packageName)) {
            throw new IOException("更新包不属于当前应用");
        }
        long versionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ? archive.getLongVersionCode()
                : archive.versionCode;
        if (versionCode < info.versionCode) {
            throw new IOException("更新包版本不匹配");
        }
    }

    private static void postProgress(Listener listener, int percent) {
        if (listener == null) return;
        MAIN.post(() -> listener.onProgress(percent));
    }

    private static void postComplete(Listener listener, File file) {
        if (listener == null) return;
        MAIN.post(() -> listener.onComplete(file));
    }

    private static void postError(Listener listener, String message) {
        if (listener == null) return;
        MAIN.post(() -> listener.onError(message));
    }
}
