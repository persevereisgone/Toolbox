package Yu.code.toolbox.ui.admin;

import android.os.Bundle;
import android.text.TextUtils;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import Yu.code.toolbox.R;
import Yu.code.toolbox.databinding.ActivityAdminLogEditBinding;
import Yu.code.toolbox.sync.CloudSession;

public class AdminLogEditActivity extends AppCompatActivity {
    public static final String EXTRA_ID = "log_id";
    public static final String EXTRA_VERSION = "log_version";
    public static final String EXTRA_TITLE = "log_title";
    public static final String EXTRA_CONTENT = "log_content";
    public static final String EXTRA_PUBLISHED = "log_published";
    public static final String EXTRA_SORT = "log_sort";

    private ActivityAdminLogEditBinding binding;
    private String id;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CloudSession session = new CloudSession(this);
        if (!session.isLoggedIn() || !session.isAdmin()) {
            finish();
            return;
        }
        binding = ActivityAdminLogEditBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        configureSystemBars();

        id = getIntent().getStringExtra(EXTRA_ID);
        binding.logTitleBar.setText(TextUtils.isEmpty(id) ? "新建更新日志" : "编辑更新日志");
        binding.logVersion.setText(getIntent().getStringExtra(EXTRA_VERSION));
        binding.logTitle.setText(getIntent().getStringExtra(EXTRA_TITLE));
        binding.logContent.setText(getIntent().getStringExtra(EXTRA_CONTENT));
        binding.logPublished.setChecked(getIntent().getBooleanExtra(EXTRA_PUBLISHED, true));
        int sort = getIntent().getIntExtra(EXTRA_SORT, 0);
        binding.logSort.setText(String.valueOf(sort));

        binding.logBack.setOnClickListener(v -> finish());
        binding.logSave.setOnClickListener(v -> save());
    }

    private void save() {
        String version = binding.logVersion.getText().toString().trim();
        String title = binding.logTitle.getText().toString().trim();
        String content = binding.logContent.getText().toString().trim();
        if (version.isEmpty()) {
            binding.logMessage.setText("请填写版本号");
            return;
        }
        if (content.isEmpty()) {
            binding.logMessage.setText("请填写更新内容");
            return;
        }
        int sort;
        try {
            sort = Integer.parseInt(binding.logSort.getText().toString().trim());
        } catch (NumberFormatException exception) {
            sort = 0;
        }
        binding.logSave.setEnabled(false);
        binding.logMessage.setText("正在保存…");
        int finalSort = sort;
        AdminApi.saveChangelog(this, id, version, title, content,
                binding.logPublished.isChecked(), finalSort, new AdminApi.Callback<Void>() {
                    @Override
                    public void onSuccess(Void value) {
                        Toast.makeText(AdminLogEditActivity.this, "已保存", Toast.LENGTH_SHORT).show();
                        finish();
                    }

                    @Override
                    public void onError(String message) {
                        binding.logSave.setEnabled(true);
                        binding.logMessage.setText(message);
                    }
                });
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
