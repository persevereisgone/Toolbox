package Yu.code.toolbox.ui.admin;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import java.util.List;

import Yu.code.toolbox.R;
import Yu.code.toolbox.databinding.FragmentAdminContentBinding;

public class AdminContentFragment extends Fragment implements AdminActivity.Refreshable {
    private FragmentAdminContentBinding binding;
    private AdminChangelogAdapter adapter;
    private boolean loading;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentAdminContentBinding.inflate(inflater, container, false);
        adapter = new AdminChangelogAdapter(new AdminChangelogAdapter.Listener() {
            @Override
            public void onEdit(AdminApi.Changelog log) {
                Intent intent = new Intent(requireContext(), AdminLogEditActivity.class);
                intent.putExtra(AdminLogEditActivity.EXTRA_ID, log.id);
                intent.putExtra(AdminLogEditActivity.EXTRA_VERSION, log.version);
                intent.putExtra(AdminLogEditActivity.EXTRA_TITLE, log.title);
                intent.putExtra(AdminLogEditActivity.EXTRA_CONTENT, log.content);
                intent.putExtra(AdminLogEditActivity.EXTRA_PUBLISHED, log.published);
                intent.putExtra(AdminLogEditActivity.EXTRA_SORT, log.sortOrder);
                startActivity(intent);
            }

            @Override
            public void onDelete(AdminApi.Changelog log) {
                confirmDelete(log);
            }
        });
        binding.contentList.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.contentList.setAdapter(adapter);
        binding.contentNew.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), AdminLogEditActivity.class)));
        refresh();
        return binding.getRoot();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (binding != null) refresh();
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
        binding.contentStatus.setText("正在加载…");
        AdminApi.changelog(requireContext(), new AdminApi.Callback<List<AdminApi.Changelog>>() {
            @Override
            public void onSuccess(List<AdminApi.Changelog> value) {
                loading = false;
                if (binding == null) return;
                adapter.submit(value);
                binding.contentStatus.setText(value.isEmpty() ? "还没有更新日志" : "");
            }

            @Override
            public void onError(String message) {
                loading = false;
                if (binding != null) binding.contentStatus.setText(message);
            }
        });
    }

    private void confirmDelete(AdminApi.Changelog log) {
        new AlertDialog.Builder(requireContext())
                .setTitle("删除更新日志")
                .setMessage("删除后官网与 App 将不再显示 " + log.version + "。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, which) -> {
                    binding.contentStatus.setText("正在删除…");
                    AdminApi.deleteChangelog(requireContext(), log.id, new AdminApi.Callback<Void>() {
                        @Override
                        public void onSuccess(Void value) {
                            refresh();
                        }

                        @Override
                        public void onError(String message) {
                            if (binding != null) binding.contentStatus.setText(message);
                        }
                    });
                })
                .show();
    }
}
