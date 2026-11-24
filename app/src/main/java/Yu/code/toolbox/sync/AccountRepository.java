package Yu.code.toolbox.sync;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Background account API calls shared by the standalone account screens. */
public final class AccountRepository {
    public interface Callback<T> {
        void onSuccess(T value);

        void onError(String message);
    }

    private interface Call<T> {
        T run() throws IOException;
    }

    private interface TokenCall<T> {
        T run(String accessToken) throws IOException;
    }

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final ExecutorService PROFILE_EXECUTOR = Executors.newSingleThreadExecutor();
    private static volatile long lastProfileRefreshAt;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Context context;
    private final CloudSession session;
    private final CloudApiClient api;

    public AccountRepository(Context context) {
        this.context = context.getApplicationContext();
        session = new CloudSession(this.context);
        api = new CloudApiClient();
    }

    public String baseUrl() {
        return session.getBaseUrl();
    }

    public String deviceName() {
        return session.getDeviceName();
    }

    public void login(String email, String password, Callback<CloudApiClient.AuthResult> callback) {
        run(() -> {
            CloudApiClient.AuthResult result = api.login(
                    session.getBaseUrl(), email, password,
                    session.getDeviceId(), session.getDeviceName());
            if (TextUtils.isEmpty(result.accessToken) || TextUtils.isEmpty(result.refreshToken)) {
                throw new IOException("服务器没有返回有效的登录凭证");
            }
            session.saveLogin(session.getBaseUrl(), result.user, result.accessToken, result.refreshToken);
            return result;
        }, callback);
    }

    public void register(String displayName, String email, String password,
                         Callback<CloudApiClient.AuthResult> callback) {
        run(() -> {
            CloudApiClient.AuthResult result = api.register(
                    session.getBaseUrl(), email, password, displayName,
                    session.getDeviceId(), session.getDeviceName());
            if (TextUtils.isEmpty(result.accessToken) || TextUtils.isEmpty(result.refreshToken)) {
                throw new IOException("服务器没有返回有效的注册凭证");
            }
            session.saveLogin(session.getBaseUrl(), result.user, result.accessToken, result.refreshToken);
            return result;
        }, callback);
    }

    public void loadProfile(Callback<CloudApiClient.UserProfile> callback) {
        withAuth(token -> {
            CloudApiClient.UserProfile profile = api.fetchMe(session.getBaseUrl(), token);
            session.saveProfile(profile);
            return profile;
        }, callback);
    }

    public boolean refreshProfileSync() throws IOException {
        long now = System.currentTimeMillis();
        if (now - lastProfileRefreshAt < 60_000) return false;
        String token = session.getAccessToken();
        if (TextUtils.isEmpty(token)) return false;
        try {
            CloudApiClient.UserProfile profile = api.fetchMe(session.getBaseUrl(), token);
            session.saveProfile(profile);
            session.updateScheduleCapabilities(profile.hasSchedule, profile.hasSharedSchedule);
        } catch (CloudApiClient.ApiException error) {
            if (error.statusCode != 401) throw error;
            CloudApiClient.AuthResult refreshed = api.refresh(session.getBaseUrl(), session.getRefreshToken());
            session.updateTokens(refreshed.accessToken, refreshed.refreshToken);
            session.saveProfile(refreshed.user);
            if (refreshed.user != null) session.updateScheduleCapabilities(refreshed.user.hasSchedule, refreshed.user.hasSharedSchedule);
        }
        lastProfileRefreshAt = now;
        return true;
    }

    public void refreshProfileAsync(Callback<Boolean> callback) {
        PROFILE_EXECUTOR.execute(() -> {
            try {
                boolean refreshed = refreshProfileSync();
                MAIN.post(() -> callback.onSuccess(refreshed));
            } catch (Exception error) {
                MAIN.post(() -> callback.onError(friendly(error)));
            }
        });
    }

    public void applyPolicy(String userId, String policy, Callback<Void> callback) {
        run(() -> {
            new SyncPolicyStore(context).apply(userId, policy);
            return null;
        }, callback);
    }

    public boolean hasPendingCloudSnapshot() {
        return new SyncPolicyStore(context).hasPendingCloudSnapshot();
    }

    public void commitPolicySnapshot(Callback<Void> callback) {
        run(() -> {
            new SyncPolicyStore(context).commitPendingCloudSnapshot();
            return null;
        }, callback);
    }

    /** Restores the pre-clear data and returns the previous owner id. */
    public void rollbackPolicySnapshot(Callback<String> callback) {
        run(() -> new SyncPolicyStore(context).restorePendingCloudSnapshot(), callback);
    }

    public void updateProfile(String displayName, String bio,
                              Callback<CloudApiClient.UserProfile> callback) {
        withAuth(token -> {
            CloudApiClient.UserProfile profile = api.updateMe(
                    session.getBaseUrl(), token, displayName, bio, null);
            session.saveProfile(profile);
            return profile;
        }, callback);
    }

    public void changePassword(String current, String next, Callback<Void> callback) {
        withAuth(token -> {
            api.changePassword(session.getBaseUrl(), token, current, next);
            return null;
        }, callback);
    }

    public void listDevices(Callback<List<CloudApiClient.DeviceInfo>> callback) {
        withAuth(token -> api.listDevices(session.getBaseUrl(), token), callback);
    }

    public void removeDevice(String deviceId, Callback<Void> callback) {
        withAuth(token -> {
            api.removeDevice(session.getBaseUrl(), token, deviceId);
            return null;
        }, callback);
    }

    public void logoutCurrent(Callback<Void> callback) {
        run(() -> {
            try {
                api.logout(session.getBaseUrl(), session.getRefreshToken());
            } catch (IOException ignored) {
                // Clearing the local session is still the safe outcome when offline.
            }
            session.clear();
            return null;
        }, callback);
    }

    public void logoutAll(Callback<Void> callback) {
        withAuth(token -> {
            api.logoutAll(session.getBaseUrl(), token);
            session.clear();
            return null;
        }, callback);
    }

    public void deleteAccount(String password, String confirmation, Callback<Void> callback) {
        withAuth(token -> {
            api.deleteAccount(session.getBaseUrl(), token, password, confirmation);
            session.clear();
            return null;
        }, callback);
    }

    private <T> void withAuth(TokenCall<T> call, Callback<T> callback) {
        run(() -> {
            String token = session.getAccessToken();
            if (TextUtils.isEmpty(token)) {
                throw new CloudApiClient.ApiException(401, "请先登录云端账号", "");
            }
            try {
                return call.run(token);
            } catch (CloudApiClient.ApiException exception) {
                if (exception.statusCode != 401) throw exception;
                CloudApiClient.AuthResult refreshed = api.refresh(
                        session.getBaseUrl(), session.getRefreshToken());
                session.updateTokens(refreshed.accessToken, refreshed.refreshToken);
                return call.run(refreshed.accessToken);
            }
        }, callback);
    }

    private <T> void run(Call<T> call, Callback<T> callback) {
        EXECUTOR.execute(() -> {
            try {
                T value = call.run();
                MAIN.post(() -> callback.onSuccess(value));
            } catch (Exception exception) {
                String message = friendly(exception);
                MAIN.post(() -> callback.onError(message));
            }
        });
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
        return "操作失败：" + exception.getClass().getSimpleName();
    }
}
