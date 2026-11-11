package Yu.code.toolbox.ui.settings;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import java.io.File;
import java.util.Locale;

import Yu.code.toolbox.databinding.FragmentSettingsBinding;

/**
 * Device-level preferences.
 *
 * <p>Account, profile, sync and version information now live in the
 * standalone account page and the "我的" tab, so this page only keeps
 * settings that affect the app on this device.</p>
 */
public class SettingsFragment extends Fragment {

    private FragmentSettingsBinding binding;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             ViewGroup container, Bundle savedInstanceState) {
        binding = FragmentSettingsBinding.inflate(inflater, container, false);
        setupListeners();
        updateSummary();
        return binding.getRoot();
    }

    private void setupListeners() {
        binding.itemTheme.setOnClickListener(v -> showThemeDialog());
        binding.itemStartPage.setOnClickListener(v -> showStartPageDialog());
        binding.itemClearCache.setOnClickListener(v -> confirmClearCache());
    }

    private void updateSummary() {
        if (binding == null) return;
        binding.textThemeValue.setText(SettingsPreferences.themeLabel(requireContext()));
        binding.textStartPageValue.setText(SettingsPreferences.startPageLabel(requireContext()));
        binding.textCacheSize.setText(formatSize(cacheSize()));
    }

    private void showThemeDialog() {
        String[] labels = {"跟随系统", "浅色", "深色"};
        int checked = SettingsPreferences.getThemeMode(requireContext());
        new AlertDialog.Builder(requireContext())
                .setTitle("主题外观")
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    SettingsPreferences.setThemeMode(requireContext(), which);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showStartPageDialog() {
        String[] labels = {"首页", "我的"};
        int checked = SettingsPreferences.getStartPage(requireContext());
        new AlertDialog.Builder(requireContext())
                .setTitle("启动页面")
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    SettingsPreferences.setStartPage(requireContext(), which);
                    updateSummary();
                    Toast.makeText(requireContext(), "下次启动时生效", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmClearCache() {
        long size = cacheSize();
        String message = size == 0
                ? "当前没有可清理的缓存。"
                : "将删除 " + formatSize(size) + " 的图片和临时文件，不影响账号与本机数据。";
        new AlertDialog.Builder(requireContext())
                .setTitle("清除缓存")
                .setMessage(message)
                .setPositiveButton("清除", (dialog, which) -> {
                    clearCache();
                    updateSummary();
                    Toast.makeText(requireContext(), "缓存已清除", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private long cacheSize() {
        long total = sizeOf(requireContext().getCacheDir());
        File external = requireContext().getExternalCacheDir();
        if (external != null) {
            total += sizeOf(external);
        }
        return total;
    }

    private long sizeOf(@Nullable File file) {
        if (file == null || !file.exists()) return 0;
        if (file.isFile()) return file.length();
        long total = 0;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                total += sizeOf(child);
            }
        }
        return total;
    }

    private void clearCache() {
        deleteContents(requireContext().getCacheDir());
        File external = requireContext().getExternalCacheDir();
        if (external != null) {
            deleteContents(external);
        }
    }

    private void deleteContents(@Nullable File directory) {
        if (directory == null || !directory.exists()) return;
        File[] children = directory.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) {
                deleteContents(child);
            }
            //noinspection ResultOfMethodCallIgnored
            child.delete();
        }
    }

    private String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.getDefault(), "%.0f KB", kb);
        double mb = kb / 1024.0;
        return String.format(Locale.getDefault(), "%.1f MB", mb);
    }

    @Override
    public void onResume() {
        super.onResume();
        updateSummary();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
