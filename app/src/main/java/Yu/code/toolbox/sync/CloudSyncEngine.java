package Yu.code.toolbox.sync;

import android.content.Context;
import android.net.Uri;

import com.google.gson.JsonObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import Yu.code.toolbox.BuildConfig;
import Yu.code.toolbox.ui.function.todo.TodoItem;
import Yu.code.toolbox.ui.function.todo.TodoManager;

/** Synchronises todo and statistics data with the cloud API. */
public final class CloudSyncEngine {
    private static final String MODULE_TODO = "todo";
    private static final String MODULE_STATISTICS = "statistics";
    private static final String MODULE_COOKBOOK = "cookbook";
    private static final int PUSH_BATCH_SIZE = 100;
    private static final int PULL_LIMIT = 500;
    private static final int MAX_PULL_PAGES = 20;

    public static final class Summary {
        public int pushed;
        public int pulled;
        public int conflicts;

        public String message() {
            if (pushed == 0 && pulled == 0 && conflicts == 0) return "已是最新";
            StringBuilder builder = new StringBuilder("同步完成");
            if (pushed > 0) builder.append("，上传 ").append(pushed);
            if (pulled > 0) builder.append("，更新 ").append(pulled);
            if (conflicts > 0) builder.append("，合并 ").append(conflicts);
            return builder.toString();
        }
    }

    private interface AuthorizedCall<T> {
        T run(String accessToken) throws IOException;
    }

    private static final class TrackedChange {
        final CloudApiClient.Change change;
        final long sentVersion;

        TrackedChange(CloudApiClient.Change change, long sentVersion) {
            this.change = change;
            this.sentVersion = sentVersion;
        }
    }

    private final Context context;
    private final CloudSession session;
    private final CloudApiClient api;
    private final TodoManager todos;
    private final StatisticsSyncAdapter statistics;
    private final RecipeSyncAdapter recipes;

    public CloudSyncEngine(Context context) {
        this.context = context.getApplicationContext();
        this.session = new CloudSession(this.context);
        this.api = new CloudApiClient();
        this.todos = new TodoManager(this.context);
        this.statistics = new StatisticsSyncAdapter(this.context);
        this.recipes = new RecipeSyncAdapter(this.context);
    }

    public Summary sync() throws IOException {
        if (!session.isLoggedIn()) {
            throw new CloudApiClient.ApiException(401, "请先登录云端账号", "");
        }
        todos.ensureSyncMetadata(context);
        statistics.prepare();
        recipes.prepare();
        recipes.uploadLocalCovers(this::uploadLocalCover);
        Summary summary = new Summary();
        pushLocalChanges(summary);
        pullRemoteChanges(summary);
        session.setLastSyncAt(System.currentTimeMillis());
        return summary;
    }

    private String uploadLocalCover(String localUri) throws IOException {
        byte[] data = readLocalImage(localUri);
        if (data == null || data.length == 0) return null;
        String mime = imageMimeType(localUri);
        return withAuth(token -> api.uploadImage(
                session.getBaseUrl(), token, data, "cover", mime));
    }

