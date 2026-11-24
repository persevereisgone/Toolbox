package Yu.code.toolbox.ui.admin;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.IdRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import Yu.code.toolbox.R;
import Yu.code.toolbox.databinding.ActivityAdminBinding;
import Yu.code.toolbox.sync.CloudSession;

/** Admin-only console embedded in the Android app. */
public class AdminActivity extends AppCompatActivity {
    public interface Refreshable {
        void refresh();
    }

    public static final String EXTRA_TAB = "admin_tab";

    private ActivityAdminBinding binding;
    private CloudSession session;
    private int selectedTab = R.id.nav_admin_overview;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        session = new CloudSession(this);
        if (!session.isLoggedIn() || !session.isAdmin()) {
            Toast.makeText(this, "当前账号没有管理员权限", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        binding = ActivityAdminBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        configureSystemBars();

        binding.adminBack.setOnClickListener(v -> finish());
        binding.adminRefresh.setOnClickListener(v -> refreshCurrent());
        binding.adminBottom.setOnItemSelectedListener(item -> {
            showTab(item.getItemId());
            return true;
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (selectedTab != R.id.nav_admin_overview) {
                    binding.adminBottom.setSelectedItemId(R.id.nav_admin_overview);
                } else {
                    finish();
                }
            }
        });

        int initial = getIntent().getIntExtra(EXTRA_TAB, R.id.nav_admin_overview);
        if (savedInstanceState != null) {
            initial = savedInstanceState.getInt("selected_tab", initial);
        }
        binding.adminBottom.setSelectedItemId(initial);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putInt("selected_tab", selectedTab);
        super.onSaveInstanceState(outState);
    }

    public void openTab(@IdRes int itemId) {
        binding.adminBottom.setSelectedItemId(itemId);
    }

    public void openUser(AdminApi.AdminUser user) {
        Intent intent = new Intent(this, AdminUserDetailActivity.class);
        intent.putExtra(AdminUserDetailActivity.EXTRA_USER, user.toJson().toString());
        startActivity(intent);
    }

    public void openSchedule(String userId, String userName) {
        Intent intent = new Intent(this, AdminScheduleActivity.class);
        intent.putExtra(AdminScheduleActivity.EXTRA_USER_ID, userId);
        intent.putExtra(AdminScheduleActivity.EXTRA_USER_NAME, userName);
        startActivity(intent);
    }

    private void refreshCurrent() {
        androidx.fragment.app.Fragment fragment = getSupportFragmentManager()
                .findFragmentByTag(tagFor(selectedTab));
        if (fragment instanceof Refreshable) {
            ((Refreshable) fragment).refresh();
        }
    }

    private void showTab(@IdRes int itemId) {
        selectedTab = itemId;
        String tag = tagFor(itemId);
        androidx.fragment.app.Fragment existing = getSupportFragmentManager().findFragmentByTag(tag);
        if (existing == null) {
            if (itemId == R.id.nav_admin_users) {
                existing = new AdminUsersFragment();
            } else if (itemId == R.id.nav_admin_shares) {
                existing = new AdminSharesFragment();
            } else if (itemId == R.id.nav_admin_content) {
                existing = new AdminContentFragment();
            } else if (itemId == R.id.nav_admin_audit) {
                existing = new AdminAuditFragment();
            } else {
                tag = tagFor(R.id.nav_admin_overview);
                existing = getSupportFragmentManager().findFragmentByTag(tag);
                if (existing == null) existing = new AdminOverviewFragment();
            }
        }
        getSupportFragmentManager().beginTransaction()
                .setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out)
                .replace(R.id.admin_fragment, existing, tag)
                .commit();
    }

    private String tagFor(int itemId) {
        if (itemId == R.id.nav_admin_users) return "admin_users";
        if (itemId == R.id.nav_admin_shares) return "admin_shares";
        if (itemId == R.id.nav_admin_content) return "admin_content";
        if (itemId == R.id.nav_admin_audit) return "admin_audit";
        return "admin_overview";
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
        ViewCompat.setOnApplyWindowInsetsListener(binding.adminHeader, (view, insets) -> {
            int top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top;
            view.setPadding(view.getPaddingLeft(), top, view.getPaddingRight(),
                    view.getPaddingBottom());
            return insets;
        });
    }
}
