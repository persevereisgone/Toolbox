package Yu.code.toolbox.ui.admin;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import Yu.code.toolbox.R;
import Yu.code.toolbox.databinding.ActivityAdminUserDetailBinding;
import Yu.code.toolbox.sync.CloudSession;

public class AdminUserDetailActivity extends AppCompatActivity {
    public static final String EXTRA_USER = "admin_user";

    private ActivityAdminUserDetailBinding binding;
    private AdminApi.AdminUser user;
    private boolean bindingSwitch;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CloudSession session = new CloudSession(this);
        if (!session.isLoggedIn() || !session.isAdmin()) {
            finish();
            return;
        }
        binding = ActivityAdminUserDetailBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        configureSystemBars();
        user = parse(getIntent().getStringExtra(EXTRA_USER));
        if (user == null) {
            finish();
            return;
        }
        binding.detailBack.setOnClickListener(v -> finish());
        binding.detailRoleButton.setOnClickListener(v -> toggleRole());
        binding.detailActiveButton.setOnClickListener(v -> toggleActive());
        binding.detailDeleteButton.setOnClickListener(v -> confirmDelete());
        binding.detailResetButton.setOnClickListener(v -> showResetCredentials());
        binding.detailScheduleView.setOnClickListener(v -> openSchedule());
        binding.detailScheduleSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (bindingSwitch) return;
            setSchedule(checked);
        });
        render();
    }

    private AdminApi.AdminUser parse(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        try {
            JsonObject row = JsonParser.parseString(raw).getAsJsonObject();
            AdminApi.AdminUser value = new AdminApi.AdminUser();
            value.id = string(row, "id");
            value.email = string(row, "email");
            value.displayName = string(row, "display_name");
            value.role = string(row, "role");
            value.active = !row.has("is_active") || row.get("is_active").getAsBoolean();
            value.createdAt = string(row, "created_at");
            value.lastLoginAt = string(row, "last_login_at");
            value.deviceCount = row.has("device_count") ? row.get("device_count").getAsInt() : 0;
            value.itemCount = row.has("item_count") ? row.get("item_count").getAsInt() : 0;
            value.hasSharedSchedule = row.has("has_shared_schedule")
                    && row.get("has_shared_schedule").getAsBoolean();
            if (row.has("features") && row.get("features").isJsonArray()) {
                for (com.google.gson.JsonElement feature : row.getAsJsonArray("features")) {
                    if (feature.isJsonPrimitive()) value.features.add(feature.getAsString());
                }
            }
            return value;
        } catch (Exception exception) {
            return null;
        }
    }

    private String string(JsonObject row, String key) {
        return row.has(key) && !row.get(key).isJsonNull() ? row.get(key).getAsString() : "";
    }

    private void render() {
        String name = user.displayName.isEmpty() ? user.email : user.displayName;
        binding.detailAvatar.setText(name.isEmpty() ? "U" : name.substring(0, 1).toUpperCase());
        binding.detailName.setText(name);
        binding.detailEmail.setText(user.email);
        binding.detailStatusBadge.setText(user.active ? "正常" : "停用");
        binding.detailStatusBadge.setTextColor(ContextCompat.getColor(this,
                user.active ? R.color.app_success : R.color.app_danger));
        binding.detailStatusBadge.setBackgroundResource(user.active
                ? R.drawable.account_status_bg : R.drawable.account_danger_bg);
        binding.detailRoleValue.setText(AdminFormat.roleLabel(user.role));
        binding.detailCreated.setText(AdminFormat.day(user.createdAt));
        binding.detailLastLogin.setText(user.lastLoginAt.isEmpty()
                ? "从未登录" : AdminFormat.shortTime(user.lastLoginAt));
        binding.detailCounts.setText(user.itemCount + " 条 / " + user.deviceCount + " 台");
        binding.detailRoleButton.setText("admin".equals(user.role) ? "撤销管理员" : "设为管理员");
        binding.detailActiveButton.setText(user.active ? "停用账号" : "启用账号");
        binding.detailScheduleHint.setText(user.hasSchedule()
                ? "已开放 · 可导入与编辑自己的班表" : "账号级授权，默认关闭");
        binding.detailScheduleView.setAlpha(user.hasSchedule() ? 1f : 0.4f);
        bindingSwitch = true;
        binding.detailScheduleSwitch.setChecked(user.hasSchedule());
        bindingSwitch = false;
    }

    private void toggleRole() {
        String target = "admin".equals(user.role) ? "user" : "admin";
        binding.detailMessage.setText("正在保存…");
        AdminApi.patchUser(this, user.id, null, target, new AdminApi.Callback<Void>() {
            @Override
            public void onSuccess(Void value) {
                user.role = target;
                binding.detailMessage.setText("");
                render();
                Toast.makeText(AdminUserDetailActivity.this, "角色已更新", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(String message) {
                binding.detailMessage.setText(message);
            }
        });
    }

    private void toggleActive() {
        boolean target = !user.active;
        String title = target ? "启用账号" : "停用账号";
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(target
                        ? "启用后账号可继续登录；之前创建的班表共享会自动恢复。"
                        : "停用后账号无法登录，班表共享对查看方立即失效；共享关系会保留。")
                .setNegativeButton("取消", null)
                .setPositiveButton(title, (dialog, which) -> {
                    binding.detailMessage.setText("正在保存…");
                    AdminApi.patchUser(this, user.id, target, null, new AdminApi.Callback<Void>() {
                        @Override
                        public void onSuccess(Void value) {
                            user.active = target;
                            binding.detailMessage.setText("");
                            render();
                            Toast.makeText(AdminUserDetailActivity.this, "状态已更新",
                                    Toast.LENGTH_SHORT).show();
                        }

                        @Override
                        public void onError(String message) {
                            binding.detailMessage.setText(message);
                        }
                    });
                })
                .show();
    }

    private void confirmDelete() {
        new AlertDialog.Builder(this)
                .setTitle("删除账号")
                .setMessage("将删除该账号及其全部同步数据、共享关系，且不可恢复。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, which) -> {
                    binding.detailMessage.setText("正在删除…");
                    AdminApi.deleteUser(this, user.id, new AdminApi.Callback<Void>() {
                        @Override
                        public void onSuccess(Void value) {
                            Toast.makeText(AdminUserDetailActivity.this, "账号已删除",
                                    Toast.LENGTH_SHORT).show();
                            finish();
                        }

                        @Override
                        public void onError(String message) {
                            binding.detailMessage.setText(message);
                        }
                    });
                })
                .show();
    }

    private void setSchedule(boolean enabled) {
        binding.detailMessage.setText("正在保存…");
        AdminApi.setScheduleFeature(this, user.id, enabled, new AdminApi.Callback<Void>() {
            @Override
            public void onSuccess(Void value) {
                if (enabled) {
                    if (!user.features.contains("schedule")) user.features.add("schedule");
                } else {
                    user.features.remove("schedule");
                }
                binding.detailMessage.setText("");
                render();
            }

            @Override
            public void onError(String message) {
                binding.detailMessage.setText(message);
                bindingSwitch = true;
                binding.detailScheduleSwitch.setChecked(!enabled);
                bindingSwitch = false;
            }
        });
    }

    private void showResetCredentials() {
        View content = LayoutInflater.from(this)
                .inflate(R.layout.dialog_admin_reset_credentials, null, false);
        TextView current = content.findViewById(R.id.reset_current_email);
        EditText emailInput = content.findViewById(R.id.reset_email);
        CheckBox resetPassword = content.findViewById(R.id.reset_password);
        current.setText("当前登录邮箱：" + user.email);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("重置登录账号")
                .setView(content)
                .setNegativeButton("取消", null)
                .setPositiveButton("确认重置", null)
                .create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String email = emailInput.getText().toString().trim();
                boolean reset = resetPassword.isChecked();
                if (email.isEmpty() && !reset) {
                    Toast.makeText(this, "至少修改登录邮箱或重置密码", Toast.LENGTH_SHORT).show();
                    return;
                }
                v.setEnabled(false);
                ((TextView) v).setText("正在重置…");
                AdminApi.resetCredentials(this, user.id, email, reset,
                        new AdminApi.Callback<AdminApi.CredentialReset>() {
                            @Override
                            public void onSuccess(AdminApi.CredentialReset value) {
                                dialog.dismiss();
                                user.email = value.email;
                                binding.detailEmail.setText(value.email);
                                showResetResult(value);
                            }

                            @Override
                            public void onError(String message) {
                                v.setEnabled(true);
                                ((TextView) v).setText("确认重置");
                                binding.detailMessage.setText(message);
                            }
                        });
            });
        });
        dialog.show();
    }

    private void showResetResult(AdminApi.CredentialReset value) {
        boolean hasPassword = value.temporaryPassword != null
                && !value.temporaryPassword.isEmpty();
        String message = "登录邮箱：" + value.email
                + (hasPassword ? "\n\n临时密码：" + value.temporaryPassword : "")
                + (hasPassword ? "\n\n请只发给用户本人；关闭后不会再次显示。" : "");
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("账号已重置")
                .setMessage(message);
        if (hasPassword) {
            builder.setPositiveButton("复制密码", (dialog, which) -> {
                ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                clipboard.setPrimaryClip(ClipData.newPlainText("临时密码", value.temporaryPassword));
                Toast.makeText(this, "临时密码已复制", Toast.LENGTH_SHORT).show();
            });
            builder.setNegativeButton("关闭", null);
        } else {
            builder.setPositiveButton("完成", null);
        }
        builder.show();
    }

    private void openSchedule() {
        if (!user.hasSchedule()) {
            Toast.makeText(this, "该账号尚未开放班表功能", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(this, AdminScheduleActivity.class);
        intent.putExtra(AdminScheduleActivity.EXTRA_USER_ID, user.id);
        intent.putExtra(AdminScheduleActivity.EXTRA_USER_NAME,
                user.displayName.isEmpty() ? user.email : user.displayName);
        startActivity(intent);
    }

    private void configureSystemBars() {
        boolean night = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        getWindow().setStatusBarColor(ContextCompat.getColor(this, R.color.app_bg));
        getWindow().setNavigationBarColor(ContextCompat.getColor(this, R.color.app_bg));
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .setAppearanceLightStatusBars(!night);
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .setAppearanceLightNavigationBars(!night);
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(0, bars.top, 0, bars.bottom);
            return insets;
        });
    }
}
