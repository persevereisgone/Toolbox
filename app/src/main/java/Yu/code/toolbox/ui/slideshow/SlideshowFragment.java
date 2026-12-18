package Yu.code.toolbox.ui.slideshow;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.navigation.Navigation;

import com.google.gson.JsonParser;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import Yu.code.toolbox.AccountActivity;
import Yu.code.toolbox.BuildConfig;
import Yu.code.toolbox.R;
import Yu.code.toolbox.databinding.FragmentSlideshowBinding;
import Yu.code.toolbox.sync.AppUpdateManager;
import Yu.code.toolbox.sync.CloudSession;
import Yu.code.toolbox.sync.CloudSyncManager;
import Yu.code.toolbox.ui.common.PageTransitions;
import Yu.code.toolbox.ui.function.FunctionConstants;
import Yu.code.toolbox.ui.function.cookbook.CookBookManager;
import Yu.code.toolbox.ui.function.todo.TodoManager;
import Yu.code.toolbox.ui.settings.UserProfileManager;

/**
 * "我的" is the personal home for account state, local data shortcuts and
 * app preferences. It intentionally mirrors the account centre's visual
 * language instead of the old static profile card.
 */
public class SlideshowFragment extends Fragment {

    private FragmentSlideshowBinding binding;
    private UserProfileManager profileManager;
    private CloudSession cloudSession;
    private boolean syncing;

    public View onCreateView(@NonNull LayoutInflater inflater,
                             ViewGroup container, Bundle savedInstanceState) {

        binding = FragmentSlideshowBinding.inflate(inflater, container, false);
        profileManager = new UserProfileManager(requireContext());
        cloudSession = new CloudSession(requireContext());

        initVersion();
        setupClickListeners();
        refresh();
        return binding.getRoot();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (binding != null) {
            refresh();
        }
    }

    private void refresh() {
        if (binding == null) return;

        boolean loggedIn = cloudSession.isLoggedIn();
        if (loggedIn) {
            String name = !cloudSession.getDisplayName().isEmpty()
                    ? cloudSession.getDisplayName() : profileManager.getUserName();
            binding.mineAccountTitle.setText(name);
            binding.mineAccountSubtitle.setText(
                    cloudSession.getEmail().isEmpty() ? "未绑定邮箱" : cloudSession.getEmail());
            binding.mineAccountStatus.setText(
                    "已连接云端 · " + relativeSync(cloudSession.getLastSyncAt()));
            binding.mineAccountAction.setText("管理");
            binding.mineSyncStatus.setText(relativeSync(cloudSession.getLastSyncAt()));
            binding.mineSyncAction.setText(syncing ? "同步中…" : "立即同步");
        } else {
            binding.mineAccountTitle.setText("登录 Toolbox 账号");
            binding.mineAccountSubtitle.setText("同步待办、菜谱和统计");
            binding.mineAccountStatus.setText("数据保存在本机");
            binding.mineAccountAction.setText("登录");
            binding.mineSyncStatus.setText("登录后自动同步");
            binding.mineSyncAction.setText("去登录");
        }

        loadAvatar(loggedIn);
        refreshCounts();
    }

    private void refreshCounts() {
        Context context = requireContext();
        int todos = new TodoManager(context).getAll().size();
        int recipes = new CookBookManager(context).getAllCookbooks().size();
        binding.mineTodoCount.setText(String.valueOf(todos));
        binding.mineRecipeCount.setText(String.valueOf(recipes));
        binding.mineStatisticsCount.setText(String.valueOf(statisticsCount(context)));
    }

