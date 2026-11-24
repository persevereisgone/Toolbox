package Yu.code.toolbox.ui.admin;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import java.util.List;

import Yu.code.toolbox.R;
import Yu.code.toolbox.databinding.FragmentAdminOverviewBinding;

public class AdminOverviewFragment extends Fragment implements AdminActivity.Refreshable {
    private FragmentAdminOverviewBinding binding;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentAdminOverviewBinding.inflate(inflater, container, false);
        binding.overviewQuickUsers.setOnClickListener(v -> host().openTab(R.id.nav_admin_users));
        binding.overviewQuickShares.setOnClickListener(v -> host().openTab(R.id.nav_admin_shares));
        binding.overviewQuickContent.setOnClickListener(v -> host().openTab(R.id.nav_admin_content));
        binding.overviewQuickAudit.setOnClickListener(v -> host().openTab(R.id.nav_admin_audit));
        binding.overviewAllAudit.setOnClickListener(v -> host().openTab(R.id.nav_admin_audit));
        refresh();
        return binding.getRoot();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }

    private AdminActivity host() {
        return (AdminActivity) requireActivity();
    }

    @Override
    public void refresh() {
        if (binding == null) return;
        binding.overviewStatus.setText("正在加载…");
        AdminApi.overview(requireContext(), new AdminApi.Callback<AdminApi.Overview>() {
            @Override
            public void onSuccess(AdminApi.Overview value) {
                if (binding == null) return;
                binding.overviewUsers.setText(String.valueOf(value.usersTotal));
                binding.overviewUsersHint.setText("近 7 天 +" + value.usersNew7d);
                binding.overviewActive.setText(String.valueOf(value.usersActive));
                binding.overviewItems.setText(String.valueOf(value.itemsTotal));
                binding.overviewDevices.setText(String.valueOf(value.devicesTotal));
                binding.overviewStorage.setText("上传 " + value.uploadsTotal + " 张");
                binding.overviewStatus.setText("");
            }

            @Override
            public void onError(String message) {
                if (binding == null) return;
                binding.overviewStatus.setText(message);
            }
        });
        AdminApi.auditLogs(requireContext(), new AdminApi.Callback<List<AdminApi.Audit>>() {
            @Override
            public void onSuccess(List<AdminApi.Audit> value) {
                if (binding == null) return;
                renderRecent(value);
            }

            @Override
            public void onError(String message) {
                // The metric error above is enough; keep the section empty.
            }
        });
    }

    private void renderRecent(List<AdminApi.Audit> logs) {
        binding.overviewRecent.removeAllViews();
        if (logs.isEmpty()) {
            TextView empty = new TextView(requireContext());
            empty.setText("还没有管理操作");
            empty.setTextColor(requireContext().getColor(R.color.app_text_tertiary));
            empty.setTextSize(11);
            empty.setPadding(AdminFormat.dp(requireContext(), 12),
                    AdminFormat.dp(requireContext(), 14),
                    AdminFormat.dp(requireContext(), 12),
                    AdminFormat.dp(requireContext(), 14));
            binding.overviewRecent.addView(empty);
            return;
        }
        int limit = Math.min(4, logs.size());
        for (int i = 0; i < limit; i++) {
            AdminApi.Audit log = logs.get(i);
            LinearLayout row = new LinearLayout(requireContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(AdminFormat.dp(requireContext(), 12),
                    AdminFormat.dp(requireContext(), 10),
                    AdminFormat.dp(requireContext(), 12),
                    AdminFormat.dp(requireContext(), 10));

            TextView action = new TextView(requireContext());
            action.setText(AdminFormat.actionLabel(log.action));
            action.setTextColor(requireContext().getColor(R.color.app_text_primary));
            action.setTextSize(12);
            LinearLayout.LayoutParams actionParams =
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            row.addView(action, actionParams);

            TextView time = new TextView(requireContext());
            time.setText(AdminFormat.shortTime(log.createdAt));
            time.setTextColor(requireContext().getColor(R.color.app_text_tertiary));
            time.setTextSize(10);
            row.addView(time);

            binding.overviewRecent.addView(row);
            if (i < limit - 1) {
                View divider = new View(requireContext());
                divider.setBackgroundColor(requireContext().getColor(R.color.app_divider_light));
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, AdminFormat.dp(requireContext(), 1));
                params.leftMargin = AdminFormat.dp(requireContext(), 12);
                binding.overviewRecent.addView(divider, params);
            }
        }
    }
}
