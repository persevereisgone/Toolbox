package Yu.code.toolbox.sync;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.text.TextUtils;

import java.util.UUID;

import Yu.code.toolbox.BuildConfig;

/**
 * Session storage for the cloud account.
 *
 * <p>Access and refresh tokens are encrypted with a per-install Android
 * Keystore key when available. Legacy plaintext values are migrated lazily on
 * the first read. Profile and cursor data stay in ordinary private
 * preferences.</p>
 */
public final class CloudSession {
    private static final String PREFS = "cloud_session";
    private static final String KEY_BASE_URL = "base_url";
    private static final String KEY_EMAIL = "email";
    private static final String KEY_USER_ID = "user_id";
    private static final String KEY_DISPLAY_NAME = "display_name";
    private static final String KEY_BIO = "bio";
    private static final String KEY_AVATAR = "avatar_url";
    private static final String KEY_ROLE = "role";
    private static final String KEY_HAS_SCHEDULE = "has_schedule";
    private static final String KEY_HAS_SHARED_SCHEDULE = "has_shared_schedule";
    private static final String KEY_ACCESS = "access_token";
    private static final String KEY_REFRESH = "refresh_token";
    private static final String KEY_CURSOR = "cursor";
    private static final String KEY_LAST_SYNC = "last_sync_at";
    private static final String KEY_DEVICE_ID = "device_id";

    private final SharedPreferences prefs;

