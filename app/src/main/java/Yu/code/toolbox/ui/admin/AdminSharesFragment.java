package Yu.code.toolbox.ui.admin;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Spinner;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import Yu.code.toolbox.R;
import Yu.code.toolbox.databinding.FragmentAdminSharesBinding;

public class AdminSharesFragment extends Fragment implements AdminActivity.Refreshable {
    private static final int[] EXPIRY_DAYS = {0, 7, 30, 90};

    private FragmentAdminSharesBinding binding;
    private AdminShareAdapter adapter;
    private final List<AdminApi.AdminUser> owners = new ArrayList<>();
    private final List<AdminApi.AdminUser> viewers = new ArrayList<>();
    private boolean loading;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentAdminSharesBinding.inflate(inflater, container, false);
        adapter = new AdminShareAdapter(new AdminShareAdapter.Listener() {
            @Override
            public void onView(AdminApi.Share share) {
                ((AdminActivity) requireActivity()).openSchedule(share.ownerId, share.ownerName);
            }

            @Override
            public void onRevoke(AdminApi.Share share) {
                confirmRevoke(share);
            }
        });
        binding.sharesList.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.sharesList.setAdapter(adapter);
        binding.sharesExpiry.setAdapter(spinner(Arrays.asList("永久有效", "7 天", "30 天", "90 天")));
        binding.sharesCreate.setOnClickListener(v -> createShare());
        refresh();
        return binding.getRoot();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }

    private ArrayAdapter<String> spinner(List<String> labels) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(),
                R.layout.item_admin_spinner, labels);
        adapter.setDropDownViewResource(R.layout.item_admin_spinner);
        return adapter;
    }

    @Override
    public void refresh() {
        if (binding == null || loading) return;
        loading = true;
        binding.sharesStatus.setText("正在加载…");
        AdminApi.users(requireContext(), "", null, "true", "schedule", 1, 100,
                new AdminApi.Callback<AdminApi.UserPage>() {
                    @Override
                    public void onSuccess(AdminApi.UserPage value) {
                        owners.clear();
                        owners.addAll(value.items);
                        if (binding == null) return;
                        List<String> labels = new ArrayList<>();
                        for (AdminApi.AdminUser user : owners) labels.add(label(user));
                        if (labels.isEmpty()) labels.add("没有已开放班表的账号");
                        binding.sharesOwner.setAdapter(spinner(labels));
                        loadViewers();
                    }

                    @Override
                    public void onError(String message) {
                        loading = false;
                        if (binding != null) binding.sharesStatus.setText(message);
                    }
                });
    }

    private void loadViewers() {
        AdminApi.users(requireContext(), "", null, "true", null, 1, 100,
                new AdminApi.Callback<AdminApi.UserPage>() {
                    @Override
                    public void onSuccess(AdminApi.UserPage value) {
                        viewers.clear();
                        viewers.addAll(value.items);
                        if (binding == null) return;
                        List<String> labels = new ArrayList<>();
                        for (AdminApi.AdminUser user : viewers) labels.add(label(user));
                        if (labels.isEmpty()) labels.add("没有可共享的账号");
                        binding.sharesViewer.setAdapter(spinner(labels));
                        loadShares();
                    }

                    @Override
                    public void onError(String message) {
                        loading = false;
                        if (binding != null) binding.sharesStatus.setText(message);
                    }
                });
    }

    private void loadShares() {
        AdminApi.shares(requireContext(), new AdminApi.Callback<List<AdminApi.Share>>() {
            @Override
            public void onSuccess(List<AdminApi.Share> value) {
                loading = false;
                if (binding == null) return;
                adapter.submit(value);
                binding.sharesCount.setText(value.size() + " 条");
                binding.sharesStatus.setText(value.isEmpty() ? "还没有只读共享" : "");
            }

            @Override
            public void onError(String message) {
                loading = false;
                if (binding != null) binding.sharesStatus.setText(message);
            }
        });
    }

    private void createShare() {
        if (owners.isEmpty() || viewers.isEmpty()) {
            binding.sharesStatus.setText("先选择班表所属和查看账号");
            return;
        }
        int ownerIndex = binding.sharesOwner.getSelectedItemPosition();
        int viewerIndex = binding.sharesViewer.getSelectedItemPosition();
        if (ownerIndex < 0 || ownerIndex >= owners.size()
                || viewerIndex < 0 || viewerIndex >= viewers.size()) {
            return;
        }
        AdminApi.AdminUser owner = owners.get(ownerIndex);
        AdminApi.AdminUser viewer = viewers.get(viewerIndex);
        if (owner.id.equals(viewer.id)) {
            binding.sharesStatus.setText("不能把班表共享给账号本人");
            return;
        }
        int days = EXPIRY_DAYS[binding.sharesExpiry.getSelectedItemPosition()];
        binding.sharesStatus.setText("正在创建…");
        AdminApi.createShare(requireContext(), owner.id, viewer.id, AdminApi.nextExpiry(days),
                new AdminApi.Callback<Void>() {
                    @Override
                    public void onSuccess(Void value) {
                        binding.sharesStatus.setText("");
                        refresh();
                    }

                    @Override
                    public void onError(String message) {
                        binding.sharesStatus.setText(message);
                    }
                });
    }

    private void confirmRevoke(AdminApi.Share share) {
        new AlertDialog.Builder(requireContext())
                .setTitle("撤销共享")
                .setMessage("撤销后，该账号立即无法查看这份班表。")
                .setNegativeButton("取消", null)
                .setPositiveButton("撤销", (dialog, which) -> {
                    binding.sharesStatus.setText("正在撤销…");
                    AdminApi.deleteShare(requireContext(), share.id, new AdminApi.Callback<Void>() {
                        @Override
                        public void onSuccess(Void value) {
                            binding.sharesStatus.setText("");
                            refresh();
                        }

                        @Override
                        public void onError(String message) {
                            binding.sharesStatus.setText(message);
                        }
                    });
                })
                .show();
    }

    private String label(AdminApi.AdminUser user) {
        String name = user.displayName.isEmpty() ? user.email : user.displayName;
        return name + " · " + user.email;
    }
}
