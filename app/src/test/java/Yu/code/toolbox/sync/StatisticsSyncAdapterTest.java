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
public class StatisticsSyncAdapterTest {
    private Context context;
    private StatisticsSyncAdapter adapter;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("statistics_prefs", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("statistics_sync", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("statistics_prefs", Context.MODE_PRIVATE).edit()
                .putString("statistics_sets",
                        "[{\"name\":\"厨房\",\"items\":[{\"name\":\"咖啡豆\",\"quantity\":2}]},"
                                + "{\"name\":\"药品\",\"items\":[{\"name\":\"创可贴\",\"quantity\":5}]}]")
                .putString("current_set", "厨房")
                .commit();
        adapter = new StatisticsSyncAdapter(context);
    }

    @Test
    public void prepareAndCollectAssignsStableIds() {
        adapter.prepare();
        JsonArray sets = readSets();
        assertEquals(2, sets.size());
        String firstId = sets.get(0).getAsJsonObject().get("syncId").getAsString();
        assertNotNull(firstId);
        assertFalse(firstId.isEmpty());

        StatisticsSyncAdapter.Pending pending = adapter.collectChanges();
        assertEquals(2, pending.changes.size());
        for (CloudApiClient.Change change : pending.changes) {
            assertEquals("statistics", change.module);
            assertFalse(change.deleted);
            assertTrue(change.payload.has("items"));
        }

        adapter.markSynced(pending.sentVersions);
        StatisticsSyncAdapter.Pending after = adapter.collectChanges();
        assertTrue(after.changes.isEmpty());

        // Re-preparing must not change the stable id.
        adapter.prepare();
        assertEquals(firstId, readSets().get(0).getAsJsonObject().get("syncId").getAsString());
    }

    @Test
    public void remoteItemAndDeletionAreApplied() {
        adapter.prepare();
        CloudApiClient.RemoteItem item = new CloudApiClient.RemoteItem();
        item.module = "statistics";
        item.clientId = "remote-group";
        item.clientUpdatedAt = "2026-11-01T00:00:00Z";
        item.payload = JsonParser.parseString(
                "{\"name\":\"远程组\",\"items\":[{\"name\":\"洗衣液\",\"quantity\":1}]}")
                .getAsJsonObject();
        adapter.applyRemoteItem(item);

        JsonArray sets = readSets();
        assertEquals(3, sets.size());
        boolean found = false;
        for (int i = 0; i < sets.size(); i++) {
            JsonObject set = sets.get(i).getAsJsonObject();
            if ("remote-group".equals(set.get("syncId").getAsString())) {
                found = true;
                assertEquals("远程组", set.get("name").getAsString());
                assertFalse(set.get("dirty").getAsBoolean());
            }
        }
        assertTrue(found);

        adapter.applyRemoteDeleted("remote-group", System.currentTimeMillis());
        assertEquals(2, readSets().size());
    }

    @Test
    public void localDeletionIsDetectedFromKnownIds() {
        adapter.prepare();
        StatisticsSyncAdapter.Pending first = adapter.collectChanges();
        adapter.markSynced(first.sentVersions);

        JsonArray sets = readSets();
        String removedId = sets.get(1).getAsJsonObject().get("syncId").getAsString();
        sets.remove(1);
        context.getSharedPreferences("statistics_prefs", Context.MODE_PRIVATE).edit()
                .putString("statistics_sets", sets.toString())
                .apply();

        StatisticsSyncAdapter.Pending second = adapter.collectChanges();
        boolean foundDelete = false;
        for (CloudApiClient.Change change : second.changes) {
            if (change.deleted && removedId.equals(change.clientId)) foundDelete = true;
        }
        assertTrue(foundDelete);
    }

    private JsonArray readSets() {
        String json = context.getSharedPreferences("statistics_prefs", Context.MODE_PRIVATE)
                .getString("statistics_sets", "[]");
        return JsonParser.parseString(json).getAsJsonArray();
    }
}
