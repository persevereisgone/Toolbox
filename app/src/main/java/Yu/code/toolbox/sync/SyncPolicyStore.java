package Yu.code.toolbox.sync;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Map;

import Yu.code.toolbox.ui.function.todo.TodoManager;

/**
 * Remembers which account owns the local toolbox and how local data should be
 * reconciled when the account changes.
 */
public final class SyncPolicyStore {
    public static final String POLICY_ASK = "ask";
    public static final String POLICY_MERGE = "merge";
    public static final String POLICY_CLOUD = "cloud";

    private static final String PREFS = "account_prefs";
    private static final String KEY_OWNER = "data_owner_id";
    private static final String KEY_POLICY = "sync_policy";
    private static final String KEY_CLOUD_SNAPSHOT = "cloud_snapshot";
    private static final String KEY_CLOUD_PENDING = "cloud_snapshot_pending";

    private final Context context;
    private final SharedPreferences prefs;

    public SyncPolicyStore(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String getOwnerId() {
        return prefs.getString(KEY_OWNER, "");
    }

    public String getPolicy() {
        return prefs.getString(KEY_POLICY, POLICY_ASK);
    }

    public void setPolicy(String policy) {
        if (POLICY_MERGE.equals(policy) || POLICY_CLOUD.equals(policy) || POLICY_ASK.equals(policy)) {
            prefs.edit().putString(KEY_POLICY, policy).apply();
        }
    }

    public boolean shouldAsk(String userId) {
        String owner = getOwnerId();
        if (TextUtils.isEmpty(owner)) {
            return hasLocalData();
        }
        if (!owner.equals(userId)) return true;
        return POLICY_ASK.equals(getPolicy());
    }

    public boolean hasLocalData() {
        return hasJson("todo_prefs", "todos")
                || hasJson("cookbook_prefs", "cookbooks_list")
                || hasJson("statistics_prefs", "statistics_sets");
    }

    private boolean hasJson(String prefsName, String key) {
        String value = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                .getString(key, "");
        return !TextUtils.isEmpty(value) && !"[]".equals(value.trim());
    }

    /**
     * Applies a chosen policy and records the owner. Must run on a background
     * executor: markAllDirty touches every stored item.
     */
    public void apply(String userId, String policy) {
        if (POLICY_CLOUD.equals(policy)) {
            if (!snapshotBeforeCloudApply()) {
                throw new IllegalStateException("无法备份本机数据，请重试");
            }
            clearLocalSyncData();
        } else if (POLICY_MERGE.equals(policy)) {
            new TodoManager(context).markAllDirty();
            new StatisticsSyncAdapter(context).markAllDirty();
            new RecipeSyncAdapter(context).markAllDirty();
        }
        new CloudSession(context).setCursor(0L);
        prefs.edit()
                .putString(KEY_OWNER, userId == null ? "" : userId)
                .putString(KEY_POLICY, policy)
                .apply();
    }

    public boolean hasPendingCloudSnapshot() {
        return prefs.getBoolean(KEY_CLOUD_PENDING, false)
                && !TextUtils.isEmpty(prefs.getString(KEY_CLOUD_SNAPSHOT, ""));
    }

    /**
     * Called after the first sync following a "cloud only" choice. The local
     * data was already replaced by the cloud copy, so the temporary snapshot
     * can be discarded.
     */
    public void commitPendingCloudSnapshot() {
        prefs.edit()
                .remove(KEY_CLOUD_SNAPSHOT)
                .remove(KEY_CLOUD_PENDING)
                .apply();
    }

    /**
     * Restores the pre-clear local data when the first cloud-only sync fails.
     * Returns the owner that was recorded before the policy was applied.
     */
    public String restorePendingCloudSnapshot() {
        if (!hasPendingCloudSnapshot()) return "";
        String raw = prefs.getString(KEY_CLOUD_SNAPSHOT, "");
        JSONObject snapshot;
        try {
            snapshot = new JSONObject(raw);
        } catch (JSONException exception) {
            return "";
        }
        prefs.edit()
                .remove(KEY_CLOUD_SNAPSHOT)
                .remove(KEY_CLOUD_PENDING)
                .apply();
        clearLocalSyncData();
        restoreStringValue("todo_prefs", "todos", snapshot.optString("todo_todos", ""));
        restoreStringValue("todo_prefs", "todo_tombstones",
                snapshot.optString("todo_tombstones", ""));
        restoreIntValue("todo_prefs", "next_id", snapshot.optInt("todo_next", 1));
        restoreStringValue("cookbook_prefs", "cookbooks_list",
                snapshot.optString("cookbooks_list", ""));
        restoreStringValue("cookbook_prefs", "menu_items_list",
                snapshot.optString("menu_items_list", ""));
        restoreStringValue("cookbook_prefs", "purchased_items_list",
                snapshot.optString("purchased_items_list", ""));
        restoreIntValue("cookbook_prefs", "next_id", snapshot.optInt("cookbook_next", 1));
        restoreStringValue("statistics_prefs", "statistics_sets",
                snapshot.optString("statistics_sets", ""));
        restoreStringValue("statistics_prefs", "current_set",
                snapshot.optString("current_set", ""));
        restoreSyncPrefs("cookbook_sync", snapshot.optJSONObject("cookbook_sync"));
        restoreSyncPrefs("statistics_sync", snapshot.optJSONObject("statistics_sync"));
        new CloudSession(context).setCursor(snapshot.optLong("cursor", 0L));
        prefs.edit()
                .putString(KEY_OWNER, snapshot.optString("owner", ""))
                .putString(KEY_POLICY, snapshot.optString("policy", POLICY_ASK))
                .apply();
        return snapshot.optString("owner", "");
    }

    private boolean snapshotBeforeCloudApply() {
        try {
            JSONObject snapshot = new JSONObject();
            snapshot.put("todo_todos", stringValue("todo_prefs", "todos"));
            snapshot.put("todo_tombstones", stringValue("todo_prefs", "todo_tombstones"));
            snapshot.put("todo_next", intValue("todo_prefs", "next_id", 1));
            snapshot.put("cookbooks_list", stringValue("cookbook_prefs", "cookbooks_list"));
            snapshot.put("menu_items_list", stringValue("cookbook_prefs", "menu_items_list"));
            snapshot.put("purchased_items_list", stringValue("cookbook_prefs", "purchased_items_list"));
            snapshot.put("cookbook_next", intValue("cookbook_prefs", "next_id", 1));
            snapshot.put("statistics_sets", stringValue("statistics_prefs", "statistics_sets"));
            snapshot.put("current_set", stringValue("statistics_prefs", "current_set"));
            snapshot.put("cookbook_sync", copyStringPrefs("cookbook_sync"));
            snapshot.put("statistics_sync", copyStringPrefs("statistics_sync"));
            snapshot.put("cursor", new CloudSession(context).getCursor());
            snapshot.put("owner", getOwnerId());
            snapshot.put("policy", getPolicy());
            prefs.edit()
                    .putString(KEY_CLOUD_SNAPSHOT, snapshot.toString())
                    .putBoolean(KEY_CLOUD_PENDING, true)
                    .apply();
            return true;
        } catch (JSONException exception) {
            return false;
        }
    }

    private String stringValue(String prefsName, String key) {
        return context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                .getString(key, "");
    }

    private int intValue(String prefsName, String key, int fallback) {
        return context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                .getInt(key, fallback);
    }

    private JSONObject copyStringPrefs(String prefsName) {
        JSONObject values = new JSONObject();
        for (Map.Entry<String, ?> entry : context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                .getAll().entrySet()) {
            try {
                values.put(entry.getKey(), String.valueOf(entry.getValue()));
            } catch (JSONException ignored) {
                // Skip a value that cannot be represented in the snapshot.
            }
        }
        return values;
    }

    private void restoreStringValue(String prefsName, String key, String value) {
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                .edit().putString(key, value).apply();
    }

    private void restoreIntValue(String prefsName, String key, int value) {
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                .edit().putInt(key, value).apply();
    }

    private void restoreSyncPrefs(String prefsName, JSONObject values) {
        SharedPreferences.Editor editor = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                .edit().clear();
        if (values != null) {
            java.util.Iterator<String> keys = values.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                editor.putString(key, values.optString(key, ""));
            }
        }
        editor.apply();
    }

    /**
     * Clears only data that is represented in the cloud. Local preferences,
     * categories and unsynced images are deliberately kept, but their sync
     * bookkeeping is reset so an empty local store never emits tombstones for
     * the account that is being switched to.
     */
    public void clearLocalSyncData() {
        context.getSharedPreferences("todo_prefs", Context.MODE_PRIVATE)
                .edit()
                .remove("todos")
                .remove("todo_tombstones")
                .remove("next_id")
                .apply();
        context.getSharedPreferences("cookbook_prefs", Context.MODE_PRIVATE)
                .edit()
                .remove("cookbooks_list")
                .remove("menu_items_list")
                .remove("purchased_items_list")
                .remove("next_id")
                .apply();
        context.getSharedPreferences("cookbook_sync", Context.MODE_PRIVATE)
                .edit().clear().apply();
        context.getSharedPreferences("statistics_prefs", Context.MODE_PRIVATE)
                .edit()
                .remove("statistics_sets")
                .remove("current_set")
                .apply();
        context.getSharedPreferences("statistics_sync", Context.MODE_PRIVATE)
                .edit().clear().apply();
        new CloudSession(context).setCursor(0L);
    }
}
