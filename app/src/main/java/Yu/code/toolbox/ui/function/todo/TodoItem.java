package Yu.code.toolbox.ui.function.todo;

import java.util.UUID;

public class TodoItem {
    private int id;
    private String title;
    private boolean done;
    private long createAt;
    private long doneAt;

    /** Stable identity shared with the cloud. Null for data created before sync existed. */
    private String syncId;
    /** Last local edit time in UTC millis, used for last-write-wins sync. */
    private long updatedAt;
    /** True when this item has local changes not yet accepted by the server. */
    private boolean dirty;

    public TodoItem(int id, String title) {
        this.id = id;
        this.title = title;
        this.createAt = System.currentTimeMillis();
        this.syncId = UUID.randomUUID().toString();
        this.updatedAt = this.createAt;
        this.dirty = true;
    }

    public int getId() { return id; }
    public String getTitle() { return title; }
    public void setTitle(String t) { this.title = t; }
    public boolean isDone() { return done; }
    public void setDone(boolean d) { this.done = d; }
    public long getCreateAt() { return createAt; }
    public long getDoneAt() { return doneAt; }
    public void setDoneAt(long t) { this.doneAt = t; }

    public String getSyncId() { return syncId; }
    public void setSyncId(String syncId) { this.syncId = syncId; }
    public long getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
    public boolean isDirty() { return dirty; }
    public void setDirty(boolean dirty) { this.dirty = dirty; }

    public void setCreateAt(long createAt) { this.createAt = createAt; }

    public void touch() {
        this.updatedAt = System.currentTimeMillis();
        this.dirty = true;
    }
}
