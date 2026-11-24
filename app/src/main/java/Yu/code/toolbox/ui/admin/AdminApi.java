package Yu.code.toolbox.ui.admin;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import Yu.code.toolbox.sync.CloudApiClient;
import Yu.code.toolbox.sync.CloudSession;

/** Small synchronous admin client, executed off the UI thread. */
public final class AdminApi {
    public interface Callback<T> {
        void onSuccess(T value);

        void onError(String message);
    }

    public static final class Overview {
        public int usersTotal;
        public int usersActive;
        public int usersNew7d;
        public int itemsTotal;
        public int uploadsTotal;
        public long storageBytes;
        public int devicesTotal;
    }

    public static final class AdminUser {
        public String id = "";
        public String email = "";
        public String displayName = "";
        public String bio = "";
        public String role = "user";
        public boolean active = true;
        public String createdAt = "";
        public String lastLoginAt = "";
        public final List<String> features = new ArrayList<>();
        public boolean hasSharedSchedule;
        public int deviceCount;
        public int itemCount;

        public boolean hasSchedule() {
            return features.contains("schedule");
        }

        public JsonObject toJson() {
            JsonObject row = new JsonObject();
            row.addProperty("id", id);
            row.addProperty("email", email);
            row.addProperty("display_name", displayName);
            row.addProperty("bio", bio);
            row.addProperty("role", role);
            row.addProperty("is_active", active);
            row.addProperty("created_at", createdAt);
            row.addProperty("last_login_at", lastLoginAt);
            row.addProperty("has_shared_schedule", hasSharedSchedule);
            row.addProperty("device_count", deviceCount);
            row.addProperty("item_count", itemCount);
            JsonArray array = new JsonArray();
            for (String feature : features) array.add(feature);
            row.add("features", array);
            return row;
        }
    }

    public static final class UserPage {
        public final List<AdminUser> items = new ArrayList<>();
        public int total;
        public int page = 1;
        public int pageSize = 20;
    }

    public static final class Share {
        public String id = "";
        public String ownerId = "";
        public String viewerId = "";
        public String ownerName = "";
        public String viewerName = "";
        public String expiresAt = "";
    }

    public static final class Changelog {
        public String id = "";
        public String version = "";
        public String title = "";
        public String content = "";
        public boolean published;
        public int sortOrder;
        public String publishedAt = "";
    }

    public static final class Audit {
        public String id = "";
        public String actorId = "";
        public String action = "";
        public String targetType = "";
        public String targetId = "";
        public String detail = "";
        public String createdAt = "";
    }

    public static final class Entry {
        public String date = "";
        public String start = "";
        public String end = "";
        public String label = "";
        public String note = "";
        public boolean overnight;
    }

    public static final class MonthSchedule {
        public String userId = "";
        public String userName = "";
        public String month = "";
        public String person = "";
        public int revision;
        public final List<Entry> entries = new ArrayList<>();
        public final Map<String, String> dayNotes = new LinkedHashMap<>();
    }

    public static final class CredentialReset {
        public String email = "";
        public String temporaryPassword = "";
    }

    private static final ExecutorService IO = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private AdminApi() {
    }

    private static <T> void run(Context context, Callable<T> task, Callback<T> callback) {
        Context app = context.getApplicationContext();
        IO.execute(() -> {
            try {
                T value = task.call();
                MAIN.post(() -> callback.onSuccess(value));
            } catch (Exception exception) {
                String message = exception.getMessage();
                if (message == null || message.trim().isEmpty()) message = "网络请求失败，请稍后重试";
                String finalMessage = message;
                MAIN.post(() -> callback.onError(finalMessage));
            }
        });
    }

    private static CloudSession session(Context context) {
        return new CloudSession(context);
    }

    private static String request(Context context, String method, String path, JsonObject body)
            throws IOException {
        CloudSession session = session(context);
        if (!session.isAdmin()) throw new IOException("当前账号没有管理员权限");
        String token = session.getAccessToken();
        if (token == null || token.isEmpty()) throw new IOException("登录已过期，请重新登录");
        CloudApiClient client = new CloudApiClient();
        return client.rawRequest(session.getBaseUrl(), token, method, path,
                body == null ? null : body.toString());
    }

