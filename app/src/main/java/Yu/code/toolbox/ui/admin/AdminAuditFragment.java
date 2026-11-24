package Yu.code.toolbox.ui.admin;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import java.util.List;

import Yu.code.toolbox.databinding.FragmentAdminAuditBinding;

public class AdminAuditFragment extends Fragment implements AdminActivity.Refreshable {
    private FragmentAdminAuditBinding binding;
    private AdminAuditAdapter adapter;
    private boolean loading;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentAdminAuditBinding.inflate(inflater, container, false);
        adapter = new AdminAuditAdapter();
        binding.auditList.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.auditList.setAdapter(adapter);
        refresh();
        return binding.getRoot();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }

    @Override
    public void refresh() {
        if (binding == null || loading) return;
        loading = true;
        binding.auditStatus.setText("正在加载…");
        AdminApi.auditLogs(requireContext(), new AdminApi.Callback<List<AdminApi.Audit>>() {
            @Override
            public void onSuccess(List<AdminApi.Audit> value) {
                loading = false;
                if (binding == null) return;
                adapter.submit(value);
                binding.auditStatus.setText(value.isEmpty() ? "还没有管理操作" : "");
            }

            @Override
            public void onError(String message) {
                loading = false;
                if (binding != null) binding.auditStatus.setText(message);
            }
        });
    }
}
