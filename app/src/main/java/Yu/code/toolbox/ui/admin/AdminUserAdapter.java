package Yu.code.toolbox.ui.admin;

import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import Yu.code.toolbox.R;

public class AdminUserAdapter extends RecyclerView.Adapter<AdminUserAdapter.Holder> {
    public interface Listener {
        void onUser(AdminApi.AdminUser user);
    }

    private final List<AdminApi.AdminUser> items = new ArrayList<>();
    private final Listener listener;

    public AdminUserAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submit(List<AdminApi.AdminUser> users) {
        items.clear();
        if (users != null) items.addAll(users);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_admin_user, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        AdminApi.AdminUser user = items.get(position);
        String name = user.displayName == null || user.displayName.isEmpty()
                ? user.email : user.displayName;
        holder.name.setText(name);
        holder.email.setText(user.email);
        holder.avatar.setText(initial(name));
        holder.meta.setText(user.itemCount + " 条 · " + user.deviceCount + " 台设备 · "
                + (user.lastLoginAt.isEmpty() ? "从未登录" : AdminFormat.shortTime(user.lastLoginAt)));
        holder.status.setText(user.active ? "正常" : "停用");
        holder.status.setTextColor(holder.itemView.getContext().getColor(
                user.active ? R.color.app_success : R.color.app_danger));
        holder.status.setBackgroundResource(user.active
                ? R.drawable.account_status_bg : R.drawable.account_danger_bg);
        if (user.hasSchedule()) {
            holder.schedule.setVisibility(View.VISIBLE);
            holder.schedule.setText("班表");
        } else if (user.hasSharedSchedule) {
            holder.schedule.setVisibility(View.VISIBLE);
            holder.schedule.setText("共享");
        } else {
            holder.schedule.setVisibility(View.GONE);
        }
        holder.itemView.setOnClickListener(v -> listener.onUser(user));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private String initial(String name) {
        if (name == null || name.trim().isEmpty()) return "U";
        return name.trim().substring(0, 1).toUpperCase();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final TextView avatar;
        final TextView name;
        final TextView email;
        final TextView meta;
        final TextView status;
        final TextView schedule;

        Holder(@NonNull View itemView) {
            super(itemView);
            avatar = itemView.findViewById(R.id.item_user_avatar);
            name = itemView.findViewById(R.id.item_user_name);
            email = itemView.findViewById(R.id.item_user_email);
            meta = itemView.findViewById(R.id.item_user_meta);
            status = itemView.findViewById(R.id.item_user_status);
            schedule = itemView.findViewById(R.id.item_user_schedule);
        }
    }
}