    private static JsonObject object(Context context, String method, String path, JsonObject body)
            throws IOException {
        String raw = request(context, method, path, body);
        return raw == null || raw.trim().isEmpty()
                ? new JsonObject() : JsonParser.parseString(raw).getAsJsonObject();
    }

    private static JsonArray array(Context context, String method, String path, JsonObject body)
            throws IOException {
        String raw = request(context, method, path, body);
        return raw == null || raw.trim().isEmpty()
                ? new JsonArray() : JsonParser.parseString(raw).getAsJsonArray();
    }

    public static void overview(Context context, Callback<Overview> callback) {
        run(context, () -> {
            JsonObject row = object(context, "GET", "/admin/overview", null);
            Overview value = new Overview();
            value.usersTotal = integer(row, "users_total");
            value.usersActive = integer(row, "users_active");
            value.usersNew7d = integer(row, "users_new_7d");
            value.itemsTotal = integer(row, "items_total");
            value.uploadsTotal = integer(row, "uploads_total");
            value.storageBytes = longValue(row, "storage_bytes");
            value.devicesTotal = integer(row, "devices_total");
            return value;
        }, callback);
    }

    public static void users(Context context, String search, String role, String active,
                             String feature, int page, int pageSize, Callback<UserPage> callback) {
        run(context, () -> {
            StringBuilder path = new StringBuilder("/admin/users?page=").append(page)
                    .append("&page_size=").append(pageSize);
            if (search != null && !search.trim().isEmpty()) {
                path.append("&search=").append(encode(search.trim()));
            }
            if (role != null && !role.isEmpty()) path.append("&role=").append(encode(role));
            if (active != null && !active.isEmpty()) path.append("&is_active=").append(active);
            if (feature != null && !feature.isEmpty()) {
                path.append("&has_feature=").append(encode(feature));
            }
            JsonObject root = object(context, "GET", path.toString(), null);
            UserPage result = new UserPage();
            result.total = integer(root, "total");
            result.page = integer(root, "page");
            result.pageSize = integer(root, "page_size");
            JsonArray rows = root.has("items") && root.get("items").isJsonArray()
                    ? root.getAsJsonArray("items") : new JsonArray();
            for (JsonElement element : rows) {
                if (element.isJsonObject()) result.items.add(parseUser(element.getAsJsonObject()));
            }
            return result;
        }, callback);
    }

    public static void patchUser(Context context, String userId, Boolean active, String role,
                                 Callback<Void> callback) {
        run(context, () -> {
            JsonObject body = new JsonObject();
            if (active != null) body.addProperty("is_active", active);
            if (role != null) body.addProperty("role", role);
            object(context, "PATCH", "/admin/users/" + encode(userId), body);
            return null;
        }, callback);
    }

    public static void deleteUser(Context context, String userId, Callback<Void> callback) {
        run(context, () -> {
            request(context, "DELETE", "/admin/users/" + encode(userId), null);
            return null;
        }, callback);
    }

    public static void resetCredentials(Context context, String userId, String email,
                                        boolean resetPassword, Callback<CredentialReset> callback) {
        run(context, () -> {
            JsonObject body = new JsonObject();
            if (email != null && !email.trim().isEmpty()) {
                body.addProperty("email", email.trim());
            }
            body.addProperty("reset_password", resetPassword);
            JsonObject root = object(context, "POST",
                    "/admin/users/" + encode(userId) + "/reset-credentials", body);
            CredentialReset result = new CredentialReset();
            result.email = string(root, "email");
            result.temporaryPassword = string(root, "temporary_password");
            return result;
        }, callback);
    }

    public static void setScheduleFeature(Context context, String userId, boolean enabled,
                                          Callback<Void> callback) {
        run(context, () -> {
            JsonObject body = new JsonObject();
            body.addProperty("enabled", enabled);
            String method = enabled ? "PUT" : "DELETE";
            String path = "/admin/users/" + encode(userId) + "/features/schedule";
            request(context, method, path, enabled ? body : null);
            return null;
        }, callback);
    }