    public CloudSession(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String getBaseUrl() {
        return prefs.getString(KEY_BASE_URL, BuildConfig.API_BASE_URL);
    }

    public String getEmail() {
        return prefs.getString(KEY_EMAIL, "");
    }

    public String getUserId() {
        return prefs.getString(KEY_USER_ID, "");
    }

    public String getDisplayName() {
        return prefs.getString(KEY_DISPLAY_NAME, "");
    }

    public String getBio() {
        return prefs.getString(KEY_BIO, "");
    }

    public String getAvatarUrl() {
        return prefs.getString(KEY_AVATAR, "");
    }

    public String getRole() {
        return prefs.getString(KEY_ROLE, "user");
    }

    public boolean isAdmin() {
        return "admin".equals(getRole());
    }

    public boolean hasSchedule() { return prefs.getBoolean(KEY_HAS_SCHEDULE, false); }

    public boolean hasSharedSchedule() { return prefs.getBoolean(KEY_HAS_SHARED_SCHEDULE, false); }

    public void updateScheduleCapabilities(boolean schedule, boolean shared) {
        prefs.edit().putBoolean(KEY_HAS_SCHEDULE, schedule)
                .putBoolean(KEY_HAS_SHARED_SCHEDULE, shared).apply();
    }

    public String getAccessToken() {
        return readToken(KEY_ACCESS);
    }

    public String getRefreshToken() {
        return readToken(KEY_REFRESH);
    }

    public boolean isLoggedIn() {
        return !TextUtils.isEmpty(getRefreshToken());
    }

    private String readToken(String key) {
        String stored = prefs.getString(key, "");
        if (TextUtils.isEmpty(stored)) return "";
        if (!TokenVault.isEncrypted(stored)) {
            // Existing installs used plaintext tokens. Move them under the
            // Keystore as soon as they are read.
            String encrypted = TokenVault.encrypt(stored);
            if (!TextUtils.isEmpty(encrypted) && !encrypted.equals(stored)) {
                prefs.edit().putString(key, encrypted).apply();
            }
            return stored;
        }
        return TokenVault.decrypt(stored);
    }

    public long getCursor() {
        return prefs.getLong(KEY_CURSOR, 0L);
    }

    public long getLastSyncAt() {
        return prefs.getLong(KEY_LAST_SYNC, 0L);
    }

    public String getDeviceId() {
        String id = prefs.getString(KEY_DEVICE_ID, "");
        if (TextUtils.isEmpty(id)) {
            id = UUID.randomUUID().toString();
            prefs.edit().putString(KEY_DEVICE_ID, id).apply();
        }
        return id;
    }

    public String getDeviceName() {
        String manufacturer = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.trim();
        String model = Build.MODEL == null ? "Android" : Build.MODEL.trim();
        if (!manufacturer.isEmpty() && !model.toLowerCase().startsWith(manufacturer.toLowerCase())) {
            return manufacturer + " " + model;
        }
        return model;
    }

    public void saveLogin(String rawBaseUrl, String email, String accessToken, String refreshToken) {
        String baseUrl = normalizeBaseUrl(rawBaseUrl);
        prefs.edit()
                .putString(KEY_BASE_URL, baseUrl)
                .putString(KEY_EMAIL, email == null ? "" : email.trim())
                .putString(KEY_ACCESS, TokenVault.encrypt(accessToken == null ? "" : accessToken))
                .putString(KEY_REFRESH, TokenVault.encrypt(refreshToken == null ? "" : refreshToken))
                .apply();
    }

    public void saveLogin(String rawBaseUrl, CloudApiClient.UserProfile user,
                          String accessToken, String refreshToken) {
        String baseUrl = normalizeBaseUrl(rawBaseUrl);
        SharedPreferences.Editor editor = prefs.edit()
                .putString(KEY_BASE_URL, baseUrl)
                .putString(KEY_EMAIL, user == null || user.email == null ? "" : user.email.trim())
                .putString(KEY_ACCESS, TokenVault.encrypt(accessToken == null ? "" : accessToken))
                .putString(KEY_REFRESH, TokenVault.encrypt(refreshToken == null ? "" : refreshToken));
        if (user != null) {
            editor.putString(KEY_USER_ID, safe(user.id))
                    .putString(KEY_DISPLAY_NAME, safe(user.displayName))
                    .putString(KEY_BIO, safe(user.bio))
                    .putString(KEY_AVATAR, safe(user.avatarUrl))
                    .putString(KEY_ROLE, safe(user.role))
                    .putBoolean(KEY_HAS_SCHEDULE, user.hasSchedule)
                    .putBoolean(KEY_HAS_SHARED_SCHEDULE, user.hasSharedSchedule);
        }
        editor.apply();
    }

    public void saveProfile(CloudApiClient.UserProfile user) {
        if (user == null) return;
        prefs.edit()
                .putString(KEY_EMAIL, safe(user.email))
                .putString(KEY_USER_ID, safe(user.id))
                .putString(KEY_DISPLAY_NAME, safe(user.displayName))
                .putString(KEY_BIO, safe(user.bio))
                .putString(KEY_AVATAR, safe(user.avatarUrl))
                .putString(KEY_ROLE, safe(user.role))
                .putBoolean(KEY_HAS_SCHEDULE, user.hasSchedule)
                .putBoolean(KEY_HAS_SHARED_SCHEDULE, user.hasSharedSchedule)
                .apply();
    }

    public void saveBaseUrl(String rawBaseUrl) {
        prefs.edit().putString(KEY_BASE_URL, normalizeBaseUrl(rawBaseUrl)).apply();
    }

    public void updateTokens(String accessToken, String refreshToken) {
        SharedPreferences.Editor editor = prefs.edit()
                .putString(KEY_ACCESS, TokenVault.encrypt(accessToken == null ? "" : accessToken));
        if (!TextUtils.isEmpty(refreshToken)) {
            editor.putString(KEY_REFRESH, TokenVault.encrypt(refreshToken));
        }
        editor.apply();
    }

    public void setCursor(long cursor) {
        prefs.edit().putLong(KEY_CURSOR, cursor).apply();
    }

    public void setLastSyncAt(long timestamp) {
        prefs.edit().putLong(KEY_LAST_SYNC, timestamp).apply();
    }

    public void clear() {
        String deviceId = prefs.getString(KEY_DEVICE_ID, "");
        String baseUrl = prefs.getString(KEY_BASE_URL, "");
        SharedPreferences.Editor editor = prefs.edit().clear();
        if (!TextUtils.isEmpty(deviceId)) {
            editor.putString(KEY_DEVICE_ID, deviceId);
        }
        if (!TextUtils.isEmpty(baseUrl)) {
            editor.putString(KEY_BASE_URL, baseUrl);
        }
        editor.apply();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    public static String normalizeBaseUrl(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) value = BuildConfig.API_BASE_URL;
        boolean loopback = value.startsWith("http://127.0.0.1")
                || value.startsWith("http://localhost")
                || value.startsWith("http://10.0.2.2");
        // Debug builds may talk to a LAN development server over plain HTTP.
        // Release builds still require HTTPS (or loopback for emulator testing).
        if (!value.startsWith("https://") && !loopback && !BuildConfig.DEBUG) {
            throw new IllegalArgumentException("服务器地址需要以 https:// 开头");
        }
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        if (!value.contains("/api/")) {
            value = value + "/api/v1";
        }
        return value;
    }
}
