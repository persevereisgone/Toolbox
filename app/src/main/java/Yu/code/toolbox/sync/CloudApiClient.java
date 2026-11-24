package Yu.code.toolbox.sync;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import Yu.code.toolbox.BuildConfig;

/**
 * Small synchronous REST client built on HttpURLConnection.
 *
 * <p>Call it from a background executor only. It intentionally has no Android
 * dependencies so it can be unit tested on the JVM.</p>
 */
public final class CloudApiClient {
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 30_000;
    private final Gson gson = new Gson();

    public static final class ApiException extends IOException {
        public final int statusCode;
        public final String responseBody;

        public ApiException(int statusCode, String message, String responseBody) {
            super(message);
            this.statusCode = statusCode;
            this.responseBody = responseBody;
        }
    }

    public static final class UserProfile {
        public String id;
        public String email;
        public String displayName;
        public String bio;
        public String avatarUrl;
        public String role;
        public boolean active = true;
        public String lastLoginAt;
        public String createdAt;
        public boolean hasSchedule;
        public boolean hasSharedSchedule;
        public final List<String> features = new ArrayList<>();
    }

    public static final class DeviceInfo {
        public String id;
        public String deviceKey;
        public String name;
        public String platform;
        public String appVersion;
        public String lastSeenAt;
        public String createdAt;
    }

    public static final class AuthResult {
        public String accessToken;
        public String refreshToken;
        public String email;
        public UserProfile user;
    }

    public static final class Change {
        public String module;
        public String clientId;
        public JsonObject payload;
        public boolean deleted;
        public String clientUpdatedAt;
        public long baseRevision = -1L;

        public void setBaseRevision(long value) { baseRevision = value; }

        public Change(String module, String clientId, JsonObject payload,
                      boolean deleted, String clientUpdatedAt) {
            this.module = module;
            this.clientId = clientId;
            this.payload = payload == null ? new JsonObject() : payload;
            this.deleted = deleted;
            this.clientUpdatedAt = clientUpdatedAt;
        }
    }

    public static final class RemoteItem {
        public String module;
        public String clientId;
        public JsonObject payload = new JsonObject();
        public boolean deleted;
        public String clientUpdatedAt;
        public long serverVersion;
    }

    public static final class PullResult {
        public final List<RemoteItem> changes = new ArrayList<>();
        public long nextCursor;
        public boolean hasMore;
    }

    public static final class PushResultItem {
        public String clientId;
        public String module;
        public String status;
        public RemoteItem item;
        public String errorCode;
    }

    public static final class PushResult {
        public int applied;
        public int conflicts;
        public long cursor;
        public final List<PushResultItem> results = new ArrayList<>();
    }

    public static final class ChangelogEntry {
        public String id;
        public String version;
        public String title;
        public String content;
        public String publishedAt;
    }

    public static final class VersionInfo {
        public int versionCode;
        public String versionName;
        public String downloadUrl;
        public String notes;
        public boolean forceUpdate;
        public boolean updateAvailable;
    }

