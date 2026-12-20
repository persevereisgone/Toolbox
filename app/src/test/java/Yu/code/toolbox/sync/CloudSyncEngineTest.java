package Yu.code.toolbox.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import Yu.code.toolbox.ui.function.todo.TodoItem;
import Yu.code.toolbox.ui.function.todo.TodoManager;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class CloudSyncEngineTest {
    private FakeServer server;
    private Context context;

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("todo_prefs", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("statistics_prefs", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("statistics_sync", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("cloud_session", Context.MODE_PRIVATE).edit().clear().commit();
        CloudSession session = new CloudSession(context);
        session.saveLogin(server.baseUrl(), "user@example.com", "access-1", "refresh-1");
    }

    @After
    public void tearDown() throws Exception {
        server.close();
    }

    @Test
    public void syncPushesLocalAndAppliesRemote() throws Exception {
        TodoManager manager = new TodoManager(context);
        manager.add(context, "Local task");
        context.getSharedPreferences("statistics_prefs", Context.MODE_PRIVATE).edit()
                .putString("statistics_sets",
                        "[{\"name\":\"Local stats\",\"items\":["
                                + "{\"name\":\"Local item\",\"quantity\":2}]}]")
                .putString("current_set", "Local stats")
                .commit();
        context.getSharedPreferences("cookbook_prefs", Context.MODE_PRIVATE).edit()
                .putString("cookbooks_list",
                        "[{\"id\":1,\"name\":\"Local recipe\",\"ingredients\":\"egg\","
                                + "\"seasonings\":\"salt\",\"steps\":\"cook\","
                                + "\"category\":\"主菜\",\"favorite\":false,\"useCount\":0}]")
                .commit();

        CloudSyncEngine.Summary summary = new CloudSyncEngine(context).sync();

        List<TodoItem> items = manager.getAll();
        assertEquals(2, items.size());
        assertTrue(items.stream().anyMatch(item -> "Local task".equals(item.getTitle())));
        assertTrue(items.stream().anyMatch(item -> "Remote task".equals(item.getTitle())));
        assertTrue(items.stream().allMatch(item -> !item.isDirty()));
        assertEquals(5L, new CloudSession(context).getCursor());
        assertTrue(new CloudSession(context).getLastSyncAt() > 0);
        assertEquals(3, summary.pushed);
        assertEquals(3, summary.pulled);
        assertFalse(server.pushBodies.isEmpty());
        assertTrue(server.pushBodies.get(0).contains("\"client_id\""));
        assertTrue(server.pushBodies.get(0).contains("\"module\":\"statistics\""));
        assertTrue(server.pushBodies.get(0).contains("\"module\":\"cookbook\""));

        String statistics = context.getSharedPreferences("statistics_prefs", Context.MODE_PRIVATE)
                .getString("statistics_sets", "[]");
        assertTrue(statistics.contains("Remote stats"));
        assertTrue(statistics.contains("Remote item"));
        assertTrue(statistics.contains("Local stats"));
        String cookbooks = context.getSharedPreferences("cookbook_prefs", Context.MODE_PRIVATE)
                .getString("cookbooks_list", "[]");
        assertTrue(cookbooks.contains("Remote recipe"));
        assertTrue(cookbooks.contains("Local recipe"));
    }

    private static final class FakeServer {
        private final ServerSocket socket;
        private final Thread thread;
        private final java.util.List<String> pushBodies =
                java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        private volatile boolean running = true;

        FakeServer() throws IOException {
            socket = new ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"));
            thread = new Thread(this::loop, "sync-fake-http");
            thread.setDaemon(true);
            thread.start();
        }

        String baseUrl() {
            return "http://127.0.0.1:" + socket.getLocalPort() + "/api/v1";
        }

        void close() throws IOException {
            running = false;
            socket.close();
        }

        /** 按请求里的每条 change 回显 applied + item，模拟服务端确认（引擎只认带 item 的结果）。 */
        private String buildPushResponse(String body) {
            JsonObject response = new JsonObject();
            JsonArray results = new JsonArray();
            int applied = 0;
            if (body != null && !body.isEmpty()) {
                JsonArray changes = JsonParser.parseString(body).getAsJsonObject()
                        .getAsJsonArray("changes");
                if (changes != null) {
                    for (JsonElement element : changes) {
                        JsonObject change = element.getAsJsonObject();
                        String module = change.get("module").getAsString();
                        String clientId = change.get("client_id").getAsString();
                        JsonObject row = new JsonObject();
                        row.addProperty("module", module);
                        row.addProperty("client_id", clientId);
                        row.addProperty("status", "applied");
                        JsonObject item = new JsonObject();
                        item.addProperty("module", module);
                        item.addProperty("client_id", clientId);
                        item.add("payload", change.has("payload")
                                ? change.get("payload") : new JsonObject());
                        item.addProperty("deleted", change.has("deleted")
                                && change.get("deleted").getAsBoolean());
                        item.addProperty("client_updated_at", change.has("client_updated_at")
                                ? change.get("client_updated_at").getAsString() : "");
                        item.addProperty("server_version", 3);
                        row.add("item", item);
                        results.add(row);
                        applied++;
                    }
                }
            }
            response.addProperty("applied", applied);
            response.addProperty("conflicts", 0);
            response.addProperty("cursor", 3);
            response.add("results", results);
            return response.toString();
        }

        private void loop() {
            while (running) {
                try (Socket client = socket.accept()) {
                    handle(client);
                } catch (IOException ignored) {
                    if (!running) return;
                }
            }
        }

        private void handle(Socket client) throws IOException {
            InputStream input = new BufferedInputStream(client.getInputStream());
            String line = readLine(input);
            if (line == null) return;
            String path = line.split(" ").length > 1 ? line.split(" ")[1] : "/";
            int length = 0;
            while ((line = readLine(input)) != null && !line.isEmpty()) {
                if (line.toLowerCase().startsWith("content-length:")) {
                    length = Integer.parseInt(line.substring(15).trim());
                }
            }
            String pushBody = null;
            if (length > 0) {
                byte[] body = new byte[length];
                int offset = 0;
                while (offset < length) {
                    int read = input.read(body, offset, length - offset);
                    if (read < 0) break;
                    offset += read;
                }
                if (path.contains("/sync/push")) {
                    pushBody = new String(body, 0, offset, StandardCharsets.UTF_8);
                    pushBodies.add(pushBody);
                }
            }

            String responseBody;
            if (path.contains("/sync/push")) {
                responseBody = buildPushResponse(pushBody);
            } else if (path.contains("/sync/pull")) {
                responseBody = "{\"changes\":[{\"module\":\"todo\",\"client_id\":\"remote-1\","
                        + "\"payload\":{\"title\":\"Remote task\",\"done\":false,"
                        + "\"createdAt\":1000,\"doneAt\":0},"
                        + "\"deleted\":false,\"client_updated_at\":\"2026-11-01T00:00:00Z\","
                        + "\"server_version\":2},"
                        + "{\"module\":\"statistics\",\"client_id\":\"stats-remote\","
                        + "\"payload\":{\"name\":\"Remote stats\",\"items\":["
                        + "{\"name\":\"Remote item\",\"quantity\":3}]},"
                        + "\"deleted\":false,\"client_updated_at\":\"2026-11-01T00:00:00Z\","
                        + "\"server_version\":3},"
                        + "{\"module\":\"cookbook\",\"client_id\":\"recipe-remote\","
                        + "\"payload\":{\"name\":\"Remote recipe\",\"ingredients\":\"rice\","
                        + "\"seasonings\":\"salt\",\"steps\":\"cook\",\"category\":\"主菜\","
                        + "\"favorite\":false,\"useCount\":0},"
                        + "\"deleted\":false,\"client_updated_at\":\"2026-11-01T00:00:00Z\","
                        + "\"server_version\":4}],\"next_cursor\":5,\"has_more\":false}";
            } else {
                responseBody = "{\"detail\":\"not found\"}";
            }
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            String headers = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
                    + "Content-Length: " + bytes.length + "\r\nConnection: close\r\n\r\n";
            OutputStream output = client.getOutputStream();
            output.write(headers.getBytes(StandardCharsets.US_ASCII));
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
