package Yu.code.toolbox.ui.function.todo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import Yu.code.toolbox.sync.CloudSession;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class TodoManagerCloudSyncTest {
    private Context context;
    private TodoManager manager;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("todo_prefs", Context.MODE_PRIVATE).edit().clear().commit();
        manager = new TodoManager(context);
    }

    @Test
    public void legacyItemsGetStableCloudIdentityAndDirtyFlag() {
        manager.add(context, "Local task");
        manager.ensureSyncMetadata(context);

        TodoItem item = manager.getAll().get(0);
        assertNotNull(item.getSyncId());
        assertFalse(item.getSyncId().isEmpty());
        assertTrue(item.getUpdatedAt() > 0);
        assertTrue(item.isDirty());

        String syncId = item.getSyncId();
        manager.ensureSyncMetadata(context);
        assertEquals(syncId, manager.getAll().get(0).getSyncId());
    }

    @Test
    public void appliedPushClearsDirtyState() {
        manager.add(context, "Push me");
        manager.ensureSyncMetadata(context);
        TodoItem item = manager.getAll().get(0);

        Map<String, Long> sent = new HashMap<>();
        sent.put(item.getSyncId(), item.getUpdatedAt());
        manager.markSynced(sent);

        assertFalse(manager.getAll().get(0).isDirty());
        assertTrue(manager.getDirtyItems().isEmpty());
    }

    @Test
    public void remoteItemIsInsertedAndUpdated() {
        manager.applyRemoteItem(context, "cloud-1", "From cloud", false, 1000L, 0L, 2000L);

        List<TodoItem> list = manager.getAll();
        assertEquals(1, list.size());
        assertEquals("From cloud", list.get(0).getTitle());
        assertEquals("cloud-1", list.get(0).getSyncId());
        assertFalse(list.get(0).isDirty());
        assertEquals(2000L, list.get(0).getUpdatedAt());

        manager.applyRemoteItem(context, "cloud-1", "Renamed in cloud", true, 1000L, 3000L, 4000L);
        assertEquals("Renamed in cloud", manager.getAll().get(0).getTitle());
        assertTrue(manager.getAll().get(0).isDone());
    }

    @Test
    public void newerLocalEditIsNotOverwrittenByOlderRemote() {
        manager.add(context, "Local title");
        manager.ensureSyncMetadata(context);
        TodoItem item = manager.getAll().get(0);
        long localTime = item.getUpdatedAt();
        // Ensure the remote timestamp is definitely older than the local edit.
        manager.applyRemoteItem(context, item.getSyncId(), "Old remote", false, 1L, 0L, localTime - 1000);

        assertEquals("Local title", manager.getAll().get(0).getTitle());
        assertTrue(manager.getAll().get(0).isDirty());
    }

    @Test
    public void localDeleteCreatesTombstoneAndRemoteDeleteRemovesCleanRow() {
        manager.add(context, "Delete me");
        manager.ensureSyncMetadata(context);
        TodoItem item = manager.getAll().get(0);
        manager.deleteItem(context, item.getId());

        assertTrue(manager.getAll().isEmpty());
        assertEquals(1, manager.getTombstones().size());
        assertEquals(item.getSyncId(), manager.getTombstones().get(0).syncId);

        Map<String, Long> sent = new HashMap<>();
        sent.put(item.getSyncId(), manager.getTombstones().get(0).deletedAt);
        manager.clearTombstones(sent);
        assertTrue(manager.getTombstones().isEmpty());
    }

    @Test
    public void remoteDeleteRemovesMatchingLocalRow() {
        manager.applyRemoteItem(context, "cloud-2", "Remote", false, 1L, 0L, 2L);
        assertTrue(manager.applyRemoteDeleted(context, "cloud-2", 3L));
        assertTrue(manager.getAll().isEmpty());
    }

    @Test
    public void sessionNormalizesBaseUrl() {
        assertEquals("https://example.com/api/v1", CloudSession.normalizeBaseUrl("https://example.com"));
        assertEquals("https://example.com/api/v1", CloudSession.normalizeBaseUrl("https://example.com/"));
        assertEquals("https://example.com/custom/api/v1",
                CloudSession.normalizeBaseUrl("https://example.com/custom"));
    }
}