    public AuthResult login(String baseUrl, String email, String password, String deviceId,
                            String deviceName) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("email", email);
        body.addProperty("password", password);
        body.addProperty("client", "android");
        if (deviceId != null) body.addProperty("device_id", deviceId);
        if (deviceName != null) body.addProperty("device_name", deviceName);
        String response = request("POST", baseUrl + "/auth/login", null, body.toString());
        return parseAuth(response);
    }

    public AuthResult login(String baseUrl, String email, String password, String deviceName)
            throws IOException {
        return login(baseUrl, email, password, null, deviceName);
    }

    public AuthResult register(String baseUrl, String email, String password,
                               String displayName, String deviceId, String deviceName)
            throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("email", email);
        body.addProperty("password", password);
        body.addProperty("display_name", displayName);
        body.addProperty("client", "android");
        if (deviceId != null) body.addProperty("device_id", deviceId);
        if (deviceName != null) body.addProperty("device_name", deviceName);
        String response = request("POST", baseUrl + "/auth/register", null, body.toString());
        return parseAuth(response);
    }

    public AuthResult refresh(String baseUrl, String refreshToken) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("refresh_token", refreshToken);
        String response = request("POST", baseUrl + "/auth/refresh", null, body.toString());
        return parseAuth(response);
    }

    public UserProfile fetchMe(String baseUrl, String accessToken) throws IOException {
        String response = request("GET", baseUrl + "/auth/me", accessToken, null);
        return parseUser(JsonParser.parseString(response).getAsJsonObject());
    }

    /**
     * Escape hatch for feature-specific endpoints (currently the admin
     * console). Callers own URL construction and JSON parsing.
     */
    public String rawRequest(String baseUrl, String accessToken, String method, String path,
                             String jsonBody) throws IOException {
        return request(method, baseUrl + path, accessToken, jsonBody);
    }

    public JsonObject previewSchedule(String baseUrl, String accessToken, String text,
                                      String month, String person) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("text", text);
        if (month != null) body.addProperty("month", month);
        if (person != null && !person.isEmpty()) body.addProperty("person", person);
        String response = request("POST", baseUrl + "/schedule/import/preview", accessToken,
                body.toString());
        return JsonParser.parseString(response).getAsJsonObject();
    }

    public JsonObject commitSchedule(String baseUrl, String accessToken, String text,
                                     String month, JsonArray persons, JsonObject revisions)
            throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("text", text);
        body.addProperty("month", month);
        body.add("persons", persons);
        body.add("base_revisions", revisions);
        String response = request("POST", baseUrl + "/schedule/import/commit", accessToken,
                body.toString());
        return JsonParser.parseString(response).getAsJsonObject();
    }

    public JsonArray listSchedulePeople(String baseUrl, String accessToken) throws IOException {
        JsonObject root = JsonParser.parseString(
                request("GET", baseUrl + "/schedule/people", accessToken, null)).getAsJsonObject();
        return root.has("people") && root.get("people").isJsonArray()
                ? root.getAsJsonArray("people") : new JsonArray();
    }

    public JsonObject fetchScheduleProfile(String baseUrl, String accessToken) throws IOException {
        return JsonParser.parseString(
                request("GET", baseUrl + "/schedule/profile", accessToken, null)).getAsJsonObject();
    }

    public JsonObject putScheduleProfile(String baseUrl, String accessToken, String selfName,
                                         JsonObject aliases) throws IOException {
        JsonObject body = new JsonObject();
        if (selfName == null || selfName.isEmpty()) body.add("self_name", null);
        else body.addProperty("self_name", selfName);
        body.add("aliases", aliases);
        return JsonParser.parseString(
                request("PUT", baseUrl + "/schedule/profile", accessToken, body.toString()))
                .getAsJsonObject();
    }

    public JsonObject renameSchedulePerson(String baseUrl, String accessToken, String person,
                                           String newName) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("new_name", newName);
        String url = baseUrl + "/schedule/people/" + URLEncoder.encode(person, "UTF-8") + "/rename";
        return JsonParser.parseString(request("POST", url, accessToken, body.toString()))
                .getAsJsonObject();
    }

    public JsonObject deleteSchedulePerson(String baseUrl, String accessToken, String person)
            throws IOException {
        String url = baseUrl + "/schedule/people/" + URLEncoder.encode(person, "UTF-8");
        return JsonParser.parseString(request("DELETE", url, accessToken, null)).getAsJsonObject();
    }

    public JsonObject saveScheduleMonth(String baseUrl, String accessToken, String month,
                                        JsonObject payload, int baseRevision) throws IOException {
        JsonObject body = new JsonObject();
        body.add("payload", payload);
        body.addProperty("base_revision", baseRevision);
        String url = baseUrl + "/schedule/months/" + URLEncoder.encode(month, "UTF-8");
        return JsonParser.parseString(request("PUT", url, accessToken, body.toString()))
                .getAsJsonObject();
    }

    public JsonArray listSchedules(String baseUrl, String accessToken) throws IOException {
        return JsonParser.parseString(request("GET", baseUrl + "/data/schedule", accessToken, null))
                .getAsJsonArray();
    }

    public JsonArray listSharedSchedules(String baseUrl, String accessToken) throws IOException {
        return JsonParser.parseString(request("GET", baseUrl + "/schedule/shared", accessToken, null))
                .getAsJsonArray();
    }

    public JsonArray fetchSharedSchedule(String baseUrl, String accessToken, String ownerId,
                                         String month) throws IOException {
        String url = baseUrl + "/schedule/shared/" + URLEncoder.encode(ownerId, "UTF-8");
        if (month != null && !month.isEmpty()) {
            url += "?month=" + URLEncoder.encode(month, "UTF-8");
        }
        return JsonParser.parseString(request("GET", url, accessToken, null)).getAsJsonArray();
    }

    public UserProfile updateMe(String baseUrl, String accessToken, String displayName,
                                String bio, String avatarUrl) throws IOException {
        JsonObject body = new JsonObject();
        if (displayName != null) body.addProperty("display_name", displayName);
        if (bio != null) body.addProperty("bio", bio);
        if (avatarUrl != null) body.addProperty("avatar_url", avatarUrl);
        String response = request("PATCH", baseUrl + "/auth/me", accessToken, body.toString());
        return parseUser(JsonParser.parseString(response).getAsJsonObject());
    }

    public void changePassword(String baseUrl, String accessToken, String currentPassword,
                               String newPassword) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("current_password", currentPassword);
        body.addProperty("new_password", newPassword);
        request("POST", baseUrl + "/auth/password", accessToken, body.toString());
    }

    public void logout(String baseUrl, String refreshToken) throws IOException {
        JsonObject body = new JsonObject();
        if (refreshToken != null) body.addProperty("refresh_token", refreshToken);
        request("POST", baseUrl + "/auth/logout", null, body.toString());
    }

    public void logoutAll(String baseUrl, String accessToken) throws IOException {
        request("POST", baseUrl + "/auth/logout-all", accessToken, null);
    }

    public List<DeviceInfo> listDevices(String baseUrl, String accessToken) throws IOException {
        String response = request("GET", baseUrl + "/devices", accessToken, null);
        List<DeviceInfo> devices = new ArrayList<>();
        JsonArray rows = JsonParser.parseString(response).getAsJsonArray();
        for (JsonElement element : rows) {
            if (!element.isJsonObject()) continue;
            JsonObject row = element.getAsJsonObject();
            DeviceInfo device = new DeviceInfo();
            device.id = string(row, "id");
            device.deviceKey = string(row, "device_key");
            device.name = string(row, "name");
            device.platform = string(row, "platform");
            device.appVersion = string(row, "app_version");
            device.lastSeenAt = string(row, "last_seen_at");
            device.createdAt = string(row, "created_at");
            devices.add(device);
        }
        return devices;
    }

    public void removeDevice(String baseUrl, String accessToken, String deviceId)
            throws IOException {
        request("DELETE", baseUrl + "/devices/" + URLEncoder.encode(deviceId, "UTF-8"),
                accessToken, null);
    }

    public void deleteAccount(String baseUrl, String accessToken, String password,
                              String confirmation) throws IOException {
        JsonObject body = new JsonObject();
        if (password != null) body.addProperty("password", password);
        if (confirmation != null) body.addProperty("confirmation", confirmation);
        request("DELETE", baseUrl + "/auth/me", accessToken, body.toString());
    }

    public String uploadImage(String baseUrl, String accessToken, byte[] data,
                              String fileName, String contentType) throws IOException {
        String boundary = "----Toolbox" + java.util.UUID.randomUUID().toString().replace("-", "");
        String safeName = fileName == null || fileName.isEmpty() ? "cover.jpg" : fileName;
        String safeType = contentType == null || contentType.isEmpty() ? "image/jpeg" : contentType;
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        String head = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"" + safeName + "\"\r\n"
                + "Content-Type: " + safeType + "\r\n\r\n";
        body.write(head.getBytes(StandardCharsets.UTF_8));
        body.write(data);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(baseUrl + "/uploads").openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setDoOutput(true);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "Toolbox-Android/" + BuildConfig.VERSION_NAME);
            connection.setRequestProperty("Authorization", "Bearer " + accessToken);
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            byte[] payload = body.toByteArray();
            connection.setFixedLengthStreamingMode(payload.length);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(payload);
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String response = stream == null ? "" : readAll(stream);
            if (status < 200 || status >= 300) {
                throw new ApiException(status, errorMessage(status, response), response);
            }
            JsonObject root = JsonParser.parseString(response).getAsJsonObject();
            String url = string(root, "url");
            if (url.startsWith("/")) {
                URL base = new URL(baseUrl);
                url = base.getProtocol() + "://" + base.getAuthority() + url;
            }
            return url;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /**
     * Public, unauthenticated changelog. Entries are ordered newest first by
     * the server, so callers can render them without additional sorting.
     */
    public List<ChangelogEntry> fetchChangelog(String baseUrl, int limit) throws IOException {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        String response = request("GET", baseUrl + "/content/changelog?limit=" + safeLimit,
                null, null);
        List<ChangelogEntry> entries = new ArrayList<>();
        try {
            JsonArray root = JsonParser.parseString(response).getAsJsonArray();
            for (JsonElement element : root) {
                if (!element.isJsonObject()) continue;
                JsonObject row = element.getAsJsonObject();
                ChangelogEntry entry = new ChangelogEntry();
                entry.id = string(row, "id");
                entry.version = string(row, "version");
                entry.title = string(row, "title");
                entry.content = string(row, "content");
                entry.publishedAt = string(row, "published_at");
                entries.add(entry);
            }
        } catch (RuntimeException exception) {
            throw new ApiException(500, "无法解析更新日志", response);
        }
        return entries;
    }

    /**
     * Public version check. Relative download URLs are resolved against the
     * API origin so Android can open them with an ACTION_VIEW intent.
     */
    public VersionInfo checkVersion(String baseUrl, int currentCode) throws IOException {
        String response = request("GET",
                baseUrl + "/content/version?current_code=" + Math.max(0, currentCode),
                null, null);
        try {
            JsonObject root = JsonParser.parseString(response).getAsJsonObject();
            VersionInfo info = new VersionInfo();
            info.versionCode = root.has("version_code") && !root.get("version_code").isJsonNull()
                    ? root.get("version_code").getAsInt() : 0;
            info.versionName = string(root, "version_name");
            info.downloadUrl = resolveUrl(baseUrl, string(root, "download_url"));
            info.notes = string(root, "notes");
            info.forceUpdate = root.has("force_update") && root.get("force_update").getAsBoolean();
            info.updateAvailable = root.has("update_available")
                    && root.get("update_available").getAsBoolean();
            return info;
        } catch (RuntimeException exception) {
            throw new ApiException(500, "无法解析版本信息", response);
        }
    }

    public PullResult pull(String baseUrl, String accessToken, long since, int limit,
                           String... modules) throws IOException {
        StringBuilder url = new StringBuilder(baseUrl)
                .append("/sync/pull?since=").append(since)
                .append("&limit=").append(limit);
        if (modules != null) {
            for (String module : modules) {
                if (module != null && !module.isEmpty()) {
                    url.append("&modules=").append(URLEncoder.encode(module, "UTF-8"));
                }
            }
        }
        String response = request("GET", url.toString(), accessToken, null);
        JsonObject root = JsonParser.parseString(response).getAsJsonObject();
        PullResult result = new PullResult();
        result.nextCursor = root.has("next_cursor") ? root.get("next_cursor").getAsLong() : since;
        result.hasMore = root.has("has_more") && root.get("has_more").getAsBoolean();
        JsonArray changes = root.getAsJsonArray("changes");
        if (changes != null) {
            for (JsonElement element : changes) {
                result.changes.add(parseItem(element.getAsJsonObject()));
            }
        }
        return result;
    }

    public void revokeSharedSchedule(String baseUrl, String accessToken, String shareId)
            throws IOException {
        request("DELETE", baseUrl + "/schedule/shares/" + URLEncoder.encode(shareId, "UTF-8"),
                accessToken, null);
    }

    public PushResult push(String baseUrl, String accessToken, String deviceId,
                           String deviceName, String appVersion, List<Change> changes)
            throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("device_id", deviceId);
        if (deviceName != null) body.addProperty("device_name", deviceName);
        body.addProperty("platform", "android");
        if (appVersion != null) body.addProperty("app_version", appVersion);
        JsonArray array = new JsonArray();
        for (Change change : changes) {
            JsonObject row = new JsonObject();
            row.addProperty("module", change.module);
            row.addProperty("client_id", change.clientId);
            row.add("payload", change.payload);
            row.addProperty("deleted", change.deleted);
            row.addProperty("client_updated_at", change.clientUpdatedAt);
            if (change.baseRevision >= 0) row.addProperty("base_revision", change.baseRevision);
            array.add(row);
        }
        body.add("changes", array);

        String response = request("POST", baseUrl + "/sync/push", accessToken, body.toString());
        JsonObject root = JsonParser.parseString(response).getAsJsonObject();
        PushResult result = new PushResult();
        result.applied = root.has("applied") ? root.get("applied").getAsInt() : 0;
        result.conflicts = root.has("conflicts") ? root.get("conflicts").getAsInt() : 0;
        result.cursor = root.has("cursor") ? root.get("cursor").getAsLong() : 0;
        JsonArray rows = root.getAsJsonArray("results");
        if (rows != null) {
            for (JsonElement element : rows) {
                JsonObject row = element.getAsJsonObject();
                PushResultItem item = new PushResultItem();
                item.clientId = string(row, "client_id");
                item.module = string(row, "module");
                item.status = string(row, "status");
                item.errorCode = string(row, "error_code");
                if (row.has("item") && !row.get("item").isJsonNull()) {
                    item.item = parseItem(row.getAsJsonObject("item"));
                }
                result.results.add(item);
            }
        }
        return result;
    }

    private AuthResult parseAuth(String response) throws IOException {
        try {
            JsonObject root = JsonParser.parseString(response).getAsJsonObject();
            AuthResult result = new AuthResult();
            result.accessToken = string(root, "access_token");
            result.refreshToken = string(root, "refresh_token");
            if (root.has("user") && root.get("user").isJsonObject()) {
                result.user = parseUser(root.getAsJsonObject("user"));
                result.email = result.user.email;
            } else {
                result.email = string(root, "email");
            }
            if (result.accessToken.isEmpty()) {
                throw new ApiException(500, "服务器返回了无效的登录信息", response);
            }
            return result;
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ApiException(500, "无法解析服务器响应", response);
        }
    }

    private UserProfile parseUser(JsonObject row) {
        UserProfile user = new UserProfile();
        user.id = string(row, "id");
        user.email = string(row, "email");
        user.displayName = string(row, "display_name");
        user.bio = string(row, "bio");
        user.avatarUrl = string(row, "avatar_url");
        user.role = string(row, "role");
        user.active = !row.has("is_active") || row.get("is_active").getAsBoolean();
        user.lastLoginAt = string(row, "last_login_at");
        user.createdAt = string(row, "created_at");
        if (row.has("features") && row.get("features").isJsonArray()) {
            for (JsonElement feature : row.getAsJsonArray("features")) {
                if (feature.isJsonPrimitive() && "schedule".equals(feature.getAsString())) {
                    user.hasSchedule = true;
                }
                if (feature.isJsonPrimitive()) user.features.add(feature.getAsString());
            }
        }
        user.hasSharedSchedule = row.has("has_shared_schedule")
                && row.get("has_shared_schedule").getAsBoolean();
        return user;
    }

    private RemoteItem parseItem(JsonObject row) {
        RemoteItem item = new RemoteItem();
        item.module = string(row, "module");
        item.clientId = string(row, "client_id");
        if (row.has("payload") && row.get("payload").isJsonObject()) {
            item.payload = row.getAsJsonObject("payload");
        }
        item.deleted = row.has("deleted") && row.get("deleted").getAsBoolean();
        item.clientUpdatedAt = string(row, "client_updated_at");
        item.serverVersion = row.has("server_version") ? row.get("server_version").getAsLong() : 0L;
        return item;
    }

    private String request(String method, String url, String token, String jsonBody)
            throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            setRequestMethod(connection, method);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "Toolbox-Android/" + BuildConfig.VERSION_NAME);
            if (token != null && !token.isEmpty()) {
                connection.setRequestProperty("Authorization", "Bearer " + token);
            }
            if (jsonBody != null) {
                byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(bytes);
                }
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();
            String body = stream == null ? "" : readAll(stream);
            if (status < 200 || status >= 300) {
                throw new ApiException(status, errorMessage(status, body), body);
            }
            return body;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /**
     * HttpURLConnection rejects PATCH on the JVM and on several Android
     * releases. Setting the protected method field is the standard workaround
     * for the small PATCH surface used by the account API.
     */
    private void setRequestMethod(HttpURLConnection connection, String method)
            throws IOException {
        if (!"PATCH".equals(method)) {
            connection.setRequestMethod(method);
            return;
        }
        try {
            Field field = HttpURLConnection.class.getDeclaredField("method");
            field.setAccessible(true);
            field.set(connection, method);
        } catch (ReflectiveOperationException | RuntimeException exception) {
            throw new IOException("当前系统不支持资料更新请求", exception);
        }
    }

    private String errorMessage(int status, String body) {
        String detail = "";
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            JsonElement element = root.get("detail");
            if (element != null && element.isJsonObject()) {
                JsonObject detailObject = element.getAsJsonObject();
                String code = string(detailObject, "code");
                if ("feature_not_granted".equals(code)) detail = "该功能尚未对当前账号开放";
                else if ("schedule_not_shared".equals(code)) detail = "该班表未向当前账号共享";
                else if ("schedule_revision_conflict".equals(code)) detail = "班表已在其他设备更新，请刷新后重试";
                else if ("schedule_person_required".equals(code)) detail = "请选择班表所属人后重试";
                else if ("schedule_person_invalid".equals(code)) detail = "人员名字不合法，请换一个";
                else if ("schedule_person_exists".equals(code)) detail = "已存在同名人员，请换一个名字";
                else if ("schedule_profile_invalid".equals(code)) detail = "姓名或别名配置不合法";
                else if ("schedule_entry_duplicate".equals(code)) detail = "同一天存在重复的班次";
                else if ("upgrade_required".equals(code)) detail = "请升级 Toolbox 到支持班表的版本";
                else detail = string(detailObject, "message");
            } else if (element != null && element.isJsonPrimitive()) {
                detail = element.getAsString();
            } else if (element != null && element.isJsonArray() && element.getAsJsonArray().size() > 0) {
                JsonObject first = element.getAsJsonArray().get(0).getAsJsonObject();
                if (first.has("msg")) detail = first.get("msg").getAsString();
            }
        } catch (RuntimeException ignored) {
        }
        if (!detail.isEmpty()) return detail;
        if (status == 401) return "登录已过期，请重新登录";
        if (status == 403) return "账号没有权限";
        if (status == 429) return "操作过于频繁，请稍后再试";
        if (status >= 500) return "服务器暂时不可用";
        return "请求失败（HTTP " + status + "）";
    }

    private String readAll(InputStream stream) throws IOException {
        try (InputStream input = stream; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            return output.toString(StandardCharsets.UTF_8.name());
        }
    }

    static String resolveUrl(String baseUrl, String value) {
        if (value == null || value.isEmpty()) return "";
        if (value.startsWith("https://") || value.startsWith("http://")) return value;
        try {
            URL base = new URL(baseUrl);
            if (value.startsWith("/")) {
                return base.getProtocol() + "://" + base.getAuthority() + value;
            }
            return base.getProtocol() + "://" + base.getAuthority() + "/" + value;
        } catch (IOException exception) {
            return value;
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