    private byte[] readLocalImage(String localUri) throws IOException {
        if (localUri == null || localUri.isEmpty()) return null;
        Uri uri = Uri.parse(localUri);
        InputStream input = null;
        try {
            if ("content".equals(uri.getScheme()) || "file".equals(uri.getScheme())
                    || "android.resource".equals(uri.getScheme())) {
                input = context.getContentResolver().openInputStream(uri);
            } else {
                File file = new File(localUri);
                if (file.exists()) input = new FileInputStream(file);
            }
            if (input == null) return null;
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > 8 * 1024 * 1024) throw new IOException("封面图片超过 8MB");
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        } catch (SecurityException exception) {
            throw new IOException("无法读取本地封面", exception);
        } finally {
            if (input != null) {
                try {
                    input.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private String imageMimeType(String localUri) {
        Uri uri = Uri.parse(localUri);
        String mime = null;
        try {
            mime = context.getContentResolver().getType(uri);
        } catch (RuntimeException ignored) {
        }
        if ("image/jpg".equalsIgnoreCase(mime)) return "image/jpeg";
        if ("image/x-png".equalsIgnoreCase(mime)) return "image/png";
        if (mime != null && mime.startsWith("image/")) return mime;
        String lower = localUri.toLowerCase();
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".gif")) return "image/gif";
        return "image/jpeg";
    }

    private void pushLocalChanges(Summary summary) throws IOException {
        List<TrackedChange> tracked = new ArrayList<>();
        Map<String, Long> todoVersions = new HashMap<>();
        Map<String, Long> todoDeletes = new HashMap<>();
        Map<String, Long> statisticsVersions = new HashMap<>();
        Map<String, Long> statisticsDeletes = new HashMap<>();
        Map<String, Long> recipeVersions = new HashMap<>();
        Map<String, Long> recipeDeletes = new HashMap<>();

        for (TodoItem item : todos.getDirtyItems()) {
            if (item.getSyncId() == null || item.getSyncId().isEmpty()) continue;
            JsonObject payload = new JsonObject();
            payload.addProperty("title", item.getTitle());
            payload.addProperty("done", item.isDone());
            payload.addProperty("createdAt", item.getCreateAt());
            payload.addProperty("doneAt", item.getDoneAt());
            long sentVersion = item.getUpdatedAt() > 0 ? item.getUpdatedAt() : System.currentTimeMillis();
            tracked.add(new TrackedChange(new CloudApiClient.Change(
                    MODULE_TODO, item.getSyncId(), payload, false, iso(sentVersion)), sentVersion));
            todoVersions.put(item.getSyncId(), sentVersion);
        }
        for (TodoManager.Tombstone tombstone : todos.getTombstones()) {
            if (tombstone.syncId == null || tombstone.syncId.isEmpty()) continue;
            tracked.add(new TrackedChange(new CloudApiClient.Change(
                    MODULE_TODO, tombstone.syncId, new JsonObject(), true, iso(tombstone.deletedAt)),
                    tombstone.deletedAt));
            todoDeletes.put(tombstone.syncId, tombstone.deletedAt);
        }

        StatisticsSyncAdapter.Pending statisticsPending = statistics.collectChanges();
        for (CloudApiClient.Change change : statisticsPending.changes) {
            long sentVersion = change.deleted
                    ? statisticsPending.sentDeletes.getOrDefault(change.clientId, 0L)
                    : statisticsPending.sentVersions.getOrDefault(change.clientId, 0L);
            tracked.add(new TrackedChange(change, sentVersion));
        }
        statisticsVersions.putAll(statisticsPending.sentVersions);
        statisticsDeletes.putAll(statisticsPending.sentDeletes);

        RecipeSyncAdapter.Pending recipePending = recipes.collectChanges();
        for (CloudApiClient.Change change : recipePending.changes) {
            long sentVersion = change.deleted
                    ? recipePending.sentDeletes.getOrDefault(change.clientId, 0L)
                    : recipePending.sentVersions.getOrDefault(change.clientId, 0L);
            tracked.add(new TrackedChange(change, sentVersion));
        }
        recipeVersions.putAll(recipePending.sentVersions);
        recipeDeletes.putAll(recipePending.sentDeletes);

        for (int start = 0; start < tracked.size(); start += PUSH_BATCH_SIZE) {
            int end = Math.min(start + PUSH_BATCH_SIZE, tracked.size());
            List<CloudApiClient.Change> batch = new ArrayList<>();
            for (TrackedChange row : tracked.subList(start, end)) batch.add(row.change);
            CloudApiClient.PushResult result = withAuth(token -> api.push(
                    session.getBaseUrl(), token, session.getDeviceId(),
                    session.getDeviceName(), BuildConfig.VERSION_NAME, batch));
            summary.pushed += result.applied;
            summary.conflicts += result.conflicts;

            Set<String> confirmed = new HashSet<>();
            for (CloudApiClient.PushResultItem row : result.results) {
                if (row.item == null) continue;
                boolean applied = "applied".equals(row.status);
                boolean conflict = "conflict".equals(row.status);
                if (!applied && !conflict) continue;
                confirmed.add(changeKey(row.module, row.clientId));
                if (conflict) {
                    // The server won the last-write-wins comparison. Replace
                    // the local copy with the server item before marking it
                    // clean; otherwise a later pull could resurrect stale data.
                    applyRemote(row.item);
                }
            }

            Map<String, Long> batchTodoVersions = new HashMap<>();
            Map<String, Long> batchTodoDeletes = new HashMap<>();
            Map<String, Long> batchStatisticsVersions = new HashMap<>();
            Map<String, Long> batchStatisticsDeletes = new HashMap<>();
            Map<String, Long> batchRecipeVersions = new HashMap<>();
            Map<String, Long> batchRecipeDeletes = new HashMap<>();
            for (TrackedChange row : tracked.subList(start, end)) {
                CloudApiClient.Change change = row.change;
                if (!confirmed.contains(changeKey(change.module, change.clientId))) {
                    // Keep the local row dirty when the server did not confirm
                    // an applied or resolved conflict for it.
                    continue;
                }
                if (MODULE_TODO.equals(change.module)) {
                    if (change.deleted) {
                        Long value = todoDeletes.get(change.clientId);
                        if (value != null) batchTodoDeletes.put(change.clientId, value);
                    } else {
                        Long value = todoVersions.get(change.clientId);
                        if (value != null) batchTodoVersions.put(change.clientId, value);
                    }
                } else if (MODULE_STATISTICS.equals(change.module)) {
                    if (change.deleted) {
                        Long value = statisticsDeletes.get(change.clientId);
                        if (value != null) batchStatisticsDeletes.put(change.clientId, value);
                    } else {
                        Long value = statisticsVersions.get(change.clientId);
                        if (value != null) batchStatisticsVersions.put(change.clientId, value);
                    }
                } else if (MODULE_COOKBOOK.equals(change.module)) {
                    if (change.deleted) {
                        Long value = recipeDeletes.get(change.clientId);
                        if (value != null) batchRecipeDeletes.put(change.clientId, value);
                    } else {
                        Long value = recipeVersions.get(change.clientId);
                        if (value != null) batchRecipeVersions.put(change.clientId, value);
                    }
                }
            }
            todos.markSynced(batchTodoVersions);
            todos.clearTombstones(batchTodoDeletes);
            statistics.markSynced(batchStatisticsVersions);
            statistics.clearTombstones(batchStatisticsDeletes);
            recipes.markSynced(batchRecipeVersions);
            recipes.clearTombstones(batchRecipeDeletes);
        }
    }

    private void pullRemoteChanges(Summary summary) throws IOException {
        long since = session.getCursor();
        for (int page = 0; page < MAX_PULL_PAGES; page++) {
            final long cursor = since;
            CloudApiClient.PullResult result = withAuth(token -> api.pull(
                    session.getBaseUrl(), token, cursor, PULL_LIMIT,
                    MODULE_TODO, MODULE_STATISTICS, MODULE_COOKBOOK));
            for (CloudApiClient.RemoteItem item : result.changes) {
                if (MODULE_TODO.equals(item.module)) {
                    if (item.deleted) {
                        if (todos.applyRemoteDeleted(context, item.clientId, millis(item.clientUpdatedAt))) {
                            summary.pulled++;
                        }
                    } else {
                        applyRemoteTodo(item);
                        summary.pulled++;
                    }
                } else if (MODULE_STATISTICS.equals(item.module)) {
                    if (item.deleted) {
                        statistics.applyRemoteDeleted(item.clientId, millis(item.clientUpdatedAt));
                    } else {
                        statistics.applyRemoteItem(item);
                    }
                    summary.pulled++;
                } else if (MODULE_COOKBOOK.equals(item.module)) {
                    if (item.deleted) {
                        recipes.applyRemoteDeleted(item.clientId, millis(item.clientUpdatedAt));
                    } else {
                        recipes.applyRemoteItem(item);
                    }
                    summary.pulled++;
                }
            }
            if (result.nextCursor <= since) break;
            since = result.nextCursor;
            session.setCursor(since);
            if (!result.hasMore) break;
        }
    }

    private void applyRemote(CloudApiClient.RemoteItem item) {
        if (MODULE_TODO.equals(item.module)) {
            applyRemoteTodo(item);
        } else if (MODULE_STATISTICS.equals(item.module)) {
            statistics.applyRemoteItem(item);
        } else if (MODULE_COOKBOOK.equals(item.module)) {
            recipes.applyRemoteItem(item);
        }
    }

    private void applyRemoteTodo(CloudApiClient.RemoteItem item) {
        JsonObject payload = item.payload == null ? new JsonObject() : item.payload;
        String title = string(payload, "title");
        boolean done = payload.has("done") && payload.get("done").getAsBoolean();
        long createdAt = payload.has("createdAt") ? payload.get("createdAt").getAsLong() : 0L;
        long doneAt = payload.has("doneAt") ? payload.get("doneAt").getAsLong() : 0L;
        todos.applyRemoteItem(
                context,
                item.clientId,
                title,
                done,
                createdAt,
                doneAt,
                millis(item.clientUpdatedAt)
        );
    }

    private <T> T withAuth(AuthorizedCall<T> call) throws IOException {
        try {
            return call.run(session.getAccessToken());
        } catch (CloudApiClient.ApiException exception) {
            if (exception.statusCode != 401) throw exception;
            refreshTokens();
            try {
                return call.run(session.getAccessToken());
            } catch (CloudApiClient.ApiException second) {
                if (second.statusCode == 401) session.clear();
                throw second;
            }
        }
    }

    private void refreshTokens() throws IOException {
        String refreshToken = session.getRefreshToken();
        if (refreshToken == null || refreshToken.isEmpty()) {
            throw new CloudApiClient.ApiException(401, "请先登录云端账号", "");
        }
        try {
            CloudApiClient.AuthResult auth = api.refresh(session.getBaseUrl(), refreshToken);
            session.updateTokens(auth.accessToken, auth.refreshToken);
        } catch (CloudApiClient.ApiException exception) {
            if (exception.statusCode == 401 || exception.statusCode == 403) session.clear();
            throw exception;
        }
    }

    private static String changeKey(String module, String clientId) {
        return (module == null ? "" : module) + "|" + (clientId == null ? "" : clientId);
    }

    private static String iso(long millis) {
        return Instant.ofEpochMilli(millis).toString();
    }

    private static long millis(String value) {
        try {
            return Instant.parse(value).toEpochMilli();
        } catch (RuntimeException ignored) {
            return System.currentTimeMillis();
        }
    }

    private static String string(JsonObject object, String key) {
        if (object == null || !object.has(key) || object.get(key).isJsonNull()) return "";
        try {
            return object.get(key).getAsString();
        } catch (RuntimeException ignored) {
            return "";
        }
    }
}
