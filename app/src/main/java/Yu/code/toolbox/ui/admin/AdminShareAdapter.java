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

public class AdminShareAdapter extends RecyclerView.Adapter<AdminShareAdapter.Holder> {
    public interface Listener {
        void onView(AdminApi.Share share);

        void onRevoke(AdminApi.Share share);
    }

    private final List<AdminApi.Share> items = new ArrayList<>();
    private final Listener listener;

    public AdminShareAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submit(List<AdminApi.Share> shares) {
        items.clear();
        if (shares != null) items.addAll(shares);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_admin_share, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        AdminApi.Share share = items.get(position);
        holder.title.setText(share.ownerName + " → " + share.viewerName);
        holder.avatar.setText(share.ownerName == null || share.ownerName.isEmpty()
                ? "O" : share.ownerName.substring(0, 1));
        holder.expiry.setText(AdminFormat.expiry(share.expiresAt) + " · 全部月份");
        holder.expiry.setTextColor(holder.itemView.getContext().getColor(
                AdminFormat.expired(share.expiresAt) ? R.color.app_danger : R.color.app_text_tertiary));
        holder.view.setOnClickListener(v -> listener.onView(share));
        holder.revoke.setOnClickListener(v -> listener.onRevoke(share));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final TextView avatar;
        final TextView title;
        final TextView expiry;
        final TextView view;
        final TextView revoke;

        Holder(@NonNull View itemView) {
            super(itemView);
            avatar = itemView.findViewById(R.id.item_share_avatar);
            title = itemView.findViewById(R.id.item_share_title);
            expiry = itemView.findViewById(R.id.item_share_expiry);
            view = itemView.findViewById(R.id.item_share_view);
            revoke = itemView.findViewById(R.id.item_share_revoke);
        }
    }
}
