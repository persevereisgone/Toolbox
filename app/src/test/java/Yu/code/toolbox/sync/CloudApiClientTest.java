package Yu.code.toolbox.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class CloudApiClientTest {
    private FakeServer server;
    private String baseUrl;

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        baseUrl = "http://127.0.0.1:" + server.port() + "/api/v1";
    }

    @After
    public void tearDown() throws Exception {
        server.close();
    }

    @Test
    public void loginPullAndPush() throws Exception {
        CloudApiClient client = new CloudApiClient();
        CloudApiClient.AuthResult auth = client.login(
                baseUrl, "user@example.com", "password", "Test Phone");
        assertEquals("access-1", auth.accessToken);
        assertEquals("refresh-1", auth.refreshToken);
        assertEquals("user@example.com", auth.email);

        FakeServer.Recorded login = server.requests().get(0);
        assertEquals("/api/v1/auth/login", login.path);
        assertTrue(login.body.contains("\"client\":\"android\""));

        CloudApiClient.PullResult pull = client.pull(baseUrl, auth.accessToken, 0, 100, "todo");
        assertEquals(1, pull.changes.size());
        assertEquals("todo-1", pull.changes.get(0).clientId);
        assertEquals("buy milk", pull.changes.get(0).payload.get("title").getAsString());
        assertEquals(7, pull.nextCursor);
        assertFalse(pull.hasMore);
        assertEquals("Bearer access-1", server.requests().get(1).headers.get("authorization"));

        JsonObject payload = new JsonObject();
        payload.addProperty("title", "buy milk");
        List<CloudApiClient.Change> changes = new ArrayList<>();
        changes.add(new CloudApiClient.Change(
                "todo", "todo-1", payload, false, "2026-11-01T00:00:00Z"));
        CloudApiClient.PushResult push = client.push(
                baseUrl, auth.accessToken, "device-1", "Test Phone", "1.3.1", changes);
        assertEquals(1, push.applied);
        assertEquals(1, push.results.size());
        assertTrue(push.results.get(0).item != null);
        assertEquals(8, push.results.get(0).item.serverVersion);
        assertTrue(server.requests().get(2).body.contains("\"client_id\":\"todo-1\""));
    }

    @Test
    public void uploadImageSendsMultipartAndResolvesRelativeUrl() throws Exception {
        CloudApiClient client = new CloudApiClient();
        String url = client.uploadImage(
                baseUrl, "access-1", "fake-image".getBytes(StandardCharsets.UTF_8),
                "cover.png", "image/png");
        assertEquals("http://127.0.0.1:" + server.port() + "/api/v1/uploads/upload-1", url);
        FakeServer.Recorded request = server.requests().get(0);
        assertEquals("/api/v1/uploads", request.path);
        assertTrue(request.headers.get("content-type").startsWith("multipart/form-data; boundary="));
        assertTrue(request.body.contains("name=\"file\"; filename=\"cover.png\""));
        assertTrue(request.body.contains("fake-image"));
    }

    @Test
    public void fetchChangelogAndVersionResolveDownloadUrl() throws Exception {
        CloudApiClient client = new CloudApiClient();
        List<CloudApiClient.ChangelogEntry> entries = client.fetchChangelog(baseUrl, 50);
        assertEquals(2, entries.size());
        assertEquals("v1.3.2", entries.get(0).version);
        assertEquals("v1.3.2 更新", entries.get(0).title);
        assertTrue(entries.get(0).content.contains("新增"));

        CloudApiClient.VersionInfo version = client.checkVersion(baseUrl, 123);
        assertEquals(124, version.versionCode);
        assertEquals("1.3.2", version.versionName);
        assertEquals("http://127.0.0.1:" + server.port() + "/downloads/toolbox-latest.apk",
                version.downloadUrl);
        assertTrue(version.forceUpdate);
        assertTrue(version.updateAvailable);

        assertEquals("/api/v1/content/changelog?limit=50",
                server.requests().get(0).path);
        assertEquals("/api/v1/content/version?current_code=123",
                server.requests().get(1).path);
    }

    @Test
    public void accountEndpointsParseProfileAndDevices() throws Exception {
        CloudApiClient client = new CloudApiClient();
        CloudApiClient.AuthResult registered = client.register(
                baseUrl, "user@example.com", "password", "User One", "device-1", "Test Phone");
        assertEquals("access-1", registered.accessToken);
        assertEquals("user-1", registered.user.id);
        assertEquals("User One", registered.user.displayName);
        assertEquals("user", registered.user.role);

        CloudApiClient.UserProfile me = client.fetchMe(baseUrl, "access-1");
        assertEquals("user@example.com", me.email);

        CloudApiClient.UserProfile updated = client.updateMe(
                baseUrl, "access-1", "New Name", "bio", null);
        assertEquals("New Name", updated.displayName);
        assertEquals("bio", updated.bio);

        List<CloudApiClient.DeviceInfo> devices = client.listDevices(baseUrl, "access-1");
        assertEquals(1, devices.size());
        assertEquals("device-1", devices.get(0).id);
        assertEquals("Test Phone", devices.get(0).name);

        client.removeDevice(baseUrl, "access-1", "device-1");
        client.changePassword(baseUrl, "access-1", "old", "new");
        client.logout(baseUrl, "refresh-1");
        client.logoutAll(baseUrl, "access-1");
        client.deleteAccount(baseUrl, "access-1", "password", "user@example.com");

        List<FakeServer.Recorded> requests = server.requests();
        assertEquals("/api/v1/auth/register", requests.get(0).path);
        assertTrue(requests.get(0).body.contains("device_id"));
        assertEquals("/api/v1/auth/me", requests.get(1).path);
        assertEquals("PATCH", requests.get(2).method);
        assertEquals("/api/v1/devices", requests.get(3).path);
        assertEquals("/api/v1/devices/device-1", requests.get(4).path);
        assertEquals("/api/v1/auth/password", requests.get(5).path);
        assertEquals("/api/v1/auth/logout", requests.get(6).path);
        assertEquals("/api/v1/auth/logout-all", requests.get(7).path);
        assertEquals("DELETE", requests.get(8).method);
        assertEquals("/api/v1/auth/me", requests.get(8).path);
    }

    @Test
    public void unauthorizedResponseCarriesStatus() throws Exception {
        CloudApiClient client = new CloudApiClient();
        try {
            client.pull(baseUrl, "wrong-token", 0, 100, "todo");
        } catch (CloudApiClient.ApiException exception) {
            assertEquals(401, exception.statusCode);
            assertEquals("登录已过期", exception.getMessage());
            return;
        }
        throw new AssertionError("expected an ApiException");
    }

    /** Tiny blocking HTTP/1.1 server for the three routes used by the tests. */
    private static final class FakeServer {
        static final class Recorded {
            String method;
            String path;
            final Map<String, String> headers = new HashMap<>();
            String body = "";
        }

        private final ServerSocket socket;
        private final List<Recorded> requests = Collections.synchronizedList(new ArrayList<>());
        private final Thread thread;
        private volatile boolean running = true;

        FakeServer() throws IOException {
            socket = new ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"));
            thread = new Thread(this::acceptLoop, "fake-http");
            thread.setDaemon(true);
            thread.start();
        }

        int port() {
            return socket.getLocalPort();
        }

        List<Recorded> requests() {
            return requests;
        }

        void close() throws IOException {
            running = false;
            socket.close();
        }

        private void acceptLoop() {
            while (running) {
                try (Socket client = socket.accept()) {
                    handle(client);
                } catch (IOException ignored) {
                    if (!running) return;
                }
            }
        }

        private void handle(Socket socket) throws IOException {
            InputStream input = new BufferedInputStream(socket.getInputStream());
            String requestLine = readLine(input);
            if (requestLine == null || requestLine.isEmpty()) return;
            Recorded recorded = new Recorded();
            String[] parts = requestLine.split(" ");
            recorded.method = parts[0];
            recorded.path = parts.length > 1 ? parts[1] : "/";
            String line;
            int contentLength = 0;
            while ((line = readLine(input)) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    String key = line.substring(0, colon).trim().toLowerCase(Locale.US);
                    String value = line.substring(colon + 1).trim();
                    recorded.headers.put(key, value);
                    if ("content-length".equals(key)) contentLength = Integer.parseInt(value);
                }
            }
            if (contentLength > 0) {
                byte[] body = new byte[contentLength];
                int offset = 0;
                while (offset < body.length) {
                    int read = input.read(body, offset, body.length - offset);
                    if (read < 0) break;
                    offset += read;
                }
                recorded.body = new String(body, 0, offset, StandardCharsets.UTF_8);
            }
            requests.add(recorded);
            respond(socket, recorded);
        }

        private void respond(Socket socket, Recorded request) throws IOException {
            int status;
            String body;
            String path = request.path;
            if (path.startsWith("/api/v1/auth/register")) {
                status = 201;
                body = "{\"access_token\":\"access-1\",\"refresh_token\":\"refresh-1\","
                        + "\"user\":{\"id\":\"user-1\",\"email\":\"user@example.com\","
                        + "\"display_name\":\"User One\",\"role\":\"user\",\"is_active\":true}}";
            } else if (path.startsWith("/api/v1/auth/me")) {
                if ("DELETE".equals(request.method)) {
                    status = 204;
                    body = "";
                } else {
                    status = 200;
                    String name = "PATCH".equals(request.method) ? "New Name" : "User One";
                    String bio = "PATCH".equals(request.method) ? "bio" : "";
                    body = "{\"id\":\"user-1\",\"email\":\"user@example.com\","
                            + "\"display_name\":\"" + name + "\",\"bio\":\"" + bio + "\","
                            + "\"role\":\"user\",\"is_active\":true}";
                }
            } else if (path.startsWith("/api/v1/devices/")) {
                status = 204;
                body = "";
            } else if (path.startsWith("/api/v1/devices")) {
                status = 200;
                body = "[{\"id\":\"device-1\",\"device_key\":\"device-1\","
                        + "\"name\":\"Test Phone\",\"platform\":\"android\","
                        + "\"app_version\":\"1.3.1\","
                        + "\"last_seen_at\":\"2026-11-11T00:00:00Z\","
                        + "\"created_at\":\"2026-11-01T00:00:00Z\"}]";
            } else if (path.startsWith("/api/v1/auth/logout")
                    || path.startsWith("/api/v1/auth/password")) {
                status = 204;
                body = "";
            } else if (path.startsWith("/api/v1/content/changelog")) {
                status = 200;
                body = "[{\"id\":\"c1\",\"version\":\"v1.3.2\","
                        + "\"title\":\"v1.3.2 更新\",\"content\":\"新增内容\","
                        + "\"published_at\":\"2026-11-11T00:00:00Z\"},"
                        + "{\"id\":\"c2\",\"version\":\"v1.3.1\","
                        + "\"title\":\"v1.3.1 更新\",\"content\":\"旧内容\","
                        + "\"published_at\":\"2026-11-01T00:00:00Z\"}]";
            } else if (path.startsWith("/api/v1/content/version")) {
                status = 200;
                body = "{\"version_code\":124,\"version_name\":\"1.3.2\","
                        + "\"download_url\":\"/downloads/toolbox-latest.apk\","
                        + "\"notes\":\"新版本\",\"force_update\":true,"
                        + "\"update_available\":true}";
            } else if (path.startsWith("/api/v1/auth/login")) {
                status = 200;
                body = "{\"access_token\":\"access-1\",\"refresh_token\":\"refresh-1\","
                        + "\"user\":{\"email\":\"user@example.com\"}}";
            } else if (path.startsWith("/api/v1/sync/pull")) {
                String auth = request.headers.get("authorization");
                if (!"Bearer access-1".equals(auth)) {
                    status = 401;
                    body = "{\"detail\":\"登录已过期\"}";
                } else {
                    status = 200;
                    body = "{\"changes\":[{\"module\":\"todo\",\"client_id\":\"todo-1\","
                            + "\"payload\":{\"title\":\"buy milk\",\"done\":false},"
                            + "\"deleted\":false,\"client_updated_at\":\"2026-11-01T00:00:00Z\","
                            + "\"server_version\":7}],\"next_cursor\":7,\"has_more\":false}";
                }
            } else if (path.startsWith("/api/v1/sync/push")) {
                status = 200;
                body = "{\"applied\":1,\"conflicts\":0,\"cursor\":8,\"results\":["
                        + "{\"client_id\":\"todo-1\",\"module\":\"todo\",\"status\":\"applied\","
                        + "\"item\":{\"module\":\"todo\",\"client_id\":\"todo-1\",\"payload\":{},"
                        + "\"deleted\":false,\"client_updated_at\":\"2026-11-01T00:00:00Z\","
                        + "\"server_version\":8}}]}";
            } else if (path.startsWith("/api/v1/uploads")) {
                status = 200;
                body = "{\"url\":\"/api/v1/uploads/upload-1\"}";
            } else {
                status = 404;
                body = "{\"detail\":\"not found\"}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            String response = "HTTP/1.1 " + status + " Test\r\n"
                    + "Content-Type: application/json\r\n"
                    + "Content-Length: " + bytes.length + "\r\n"
                    + "Connection: close\r\n\r\n";
            OutputStream output = socket.getOutputStream();
            output.write(response.getBytes(StandardCharsets.US_ASCII));
            output.write(bytes);
            output.flush();
        }

        private static String readLine(InputStream input) throws IOException {
            ByteArrayOutputStream line = new ByteArrayOutputStream();
            int value;
            while ((value = input.read()) != -1) {
                if (value == '\n') break;
                if (value != '\r') line.write(value);
            }
            if (value == -1 && line.size() == 0) return null;
            return line.toString(StandardCharsets.UTF_8.name());
        }
    }
}
