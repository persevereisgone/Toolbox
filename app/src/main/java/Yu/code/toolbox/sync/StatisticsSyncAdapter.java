package Yu.code.toolbox.sync;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Bridges the statistics SharedPreferences JSON to the cloud sync protocol.
 *
 * <p>Each {@code StatisticsSet} is one cloud record. The DTO mirrors the fields
 * written by StatisticsManager (including the sync metadata).</p>
 */
public final class StatisticsSyncAdapter {
    private static final String PREFS = "statistics_prefs";
    private static final String KEY_SETS = "statistics_sets";
    private static final String KEY_CURRENT = "current_set";
    private static final String SYNC_PREFS = "statistics_sync";
    private static final String KEY_KNOWN = "known_ids";
    private static final String KEY_TOMBSTONES = "tombstones";

    private final SharedPreferences prefs;
    private final SharedPreferences syncPrefs;
    private final Gson gson = new Gson();

    public StatisticsSyncAdapter(Context context) {
        Context app = context.getApplicationContext();
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        syncPrefs = app.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE);
    }

    public static final class Pending {
        public final List<CloudApiClient.Change> changes = new ArrayList<>();
        public final Map<String, Long> sentVersions = new HashMap<>();
        public final Map<String, Long> sentDeletes = new HashMap<>();
    }

    private static final class ItemDto {
        String name;
        int quantity;
    }

    private static final class SetDto {
        String name;
        List<ItemDto> items = new ArrayList<>();
        String syncId;
        long updatedAt;
        boolean dirty;
    }

    private static final class Tombstone {
        String syncId;
        long deletedAt;

        Tombstone() {
        }

        Tombstone(String syncId, long deletedAt) {
            this.syncId = syncId;
            this.deletedAt = deletedAt;
        }
    }

    /** Assigns identities/timestamps to pre-sync data and repairs current_set. */
    public void prepare() {
        List<SetDto> sets = readSets();
        if (sets.isEmpty()) return;
        boolean changed = false;
        long now = System.currentTimeMillis();
        for (SetDto set : sets) {
            if (set.items == null) {
                set.items = new ArrayList<>();
                changed = true;
            }
            if (set.syncId == null || set.syncId.isEmpty()) {
                set.syncId = UUID.randomUUID().toString();
                set.updatedAt = now;
                set.dirty = true;
                changed = true;
            } else if (set.updatedAt <= 0) {
                set.updatedAt = now;
                set.dirty = true;
                changed = true;
            }
        }
        String current = prefs.getString(KEY_CURRENT, "");
        if (!containsName(sets, current)) {
            current = sets.get(0).name;
            prefs.edit().putString(KEY_CURRENT, current).apply();
        }
        if (changed) writeSets(sets, current);
    }

    /** Marks all groups for upload after a fresh login or account switch. */
    public void markAllDirty() {
        prepare();
        List<SetDto> sets = readSets();
        boolean changed = false;
        for (SetDto set : sets) {
            if (!set.dirty) {
                set.dirty = true;
                changed = true;
            }
        }
        if (changed) writeSets(sets, currentNameOrDefault(sets));
    }

    /** Number of local groups and tombstones that still need a push. */
    public int pendingCount() {
        prepare();
        int count = 0;
        for (SetDto set : readSets()) {
            if (set.dirty) count++;
        }
        return count + readTombstones().size();
    }

    public Pending collectChanges() {
        prepare();
        Pending pending = new Pending();
        List<SetDto> sets = readSets();

        Set<String> currentIds = new HashSet<>();
        for (SetDto set : sets) {
            if (set.syncId != null && !set.syncId.isEmpty()) currentIds.add(set.syncId);
        }

        List<String> known = readKnown();
        List<Tombstone> tombstones = readTombstones();
        if (known.isEmpty()) {
            writeKnown(currentIds);
        } else {
            Set<String> tombstoneIds = new HashSet<>();
            for (Tombstone tombstone : tombstones) tombstoneIds.add(tombstone.syncId);
            long now = System.currentTimeMillis();
            for (String id : known) {
                if (!currentIds.contains(id) && !tombstoneIds.contains(id)) {
                    tombstones.add(new Tombstone(id, now));
                }
            }
            writeTombstones(tombstones);
        }

        for (SetDto set : sets) {
            if (!set.dirty || set.syncId == null || set.syncId.isEmpty()) continue;
            JsonObject payload = new JsonObject();
            payload.addProperty("name", set.name);
            JsonArray items = new JsonArray();
            if (set.items != null) {
                for (ItemDto item : set.items) {
                    JsonObject row = new JsonObject();
                    row.addProperty("name", item.name);
                    row.addProperty("quantity", item.quantity);
                    items.add(row);
                }
            }
            payload.add("items", items);
            pending.changes.add(new CloudApiClient.Change(
                    "statistics",
                    set.syncId,
                    payload,
                    false,
                    iso(set.updatedAt > 0 ? set.updatedAt : System.currentTimeMillis())
            ));
            pending.sentVersions.put(set.syncId, set.updatedAt);
        }

        for (Tombstone tombstone : tombstones) {
            pending.changes.add(new CloudApiClient.Change(
                    "statistics",
                    tombstone.syncId,
                    new JsonObject(),
                    true,
                    iso(tombstone.deletedAt)
            ));
            pending.sentDeletes.put(tombstone.syncId, tombstone.deletedAt);
        }
        return pending;
    }

    public void markSynced(Map<String, Long> sentVersions) {
        if (sentVersions == null || sentVersions.isEmpty()) return;
        List<SetDto> sets = readSets();
        boolean changed = false;
        for (SetDto set : sets) {
            Long sent = sentVersions.get(set.syncId);
            if (sent != null && set.dirty && set.updatedAt <= sent) {
                set.dirty = false;
                changed = true;
            }
        }
        if (changed) writeSets(sets, currentNameOrDefault(sets));
        writeKnown(idsOf(sets));
    }

    public void clearTombstones(Map<String, Long> sentDeletes) {
        if (sentDeletes == null || sentDeletes.isEmpty()) return;
        List<Tombstone> tombstones = readTombstones();
        boolean changed = false;
        for (int i = tombstones.size() - 1; i >= 0; i--) {
            Long sent = sentDeletes.get(tombstones.get(i).syncId);
            if (sent != null && tombstones.get(i).deletedAt <= sent) {
                tombstones.remove(i);
                changed = true;
            }
        }
        if (changed) writeTombstones(tombstones);
        writeKnown(idsOf(readSets()));
    }

    public void applyRemoteItem(CloudApiClient.RemoteItem remote) {
        if (remote == null || remote.clientId == null || remote.clientId.isEmpty()) return;
        List<SetDto> sets = readSets();
        SetDto existing = findBySyncId(sets, remote.clientId);
        long remoteUpdatedAt = millis(remote.clientUpdatedAt);
        if (existing != null && existing.dirty && existing.updatedAt > remoteUpdatedAt) return;

        JsonObject payload = remote.payload == null ? new JsonObject() : remote.payload;
        String name = string(payload, "name");
        List<ItemDto> items = new ArrayList<>();
        if (payload.has("items") && payload.get("items").isJsonArray()) {
            for (com.google.gson.JsonElement element : payload.getAsJsonArray("items")) {
                if (!element.isJsonObject()) continue;
                JsonObject row = element.getAsJsonObject();
                ItemDto item = new ItemDto();
                item.name = string(row, "name");
                item.quantity = row.has("quantity") ? row.get("quantity").getAsInt() : 0;
                items.add(item);
            }
        }
        if (existing == null) {
            existing = new SetDto();
            existing.syncId = remote.clientId;
            sets.add(existing);
        }
        existing.name = name == null || name.isEmpty() ? "统计组" : name;
        existing.items = items;
        existing.updatedAt = remoteUpdatedAt;
        existing.dirty = false;
        removeTombstone(remote.clientId);
        writeSets(sets, currentNameOrDefault(sets));
        addKnown(remote.clientId);
    }

    public void applyRemoteDeleted(String syncId, long deletedAt) {
        if (syncId == null || syncId.isEmpty()) return;
        List<SetDto> sets = readSets();
        SetDto existing = findBySyncId(sets, syncId);
        if (existing != null) {
            if (existing.dirty && existing.updatedAt > deletedAt) return;
            sets.remove(existing);
        }
        String current = prefs.getString(KEY_CURRENT, "");
        if (existing != null && existing.name != null && existing.name.equals(current)) {
            current = sets.isEmpty() ? "" : sets.get(0).name;
        }
        if (!containsName(sets, current) && !sets.isEmpty()) current = sets.get(0).name;
        writeSets(sets, current);
        removeTombstone(syncId);
        removeKnown(syncId);
    }

    private List<SetDto> readSets() {
        String json = prefs.getString(KEY_SETS, "");
        if (json.isEmpty()) return new ArrayList<>();
        try {
            Type type = new TypeToken<List<SetDto>>(){}.getType();
            List<SetDto> sets = gson.fromJson(json, type);
            if (sets == null) return new ArrayList<>();
            for (SetDto set : sets) {
                if (set.items == null) set.items = new ArrayList<>();
            }
            return sets;
        } catch (RuntimeException exception) {
            return new ArrayList<>();
        }
    }

    private void writeSets(List<SetDto> sets, String current) {
        prefs.edit()
                .putString(KEY_SETS, gson.toJson(sets))
                .putString(KEY_CURRENT, current == null ? "" : current)
                .apply();
    }

    private String currentNameOrDefault(List<SetDto> sets) {
        String current = prefs.getString(KEY_CURRENT, "");
        if (containsName(sets, current)) return current;
        return sets.isEmpty() ? "" : sets.get(0).name;
    }

    private List<String> readKnown() {
        Type type = new TypeToken<List<String>>(){}.getType();
        List<String> list = gson.fromJson(syncPrefs.getString(KEY_KNOWN, ""), type);
        return list == null ? new ArrayList<>() : list;
    }

    private void writeKnown(Collection<String> ids) {
        syncPrefs.edit().putString(KEY_KNOWN, gson.toJson(new ArrayList<>(ids))).apply();
    }

    private void addKnown(String id) {
        List<String> known = readKnown();
        if (!known.contains(id)) {
            known.add(id);
            writeKnown(known);
        }
    }

    private void removeKnown(String id) {
        List<String> known = readKnown();
        if (known.remove(id)) writeKnown(known);
    }

    private List<Tombstone> readTombstones() {
        Type type = new TypeToken<List<Tombstone>>(){}.getType();
        List<Tombstone> list = gson.fromJson(syncPrefs.getString(KEY_TOMBSTONES, ""), type);
        return list == null ? new ArrayList<>() : list;
    }

    private void writeTombstones(List<Tombstone> tombstones) {
        syncPrefs.edit().putString(KEY_TOMBSTONES, gson.toJson(tombstones)).apply();
    }

    private void removeTombstone(String syncId) {
        List<Tombstone> tombstones = readTombstones();
        boolean changed = false;
        for (int i = tombstones.size() - 1; i >= 0; i--) {
            if (syncId.equals(tombstones.get(i).syncId)) {
                tombstones.remove(i);
                changed = true;
            }
        }
        if (changed) writeTombstones(tombstones);
    }

    private static Set<String> idsOf(List<SetDto> sets) {
        Set<String> ids = new HashSet<>();
        for (SetDto set : sets) {
            if (set.syncId != null && !set.syncId.isEmpty()) ids.add(set.syncId);
        }
        return ids;
    }

    private static boolean containsName(List<SetDto> sets, String name) {
        if (name == null) return false;
        for (SetDto set : sets) {
            if (name.equals(set.name)) return true;
        }
        return false;
    }

    private static SetDto findBySyncId(List<SetDto> sets, String syncId) {
        for (SetDto set : sets) {
            if (syncId.equals(set.syncId)) return set;
        }
        return null;
    }

    private static String iso(long millis) {
        return java.time.Instant.ofEpochMilli(millis).toString();
    }

    private static long millis(String value) {
        try {
            return java.time.Instant.parse(value).toEpochMilli();
        } catch (RuntimeException ignored) {
            return System.currentTimeMillis();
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
