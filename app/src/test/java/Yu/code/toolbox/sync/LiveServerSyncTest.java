package Yu.code.toolbox.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.content.Context;
import android.graphics.Bitmap;

import com.google.gson.JsonArray;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

import Yu.code.toolbox.ui.function.todo.TodoItem;
import Yu.code.toolbox.ui.function.todo.TodoManager;

/**
 * Optional live-server integration test.
 *
 * <p>Set TOOLBOX_LIVE_BASE_URL, TOOLBOX_LIVE_EMAIL and TOOLBOX_LIVE_PASSWORD
 * before running. Without them the test is skipped so CI stays offline.</p>
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class LiveServerSyncTest {
    private Context context;
    private String baseUrl;
    private String email;
    private String password;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        baseUrl = System.getenv("TOOLBOX_LIVE_BASE_URL");
        email = System.getenv("TOOLBOX_LIVE_EMAIL");
        password = System.getenv("TOOLBOX_LIVE_PASSWORD");
        assumeTrue("live server credentials not configured",
                baseUrl != null && email != null && password != null);
        clearLocalData();
    }

    @Test
    public void firstSyncUploadsLocalDataAndSecondDeviceReceivesIt() throws Exception {
        long suffix = System.currentTimeMillis();
        String todoTitle = "live todo " + suffix;
        String statsName = "live stats " + suffix;
        String recipeName = "live recipe " + suffix;

        TodoManager manager = new TodoManager(context);
        manager.add(context, todoTitle);
        context.getSharedPreferences("statistics_prefs", Context.MODE_PRIVATE).edit()
                .putString("statistics_sets",
                        "[{\"name\":\"" + statsName + "\",\"items\":["
                                + "{\"name\":\"coffee\",\"quantity\":4}]}]")
                .putString("current_set", statsName)
                .commit();
        File cover = new File(context.getFilesDir(), "live-cover.png");
        try (FileOutputStream out = new FileOutputStream(cover)) {
            Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
                    .compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        context.getSharedPreferences("cookbook_prefs", Context.MODE_PRIVATE).edit()
                .putString("cookbooks_list",
                        "[{\"id\":1,\"name\":\"" + recipeName + "\",\"ingredients\":\"egg\","
                                + "\"seasonings\":\"salt\",\"steps\":\"cook\",\"category\":\"主菜\","
                                + "\"imageUri\":\"" + cover.getAbsolutePath().replace("\\", "\\\\") + "\","
                                + "\"favorite\":true,\"useCount\":1}]")
                .commit();

        CloudApiClient api = new CloudApiClient();
        CloudApiClient.AuthResult auth = api.login(baseUrl, email, password, "live-test-device");
        assertFalse(auth.accessToken.isEmpty());
        assertFalse(auth.refreshToken.isEmpty());

        CloudSession session = new CloudSession(context);
        session.saveLogin(baseUrl, email, auth.accessToken, auth.refreshToken);
        CloudSyncEngine.Summary first = new CloudSyncEngine(context).sync();
        assertTrue(first.pushed >= 3);

        JsonArray serverTodos = pullModule(auth.accessToken, "todo");
        assertTrue(serverTodos.toString().contains(todoTitle));
        JsonArray serverStats = pullModule(auth.accessToken, "statistics");
        assertTrue(serverStats.toString().contains(statsName));
        JsonArray serverRecipes = pullModule(auth.accessToken, "cookbook");
        assertTrue(serverRecipes.toString().contains(recipeName));
        assertTrue(serverRecipes.toString().contains("/api/v1/uploads/"));

        // Simulate a fresh device for the same account.
        clearLocalData();
        CloudSession secondSession = new CloudSession(context);
        secondSession.saveLogin(baseUrl, email, auth.accessToken, auth.refreshToken);
        new CloudSyncEngine(context).sync();

        List<TodoItem> todos = new TodoManager(context).getAll();
        assertTrue(todos.stream().anyMatch(item -> todoTitle.equals(item.getTitle())));
        String stats = context.getSharedPreferences("statistics_prefs", Context.MODE_PRIVATE)
                .getString("statistics_sets", "[]");
        assertTrue(stats.contains(statsName));
        String recipes = context.getSharedPreferences("cookbook_prefs", Context.MODE_PRIVATE)
                .getString("cookbooks_list", "[]");
        assertTrue(recipes.contains(recipeName));
        assertTrue(new CloudSession(context).getCursor() > 0);
    }

    private JsonArray pullModule(String token, String module) throws Exception {
        CloudApiClient.PullResult result = new CloudApiClient().pull(
                baseUrl, token, 0, 1000, module);
        com.google.gson.JsonArray out = new com.google.gson.JsonArray();
        // Convert DTOs back to JSON for a simple containment assertion.
        com.google.gson.Gson gson = new com.google.gson.Gson();
        for (CloudApiClient.RemoteItem item : result.changes) {
            out.add(gson.toJsonTree(item));
        }
        return out;
    }

    private void clearLocalData() {
        context.getSharedPreferences("todo_prefs", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("statistics_prefs", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("statistics_sync", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("cookbook_prefs", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("cookbook_sync", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("cloud_session", Context.MODE_PRIVATE).edit().clear().commit();
    }
}