    public static void shares(Context context, Callback<List<Share>> callback) {
        run(context, () -> {
            JsonArray rows = array(context, "GET", "/admin/shares", null);
            List<Share> result = new ArrayList<>();
            for (JsonElement element : rows) {
                if (!element.isJsonObject()) continue;
                JsonObject row = element.getAsJsonObject();
                Share share = new Share();
                share.id = string(row, "id");
                share.ownerId = string(row, "owner_id");
                share.viewerId = string(row, "viewer_id");
                share.ownerName = string(row, "owner_name");
                share.viewerName = string(row, "viewer_name");
                share.expiresAt = string(row, "expires_at");
                result.add(share);
            }
            return result;
        }, callback);
    }

    public static void createShare(Context context, String ownerId, String viewerId,
                                   String expiresAt, Callback<Void> callback) {
        run(context, () -> {
            JsonObject body = new JsonObject();
            body.addProperty("owner_id", ownerId);
            body.addProperty("viewer_id", viewerId);
            if (expiresAt != null && !expiresAt.isEmpty()) body.addProperty("expires_at", expiresAt);
            object(context, "POST", "/admin/shares", body);
            return null;
        }, callback);
    }

    public static void deleteShare(Context context, String shareId, Callback<Void> callback) {
        run(context, () -> {
            request(context, "DELETE", "/admin/shares/" + encode(shareId), null);
            return null;
        }, callback);
    }

    public static void changelog(Context context, Callback<List<Changelog>> callback) {
        run(context, () -> {
            JsonArray rows = array(context, "GET", "/admin/changelog", null);
            List<Changelog> result = new ArrayList<>();
            for (JsonElement element : rows) {
                if (!element.isJsonObject()) continue;
                JsonObject row = element.getAsJsonObject();
                Changelog log = new Changelog();
                log.id = string(row, "id");
                log.version = string(row, "version");
                log.title = string(row, "title");
                log.content = string(row, "content");
                log.published = bool(row, "is_published");
                log.sortOrder = integer(row, "sort_order");
                log.publishedAt = string(row, "published_at");
                result.add(log);
            }
            return result;
        }, callback);
    }

    public static void saveChangelog(Context context, String id, String version, String title,
                                     String content, boolean published, int sortOrder,
                                     Callback<Void> callback) {
        run(context, () -> {
            JsonObject body = new JsonObject();
            body.addProperty("version", version);
            body.addProperty("title", title);
            body.addProperty("content", content);
            body.addProperty("is_published", published);
            body.addProperty("sort_order", sortOrder);
            if (id == null || id.isEmpty()) {
                object(context, "POST", "/admin/changelog", body);
            } else {
                object(context, "PATCH", "/admin/changelog/" + encode(id), body);
            }
            return null;
        }, callback);
    }

    public static void deleteChangelog(Context context, String id, Callback<Void> callback) {
        run(context, () -> {
            request(context, "DELETE", "/admin/changelog/" + encode(id), null);
            return null;
        }, callback);
    }

    public static void auditLogs(Context context, Callback<List<Audit>> callback) {
        run(context, () -> {
            JsonArray rows = array(context, "GET", "/admin/audit-logs?limit=100", null);
            List<Audit> result = new ArrayList<>();
            for (JsonElement element : rows) {
                if (!element.isJsonObject()) continue;
                JsonObject row = element.getAsJsonObject();
                Audit log = new Audit();
                log.id = string(row, "id");
                log.actorId = string(row, "actor_id");
                log.action = string(row, "action");
                log.targetType = string(row, "target_type");
                log.targetId = string(row, "target_id");
                log.detail = row.has("detail") ? row.get("detail").toString() : "";
                log.createdAt = string(row, "created_at");
                result.add(log);
            }
            return result;
        }, callback);
    }

