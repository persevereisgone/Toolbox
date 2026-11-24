package Yu.code.toolbox.ui.admin;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import java.util.Arrays;
import java.util.List;

import Yu.code.toolbox.R;
import Yu.code.toolbox.databinding.FragmentAdminUsersBinding;

public class AdminUsersFragment extends Fragment implements AdminActivity.Refreshable {
    private static final int PAGE_SIZE = 20;

    private FragmentAdminUsersBinding binding;
    private AdminUserAdapter adapter;
    private int page = 1;
    private int total;
    private boolean loading;
    private boolean ready;

    private final String[] roleValues = {"", "user", "admin"};
    private final String[] activeValues = {"", "true", "false"};
    private final String[] featureValues = {"", "schedule"};

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentAdminUsersBinding.inflate(inflater, container, false);
        adapter = new AdminUserAdapter(user -> ((AdminActivity) requireActivity()).openUser(user));
        binding.usersList.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.usersList.setAdapter(adapter);

        setupSpinner(binding.usersRole, Arrays.asList("全部角色", "普通用户", "管理员"));
        setupSpinner(binding.usersActive, Arrays.asList("全部状态", "正常", "停用"));
        setupSpinner(binding.usersFeature, Arrays.asList("全部功能", "已开班表"));

        AdapterView.OnItemSelectedListener filter = new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (!ready) return;
                page = 1;
                reload();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        };
        binding.usersRole.setOnItemSelectedListener(filter);
        binding.usersActive.setOnItemSelectedListener(filter);
        binding.usersFeature.setOnItemSelectedListener(filter);

        binding.usersSearchButton.setOnClickListener(v -> {
            page = 1;
            reload();
        });
        binding.usersSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                page = 1;
                reload();
                return true;
            }
            return false;
        });
        binding.usersPrev.setOnClickListener(v -> {
            if (page > 1) {
                page--;
                reload();
            }
        });
        binding.usersNext.setOnClickListener(v -> {
            if (page < lastPage()) {
                page++;
                reload();
            }
        });
        ready = true;
        return binding.getRoot();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (ready) reload();
    }

    @Override
    public void onDestroyView() {
        ready = false;
        super.onDestroyView();
        binding = null;
    }

    private void setupSpinner(Spinner spinner, List<String> labels) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(),
                R.layout.item_admin_spinner, labels);
        adapter.setDropDownViewResource(R.layout.item_admin_spinner);
        spinner.setAdapter(adapter);
    }

    @Override
    public void refresh() {
        reload();
    }

    private int lastPage() {
        return Math.max(1, (int) Math.ceil(total / (double) PAGE_SIZE));
    }

    private void reload() {
        if (binding == null || loading) return;
        loading = true;
        binding.usersStatus.setText("正在加载…");
        binding.usersPrev.setAlpha(page > 1 ? 1f : 0.4f);
        binding.usersNext.setAlpha(page < lastPage() ? 1f : 0.4f);
        String role = roleValues[binding.usersRole.getSelectedItemPosition()];
        String active = activeValues[binding.usersActive.getSelectedItemPosition()];
        String feature = featureValues[binding.usersFeature.getSelectedItemPosition()];
        String search = binding.usersSearch.getText().toString();
        AdminApi.users(requireContext(), search, role, active, feature, page, PAGE_SIZE,
                new AdminApi.Callback<AdminApi.UserPage>() {
                    @Override
                    public void onSuccess(AdminApi.UserPage value) {
                        loading = false;
                        if (binding == null) return;
                        total = value.total;
                        adapter.submit(value.items);
                        binding.usersPage.setText(page + " / " + lastPage());
                        binding.usersStatus.setText(value.total == 0
                                ? "没有匹配的账号" : "共 " + value.total + " 个账号");
                        binding.usersPrev.setAlpha(page > 1 ? 1f : 0.4f);
                        binding.usersNext.setAlpha(page < lastPage() ? 1f : 0.4f);
                    }

                    @Override
                    public void onError(String message) {
                        loading = false;
                        if (binding == null) return;
                        binding.usersStatus.setText(message);
                    }
                });
    }
}
