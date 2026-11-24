package Yu.code.toolbox.ui.admin;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import Yu.code.toolbox.R;

public class AdminChangelogAdapter extends RecyclerView.Adapter<AdminChangelogAdapter.Holder> {
    public interface Listener {
        void onEdit(AdminApi.Changelog log);

        void onDelete(AdminApi.Changelog log);
    }

    private final List<AdminApi.Changelog> items = new ArrayList<>();
    private final Listener listener;

    public AdminChangelogAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submit(List<AdminApi.Changelog> logs) {
        items.clear();
        if (logs != null) items.addAll(logs);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_admin_changelog, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        AdminApi.Changelog log = items.get(position);
        holder.title.setText(log.version + (log.title.isEmpty() ? "" : " · " + log.title));
        holder.content.setText(log.content);
        holder.date.setText(AdminFormat.day(log.publishedAt));
        holder.badge.setText(log.published ? "已发布" : "草稿");
        holder.badge.setTextColor(holder.itemView.getContext().getColor(
                log.published ? R.color.app_success : R.color.app_text_tertiary));
        holder.edit.setOnClickListener(v -> listener.onEdit(log));
        holder.delete.setOnClickListener(v -> listener.onDelete(log));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final TextView badge;
        final TextView title;
        final TextView content;
        final TextView date;
        final TextView edit;
        final TextView delete;

        Holder(@NonNull View itemView) {
            super(itemView);
            badge = itemView.findViewById(R.id.item_log_badge);
            title = itemView.findViewById(R.id.item_log_title);
            content = itemView.findViewById(R.id.item_log_content);
            date = itemView.findViewById(R.id.item_log_date);
            edit = itemView.findViewById(R.id.item_log_edit);
            delete = itemView.findViewById(R.id.item_log_delete);
        }
    }
}
