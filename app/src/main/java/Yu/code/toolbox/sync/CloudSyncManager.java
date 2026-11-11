package Yu.code.toolbox.sync;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Background entry points used by Settings and MainActivity. */
public final class CloudSyncManager {
    private static final long AUTO_SYNC_INTERVAL_MS = 5 * 60 * 1000L;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);

    public interface Callback {
        void onSuccess(String message);

        void onError(String message);
    }

    private CloudSyncManager() {
    }

    public static boolean isLoggedIn(Context context) {
        return new CloudSession(context).isLoggedIn();
    }

    public static String statusText(Context context) {
        CloudSession session = new CloudSession(context);
        if (!session.isLoggedIn()) return "未登录 · 点击连接云端账号";
        String when = session.getLastSyncAt() <= 0
                ? "尚未同步"
                : SyncStatusStore.relativeTime(session.getLastSyncAt()) + "同步";
        SyncStatusStore status = new SyncStatusStore(context);
        if (!TextUtils.isEmpty(status.getLastError())
                && System.currentTimeMillis() - status.getLastErrorAt() < 10 * 60 * 1000L) {
            return when + " · 上次失败：" + status.getLastError();
        }
        return when + " · " + status.pending().summary();
    }

    public static void login(Context context, String baseUrl, String email, String password,
                             Callback callback) {
        Context app = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            try {
                String normalized = CloudSession.normalizeBaseUrl(baseUrl);
                CloudSession session = new CloudSession(app);
                CloudApiClient api = new CloudApiClient();
                CloudApiClient.AuthResult auth = api.login(
                        normalized,
                        email == null ? "" : email.trim(),
                        password == null ? "" : password,
                        session.getDeviceName());
                if (TextUtils.isEmpty(auth.accessToken) || TextUtils.isEmpty(auth.refreshToken)) {
                    throw new IOException("服务器没有返回有效的登录凭证");
                }
                session.saveLogin(normalized, email, auth.accessToken, auth.refreshToken);
                // A fresh login should seed the account with the local toolbox,
                // even when the app previously synced with another account.
                session.setCursor(0L);
                new Yu.code.toolbox.ui.function.todo.TodoManager(app).markAllDirty();
                new StatisticsSyncAdapter(app).markAllDirty();
                new RecipeSyncAdapter(app).markAllDirty();
                CloudSyncEngine.Summary summary = new CloudSyncEngine(app).sync();
                postSuccess(callback, "登录成功，" + summary.message());
            } catch (Exception exception) {
                postError(callback, friendly(exception));
            }
        });
    }

    public static void syncNow(Context context, Callback callback) {
        Context app = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            if (!new CloudSession(app).isLoggedIn()) {
                postError(callback, "请先登录云端账号");
                return;
            }
            if (!RUNNING.compareAndSet(false, true)) {
                postError(callback, "同步正在进行中");
                return;
            }
            SyncStatusStore status = new SyncStatusStore(app);
            SyncPolicyStore policies = new SyncPolicyStore(app);
            CloudSession session = new CloudSession(app);
            boolean pendingCloudPolicy = policies.hasPendingCloudSnapshot();
            status.recordAttempt();
            try {
                CloudSyncEngine.Summary summary = new CloudSyncEngine(app).sync();
                status.recordSuccess(summary.message());
                if (pendingCloudPolicy) {
                    policies.commitPendingCloudSnapshot();
                }
                postSuccess(callback, summary.message());
            } catch (Exception exception) {
                String message = friendly(exception);
                if (pendingCloudPolicy && !"同步正在进行中".equals(message)) {
                    String previousOwner = policies.restorePendingCloudSnapshot();
                    String currentOwner = session.getUserId();
                    if (!TextUtils.isEmpty(currentOwner) && !currentOwner.equals(previousOwner)) {
                        session.clear();
                        message = "云端数据加载失败，已恢复本机数据，请重新登录";
                    } else {
                        message = "云端数据加载失败，已恢复本机数据，请重试";
                    }
                }
                status.recordFailure(message);
                postError(callback, message);
            } finally {
                RUNNING.set(false);
            }
        });
    }

    /** Runs quietly at most once every five minutes; errors are ignored. */
    public static void autoSync(Context context) {
        Context app = context.getApplicationContext();
        CloudSession session = new CloudSession(app);
        if (!session.isLoggedIn()) return;
        long last = session.getLastSyncAt();
        if (last > 0 && System.currentTimeMillis() - last < AUTO_SYNC_INTERVAL_MS) return;
        EXECUTOR.execute(() -> {
            if (!RUNNING.compareAndSet(false, true)) return;
            SyncPolicyStore policies = new SyncPolicyStore(app);
            SyncStatusStore status = new SyncStatusStore(app);
            boolean pendingCloudPolicy = policies.hasPendingCloudSnapshot();
            status.recordAttempt();
            try {
                CloudSyncEngine.Summary summary = new CloudSyncEngine(app).sync();
                status.recordSuccess(summary.message());
                if (pendingCloudPolicy) {
                    policies.commitPendingCloudSnapshot();
                }
            } catch (Exception ignored) {
                status.recordFailure(friendly(ignored));
                // A failed background sync must never interrupt the local app.
                // If a cloud-only policy was interrupted, restore the local
                // copy instead of silently leaving an empty toolbox.
                if (pendingCloudPolicy) {
                    String previousOwner = policies.restorePendingCloudSnapshot();
                    String currentOwner = session.getUserId();
                    if (!TextUtils.isEmpty(currentOwner) && !currentOwner.equals(previousOwner)) {
                        session.clear();
                    }
                }
            } finally {
                RUNNING.set(false);
            }
        });
    }

    public static void logout(Context context) {
        new CloudSession(context.getApplicationContext()).clear();
    }

    private static void postSuccess(Callback callback, String message) {
        if (callback != null) MAIN.post(() -> callback.onSuccess(message));
    }

    private static void postError(Callback callback, String message) {
        if (callback != null) MAIN.post(() -> callback.onError(message));
    }

    private static String friendly(Exception exception) {
        if (exception instanceof CloudApiClient.ApiException) {
            return exception.getMessage();
        }
        if (exception instanceof IllegalArgumentException) {
            return exception.getMessage();
        }
        if (exception instanceof IOException) {
            String message = exception.getMessage();
            return TextUtils.isEmpty(message) ? "网络连接失败，请检查网络后重试" : "网络请求失败：" + message;
        }
        return "同步失败：" + exception.getClass().getSimpleName();
    }
}
