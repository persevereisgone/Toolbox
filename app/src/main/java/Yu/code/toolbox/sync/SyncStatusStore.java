package Yu.code.toolbox.sync;

import android.content.Context;
import android.content.SharedPreferences;

import Yu.code.toolbox.ui.function.todo.TodoManager;

/**
 * Persists the outcome of the last sync and computes how much local work is
 * waiting to be uploaded. Kept separate from CloudSession so sync diagnostics
 * survive a token refresh and are easy to display in the account screen.
 */
public final class SyncStatusStore {
    private static final String PREFS = "sync_status";
    private static final String KEY_LAST_ATTEMPT = "last_attempt_at";
    private static final String KEY_LAST_SUCCESS = "last_success_at";
    private static final String KEY_LAST_ERROR = "last_error";
    private static final String KEY_LAST_ERROR_AT = "last_error_at";
    private static final String KEY_LAST_RESULT = "last_result";

    private final SharedPreferences prefs;
    private final Context context;

    public SyncStatusStore(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public void recordAttempt() {
        prefs.edit().putLong(KEY_LAST_ATTEMPT, System.currentTimeMillis()).apply();
    }

    public void recordSuccess(String result) {
        prefs.edit()
                .putLong(KEY_LAST_SUCCESS, System.currentTimeMillis())
                .putString(KEY_LAST_RESULT, result == null ? "" : result)
                .remove(KEY_LAST_ERROR)
                .putLong(KEY_LAST_ERROR_AT, 0L)
                .apply();
    }

    public void recordFailure(String message) {
        prefs.edit()
                .putString(KEY_LAST_ERROR, message == null ? "同步失败" : message)
                .putLong(KEY_LAST_ERROR_AT, System.currentTimeMillis())
                .apply();
    }

    public long getLastAttemptAt() {
        return prefs.getLong(KEY_LAST_ATTEMPT, 0L);
    }

    public long getLastSuccessAt() {
        return prefs.getLong(KEY_LAST_SUCCESS, 0L);
    }

    public String getLastError() {
        return prefs.getString(KEY_LAST_ERROR, "");
    }

    public long getLastErrorAt() {
        return prefs.getLong(KEY_LAST_ERROR_AT, 0L);
    }

    public String getLastResult() {
        return prefs.getString(KEY_LAST_RESULT, "");
    }

    public Pending pending() {
        Pending pending = new Pending();
        TodoManager todos = new TodoManager(context);
        pending.todo = todos.getDirtyItems().size() + todos.getTombstones().size();
        pending.recipes = new RecipeSyncAdapter(context).pendingCount();
        pending.statistics = new StatisticsSyncAdapter(context).pendingCount();
        return pending;
    }

    public static String relativeTime(long timestamp) {
        if (timestamp <= 0) return "尚未同步";
        long diff = Math.max(0L, System.currentTimeMillis() - timestamp);
        if (diff < 60_000L) return "刚刚";
        if (diff < 3_600_000L) return (diff / 60_000L) + " 分钟前";
        if (diff < 86_400_000L) return (diff / 3_600_000L) + " 小时前";
        if (diff < 172_800_000L) return "昨天";
        return android.text.format.DateFormat.format("M月d日", timestamp).toString();
    }

    public static final class Pending {
        public int todo;
        public int recipes;
        public int statistics;

        public int total() {
            return todo + recipes + statistics;
        }

        public String summary() {
            if (total() == 0) return "已是最新";
            StringBuilder builder = new StringBuilder();
            if (todo > 0) builder.append("待办 ").append(todo);
            if (recipes > 0) {
                if (builder.length() > 0) builder.append(" · ");
                builder.append("菜谱 ").append(recipes);
            }
            if (statistics > 0) {
                if (builder.length() > 0) builder.append(" · ");
                builder.append("统计 ").append(statistics);
            }
            return builder + " 项待上传";
        }
    }
}
