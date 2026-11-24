package Yu.code.toolbox;

import androidx.appcompat.app.AlertDialog;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.content.Intent;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;

import java.text.SimpleDateFormat;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import Yu.code.toolbox.databinding.ActivityAccountBinding;
import Yu.code.toolbox.databinding.DialogEditProfileBinding;
import Yu.code.toolbox.databinding.DialogServerBinding;
import Yu.code.toolbox.databinding.ItemAccountDeviceBinding;
import Yu.code.toolbox.sync.AccountRepository;
import Yu.code.toolbox.sync.CloudApiClient;
import Yu.code.toolbox.sync.CloudSession;
import Yu.code.toolbox.sync.CloudSyncManager;
import Yu.code.toolbox.sync.SyncPolicyStore;
import Yu.code.toolbox.sync.SyncStatusStore;
import Yu.code.toolbox.ui.admin.AdminActivity;
import Yu.code.toolbox.ui.settings.SettingsPreferences;
import Yu.code.toolbox.ui.function.cookbook.CookBookManager;
import Yu.code.toolbox.ui.function.todo.TodoManager;

/**
 * Standalone account flow: sign in, sign up, profile, policy, security and
 * account lifecycle. The visual language follows the account design board.
 */
public class AccountActivity extends AppCompatActivity {
    public static final String EXTRA_SHOW_REGISTER = "show_register";

    private ActivityAccountBinding binding;
    private AccountRepository repository;
    private CloudSession session;
    private SyncPolicyStore policies;

    private String pendingUserId;
    private String selectedPolicy = SyncPolicyStore.POLICY_MERGE;
    private boolean policyFromCenter;
    private int logoutChoice;
    private boolean loginPasswordVisible;
    private boolean registerPasswordVisible;
    private boolean busy;
    private boolean cloudPolicySyncPending;
    private int policySyncRetries;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SettingsPreferences.applyTheme(this);
        super.onCreate(savedInstanceState);
        binding = ActivityAccountBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        repository = new AccountRepository(this);
        session = new CloudSession(this);
        policies = new SyncPolicyStore(this);

        configureSystemBars();
        bindLogin();
        bindRegister();
        bindCenter();
        bindPassword();
        bindDevices();
        bindDelete();
        bindSheets();
        configureBack();