    public static void schedule(Context context, String userId, String userName, String month,
                                Callback<MonthSchedule> callback) {
        run(context, () -> {
            JsonObject root = object(context, "GET",
                    "/admin/users/" + encode(userId) + "/schedule?month=" + encode(month), null);
            MonthSchedule result = new MonthSchedule();
            result.userId = userId;
            result.month = string(root, "month");
            if (root.has("user") && root.get("user").isJsonObject()) {
                JsonObject user = root.getAsJsonObject("user");
                result.userName = string(user, "display_name");
            }
            if (result.userName.isEmpty()) result.userName = userName == null ? "" : userName;
            if (root.has("payload") && root.get("payload").isJsonObject()) {
                JsonObject payload = root.getAsJsonObject("payload");
                result.person = string(payload, "person");
                result.revision = integer(payload, "revision");
                if (payload.has("day_notes") && payload.get("day_notes").isJsonObject()) {
                    for (Map.Entry<String, JsonElement> entry
                            : payload.getAsJsonObject("day_notes").entrySet()) {
                        if (entry.getValue().isJsonPrimitive()) {
                            result.dayNotes.put(entry.getKey(), entry.getValue().getAsString());
                        }
                    }
                }
                if (payload.has("entries") && payload.get("entries").isJsonArray()) {
                    for (JsonElement element : payload.getAsJsonArray("entries")) {
                        if (!element.isJsonObject()) continue;
                        JsonObject row = element.getAsJsonObject();
                        Entry entry = new Entry();
                        entry.date = string(row, "date");
                        entry.start = string(row, "start");
                        entry.end = string(row, "end");
                        entry.label = string(row, "label");
                        entry.note = string(row, "note");
                        entry.overnight = bool(row, "overnight");
                        result.entries.add(entry);
                    }
                }
            }
            return result;
        }, callback);
    }

    public static String nextExpiry(int days) {
        if (days <= 0) return "";
        return Instant.now().plusSeconds(days * 86400L).toString();
    }

    public static String todayMonth() {
        return YearMonth.now().toString();
    }

    public static String shiftMonth(String month, int delta) {
        try {
            return YearMonth.parse(month).plusMonths(delta).toString();
        } catch (DateTimeParseException exception) {
            return todayMonth();
        }
    }

    public static boolean validMonth(String month) {
        try {
            YearMonth.parse(month);
            return true;
        } catch (DateTimeParseException exception) {
            return false;
        }
    }

    public static String localDate(String value) {
        try {
            return LocalDate.parse(value).toString();
        } catch (Exception exception) {
            return value == null ? "" : value;
        }
    }

    private static AdminUser parseUser(JsonObject row) {
        AdminUser user = new AdminUser();
        user.id = string(row, "id");
        user.email = string(row, "email");
        user.displayName = string(row, "display_name");
        user.bio = string(row, "bio");
        user.role = string(row, "role");
        user.active = !row.has("is_active") || row.get("is_active").getAsBoolean();
        user.createdAt = string(row, "created_at");
        user.lastLoginAt = string(row, "last_login_at");
        user.deviceCount = integer(row, "device_count");
        user.itemCount = integer(row, "item_count");
        user.hasSharedSchedule = bool(row, "has_shared_schedule");
        if (row.has("features") && row.get("features").isJsonArray()) {
            for (JsonElement feature : row.getAsJsonArray("features")) {
                if (feature.isJsonPrimitive()) user.features.add(feature.getAsString());
            }
        }
        return user;
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, StandardCharsets.UTF_8.name());
        } catch (Exception exception) {
            return value;
        }
    }

    private static String string(JsonObject row, String key) {
        if (row == null || !row.has(key) || row.get(key).isJsonNull()) return "";
        try {
            return row.get(key).getAsString();
        } catch (RuntimeException exception) {
            return "";
        }
    }

    private static boolean bool(JsonObject row, String key) {
        try {
            return row != null && row.has(key) && row.get(key).getAsBoolean();
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private static int integer(JsonObject row, String key) {
        try {
            return row != null && row.has(key) ? row.get(key).getAsInt() : 0;
        } catch (RuntimeException exception) {
            return 0;
        }
    }

    private static long longValue(JsonObject row, String key) {
        try {
            return row != null && row.has(key) ? row.get(key).getAsLong() : 0L;
        } catch (RuntimeException exception) {
            return 0L;
        }
    }
}
