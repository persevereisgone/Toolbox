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

public class AdminAuditAdapter extends RecyclerView.Adapter<AdminAuditAdapter.Holder> {
    private final List<AdminApi.Audit> items = new ArrayList<>();

    public void submit(List<AdminApi.Audit> logs) {
        items.clear();
        if (logs != null) items.addAll(logs);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_admin_audit, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        AdminApi.Audit log = items.get(position);
        holder.action.setText(AdminFormat.actionLabel(log.action));
        holder.time.setText(AdminFormat.shortTime(log.createdAt));
        String detail = log.detail;
        if (detail != null && detail.length() > 120) detail = detail.substring(0, 120) + "…";
        holder.detail.setText((log.targetType == null || log.targetType.isEmpty()
                ? "" : log.targetType + " · ") + (detail == null ? "" : detail));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final TextView action;
        final TextView time;
        final TextView detail;

        Holder(@NonNull View itemView) {
            super(itemView);
            action = itemView.findViewById(R.id.item_audit_action);
            time = itemView.findViewById(R.id.item_audit_time);
            detail = itemView.findViewById(R.id.item_audit_detail);
        }
    }
}
