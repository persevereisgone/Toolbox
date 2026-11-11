package Yu.code.toolbox.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SyncPolicyStoreTest {
    private Context context;
    private SyncPolicyStore policies;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        for (String name : new String[]{
                "account_prefs", "todo_prefs", "cookbook_prefs", "cookbook_sync",
                "statistics_prefs", "statistics_sync", "cloud_session"}) {
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit();
        }
        policies = new SyncPolicyStore(context);
    }

    @Test
    public void askOnlyWhenLocalDataOrOwnerChanges() {
        assertFalse(policies.shouldAsk("user-1"));

        context.getSharedPreferences("todo_prefs", Context.MODE_PRIVATE)
                .edit().putString("todos", "[{\"title\":\"buy milk\"}]").commit();
        assertTrue(policies.shouldAsk("user-1"));

        policies.apply("user-1", SyncPolicyStore.POLICY_CLOUD);
        assertFalse(policies.shouldAsk("user-1"));
        assertEquals("user-1", policies.getOwnerId());
        assertEquals(SyncPolicyStore.POLICY_CLOUD, policies.getPolicy());

        assertTrue(policies.shouldAsk("user-2"));

        policies.setPolicy(SyncPolicyStore.POLICY_ASK);
        assertTrue(policies.shouldAsk("user-1"));
    }

    @Test
    public void cloudPolicyRestoresLocalDataWhenTheFirstSyncFails() {
        seedLocalData();
        context.getSharedPreferences("account_prefs", Context.MODE_PRIVATE)
                .edit()
                .putString("data_owner_id", "old-user")
                .putString("sync_policy", SyncPolicyStore.POLICY_MERGE)
                .commit();

        policies.apply("new-user", SyncPolicyStore.POLICY_CLOUD);

        assertTrue(policies.hasPendingCloudSnapshot());
        assertFalse(context.getSharedPreferences("todo_prefs", Context.MODE_PRIVATE)
                .contains("todos"));
        assertEquals("new-user", policies.getOwnerId());

        String previousOwner = policies.restorePendingCloudSnapshot();

        assertEquals("old-user", previousOwner);
        assertFalse(policies.hasPendingCloudSnapshot());
        assertEquals("old-user", policies.getOwnerId());
        assertEquals(SyncPolicyStore.POLICY_MERGE, policies.getPolicy());
        assertEquals("[{\"title\":\"buy milk\"}]",
                context.getSharedPreferences("todo_prefs", Context.MODE_PRIVATE)
                        .getString("todos", ""));
        assertEquals(4, context.getSharedPreferences("todo_prefs", Context.MODE_PRIVATE)
                .getInt("next_id", 0));
        assertEquals("[{\"name\":\"soup\"}]",
                context.getSharedPreferences("cookbook_prefs", Context.MODE_PRIVATE)
                        .getString("cookbooks_list", ""));
        assertEquals("home",
                context.getSharedPreferences("statistics_prefs", Context.MODE_PRIVATE)
                        .getString("current_set", ""));
        assertEquals("[\"old\"]",
                context.getSharedPreferences("cookbook_sync", Context.MODE_PRIVATE)
                        .getString("known_ids", ""));
        assertEquals("[\"old\"]",
                context.getSharedPreferences("statistics_sync", Context.MODE_PRIVATE)
                        .getString("known_ids", ""));
        assertEquals(42L, new CloudSession(context).getCursor());
    }

    @Test
    public void committingCloudPolicyDropsTheSnapshot() {
        seedLocalData();
        policies.apply("new-user", SyncPolicyStore.POLICY_CLOUD);
        assertTrue(policies.hasPendingCloudSnapshot());

        policies.commitPendingCloudSnapshot();

        assertFalse(policies.hasPendingCloudSnapshot());
        assertFalse(context.getSharedPreferences("todo_prefs", Context.MODE_PRIVATE)
                .contains("todos"));
        assertEquals("", policies.restorePendingCloudSnapshot());
    }

    private void seedLocalData() {
        context.getSharedPreferences("todo_prefs", Context.MODE_PRIVATE)
                .edit()
                .putString("todos", "[{\"title\":\"buy milk\"}]")
                .putString("todo_tombstones", "[\"old\"]")
                .putInt("next_id", 4)
                .commit();
        context.getSharedPreferences("cookbook_prefs", Context.MODE_PRIVATE)
                .edit()
                .putString("cookbooks_list", "[{\"name\":\"soup\"}]")
                .putString("menu_items_list", "[]")
                .putString("purchased_items_list", "[]")
                .putInt("next_id", 3)
                .commit();
        context.getSharedPreferences("cookbook_sync", Context.MODE_PRIVATE)
                .edit().putString("known_ids", "[\"old\"]").commit();
        context.getSharedPreferences("statistics_prefs", Context.MODE_PRIVATE)
                .edit()
                .putString("statistics_sets", "[{\"name\":\"home\"}]")
                .putString("current_set", "home")
                .commit();
        context.getSharedPreferences("statistics_sync", Context.MODE_PRIVATE)
                .edit().putString("known_ids", "[\"old\"]").commit();
        new CloudSession(context).setCursor(42L);
    }

    @Test
    public void clearLocalSyncDataAlsoClearsSyncBookkeeping() {
        context.getSharedPreferences("todo_prefs", Context.MODE_PRIVATE)
                .edit()
                .putString("todos", "[{\"title\":\"buy milk\"}]")
                .putString("todo_tombstones", "[\"old\"]")
                .putInt("next_id", 4)
                .commit();
        context.getSharedPreferences("cookbook_prefs", Context.MODE_PRIVATE)
                .edit()
                .putString("cookbooks_list", "[{\"name\":\"soup\"}]")
                .putString("menu_items_list", "[]")
                .putString("purchased_items_list", "[]")
                .putInt("next_id", 3)
                .commit();
        context.getSharedPreferences("cookbook_sync", Context.MODE_PRIVATE)
                .edit().putString("known_ids", "[\"old\"]").commit();
        context.getSharedPreferences("statistics_prefs", Context.MODE_PRIVATE)
                .edit()
                .putString("statistics_sets", "[{\"name\":\"home\"}]")
                .putString("current_set", "home")
                .commit();
        context.getSharedPreferences("statistics_sync", Context.MODE_PRIVATE)
                .edit().putString("known_ids", "[\"old\"]").commit();
        new CloudSession(context).setCursor(42L);

        policies.clearLocalSyncData();

        assertFalse(context.getSharedPreferences("todo_prefs", Context.MODE_PRIVATE)
                .contains("todos"));
        assertFalse(context.getSharedPreferences("todo_prefs", Context.MODE_PRIVATE)
                .contains("todo_tombstones"));
        assertFalse(context.getSharedPreferences("cookbook_prefs", Context.MODE_PRIVATE)
                .contains("cookbooks_list"));
        assertTrue(context.getSharedPreferences("cookbook_sync", Context.MODE_PRIVATE)
                .getAll().isEmpty());
        assertFalse(context.getSharedPreferences("statistics_prefs", Context.MODE_PRIVATE)
                .contains("statistics_sets"));
        assertTrue(context.getSharedPreferences("statistics_sync", Context.MODE_PRIVATE)
                .getAll().isEmpty());
        assertEquals(0L, new CloudSession(context).getCursor());
    }
}
