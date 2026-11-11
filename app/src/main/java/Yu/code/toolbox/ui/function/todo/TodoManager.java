package Yu.code.toolbox.ui.function.todo;

import android.content.Context;
import android.content.SharedPreferences;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class TodoManager {
    private static final String PREFS = "todo_prefs";
    private static final String KEY = "todos_list";
    private static final String KEY_TOMBSTONES = "todo_tombstones";
    private final SharedPreferences prefs;
    private final Gson gson = new Gson();
    private int nextId;

    public TodoManager(Context c) {
        prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        nextId = prefs.getInt("next_id", 1);
    }

    public List<TodoItem> getAll() {
        Type t = new TypeToken<List<TodoItem>>(){}.getType();
        String json = prefs.getString(KEY, "");
        if (json.isEmpty()) return new ArrayList<>();
        List<TodoItem> l = gson.fromJson(json, t);
        return l == null ? new ArrayList<>() : l;
    }

    private void save(List<TodoItem> l) {
        prefs.edit().putString(KEY, gson.toJson(l)).putInt("next_id", nextId).apply();
    }

    public void saveAndRefresh(Context ctx, List<TodoItem> l) {
        prefs.edit().putString(KEY, gson.toJson(l)).putInt("next_id", nextId).apply();
        TodoWidgetProvider.refreshAll(ctx);
    }

    public void add(Context ctx, String title) {
        List<TodoItem> l = getAll();
        l.add(0, new TodoItem(nextId++, title));
        saveAndRefresh(ctx, l);
    }

    public void toggleDone(Context ctx, int id) {
        List<TodoItem> l = getAll();
        for (TodoItem i : l) if (i.getId() == id) {
            i.setDone(!i.isDone());
            i.setDoneAt(i.isDone() ? System.currentTimeMillis() : 0);
            i.touch();
        }
        l.sort((a, b) -> Boolean.compare(a.isDone(), b.isDone()));
        saveAndRefresh(ctx, l);
    }

    public void updateTitle(Context ctx, int id, String title) {
        List<TodoItem> l = getAll();
        for (TodoItem i : l) if (i.getId() == id) {
            i.setTitle(title);
            i.touch();
        }
        saveAndRefresh(ctx, l);
    }

    public TodoItem deleteItem(Context ctx, int id) {
        List<TodoItem> l = getAll();
        TodoItem removed = null;
        for (int i = 0; i < l.size(); i++) {
            if (l.get(i).getId() == id) { removed = l.remove(i); break; }
        }
        if (removed != null) {
            recordTombstone(removed);
            saveAndRefresh(ctx, l);
        }
        return removed;
    }

    public void restoreSingle(Context ctx, TodoItem item) {
        if (item == null) return;
        List<TodoItem> l = getAll();
        boolean exists = false;
        for (TodoItem i : l) if (i.getId() == item.getId()) { exists = true; break; }
        if (!exists) l.add(0, item);
        removeTombstone(item.getSyncId());
        saveAndRefresh(ctx, l);
    }

    public List<TodoItem> deleteDone(Context ctx) {
        List<TodoItem> current = getAll();
        List<TodoItem> removed = new ArrayList<>();
        List<TodoItem> remaining = new ArrayList<>();
        for (TodoItem item : current) {
            if (item.isDone()) {
                removed.add(item);
                recordTombstone(item);
            } else {
                remaining.add(item);
            }
        }
        saveAndRefresh(ctx, remaining);
        return removed;
    }

    /** P1: 撤销"清除已完成"时把快照拼回原列表. */
    public void restoreItems(Context ctx, List<TodoItem> snapshot) {
        if (snapshot == null || snapshot.isEmpty()) return;
        List<TodoItem> current = getAll();
        Set<Integer> existingIds = new HashSet<>();
        for (TodoItem item : current) existingIds.add(item.getId());
        for (TodoItem item : snapshot) {
            if (item != null && existingIds.add(item.getId())) {
                current.add(item);
                removeTombstone(item.getSyncId());
            }
        }
        current.sort((a, b) -> Boolean.compare(a.isDone(), b.isDone()));
        saveAndRefresh(ctx, current);
    }

    public List<TodoItem> getTopUndone(int n) {
        List<TodoItem> out = new ArrayList<>();
        for (TodoItem i : getAll()) if (!i.isDone()) { out.add(i); if (out.size() >= n) break; }
        return out;
    }

    // ---------------------------------------------------------------------
    // Cloud sync support
    // ---------------------------------------------------------------------

    /**
     * Assigns a stable cloud id and edit timestamp to legacy rows. Existing
     * synced rows are left untouched.
     */
    public void ensureSyncMetadata(Context ctx) {
        List<TodoItem> list = getAll();
        boolean changed = false;
        for (TodoItem item : list) {
            if (item.getSyncId() == null || item.getSyncId().isEmpty()) {
                item.setSyncId(UUID.randomUUID().toString());
                item.setUpdatedAt(item.getCreateAt() > 0 ? item.getCreateAt() : System.currentTimeMillis());
                item.setDirty(true);
                changed = true;
            } else if (item.getUpdatedAt() <= 0) {
                item.setUpdatedAt(System.currentTimeMillis());
                item.setDirty(true);
                changed = true;
            }
        }
        if (changed) save(list);
    }

    public List<TodoItem> getDirtyItems() {
        List<TodoItem> out = new ArrayList<>();
        for (TodoItem item : getAll()) if (item.isDirty()) out.add(item);
        return out;
    }

    /** Marks every local row for upload, used after a fresh login or account switch. */
    public void markAllDirty() {
        List<TodoItem> list = getAll();
        boolean changed = false;
        for (TodoItem item : list) {
            if (!item.isDirty()) {
                item.setDirty(true);
                changed = true;
            }
        }
        if (changed) save(list);
    }

    public void markSynced(Collection<String> syncIds) {
        if (syncIds == null || syncIds.isEmpty()) return;
        Set<String> ids = new HashSet<>(syncIds);
        List<TodoItem> list = getAll();
        boolean changed = false;
        for (TodoItem item : list) {
            if (item.getSyncId() != null && ids.contains(item.getSyncId()) && item.isDirty()) {
                item.setDirty(false);
                changed = true;
            }
        }
        if (changed) save(list);
    }

    /**
     * Marks rows clean only if they were not edited again while the request was in flight.
     * Keys are sync ids, values are the updatedAt values that were sent to the server.
     */
    public void markSynced(java.util.Map<String, Long> sentVersions) {
        if (sentVersions == null || sentVersions.isEmpty()) return;
        List<TodoItem> list = getAll();
        boolean changed = false;
        for (TodoItem item : list) {
            Long sent = sentVersions.get(item.getSyncId());
            if (sent != null && item.isDirty() && item.getUpdatedAt() <= sent) {
                item.setDirty(false);
                changed = true;
            }
        }
        if (changed) save(list);
    }

    public static class Tombstone {
        public String syncId;
        public long deletedAt;

        public Tombstone() {
        }

        public Tombstone(String syncId, long deletedAt) {
            this.syncId = syncId;
            this.deletedAt = deletedAt;
        }
    }

    public List<Tombstone> getTombstones() {
        Type type = new TypeToken<List<Tombstone>>(){}.getType();
        String json = prefs.getString(KEY_TOMBSTONES, "");
        if (json.isEmpty()) return new ArrayList<>();
        List<Tombstone> list = gson.fromJson(json, type);
        return list == null ? new ArrayList<>() : list;
    }

    private void recordTombstone(TodoItem item) {
        if (item.getSyncId() == null || item.getSyncId().isEmpty()) return;
        List<Tombstone> tombstones = getTombstones();
        for (int i = tombstones.size() - 1; i >= 0; i--) {
            if (item.getSyncId().equals(tombstones.get(i).syncId)) tombstones.remove(i);
        }
        tombstones.add(new Tombstone(item.getSyncId(), System.currentTimeMillis()));
        prefs.edit().putString(KEY_TOMBSTONES, gson.toJson(tombstones)).apply();
    }

    public void removeTombstone(String syncId) {
        if (syncId == null) return;
        List<Tombstone> tombstones = getTombstones();
        boolean changed = false;
        for (int i = tombstones.size() - 1; i >= 0; i--) {
            if (syncId.equals(tombstones.get(i).syncId)) {
                tombstones.remove(i);
                changed = true;
            }
        }
        if (changed) prefs.edit().putString(KEY_TOMBSTONES, gson.toJson(tombstones)).apply();
    }

    public void clearTombstones(Collection<String> syncIds) {
        if (syncIds == null || syncIds.isEmpty()) return;
        Set<String> ids = new HashSet<>(syncIds);
        List<Tombstone> tombstones = getTombstones();
        boolean changed = false;
        for (int i = tombstones.size() - 1; i >= 0; i--) {
            if (ids.contains(tombstones.get(i).syncId)) {
                tombstones.remove(i);
                changed = true;
            }
        }
        if (changed) prefs.edit().putString(KEY_TOMBSTONES, gson.toJson(tombstones)).apply();
    }

    /** Clears only tombstones that were actually sent (not a newer delete of the same id). */
    public void clearTombstones(java.util.Map<String, Long> sentDeletes) {
        if (sentDeletes == null || sentDeletes.isEmpty()) return;
        List<Tombstone> tombstones = getTombstones();
        boolean changed = false;
        for (int i = tombstones.size() - 1; i >= 0; i--) {
            Long sent = sentDeletes.get(tombstones.get(i).syncId);
            if (sent != null && tombstones.get(i).deletedAt <= sent) {
                tombstones.remove(i);
                changed = true;
            }
        }
        if (changed) prefs.edit().putString(KEY_TOMBSTONES, gson.toJson(tombstones)).apply();
    }

    /** Applies one non-deleted cloud row. Server wins unless the local row is dirty and newer. */
    public void applyRemoteItem(Context ctx, String syncId, String title, boolean done,
                                long createAt, long doneAt, long updatedAt) {
        if (syncId == null || syncId.isEmpty()) return;
        List<TodoItem> list = getAll();
        TodoItem existing = findBySyncId(list, syncId);
        if (existing != null) {
            if (existing.isDirty() && existing.getUpdatedAt() > updatedAt) return;
            existing.setTitle(title == null ? "" : title);
            existing.setDone(done);
            existing.setCreateAt(createAt > 0 ? createAt : existing.getCreateAt());
            existing.setDoneAt(doneAt);
            existing.setUpdatedAt(updatedAt);
            existing.setDirty(false);
        } else {
            TodoItem item = new TodoItem(nextId++, title == null ? "" : title);
            item.setSyncId(syncId);
            item.setDone(done);
            item.setCreateAt(createAt > 0 ? createAt : System.currentTimeMillis());
            item.setDoneAt(doneAt);
            item.setUpdatedAt(updatedAt);
            item.setDirty(false);
            list.add(item);
        }
        removeTombstone(syncId);
        saveAndRefresh(ctx, list);
    }

    /** Applies one cloud tombstone. Returns true when a local row was removed. */
    public boolean applyRemoteDeleted(Context ctx, String syncId, long deletedAt) {
        if (syncId == null || syncId.isEmpty()) return false;
        List<TodoItem> list = getAll();
        TodoItem existing = findBySyncId(list, syncId);
        if (existing == null) {
            removeTombstone(syncId);
            return false;
        }
        if (existing.isDirty() && existing.getUpdatedAt() > deletedAt) return false;
        list.remove(existing);
        removeTombstone(syncId);
        saveAndRefresh(ctx, list);
        return true;
    }

    private TodoItem findBySyncId(List<TodoItem> list, String syncId) {
        for (TodoItem item : list) {
            if (syncId.equals(item.getSyncId())) return item;
        }
        return null;
    }
}
