package Yu.code.toolbox.sync;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.Gson;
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

/** Bridges cookbook SharedPreferences data to the cloud sync protocol. */
public final class RecipeSyncAdapter {
    private static final String PREFS = "cookbook_prefs";
    private static final String KEY_COOKBOOKS = "cookbooks_list";
    private static final String KEY_MENU = "menu_items_list";
    private static final String KEY_NEXT_ID = "next_id";
    private static final String SYNC_PREFS = "cookbook_sync";
    private static final String KEY_KNOWN = "known_ids";
    private static final String KEY_TOMBSTONES = "tombstones";

    private final SharedPreferences prefs;
    private final SharedPreferences syncPrefs;
    private final Gson gson = new Gson();

    public RecipeSyncAdapter(Context context) {
        Context app = context.getApplicationContext();
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        syncPrefs = app.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE);
    }

    public interface CoverUploader {
        String upload(String localUri) throws java.io.IOException;
    }

    public static final class Pending {
        public final List<CloudApiClient.Change> changes = new ArrayList<>();
        public final Map<String, Long> sentVersions = new HashMap<>();
        public final Map<String, Long> sentDeletes = new HashMap<>();
    }

    private static final class CookDto {
        int id;
        String name;
        String ingredients;
        String seasonings;
        String steps;
        String category;
        String imageUri;
        boolean favorite;
        int useCount;
        String syncId;
        long updatedAt;
        boolean dirty;

        void touch() {
            updatedAt = System.currentTimeMillis();
            dirty = true;
        }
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

    public void prepare() {
        List<CookDto> list = readCookbooks();
        if (list.isEmpty()) return;
        boolean changed = false;
        long now = System.currentTimeMillis();
        for (CookDto item : list) {
            if (item.syncId == null || item.syncId.isEmpty()) {
                item.syncId = UUID.randomUUID().toString();
                item.updatedAt = now;
                item.dirty = true;
                changed = true;
            } else if (item.updatedAt <= 0) {
                item.updatedAt = now;
                item.dirty = true;
                changed = true;
            }
        }
        if (changed) writeCookbooks(list);
    }

    /**
     * Uploads local (content:// or file) covers and replaces them with the
     * returned cloud URL. Failures are left for the next sync attempt.
     */
    public void uploadLocalCovers(CoverUploader uploader) {
        prepare();
        List<CookDto> list = readCookbooks();
        boolean changed = false;
        for (CookDto item : list) {
            if (item.imageUri == null || item.imageUri.isEmpty() || isRemoteImage(item.imageUri)) continue;
            try {
                String uploaded = uploader.upload(item.imageUri);
                if (uploaded != null && !uploaded.isEmpty()) {
                    item.imageUri = uploaded;
                    item.touch();
                    changed = true;
                    syncMenu(item);
                }
            } catch (java.io.IOException ignored) {
                // Keep the local cover; text data still syncs.
            }
        }
        if (changed) writeCookbooks(list);
    }

    public void markAllDirty() {
        prepare();
        List<CookDto> list = readCookbooks();
        boolean changed = false;
        for (CookDto item : list) {
            if (!item.dirty) {
                item.dirty = true;
                changed = true;
            }
        }
        if (changed) writeCookbooks(list);
    }

    /** Number of local rows and tombstones that still need a push. */
    public int pendingCount() {
        prepare();
        int count = 0;
        for (CookDto item : readCookbooks()) {
            if (item.dirty) count++;
        }
        return count + readTombstones().size();
    }

    public Pending collectChanges() {
        prepare();
        Pending pending = new Pending();
        List<CookDto> list = readCookbooks();

        Set<String> currentIds = new HashSet<>();
        for (CookDto item : list) {
            if (item.syncId != null && !item.syncId.isEmpty()) currentIds.add(item.syncId);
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

        for (CookDto item : list) {
            if (!item.dirty || item.syncId == null || item.syncId.isEmpty()) continue;
            JsonObject payload = new JsonObject();
            payload.addProperty("name", item.name);
            payload.addProperty("ingredients", item.ingredients);
            payload.addProperty("seasonings", item.seasonings);
            payload.addProperty("steps", item.steps);
            payload.addProperty("category", item.category);
            if (isRemoteImage(item.imageUri)) payload.addProperty("imageUrl", item.imageUri);
            payload.addProperty("favorite", item.favorite);
            payload.addProperty("useCount", item.useCount);
            long sentVersion = item.updatedAt > 0 ? item.updatedAt : System.currentTimeMillis();
            pending.changes.add(new CloudApiClient.Change(
                    "cookbook", item.syncId, payload, false, iso(sentVersion)));
            pending.sentVersions.put(item.syncId, sentVersion);
        }

        for (Tombstone tombstone : tombstones) {
            pending.changes.add(new CloudApiClient.Change(
                    "cookbook", tombstone.syncId, new JsonObject(), true, iso(tombstone.deletedAt)));
            pending.sentDeletes.put(tombstone.syncId, tombstone.deletedAt);
        }
        return pending;
    }

    public void markSynced(Map<String, Long> sentVersions) {
        if (sentVersions == null || sentVersions.isEmpty()) return;
        List<CookDto> list = readCookbooks();
        boolean changed = false;
        for (CookDto item : list) {
            Long sent = sentVersions.get(item.syncId);
            if (sent != null && item.dirty && item.updatedAt <= sent) {
                item.dirty = false;
                changed = true;
            }
        }
        if (changed) writeCookbooks(list);
        writeKnown(idsOf(list));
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
        writeKnown(idsOf(readCookbooks()));
    }

    public void applyRemoteItem(CloudApiClient.RemoteItem remote) {
        if (remote == null || remote.clientId == null || remote.clientId.isEmpty()) return;
        List<CookDto> list = readCookbooks();
        CookDto existing = findBySyncId(list, remote.clientId);
        long remoteUpdatedAt = millis(remote.clientUpdatedAt);
        if (existing != null && existing.dirty && existing.updatedAt > remoteUpdatedAt) return;

        JsonObject payload = remote.payload == null ? new JsonObject() : remote.payload;
        String remoteImage = string(payload, "imageUrl");
        if (existing == null) {
            existing = new CookDto();
            existing.syncId = remote.clientId;
            existing.id = maxId(list) + 1;
            list.add(existing);
        }
        existing.name = string(payload, "name");
        existing.ingredients = string(payload, "ingredients");
        existing.seasonings = string(payload, "seasonings");
        existing.steps = string(payload, "steps");
        existing.category = string(payload, "category");
        boolean pendingLocalCover = false;
        if (!remoteImage.isEmpty()) {
            existing.imageUri = remoteImage;
        } else if (isRemoteImage(existing.imageUri)) {
            // The server removed the cover. Clear the stale cloud reference.
            existing.imageUri = null;
        } else if (existing.dirty && existing.imageUri != null) {
            // A local cover has not been uploaded yet. Keep it dirty so the
            // next sync can upload it instead of silently dropping the edit.
            pendingLocalCover = true;
        }
        existing.favorite = payload.has("favorite") && payload.get("favorite").getAsBoolean();
        existing.useCount = payload.has("useCount") ? payload.get("useCount").getAsInt() : 0;
        existing.updatedAt = remoteUpdatedAt;
        existing.dirty = pendingLocalCover;
        removeTombstone(remote.clientId);
        writeCookbooks(list);
        syncMenu(existing);
        addKnown(remote.clientId);
    }

    public void applyRemoteDeleted(String syncId, long deletedAt) {
        if (syncId == null || syncId.isEmpty()) return;
        List<CookDto> list = readCookbooks();
        CookDto existing = findBySyncId(list, syncId);
        if (existing != null) {
            if (existing.dirty && existing.updatedAt > deletedAt) return;
            list.remove(existing);
            removeFromMenu(existing.id);
            writeCookbooks(list);
        }
        removeTombstone(syncId);
        removeKnown(syncId);
    }

    private List<CookDto> readCookbooks() {
        String json = prefs.getString(KEY_COOKBOOKS, "");
        if (json.isEmpty()) return new ArrayList<>();
        try {
            Type type = new TypeToken<List<CookDto>>(){}.getType();
            List<CookDto> list = gson.fromJson(json, type);
            return list == null ? new ArrayList<>() : list;
        } catch (RuntimeException exception) {
            return new ArrayList<>();
        }
    }

    private void writeCookbooks(List<CookDto> list) {
        int next = maxId(list) + 1;
        prefs.edit()
                .putString(KEY_COOKBOOKS, gson.toJson(list))
                .putInt(KEY_NEXT_ID, next)
                .apply();
    }

    private void syncMenu(CookDto recipe) {
        List<CookDto> menu = readMenu();
        boolean changed = false;
        for (CookDto item : menu) {
            if (item.id == recipe.id) {
                item.name = recipe.name;
                item.ingredients = recipe.ingredients;
                item.seasonings = recipe.seasonings;
                item.steps = recipe.steps;
                item.category = recipe.category;
                item.imageUri = recipe.imageUri;
                item.favorite = recipe.favorite;
                item.useCount = recipe.useCount;
                changed = true;
            }
        }
        if (changed) prefs.edit().putString(KEY_MENU, gson.toJson(menu)).apply();
    }

    private void removeFromMenu(int id) {
        List<CookDto> menu = readMenu();
        boolean changed = menu.removeIf(item -> item.id == id);
        if (changed) prefs.edit().putString(KEY_MENU, gson.toJson(menu)).apply();
    }

    private List<CookDto> readMenu() {
        String json = prefs.getString(KEY_MENU, "");
        if (json.isEmpty()) return new ArrayList<>();
        try {
            Type type = new TypeToken<List<CookDto>>(){}.getType();
            List<CookDto> list = gson.fromJson(json, type);
            return list == null ? new ArrayList<>() : list;
        } catch (RuntimeException exception) {
            return new ArrayList<>();
        }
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

    private static Set<String> idsOf(List<CookDto> list) {
        Set<String> ids = new HashSet<>();
        for (CookDto item : list) {
            if (item.syncId != null && !item.syncId.isEmpty()) ids.add(item.syncId);
        }
        return ids;
    }

    private static CookDto findBySyncId(List<CookDto> list, String syncId) {
        for (CookDto item : list) {
            if (syncId.equals(item.syncId)) return item;
        }
        return null;
    }

    private static int maxId(List<CookDto> list) {
        int max = 0;
        for (CookDto item : list) max = Math.max(max, item.id);
        return max;
    }

    private static boolean isRemoteImage(String value) {
        return value != null && (value.startsWith("https://") || value.startsWith("http://"));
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
