package Yu.code.toolbox.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class RecipeSyncAdapterTest {
    private Context context;
    private RecipeSyncAdapter adapter;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("cookbook_prefs", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("cookbook_sync", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("cookbook_prefs", Context.MODE_PRIVATE).edit()
                .putString("cookbooks_list",
                        "[{\"id\":1,\"name\":\"番茄炒蛋\",\"ingredients\":\"番茄,鸡蛋\","
                                + "\"seasonings\":\"盐\",\"steps\":\"炒\",\"category\":\"主菜\","
                                + "\"imageUri\":\"content://local/cover\",\"favorite\":true,\"useCount\":2}]")
                .putString("menu_items_list",
                        "[{\"id\":1,\"name\":\"番茄炒蛋\",\"ingredients\":\"番茄,鸡蛋\","
                                + "\"seasonings\":\"盐\",\"steps\":\"炒\",\"category\":\"主菜\","
                                + "\"imageUri\":\"content://local/cover\",\"favorite\":true,\"useCount\":2}]")
                .commit();
        adapter = new RecipeSyncAdapter(context);
    }

    @Test
    public void prepareAndCollectMapsPayloadWithoutLocalImage() {
        adapter.prepare();
        JsonArray list = readCookbooks();
        String syncId = list.get(0).getAsJsonObject().get("syncId").getAsString();
        assertNotNull(syncId);
        assertFalse(syncId.isEmpty());

        RecipeSyncAdapter.Pending pending = adapter.collectChanges();
        assertEquals(1, pending.changes.size());
        CloudApiClient.Change change = pending.changes.get(0);
        assertEquals("cookbook", change.module);
        assertEquals("番茄炒蛋", change.payload.get("name").getAsString());
        assertFalse(change.payload.has("imageUrl"));

        adapter.markSynced(pending.sentVersions);
        assertTrue(adapter.collectChanges().changes.isEmpty());
    }

    @Test
    public void localCoverIsUploadedAndMenuUpdated() {
        adapter.prepare();
        adapter.uploadLocalCovers(localUri -> "https://cdn.example.com/cover.webp");

        assertEquals("https://cdn.example.com/cover.webp",
                readCookbooks().get(0).getAsJsonObject().get("imageUri").getAsString());
        assertEquals("https://cdn.example.com/cover.webp",
                readMenu().get(0).getAsJsonObject().get("imageUri").getAsString());
        assertTrue(readCookbooks().get(0).getAsJsonObject().get("dirty").getAsBoolean());

        RecipeSyncAdapter.Pending pending = adapter.collectChanges();
        assertEquals("https://cdn.example.com/cover.webp",
                pending.changes.get(0).payload.get("imageUrl").getAsString());
    }

    @Test
    public void remoteRecipeUpdatesCoverAndMenu() {
        adapter.prepare();
        CloudApiClient.RemoteItem remote = new CloudApiClient.RemoteItem();
        remote.module = "cookbook";
        remote.clientId = readCookbooks().get(0).getAsJsonObject().get("syncId").getAsString();
        remote.clientUpdatedAt = "2030-01-01T00:00:00Z";
        remote.payload = JsonParser.parseString(
                "{\"name\":\"番茄炒蛋（云端）\",\"ingredients\":\"番茄,鸡蛋\","
                        + "\"seasonings\":\"盐,糖\",\"steps\":\"炒\",\"category\":\"主菜\","
                        + "\"imageUrl\":\"https://example.com/cover.webp\","
                        + "\"favorite\":false,\"useCount\":3}")
                .getAsJsonObject();
        adapter.applyRemoteItem(remote);

        JsonObject recipe = readCookbooks().get(0).getAsJsonObject();
        assertEquals("番茄炒蛋（云端）", recipe.get("name").getAsString());
        assertEquals("https://example.com/cover.webp", recipe.get("imageUri").getAsString());
        JsonObject menu = readMenu().get(0).getAsJsonObject();
        assertEquals("番茄炒蛋（云端）", menu.get("name").getAsString());
    }

    @Test
    public void localDeletionProducesTombstone() {
        adapter.prepare();
        RecipeSyncAdapter.Pending first = adapter.collectChanges();
        adapter.markSynced(first.sentVersions);
        String removed = readCookbooks().get(0).getAsJsonObject().get("syncId").getAsString();

        JsonArray empty = new JsonArray();
        context.getSharedPreferences("cookbook_prefs", Context.MODE_PRIVATE).edit()
                .putString("cookbooks_list", empty.toString())
                .apply();

        RecipeSyncAdapter.Pending second = adapter.collectChanges();
        boolean found = false;
        for (CloudApiClient.Change change : second.changes) {
            if (change.deleted && removed.equals(change.clientId)) found = true;
        }
        assertTrue(found);
    }

    @Test
    public void remoteDeletionRemovesRecipeAndMenuEntry() {
        adapter.prepare();
        String syncId = readCookbooks().get(0).getAsJsonObject().get("syncId").getAsString();
        adapter.applyRemoteDeleted(syncId, System.currentTimeMillis());
        assertTrue(readCookbooks().isEmpty());
        assertTrue(readMenu().isEmpty());
    }

    private JsonArray readCookbooks() {
        return JsonParser.parseString(context.getSharedPreferences("cookbook_prefs", Context.MODE_PRIVATE)
                .getString("cookbooks_list", "[]")).getAsJsonArray();
    }

    private JsonArray readMenu() {
        return JsonParser.parseString(context.getSharedPreferences("cookbook_prefs", Context.MODE_PRIVATE)
                .getString("menu_items_list", "[]")).getAsJsonArray();
    }
}