        if (getIntent().getBooleanExtra(EXTRA_SHOW_REGISTER, false)) {
            showRegister();
        } else if (session.isLoggedIn()) {
            showCenter();
        } else {
            showLogin();
        }
    }

    private void configureSystemBars() {
        boolean night = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        getWindow().setStatusBarColor(ContextCompat.getColor(this, R.color.app_bg));
        getWindow().setNavigationBarColor(ContextCompat.getColor(this, R.color.app_surface));
        WindowInsetsControllerCompat controller =
                new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(!night);
        controller.setAppearanceLightNavigationBars(!night);

        // Android 15 draws app content edge-to-edge by default. Reserve the
        // status-bar area so the back button and page label never sit under it.
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(0, bars.top, 0, 0);
            return insets;
        });
    }

    private void configureBack() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (binding.sheetContainer.getVisibility() == View.VISIBLE) {
                    if (policyFromCenter
                            || binding.sheetLogout.getRoot().getVisibility() == View.VISIBLE) {
                        hideSheet();
                    }
                    return;
                }
                if (binding.screenLogin.getRoot().getVisibility() == View.VISIBLE
                        || binding.screenCenter.getRoot().getVisibility() == View.VISIBLE) {
                    finish();
                } else if (binding.screenRegister.getRoot().getVisibility() == View.VISIBLE) {
                    showLogin();
                } else {
                    showCenter();
                }
            }
        });
    }

    private void showOnly(View visible) {
        binding.screenLogin.getRoot().setVisibility(View.GONE);
        binding.screenRegister.getRoot().setVisibility(View.GONE);
        binding.screenCenter.getRoot().setVisibility(View.GONE);
        binding.screenPassword.getRoot().setVisibility(View.GONE);
        binding.screenDevices.getRoot().setVisibility(View.GONE);
        binding.screenDelete.getRoot().setVisibility(View.GONE);
        visible.setVisibility(View.VISIBLE);
        hideSheet();
        hideKeyboard();
    }

    private void showLogin() {
        showOnly(binding.screenLogin.getRoot());
        binding.screenLogin.loginError.setVisibility(View.GONE);
        binding.screenLogin.loginEmail.setText(session.getEmail());
        binding.screenLogin.loginPassword.setText("");
        binding.screenLogin.loginBaseUrl.setText(baseLabel());
        setBusy(binding.screenLogin.loginSubmit, false);
    }

    private void showRegister() {
        showOnly(binding.screenRegister.getRoot());
        binding.screenRegister.registerError.setVisibility(View.GONE);
        setBusy(binding.screenRegister.registerSubmit, false);
    }

    private void showCenter() {
        showOnly(binding.screenCenter.getRoot());
        renderCenter();
        loadProfile();
        loadDevices(false);
    }

    private void showPassword() {
        showOnly(binding.screenPassword.getRoot());
        binding.screenPassword.passwordError.setVisibility(View.GONE);
        binding.screenPassword.passwordCurrent.setText("");
        binding.screenPassword.passwordNew.setText("");
        binding.screenPassword.passwordConfirm.setText("");
        setBusy(binding.screenPassword.passwordSubmit, false);
    }

    private void showDevices() {
        showOnly(binding.screenDevices.getRoot());
        loadDevices(true);
    }

    private void showDelete() {
        showOnly(binding.screenDelete.getRoot());
        binding.screenDelete.deleteError.setVisibility(View.GONE);
        binding.screenDelete.deletePassword.setText("");
        binding.screenDelete.deleteConfirm.setText("");
        binding.screenDelete.deletePassword.setText("");
        setBusy(binding.screenDelete.deleteSubmit, false);
    }

    // ---------------------------------------------------------------- login

    private void bindLogin() {
        binding.screenLogin.loginBack.setOnClickListener(v -> finish());
        binding.screenLogin.loginRegisterLink.setOnClickListener(v -> showRegister());
        binding.screenLogin.loginSubmit.setOnClickListener(v -> submitLogin());
        binding.screenLogin.loginAdvanced.setOnClickListener(v -> showServerDialog());
        binding.screenLogin.loginPasswordToggle.setOnClickListener(v -> {
            loginPasswordVisible = !loginPasswordVisible;
            togglePassword(binding.screenLogin.loginPassword,
                    binding.screenLogin.loginPasswordToggle, loginPasswordVisible);
        });
    }

    private void submitLogin() {
        if (busy) return;
        String email = text(binding.screenLogin.loginEmail);
        String password = text(binding.screenLogin.loginPassword);
        if (!isEmail(email)) {
            showError(binding.screenLogin.loginError, "请输入有效的邮箱地址");
            return;
        }
        if (password.isEmpty()) {
            showError(binding.screenLogin.loginError, "请输入密码");
            return;
        }
        hideError(binding.screenLogin.loginError);
        setBusy(binding.screenLogin.loginSubmit, true);
        repository.login(email, password, new AccountRepository.Callback<CloudApiClient.AuthResult>() {
            @Override
            public void onSuccess(CloudApiClient.AuthResult value) {
                setBusy(binding.screenLogin.loginSubmit, false);
                afterAuth(value.user);
            }

            @Override
            public void onError(String message) {
                setBusy(binding.screenLogin.loginSubmit, false);
                showError(binding.screenLogin.loginError, message);
            }
        });
    }

    private void afterAuth(CloudApiClient.UserProfile user) {
        pendingUserId = user == null || TextUtils.isEmpty(user.id) ? session.getUserId() : user.id;
        if (TextUtils.isEmpty(pendingUserId)) {
            pendingUserId = session.getEmail();
        }
        if (policies.shouldAsk(pendingUserId)) {
            policyFromCenter = false;
            selectedPolicy = localDataCount() > 0
                    ? SyncPolicyStore.POLICY_MERGE : SyncPolicyStore.POLICY_CLOUD;
            showPolicySheet();
        } else {
            String policy = policies.getPolicy();
            if (SyncPolicyStore.POLICY_ASK.equals(policy)) {
                policy = localDataCount() > 0
                        ? SyncPolicyStore.POLICY_MERGE : SyncPolicyStore.POLICY_CLOUD;
            }
            applyPolicyAndSync(policy, pendingUserId, policies.getPolicy() != null);
        }
    }

    // ------------------------------------------------------------- register

    private void bindRegister() {
        binding.screenRegister.registerBack.setOnClickListener(v -> showLogin());
        binding.screenRegister.registerLoginLink.setOnClickListener(v -> showLogin());
        binding.screenRegister.registerSubmit.setOnClickListener(v -> submitRegister());
        binding.screenRegister.registerPasswordToggle.setOnClickListener(v -> {
            registerPasswordVisible = !registerPasswordVisible;
            togglePassword(binding.screenRegister.registerPassword,
                    binding.screenRegister.registerPasswordToggle, registerPasswordVisible);
        });
    }

    private void submitRegister() {
        if (busy) return;
        String name = text(binding.screenRegister.registerName);
        String email = text(binding.screenRegister.registerEmail);
        String password = text(binding.screenRegister.registerPassword);
        String confirm = text(binding.screenRegister.registerConfirm);
        if (name.isEmpty()) {
            showError(binding.screenRegister.registerError, "请先填写昵称");
            return;
        }
        if (!isEmail(email)) {
            showError(binding.screenRegister.registerError, "请输入有效的邮箱地址");
            return;
        }
        if (password.length() < 8) {
            showError(binding.screenRegister.registerError, "密码至少 8 位");
            return;
        }
        if (!password.equals(confirm)) {
            showError(binding.screenRegister.registerError, "两次输入的密码不一致");
            return;
        }
        if (!binding.screenRegister.registerAgree.isChecked()) {
            showError(binding.screenRegister.registerError, "请先同意用户协议和隐私政策");
            return;
        }
        hideError(binding.screenRegister.registerError);
        setBusy(binding.screenRegister.registerSubmit, true);
        repository.register(name, email, password, new AccountRepository.Callback<CloudApiClient.AuthResult>() {
            @Override
            public void onSuccess(CloudApiClient.AuthResult value) {
                setBusy(binding.screenRegister.registerSubmit, false);
                afterAuth(value.user);
            }

            @Override
            public void onError(String message) {
                setBusy(binding.screenRegister.registerSubmit, false);
                showError(binding.screenRegister.registerError, message);
            }
        });
    }

    // --------------------------------------------------------------- center

    private void bindCenter() {
        binding.screenCenter.centerBack.setOnClickListener(v -> finish());
        binding.screenCenter.centerSettings.setOnClickListener(v -> showServerDialog());
        binding.screenCenter.centerEdit.setOnClickListener(v -> showEditProfileDialog());
        binding.screenCenter.centerEditRow.setOnClickListener(v -> showEditProfileDialog());
        binding.screenCenter.centerPasswordRow.setOnClickListener(v -> showPassword());
        binding.screenCenter.centerDevicesRow.setOnClickListener(v -> showDevices());
        binding.screenCenter.centerSyncPolicyRow.setOnClickListener(v -> showCenterPolicySheet());
        binding.screenCenter.centerSyncNow.setOnClickListener(v -> syncNow());
        binding.screenCenter.centerLogoutRow.setOnClickListener(v -> showLogoutSheet());
        binding.screenCenter.centerDeleteRow.setOnClickListener(v -> showDelete());
        binding.screenCenter.centerAdminRow.setOnClickListener(v ->
                startActivity(new Intent(this, AdminActivity.class)));
    }

    private void renderCenter() {
        String email = session.getEmail();
        String name = session.getDisplayName();
        if (TextUtils.isEmpty(name)) {
            name = email.contains("@") ? email.substring(0, email.indexOf('@')) : "Toolbox 用户";
        }
        binding.screenCenter.centerName.setText(name);
        binding.screenCenter.centerEmail.setText(email);
        binding.screenCenter.centerAvatar.setText(initial(name));
        binding.screenCenter.centerSyncStatus.setText(syncStatusText());
        SyncStatusStore status = new SyncStatusStore(this);
        SyncStatusStore.Pending pending = status.pending();
        boolean recentFailure = !TextUtils.isEmpty(status.getLastError())
                && System.currentTimeMillis() - status.getLastErrorAt() < 10 * 60 * 1000L;
        binding.screenCenter.centerStorage.setText(recentFailure
                ? "最近失败：" + status.getLastError()
                : pending.total() == 0 ? "云端同步已开启" : pending.summary());
        binding.screenCenter.centerPolicyValue.setText(policyLabel(policies.getPolicy()));
        binding.screenCenter.centerAdminSection.setVisibility(
                session.isAdmin() ? View.VISIBLE : View.GONE);
    }

    private String syncStatusText() {
        long last = session.getLastSyncAt();
        SyncStatusStore status = new SyncStatusStore(this);
        String when = last <= 0 ? "尚未同步" : relativeSyncTime(last) + "同步";
        if (!TextUtils.isEmpty(status.getLastError())
                && System.currentTimeMillis() - status.getLastErrorAt() < 10 * 60 * 1000L) {
            return when + " · 上次失败";
        }
        SyncStatusStore.Pending pending = status.pending();
        if (pending.total() > 0) return when + " · " + pending.summary();
        return when + " · 已是最新";
    }

    private String relativeSyncTime(long last) {
        long diff = Math.max(0, System.currentTimeMillis() - last);
        if (diff < 60_000L) return "刚刚";
        if (diff < 3_600_000L) return (diff / 60_000L) + " 分钟前";
        if (diff < 86_400_000L) return (diff / 3_600_000L) + " 小时前";
        if (diff < 172_800_000L) return "昨天";
        return new SimpleDateFormat("M月d日", Locale.CHINA).format(new Date(last));
    }

    private void loadProfile() {
        if (!session.isLoggedIn()) return;
        repository.loadProfile(new AccountRepository.Callback<CloudApiClient.UserProfile>() {
            @Override
            public void onSuccess(CloudApiClient.UserProfile value) {
                session.saveProfile(value);
                renderCenter();
            }

            @Override
            public void onError(String message) {
                // Cached profile is enough for the account overview.
            }
        });
    }

    private void syncNow() {
        runSync();
    }

    private void syncAfterPolicy(String policy) {
        cloudPolicySyncPending = SyncPolicyStore.POLICY_CLOUD.equals(policy);
        policySyncRetries = 0;
        runSync();
    }

    private void runSync() {
        binding.screenCenter.centerSyncStatus.setText("正在同步…");
        boolean restoreOnFailure = cloudPolicySyncPending || repository.hasPendingCloudSnapshot();
        CloudSyncManager.syncNow(this, new CloudSyncManager.Callback() {
            @Override
            public void onSuccess(String message) {
                if (restoreOnFailure) {
                    cloudPolicySyncPending = false;
                    repository.commitPolicySnapshot(new AccountRepository.Callback<Void>() {
                        @Override
                        public void onSuccess(Void value) {
                        }

                        @Override
                        public void onError(String error) {
                            // The cloud copy is already active; a stale snapshot is harmless.
                        }
                    });
                }
                binding.screenCenter.centerSyncStatus.setText(syncStatusText());
                Toast.makeText(AccountActivity.this, message, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(String message) {
                boolean busy = message != null && message.contains("同步正在进行中");
                if (restoreOnFailure && busy && policySyncRetries < 15) {
                    policySyncRetries++;
                    mainHandler.postDelayed(() -> runSync(), 1000L);
                    return;
                }
                if (restoreOnFailure) {
                    // CloudSyncManager restores the snapshot before invoking
                    // this callback, so only refresh the visible state here.
                    cloudPolicySyncPending = false;
                    if (!session.isLoggedIn()) {
                        showLogin();
                    } else {
                        showCenter();
                    }
                    Toast.makeText(AccountActivity.this, message, Toast.LENGTH_LONG).show();
                    return;
                }
                binding.screenCenter.centerSyncStatus.setText(syncStatusText());
                Toast.makeText(AccountActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void rollbackPolicy() {
        binding.screenCenter.centerSyncStatus.setText("正在恢复本机数据…");
        repository.rollbackPolicySnapshot(new AccountRepository.Callback<String>() {
            @Override
            public void onSuccess(String restoredOwner) {
                cloudPolicySyncPending = false;
                String currentOwner = session.getUserId();
                if (!TextUtils.isEmpty(currentOwner) && !currentOwner.equals(restoredOwner)) {
                    session.clear();
                    showLogin();
                    Toast.makeText(AccountActivity.this,
                            "云端数据加载失败，已恢复本机数据，请重新登录",
                            Toast.LENGTH_LONG).show();
                } else {
                    showCenter();
                    Toast.makeText(AccountActivity.this,
                            "云端数据加载失败，已恢复本机数据，请重试",
                            Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onError(String message) {
                cloudPolicySyncPending = false;
                showCenter();
                Toast.makeText(AccountActivity.this,
                        "恢复本机数据失败：" + message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showEditProfileDialog() {
        DialogEditProfileBinding dialogBinding = DialogEditProfileBinding.inflate(getLayoutInflater());
        dialogBinding.profileBio.setText(session.getBio());
        dialogBinding.profileName.setText(session.getDisplayName());
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("编辑资料")
                .setView(dialogBinding.getRoot())
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String name = text(dialogBinding.profileName).trim();
                    String bio = text(dialogBinding.profileBio).trim();
                    if (name.isEmpty()) {
                        dialogBinding.profileError.setText("昵称不能为空");
                        dialogBinding.profileError.setVisibility(View.VISIBLE);
                        return;
                    }
                    dialogBinding.profileError.setVisibility(View.GONE);
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
                    repository.updateProfile(name, bio, new AccountRepository.Callback<CloudApiClient.UserProfile>() {
                        @Override
                        public void onSuccess(CloudApiClient.UserProfile value) {
                            dialog.dismiss();
                            renderCenter();
                            Toast.makeText(AccountActivity.this, "资料已更新", Toast.LENGTH_SHORT).show();
                        }

                        @Override
                        public void onError(String message) {
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                            dialogBinding.profileError.setText(message);
                            dialogBinding.profileError.setVisibility(View.VISIBLE);
                        }
                    });
                }));
        dialog.show();
    }

    private void showServerDialog() {
        DialogServerBinding dialogBinding = DialogServerBinding.inflate(getLayoutInflater());
        dialogBinding.serverUrl.setText(session.getBaseUrl());
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("服务器地址")
                .setView(dialogBinding.getRoot())
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String raw = text(dialogBinding.serverUrl);
                    String normalized;
                    try {
                        normalized = CloudSession.normalizeBaseUrl(raw);
                    } catch (IllegalArgumentException exception) {
                        dialogBinding.serverError.setText(exception.getMessage());
                        dialogBinding.serverError.setVisibility(View.VISIBLE);
                        return;
                    }
                    dialog.dismiss();
                    if (normalized.equals(session.getBaseUrl())) return;
                    session.saveBaseUrl(normalized);
                    boolean wasLoggedIn = session.isLoggedIn();
                    session.clear();
                    Toast.makeText(AccountActivity.this,
                            wasLoggedIn ? "服务器已切换，请重新登录" : "服务器地址已保存",
                            Toast.LENGTH_SHORT).show();
                    showLogin();
                }));
        dialog.show();
    }

    // ------------------------------------------------------------- password

    private void bindPassword() {
        binding.screenPassword.passwordBack.setOnClickListener(v -> showCenter());
        binding.screenPassword.passwordSubmit.setOnClickListener(v -> submitPassword());
    }

    private void submitPassword() {
        if (busy) return;
        String current = text(binding.screenPassword.passwordCurrent);
        String next = text(binding.screenPassword.passwordNew);
        String confirm = text(binding.screenPassword.passwordConfirm);
        if (current.isEmpty()) {
            showError(binding.screenPassword.passwordError, "请输入当前密码");
            return;
        }
        if (next.length() < 8) {
            showError(binding.screenPassword.passwordError, "新密码至少 8 位");
            return;
        }
        if (!next.equals(confirm)) {
            showError(binding.screenPassword.passwordError, "两次输入的新密码不一致");
            return;
        }
        hideError(binding.screenPassword.passwordError);
        setBusy(binding.screenPassword.passwordSubmit, true);
        repository.changePassword(current, next, new AccountRepository.Callback<Void>() {
            @Override
            public void onSuccess(Void value) {
                setBusy(binding.screenPassword.passwordSubmit, false);
                session.clear();
                Toast.makeText(AccountActivity.this,
                        "密码已修改，请重新登录", Toast.LENGTH_LONG).show();
                showLogin();
            }

            @Override
            public void onError(String message) {
                setBusy(binding.screenPassword.passwordSubmit, false);
                showError(binding.screenPassword.passwordError, message);
            }
        });
    }

    // -------------------------------------------------------------- devices

    private void bindDevices() {
        binding.screenDevices.devicesBack.setOnClickListener(v -> showCenter());
        binding.screenDevices.devicesLogoutAll.setOnClickListener(v -> {
            new AlertDialog.Builder(this)
                    .setTitle("退出所有设备？")
                    .setMessage("所有已登录设备都需要重新登录，包括这台手机。")
                    .setPositiveButton("退出所有设备", (dialog, which) -> logoutAll())
                    .setNegativeButton("取消", null)
                    .show();
        });
    }

    private void loadDevices(boolean showProgress) {
        if (showProgress) {
            binding.screenDevices.devicesProgress.setVisibility(View.VISIBLE);
            binding.screenDevices.devicesEmpty.setVisibility(View.GONE);
        }
        repository.listDevices(new AccountRepository.Callback<List<CloudApiClient.DeviceInfo>>() {
            @Override
            public void onSuccess(List<CloudApiClient.DeviceInfo> value) {
                binding.screenDevices.devicesProgress.setVisibility(View.GONE);
                renderDevices(value == null ? new ArrayList<>() : value);
            }

            @Override
            public void onError(String message) {
                binding.screenDevices.devicesProgress.setVisibility(View.GONE);
                if (showProgress) {
                    binding.screenDevices.devicesEmpty.setVisibility(View.VISIBLE);
                    binding.screenDevices.devicesEmpty.setText(message);
                }
            }
        });
    }

    private void renderDevices(List<CloudApiClient.DeviceInfo> devices) {
        binding.screenDevices.devicesContainer.removeAllViews();
        if (devices.isEmpty()) {
            binding.screenDevices.devicesEmpty.setVisibility(View.VISIBLE);
            binding.screenDevices.devicesEmpty.setText("暂时没有设备记录");
        } else {
            binding.screenDevices.devicesEmpty.setVisibility(View.GONE);
        }
        String currentId = session.getDeviceId();
        for (CloudApiClient.DeviceInfo device : devices) {
            ItemAccountDeviceBinding row = ItemAccountDeviceBinding.inflate(
                    getLayoutInflater(), binding.screenDevices.devicesContainer, false);
            boolean current = currentId.equals(device.deviceKey)
                    || session.getDeviceName().equals(device.name);
            row.deviceName.setText(TextUtils.isEmpty(device.name) ? "未知设备" : device.name);
            row.deviceMeta.setText(deviceMeta(device, current));
            row.deviceIcon.setImageResource(
                    device.platform != null && device.platform.contains("web")
                            ? R.drawable.ic_account_cloud : R.drawable.ic_account_phone);
            row.deviceRemove.setVisibility(current ? View.GONE : View.VISIBLE);
            if (!current) {
                row.deviceRemove.setOnClickListener(v -> confirmRemoveDevice(device));
            }
            binding.screenDevices.devicesContainer.addView(row.getRoot());
        }
        binding.screenCenter.centerDeviceCount.setText(
                devices.isEmpty() ? "查看正在使用账号的设备" : devices.size() + " 台设备正在使用");
    }

    private String deviceMeta(CloudApiClient.DeviceInfo device, boolean current) {
        String platform = TextUtils.isEmpty(device.platform) ? "Android" : device.platform;
        String when = "最近活跃";
        if (!TextUtils.isEmpty(device.lastSeenAt)) {
            try {
                when = relativeSyncTime(Instant.parse(device.lastSeenAt).toEpochMilli());
            } catch (RuntimeException ignored) {
                when = device.lastSeenAt.length() > 10
                        ? device.lastSeenAt.substring(0, 10) : device.lastSeenAt;
            }
        }
        return (current ? "本机 · " : "") + platform + " · " + when;
    }

    private void confirmRemoveDevice(CloudApiClient.DeviceInfo device) {
        new AlertDialog.Builder(this)
                .setTitle("移除这台设备？")
                .setMessage("只会移除设备记录；该设备若仍保持登录，下次同步时可能重新出现。")
                .setPositiveButton("移除", (dialog, which) ->
                        repository.removeDevice(device.id, new AccountRepository.Callback<Void>() {
                            @Override
                            public void onSuccess(Void value) {
                                loadDevices(true);
                            }

                            @Override
                            public void onError(String message) {
                                Toast.makeText(AccountActivity.this, message, Toast.LENGTH_LONG).show();
                            }
                        }))
                .setNegativeButton("取消", null)
                .show();
    }

    private void logoutAll() {
        repository.logoutAll(new AccountRepository.Callback<Void>() {
            @Override
            public void onSuccess(Void value) {
                Toast.makeText(AccountActivity.this, "已退出所有设备", Toast.LENGTH_SHORT).show();
                showLogin();
            }

            @Override
            public void onError(String message) {
                Toast.makeText(AccountActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    // --------------------------------------------------------------- delete

    private void bindDelete() {
        binding.screenDelete.deleteBack.setOnClickListener(v -> showCenter());
        binding.screenDelete.deleteSubmit.setOnClickListener(v -> submitDelete());
    }

    private void submitDelete() {
        if (busy) return;
        String password = text(binding.screenDelete.deletePassword);
        String confirm = text(binding.screenDelete.deleteConfirm).trim();
        if (password.isEmpty()) {
            showError(binding.screenDelete.deleteError, "请输入当前密码");
            return;
        }
        if (!session.getEmail().equalsIgnoreCase(confirm)) {
            showError(binding.screenDelete.deleteError, "邮箱确认不一致");
            return;
        }
        hideError(binding.screenDelete.deleteError);
        new AlertDialog.Builder(this)
                .setTitle("确认注销账号？")
                .setMessage("当前服务会立即停用账号并撤销所有设备登录，且无法恢复。")
                .setPositiveButton("注销账号", (dialog, which) -> performDelete(password, confirm))
                .setNegativeButton("取消", null)
                .show();
    }

    private void performDelete(String password, String confirm) {
        setBusy(binding.screenDelete.deleteSubmit, true);
        repository.deleteAccount(password, confirm, new AccountRepository.Callback<Void>() {
            @Override
            public void onSuccess(Void value) {
                setBusy(binding.screenDelete.deleteSubmit, false);
                Toast.makeText(AccountActivity.this, "账号已停用", Toast.LENGTH_LONG).show();
                showLogin();
            }

            @Override
            public void onError(String message) {
                setBusy(binding.screenDelete.deleteSubmit, false);
                showError(binding.screenDelete.deleteError, message);
            }
        });
    }

    // --------------------------------------------------------------- sheets

    private void bindSheets() {
        binding.sheetScrim.setOnClickListener(v -> {
            if (policyFromCenter
                    || binding.sheetLogout.getRoot().getVisibility() == View.VISIBLE) {
                hideSheet();
            }
        });
        binding.sheetPolicy.policyMerge.setOnClickListener(v ->
                selectPolicy(SyncPolicyStore.POLICY_MERGE));
        binding.sheetPolicy.policyCloud.setOnClickListener(v ->
                selectPolicy(SyncPolicyStore.POLICY_CLOUD));
        binding.sheetPolicy.policyContinue.setOnClickListener(v -> continuePolicy());
        binding.sheetLogout.logoutLocal.setOnClickListener(v -> selectLogout(0));
        binding.sheetLogout.logoutAll.setOnClickListener(v -> selectLogout(1));
        binding.sheetLogout.logoutCancel.setOnClickListener(v -> hideSheet());
        binding.sheetLogout.logoutConfirm.setOnClickListener(v -> confirmLogout());
    }

    private void showPolicySheet() {
        binding.sheetContainer.setVisibility(View.VISIBLE);
        binding.sheetPolicy.getRoot().setVisibility(View.VISIBLE);
        binding.sheetLogout.getRoot().setVisibility(View.GONE);
        binding.sheetPolicy.policyError.setVisibility(View.GONE);
        binding.sheetPolicy.policySummary.setText(policySummary());
        binding.sheetPolicy.policyRemember.setChecked(policyFromCenter);
        binding.sheetPolicy.policyRemember.setVisibility(policyFromCenter ? View.GONE : View.VISIBLE);
        if (policyFromCenter) {
            binding.sheetPolicy.policyEyebrow.setText("SYNC POLICY");
            binding.sheetPolicy.policyTitle.setText("这台设备的数据，\n怎么同步？");
            binding.sheetPolicy.policyMergeTitle.setText("合并到云端");
            binding.sheetPolicy.policyMergeDesc.setText("保留本机内容，并上传到当前账号。");
            binding.sheetPolicy.policyCloudTitle.setText("只使用云端数据");
            binding.sheetPolicy.policyContinue.setText("保存设置  →");
            binding.sheetPolicy.policyFootnote.setText("保存后立即生效，可在账号中心再次调整。\n“只用云端”只会清空本机，不会删除云端历史。");
        } else {
            binding.sheetPolicy.policyEyebrow.setText("SWITCH ACCOUNT");
            binding.sheetPolicy.policyTitle.setText("这台设备上的数据，\n怎么处理？");
            binding.sheetPolicy.policyMergeTitle.setText("合并到新账号");
            binding.sheetPolicy.policyMergeDesc.setText("保留本机内容，并把它们同步到新账号。");
            binding.sheetPolicy.policyCloudTitle.setText("仅使用云端数据");
            binding.sheetPolicy.policyContinue.setText("继续登录  →");
            binding.sheetPolicy.policyFootnote.setText("首次登录或切换账号时仍会再次确认。\n“只用云端”不会删除云端历史，只会清空本机。");
        }
        selectPolicy(selectedPolicy);
    }

    private void showCenterPolicySheet() {
        String userId = session.getUserId();
        if (TextUtils.isEmpty(userId)) {
            Toast.makeText(this, "正在加载账号资料，请稍后重试", Toast.LENGTH_SHORT).show();
            loadProfile();
            return;
        }
        pendingUserId = userId;
        policyFromCenter = true;
        String stored = policies.getPolicy();
        selectedPolicy = SyncPolicyStore.POLICY_CLOUD.equals(stored)
                ? SyncPolicyStore.POLICY_CLOUD : SyncPolicyStore.POLICY_MERGE;
        showPolicySheet();
    }

    private void selectPolicy(String policy) {
        selectedPolicy = policy;
        boolean merge = SyncPolicyStore.POLICY_MERGE.equals(policy);
        binding.sheetPolicy.policyMergeCheck.setBackgroundResource(
                merge ? R.drawable.account_radio_selected : R.drawable.account_radio_unselected);
        binding.sheetPolicy.policyCloudCheck.setBackgroundResource(
                merge ? R.drawable.account_radio_unselected : R.drawable.account_radio_selected);
        binding.sheetPolicy.policyMerge.setBackgroundResource(
                merge ? R.drawable.account_policy_selected_bg : R.drawable.account_policy_bg);
        binding.sheetPolicy.policyCloud.setBackgroundResource(
                merge ? R.drawable.account_policy_bg : R.drawable.account_policy_selected_bg);
    }

    private void continuePolicy() {
        if (TextUtils.isEmpty(pendingUserId)) {
            showError(binding.sheetPolicy.policyError, "账号信息不完整，请重新登录");
            return;
        }
        boolean remember = binding.sheetPolicy.policyRemember.isChecked();
        binding.sheetPolicy.policyContinue.setEnabled(false);
        String policy = selectedPolicy;
        String userId = pendingUserId;
        repository.applyPolicy(userId, policy, new AccountRepository.Callback<Void>() {
            @Override
            public void onSuccess(Void value) {
                binding.sheetPolicy.policyContinue.setEnabled(true);
                if (!remember) policies.setPolicy(SyncPolicyStore.POLICY_ASK);
                hideSheet();
                showCenter();
                syncAfterPolicy(policy);
            }

            @Override
            public void onError(String message) {
                binding.sheetPolicy.policyContinue.setEnabled(true);
                showError(binding.sheetPolicy.policyError, message);
            }
        });
    }

    private void applyPolicyAndSync(String policy, String userId, boolean remember) {
        repository.applyPolicy(userId, policy, new AccountRepository.Callback<Void>() {
            @Override
            public void onSuccess(Void value) {
                showCenter();
                syncAfterPolicy(policy);
            }

            @Override
            public void onError(String message) {
                Toast.makeText(AccountActivity.this, message, Toast.LENGTH_LONG).show();
                showCenter();
            }
        });
    }

    private void showLogoutSheet() {
        binding.sheetContainer.setVisibility(View.VISIBLE);
        binding.sheetLogout.getRoot().setVisibility(View.VISIBLE);
        binding.sheetPolicy.getRoot().setVisibility(View.GONE);
        binding.sheetLogout.logoutWarning.setVisibility(
                new TodoManager(this).getDirtyItems().isEmpty() ? View.GONE : View.VISIBLE);
        selectLogout(0);
    }

    private void selectLogout(int choice) {
        logoutChoice = choice;
        binding.sheetLogout.logoutLocalCheck.setBackgroundResource(
                choice == 0 ? R.drawable.account_radio_selected : R.drawable.account_radio_unselected);
        binding.sheetLogout.logoutAllCheck.setBackgroundResource(
                choice == 1 ? R.drawable.account_radio_selected : R.drawable.account_radio_unselected);
    }

    private void confirmLogout() {
        binding.sheetLogout.logoutConfirm.setEnabled(false);
        AccountRepository.Callback<Void> callback = new AccountRepository.Callback<Void>() {
            @Override
            public void onSuccess(Void value) {
                binding.sheetLogout.logoutConfirm.setEnabled(true);
                hideSheet();
                Toast.makeText(AccountActivity.this, "已退出登录", Toast.LENGTH_SHORT).show();
                showLogin();
            }

            @Override
            public void onError(String message) {
                binding.sheetLogout.logoutConfirm.setEnabled(true);
                Toast.makeText(AccountActivity.this, message, Toast.LENGTH_LONG).show();
            }
        };
        if (logoutChoice == 1) repository.logoutAll(callback);
        else repository.logoutCurrent(callback);
    }

    private void hideSheet() {
        binding.sheetContainer.setVisibility(View.GONE);
        binding.sheetPolicy.getRoot().setVisibility(View.GONE);
        binding.sheetLogout.getRoot().setVisibility(View.GONE);
    }

    private String policySummary() {
        int todos = new TodoManager(this).getAll().size();
        int recipes = new CookBookManager(this).getAllCookbooks().size();
        int stats = statisticsCount();
        if (todos + recipes + stats == 0) {
            return policyFromCenter
                    ? "本机还没有可同步的内容。保存后，本机只从云端拉取数据。"
                    : "本机还没有可同步的内容。登录后会从云端拉取这个账号的数据。";
        }
        String counts = "本机有 " + todos + " 条待办、" + recipes + " 个菜谱、" + stats + " 组统计。";
        return policyFromCenter
                ? counts + "保存后立即生效，不会删除云端历史。"
                : counts + "不同账号的数据不会互相覆盖。";
    }

    private int localDataCount() {
        return new TodoManager(this).getAll().size()
                + new CookBookManager(this).getAllCookbooks().size()
                + statisticsCount();
    }

    private int statisticsCount() {
        String json = getSharedPreferences("statistics_prefs", MODE_PRIVATE)
                .getString("statistics_sets", "");
        if (TextUtils.isEmpty(json)) return 0;
        try {
            JsonArray array = JsonParser.parseString(json).getAsJsonArray();
            return array.size();
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    // --------------------------------------------------------------- helpers

    private String baseLabel() {
        try {
            String host = android.net.Uri.parse(session.getBaseUrl()).getHost();
            return TextUtils.isEmpty(host) ? session.getBaseUrl() : host;
        } catch (RuntimeException ignored) {
            return session.getBaseUrl();
        }
    }

    private static String initial(String name) {
        if (TextUtils.isEmpty(name)) return "T";
        return name.substring(0, 1).toUpperCase();
    }

    private static boolean isEmail(String value) {
        return value != null && android.util.Patterns.EMAIL_ADDRESS.matcher(value).matches();
    }

    private static String text(TextView view) {
        return view.getText() == null ? "" : view.getText().toString().trim();
    }

    private static String policyLabel(String policy) {
        if (SyncPolicyStore.POLICY_MERGE.equals(policy)) return "合并本机";
        if (SyncPolicyStore.POLICY_CLOUD.equals(policy)) return "仅用云端";
        return "每次询问";
    }

    private static void togglePassword(EditText field, ImageButton button, boolean visible) {
        int selection = field.getSelectionEnd();
        field.setInputType(InputType.TYPE_CLASS_TEXT
                | (visible ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                : InputType.TYPE_TEXT_VARIATION_PASSWORD));
        field.setSelection(Math.max(0, selection));
        button.setImageResource(visible ? R.drawable.ic_account_eye_off : R.drawable.ic_account_eye);
    }

    private void setBusy(Button button, boolean value) {
        busy = value;
        button.setEnabled(!value);
        button.setAlpha(value ? 0.6f : 1f);
    }

    private void showError(TextView view, String message) {
        view.setText(message);
        view.setVisibility(View.VISIBLE);
    }

    private void hideError(TextView view) {
        view.setVisibility(View.GONE);
    }

    private void hideKeyboard() {
        View view = getCurrentFocus();
        if (view == null) return;
        InputMethodManager manager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (manager != null) manager.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
