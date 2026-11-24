package Yu.code.toolbox.ui.admin;

import android.content.res.Configuration;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import Yu.code.toolbox.R;
import Yu.code.toolbox.databinding.ActivityAdminScheduleBinding;
import Yu.code.toolbox.function.schedule.ScheduleBoardView;

public class AdminScheduleActivity extends AppCompatActivity {
    public static final String EXTRA_USER_ID = "user_id";
    public static final String EXTRA_USER_NAME = "user_name";

    private ActivityAdminScheduleBinding binding;
    private String userId;
    private String userName;
    private String month;
    private AdminApi.MonthSchedule data;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityAdminScheduleBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        configureSystemBars();

        userId = getIntent().getStringExtra(EXTRA_USER_ID);
        userName = getIntent().getStringExtra(EXTRA_USER_NAME);
        if (TextUtils.isEmpty(userId)) {
            finish();
            return;
        }
        month = AdminApi.todayMonth();
        binding.adminScheduleTitle.setText("班表查看");

        binding.adminScheduleBack.setOnClickListener(v -> finish());
        binding.adminSchedulePrev.setOnClickListener(v -> shift(-1));
        binding.adminScheduleNext.setOnClickListener(v -> shift(1));
        binding.adminScheduleToday.setOnClickListener(v -> {
            month = AdminApi.todayMonth();
            load();
        });
        binding.adminScheduleBoard.setOnDayClickListener(this::showDay);
        load();
    }

    private void shift(int delta) {
        month = AdminApi.shiftMonth(month, delta);
        load();
    }

    private void load() {
        binding.adminScheduleMonth.setText(monthLabel(month));
        binding.adminScheduleStatus.setText("正在加载…");
        AdminApi.schedule(this, userId, userName, month, new AdminApi.Callback<AdminApi.MonthSchedule>() {
            @Override
            public void onSuccess(AdminApi.MonthSchedule value) {
                data = value;
                render();
            }

            @Override
            public void onError(String message) {
                data = null;
                binding.adminScheduleStatus.setText(message);
                binding.adminScheduleBoard.setData(ScheduleBoardView.MODE_MONTH,
                        YearMonth.parse(month).atDay(1), new HashMap<>(), true);
                binding.adminScheduleHours.setText("0h");
                binding.adminScheduleShifts.setText("0班");
                binding.adminScheduleDays.setText("0天");
            }
        });
    }

    private void render() {
        if (data == null) return;
        binding.adminScheduleUser.setText((TextUtils.isEmpty(data.userName) ? userName : data.userName)
                + " · 班表");
        binding.adminScheduleSub.setText("管理员只读查看");

        Map<String, JsonObject> payloads = new HashMap<>();
        JsonObject payload = new JsonObject();
        payload.addProperty("schema", 1);
        payload.addProperty("month", month);
        payload.addProperty("person", data.person == null ? "" : data.person);
        payload.addProperty("revision", data.revision);
        JsonObject notes = new JsonObject();
        for (Map.Entry<String, String> note : data.dayNotes.entrySet()) {
            notes.addProperty(note.getKey(), note.getValue());
        }
        payload.add("day_notes", notes);
        JsonArray entries = new JsonArray();
        for (AdminApi.Entry entry : data.entries) {
            JsonObject row = new JsonObject();
            row.addProperty("date", entry.date);
            row.addProperty("start", entry.start);
            row.addProperty("end", entry.end);
            row.addProperty("label", entry.label);
            row.addProperty("note", entry.note);
            row.addProperty("overnight", entry.overnight);
            entries.add(row);
        }
        payload.add("entries", entries);
        payloads.put(month, payload);

        binding.adminScheduleBoard.setData(ScheduleBoardView.MODE_MONTH,
                YearMonth.parse(month).atDay(1), payloads, true);
        binding.adminScheduleStatus.setText(data.entries.isEmpty() ? "这个月还没有班表" : "");

        long minutes = 0;
        Set<String> days = new HashSet<>();
        for (AdminApi.Entry entry : data.entries) {
            minutes += duration(entry);
            days.add(entry.date);
        }
        binding.adminScheduleHours.setText(AdminFormat.hours(minutes));
        binding.adminScheduleShifts.setText(data.entries.size() + "班");
        binding.adminScheduleDays.setText(days.size() + "天");
    }

    private void showDay(String isoDate) {
        if (data == null) return;
        List<AdminApi.Entry> rows = new ArrayList<>();
        for (AdminApi.Entry entry : data.entries) {
            if (isoDate.equals(entry.date)) rows.add(entry);
        }
        StringBuilder message = new StringBuilder();
        String note = data.dayNotes.get(isoDate);
        if (!TextUtils.isEmpty(note)) message.append("日期备注：").append(note).append("\n\n");
        if (rows.isEmpty()) {
            message.append("这天没有班次。");
        } else {
            for (AdminApi.Entry entry : rows) {
                message.append(entry.start).append(" – ").append(entry.end);
                if (!TextUtils.isEmpty(entry.note)) message.append(" · ").append(entry.note);
                message.append("\n");
            }
        }
        LocalDate date = LocalDate.parse(isoDate);
        String title = (date.getMonthValue()) + "月" + date.getDayOfMonth() + "日 · "
                + weekday(date.getDayOfWeek().getValue()) + " · 只读";
        TextView content = new TextView(this);
        content.setText(message.toString().trim());
        content.setTextSize(14);
        content.setTextColor(ContextCompat.getColor(this, R.color.app_text_primary));
        content.setLineSpacing(AdminFormat.dp(this, 4), 1f);
        content.setPadding(AdminFormat.dp(this, 22), AdminFormat.dp(this, 8),
                AdminFormat.dp(this, 22), 0);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(content)
                .setPositiveButton("关闭", null)
                .show();
    }

    private long duration(AdminApi.Entry entry) {
        int start = minutes(entry.start);
        int end = minutes(entry.end);
        if (start < 0 || end < 0) return 0;
        if (entry.overnight || end <= start) end += 24 * 60;
        return Math.max(0, end - start);
    }

    private int minutes(String value) {
        try {
            String[] parts = value.split(":");
            return Integer.parseInt(parts[0]) * 60 + Integer.parseInt(parts[1]);
        } catch (Exception exception) {
            return -1;
        }
    }

    private String monthLabel(String value) {
        try {
            YearMonth parsed = YearMonth.parse(value);
            return parsed.getYear() + "年" + parsed.getMonthValue() + "月";
        } catch (Exception exception) {
            return value;
        }
    }

    private String weekday(int value) {
        String[] names = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
        return names[Math.max(0, Math.min(6, value - 1))];
    }

    private void configureSystemBars() {
        boolean night = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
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