    private int statisticsCount(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("statistics_prefs", Context.MODE_PRIVATE);
        String json = prefs.getString("statistics_sets", "");
        if (json == null || json.trim().isEmpty()) return 0;
        try {
            return JsonParser.parseString(json).getAsJsonArray().size();
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    private String relativeSync(long timestamp) {
        if (timestamp <= 0) return "尚未同步";
        long diff = Math.max(0, System.currentTimeMillis() - timestamp);
        if (diff < 60_000L) return "刚刚同步";
        if (diff < 3_600_000L) return (diff / 60_000L) + " 分钟前同步";
        if (diff < 86_400_000L) return (diff / 3_600_000L) + " 小时前同步";
        if (diff < 172_800_000L) return "昨天同步";
        return new SimpleDateFormat("M月d日", Locale.CHINA).format(new Date(timestamp)) + "同步";
    }

    private void loadAvatar(boolean loggedIn) {
        String avatarPath = profileManager.getUserAvatar();
        File file = avatarPath == null || avatarPath.isEmpty() ? null : new File(avatarPath);
        if (file != null && file.exists()) {
            binding.mineAvatarImage.setImageBitmap(BitmapFactory.decodeFile(file.getAbsolutePath()));
            binding.mineAvatarImage.setVisibility(View.VISIBLE);
            binding.mineAvatarInitial.setVisibility(View.GONE);
            return;
        }

        String name = loggedIn && !cloudSession.getDisplayName().isEmpty()
                ? cloudSession.getDisplayName() : profileManager.getUserName();
        String initial = name == null || name.trim().isEmpty()
                ? "T" : name.trim().substring(0, 1).toUpperCase(Locale.ROOT);
        binding.mineAvatarInitial.setText(initial);
        binding.mineAvatarInitial.setVisibility(View.VISIBLE);
        binding.mineAvatarImage.setVisibility(View.GONE);
    }

    private void initVersion() {
        String version = BuildConfig.VERSION_NAME;
        try {
            PackageInfo packageInfo = requireContext().getPackageManager()
                    .getPackageInfo(requireContext().getPackageName(), 0);
            if (packageInfo.versionName != null && !packageInfo.versionName.isEmpty()) {
                version = packageInfo.versionName;
            }
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        binding.mineVersion.setText("v" + version);
        binding.mineUpdateValue.setText("v" + version);
        binding.mineFooter.setText("Toolbox " + version + " · 为每天的小事设计");
        binding.mineIcp.setText(R.string.app_filing_number);
    }

    private void setupClickListeners() {
        binding.mineAccountCard.setOnClickListener(v -> openAccount());
        binding.mineSyncAction.setOnClickListener(v -> {
            if (!cloudSession.isLoggedIn()) {
                openAccount();
            } else {
                startSync();
            }
        });

        binding.mineTileTodo.setOnClickListener(v ->
                openFunction(FunctionConstants.FUNCTION_TODO));
        binding.mineTileRecipe.setOnClickListener(v ->
                openFunction(FunctionConstants.FUNCTION_COOKBOOK));
        binding.mineTileStatistics.setOnClickListener(v ->
                openFunction(FunctionConstants.FUNCTION_STATISTICS));

        binding.mineItemSettings.setOnClickListener(v ->
                Navigation.findNavController(v).navigate(R.id.nav_settings));
        binding.mineItemChangelog.setOnClickListener(v ->
                openFunction(FunctionConstants.FUNCTION_CHANGELOG));
        binding.mineItemCheckUpdate.setOnClickListener(v -> checkForUpdate());
        binding.mineItemAbout.setOnClickListener(v -> showAbout());
        binding.mineIcp.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://beian.miit.gov.cn/")));
            } catch (Exception ignored) {
                // 没有可用浏览器时保持纯文本展示。
            }
        });
    }

    private void checkForUpdate() {
        if (getActivity() == null) return;
        Toast.makeText(requireContext(), "正在检查更新…", Toast.LENGTH_SHORT).show();
        AppUpdateManager.checkNow(requireActivity(), message -> {
            if (!isAdded()) return;
            if (message != null && message.startsWith("发现新版本")) {
                binding.mineUpdateValue.setText("可更新");
                return;
            }
            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
        });
    }

    private void openAccount() {
        startActivity(new Intent(requireContext(), AccountActivity.class));
    }

    private void startSync() {
        if (syncing) return;
        syncing = true;
        binding.mineSyncAction.setText("同步中…");
        CloudSyncManager.syncNow(requireContext(), new CloudSyncManager.Callback() {
            @Override
            public void onSuccess(String message) {
                syncing = false;
                if (binding == null || !isAdded()) return;
                refresh();
                Toast.makeText(requireContext(), "同步完成", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(String message) {
                syncing = false;
                if (binding == null || !isAdded()) return;
                refresh();
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void openFunction(int layoutId) {
        Bundle args = new Bundle();
        args.putInt("function_id", layoutId);
        PageTransitions.dimOutgoing(requireView());
        PageTransitions.blockTouches(requireActivity());
        Navigation.findNavController(requireView())
                .navigate(R.id.nav_function, args, PageTransitions.pushOptions());
    }

    private void showAbout() {
        String version = binding.mineVersion.getText().toString();
        new AlertDialog.Builder(requireContext())
                .setTitle("关于 Toolbox")
                .setMessage("版本 " + version + "\n\n"
                        + "一个安静、离线优先的随身工具箱。\n"
                        + "待办、菜谱与统计可以在登录后同步到云端。\n\n"
                        + getString(R.string.app_filing_number))
                .setPositiveButton("知道了", null)
                .show();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
