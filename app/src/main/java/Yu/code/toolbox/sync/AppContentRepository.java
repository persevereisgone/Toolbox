package Yu.code.toolbox.sync;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fetches public app content without requiring a login. Changelog responses
 * are cached so the page still renders when offline.
 */
public final class AppContentRepository {
    private static final String PREFS = "app_content";
    private static final String KEY_CHANGELOG_JSON = "changelog_json";
    private static final String KEY_CHANGELOG_FETCHED_AT = "changelog_fetched_at";
    private static final long CACHE_TTL_MS = 30 * 60 * 1000L;

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Gson GSON = new Gson();
    private static final Type CHANGELOG_TYPE =
            new TypeToken<List<CloudApiClient.ChangelogEntry>>() { }.getType();

    private AppContentRepository() {
    }

    public interface ChangelogCallback {
        void onChangelog(List<CloudApiClient.ChangelogEntry> entries, boolean refreshed);
    }

    public interface VersionCallback {
        void onVersion(CloudApiClient.VersionInfo info);
    }

    public static List<CloudApiClient.ChangelogEntry> getCachedChangelog(Context context) {
        String json = prefs(context).getString(KEY_CHANGELOG_JSON, "");
        if (json == null || json.isEmpty()) return new ArrayList<>();
        try {
            List<CloudApiClient.ChangelogEntry> entries =
                    GSON.fromJson(json, CHANGELOG_TYPE);
            return entries == null ? new ArrayList<>() : entries;
        } catch (RuntimeException ignored) {
            return new ArrayList<>();
        }
    }

    public static String getCachedChangelogSignature(Context context) {
        String json = prefs(context).getString(KEY_CHANGELOG_JSON, "");
        return json == null ? "" : String.valueOf(json.hashCode());
    }

    /**
     * Refreshes the changelog when the cache is stale, or immediately when
     * {@code force} is true. The callback always runs on the main thread.
     */
    public static void refreshChangelog(Context context, boolean force,
                                        ChangelogCallback callback) {
        Context appContext = context.getApplicationContext();
        long fetchedAt = prefs(appContext).getLong(KEY_CHANGELOG_FETCHED_AT, 0L);
        boolean stale = System.currentTimeMillis() - fetchedAt > CACHE_TTL_MS;
        if (!force && !stale) {
            if (callback != null) {
                MAIN.post(() -> callback.onChangelog(getCachedChangelog(appContext), false));
            }
            return;
        }
        EXECUTOR.execute(() -> {
            List<CloudApiClient.ChangelogEntry> entries = null;
            try {
                CloudSession session = new CloudSession(appContext);
                entries = new CloudApiClient().fetchChangelog(session.getBaseUrl(), 50);
                saveChangelog(appContext, entries);
            } catch (IOException | RuntimeException ignored) {
                // Keep the previous cache; the UI shows local fallback data.
            }
            if (callback == null) return;
            List<CloudApiClient.ChangelogEntry> result = entries;
            MAIN.post(() -> callback.onChangelog(
                    result == null ? getCachedChangelog(appContext) : result,
                    result != null));
        });
    }

    public static void checkVersion(Context context, int currentCode,
                                    VersionCallback callback) {
        Context appContext = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            CloudApiClient.VersionInfo info = null;
            try {
                info = new CloudApiClient().checkVersion(
                        new CloudSession(appContext).getBaseUrl(), currentCode);
            } catch (IOException | RuntimeException ignored) {
                // A failed update check must never block the app.
            }
            if (callback == null) return;
            CloudApiClient.VersionInfo result = info;
            MAIN.post(() -> callback.onVersion(result));
        });
    }

    private static void saveChangelog(Context context,
                                      List<CloudApiClient.ChangelogEntry> entries) {
        prefs(context).edit()
                .putString(KEY_CHANGELOG_JSON, GSON.toJson(entries, CHANGELOG_TYPE))
                .putLong(KEY_CHANGELOG_FETCHED_AT, System.currentTimeMillis())
                .apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
