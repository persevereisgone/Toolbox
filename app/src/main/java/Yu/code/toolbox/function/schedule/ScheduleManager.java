package Yu.code.toolbox.function.schedule;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import Yu.code.toolbox.R;
import Yu.code.toolbox.sync.CloudApiClient;
import Yu.code.toolbox.sync.CloudSession;

/**
 * 班表页控制器：周/月视图、多人切换、手动编辑、导入与共享只读。
 */
public final class ScheduleManager {
    private static final DateTimeFormatter MONTH_KEY = DateTimeFormatter.ofPattern("yyyy-MM", Locale.US);
    private static final DateTimeFormatter RANGE = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA);
    private static final DateTimeFormatter MONTH_TITLE = DateTimeFormatter.ofPattern("yyyy年M月", Locale.CHINA);
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter CACHE_TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.getDefault());
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm", Locale.US);

    private final Fragment fragment;
    private final View root;
    private final CloudSession session;
    private final CloudApiClient api = new CloudApiClient();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Map<String, JsonObject> payloads = new LinkedHashMap<>();
    private final List<String> people = new ArrayList<>();
    private final Map<String, String> aliases = new LinkedHashMap<>();

    private int mode = ScheduleBoardView.MODE_WEEK;
    private LocalDate anchor = LocalDate.now();
    private boolean sharedMode;
    private String sharedOwnerId;
    private String sharedOwnerName;
    private boolean loading;
    private boolean destroyed;
    private String offlineNote = "";
    private String activePerson = "";
    private String selfName = "";
    private final boolean hasFeature;
    private final boolean hasShared;

    private ScheduleBoardView board;

    public ScheduleManager(Fragment fragment, View root) {
        this.fragment = fragment;
        this.root = root;
        this.session = new CloudSession(fragment.requireContext());
        this.hasFeature = session.hasSchedule();
        this.hasShared = session.hasSharedSchedule();
        this.board = root.findViewById(R.id.schedule_board);

        root.findViewById(R.id.schedule_back).setOnClickListener(v ->
                fragment.requireActivity().getOnBackPressedDispatcher().onBackPressed());
        root.findViewById(R.id.schedule_tab_week).setOnClickListener(v -> switchMode(ScheduleBoardView.MODE_WEEK));
        root.findViewById(R.id.schedule_tab_month).setOnClickListener(v -> switchMode(ScheduleBoardView.MODE_MONTH));
        root.findViewById(R.id.schedule_previous).setOnClickListener(v -> shift(-1));
        root.findViewById(R.id.schedule_next).setOnClickListener(v -> shift(1));
        root.findViewById(R.id.schedule_today).setOnClickListener(v -> jumpToday());
        root.findViewById(R.id.schedule_import).setOnClickListener(v -> showImport());
        root.findViewById(R.id.schedule_person_add).setOnClickListener(v -> promptAddPerson());
        root.findViewById(R.id.schedule_shared).setOnClickListener(v -> {
            if (sharedMode) exitShared();
            else chooseShared();
        });
        root.findViewById(R.id.schedule_overflow).setOnClickListener(this::showOverflow);
        board.setOnDayClickListener(this::showDay);

        updateChrome();
        if (!hasFeature && hasShared) {
            chooseShared();
        } else {
            loadAll(false);
        }
    }

    private void switchMode(int next) {
        if (mode == next) return;
        mode = next;
        if (mode == ScheduleBoardView.MODE_MONTH) {
            anchor = anchor.withDayOfMonth(1);
        } else if (YearMonth.from(anchor).equals(YearMonth.from(LocalDate.now()))) {
            anchor = LocalDate.now();
        }
        updateChrome();
        render();
    }

    private void shift(int amount) {
        anchor = mode == ScheduleBoardView.MODE_WEEK ? anchor.plusWeeks(amount) : anchor.plusMonths(amount);
        if (mode == ScheduleBoardView.MODE_MONTH) anchor = anchor.withDayOfMonth(1);
        render();
    }

    private void jumpToday() {
        anchor = LocalDate.now();
        if (mode == ScheduleBoardView.MODE_MONTH) anchor = anchor.withDayOfMonth(1);
        render();
    }

    private String monthKey() {
        return YearMonth.from(anchor).format(MONTH_KEY);
    }

    private String cacheKey() {
        return "rows:" + (sharedMode ? "shared:" + sharedOwnerId : "mine") + ":" + session.getUserId();
    }

    private void loadAll(boolean force) {
        if (destroyed) return;
        if (!hasFeature && !sharedMode) {
            payloads.clear();
            render();
            return;
        }
        if (!sharedMode) {
            String cached = prefs().getString(cacheKey(), null);
            if (cached != null) {
                payloads.clear();
                payloads.putAll(parseRows(cached));
                long savedAt = prefs().getLong(cacheKey() + ":at", 0L);
                offlineNote = savedAt > 0 ? "离线数据 · " + CACHE_TIME.format(
                        new Date(savedAt).toInstant().atZone(java.time.ZoneId.systemDefault())) : "";
                ensureActivePerson();
                render();
            }
        } else {
            payloads.clear();
        }
        loading = true;
        render();
        executor.execute(() -> {
            try {
                JsonArray rows = sharedMode
                        ? api.fetchSharedSchedule(session.getBaseUrl(), session.getAccessToken(), sharedOwnerId, null)
                        : api.listSchedules(session.getBaseUrl(), session.getAccessToken());
                Map<String, JsonObject> loaded = parseRows(rows, sharedMode);
                if (!sharedMode) {
                    prefs().edit().putString(cacheKey(), rows.toString())
                            .putLong(cacheKey() + ":at", System.currentTimeMillis()).apply();
                }
                List<String> names = new ArrayList<>();
                String me = "";
                Map<String, String> aliasMap = new LinkedHashMap<>();
                if (!sharedMode && hasFeature) {
                    try {
                        JsonArray peopleRows = api.listSchedulePeople(session.getBaseUrl(), session.getAccessToken());
                        for (JsonElement element : peopleRows) {
                            if (element.isJsonObject() && element.getAsJsonObject().has("name")) {
                                names.add(element.getAsJsonObject().get("name").getAsString());
                            }
                        }
                    } catch (IOException ignored) {
                        // 人员接口失败时退回用班表里出现过的名字
                    }
                    try {
                        JsonObject profile = api.fetchScheduleProfile(session.getBaseUrl(), session.getAccessToken());
                        if (profile.has("self_name") && !profile.get("self_name").isJsonNull()) {
                            me = profile.get("self_name").getAsString();
                        }
                        if (profile.has("aliases") && profile.get("aliases").isJsonObject()) {
                            for (Map.Entry<String, JsonElement> entry : profile.getAsJsonObject("aliases").entrySet()) {
                                aliasMap.put(entry.getKey(), entry.getValue().getAsString());
                            }
                        }
                    } catch (IOException ignored) {
                        // 别名配置不可用时解析仍可继续
                    }
                    for (JsonObject payload : loaded.values()) {
                        String person = string(payload, "person");
                        if (!person.isEmpty() && !names.contains(person)) names.add(person);
                    }
                }
                List<String> finalNames = names;
                String finalMe = me;
                Map<String, String> finalAliases = aliasMap;
                fragment.requireActivity().runOnUiThread(() -> {
                    if (destroyed) return;
                    payloads.clear();
                    payloads.putAll(loaded);
                    people.clear();
                    people.addAll(finalNames);
                    selfName = finalMe;
                    aliases.clear();
                    aliases.putAll(finalAliases);
                    ensureActivePerson();
                    offlineNote = "";
                    loading = false;
                    render();
                    renderPeople();
                });
            } catch (IOException error) {
                fragment.requireActivity().runOnUiThread(() -> {
                    if (destroyed) return;
                    loading = false;
                    if (sharedMode) {
                        payloads.clear();
                        offlineNote = "";
                        render();
                        showMessage("共享已撤销或无法访问");
                    } else {
                        render();
                        if (payloads.isEmpty()) showMessage("加载失败，请检查登录和网络");
                    }
                });
            }
        });
    }

    private void ensureActivePerson() {
        if (!activePerson.isEmpty() && (people.contains(activePerson) || payloads.isEmpty())) return;
        if (!selfName.isEmpty() && people.contains(selfName)) {
            activePerson = selfName;
        } else if (!people.isEmpty()) {
            activePerson = people.get(0);
        } else {
            activePerson = selfName;
        }
    }

    private android.content.SharedPreferences prefs() {
        return fragment.requireContext().getSharedPreferences("schedule_cache", Context.MODE_PRIVATE);
    }

    private Map<String, JsonObject> parseRows(String json) {
        try {
            return parseRows(JsonParser.parseString(json).getAsJsonArray(), false);
        } catch (RuntimeException ignored) {
            return new LinkedHashMap<>();
        }
    }

    private Map<String, JsonObject> parseRows(JsonArray rows, boolean byMonthOnly) {
        Map<String, JsonObject> result = new LinkedHashMap<>();
        if (rows == null) return result;
        for (JsonElement element : rows) {
            if (!element.isJsonObject()) continue;
            JsonObject row = element.getAsJsonObject();
            JsonObject payload = row.has("payload") && row.get("payload").isJsonObject()
                    ? row.getAsJsonObject("payload") : row;
            String month = string(payload, "month");
            if (month.isEmpty()) continue;
            String person = string(payload, "person");
            result.put(byMonthOnly ? month : key(month, person), payload);
        }
        return result;
    }

    private static String key(String month, String person) {
        return month + "~" + person;
    }

    private Map<String, JsonObject> visiblePayloads() {
        Map<String, JsonObject> visible = new LinkedHashMap<>();
        if (sharedMode) {
            visible.putAll(payloads);
            return visible;
        }
        for (Map.Entry<String, JsonObject> entry : payloads.entrySet()) {
            JsonObject payload = entry.getValue();
            if (activePerson.equals(string(payload, "person"))) {
                visible.put(string(payload, "month"), payload);
            }
        }
        return visible;
    }

    private JsonObject payloadForMonth() {
        if (sharedMode) return payloads.get(monthKey());
        return payloads.get(key(monthKey(), activePerson));
    }

    private void renderPeople() {
        LinearLayout bar = root.findViewById(R.id.schedule_people);
        bar.removeAllViews();
        boolean editable = hasFeature && !sharedMode;
        root.findViewById(R.id.schedule_people_bar).setVisibility(editable || !people.isEmpty() ? View.VISIBLE : View.GONE);
        if (!editable && people.isEmpty()) return;
        Set<String> names = new LinkedHashSet<>(people);
        if (!activePerson.isEmpty()) names.add(activePerson);
        for (String name : names) {
            TextView chip = new TextView(fragment.requireContext());
            boolean selected = name.equals(activePerson);
            chip.setText(name);
            chip.setTextSize(13);
            chip.setSingleLine(true);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
            chip.setTextColor(color(selected ? R.color.schedule_blue_ink : R.color.schedule_muted));
            chip.setBackgroundResource(selected ? R.drawable.bg_schedule_person_selected : R.drawable.bg_schedule_person);
            chip.setPadding(dp(12), 0, dp(12), 0);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
            params.setMarginEnd(dp(8));
            chip.setLayoutParams(params);
            chip.setOnClickListener(v -> {
                if (name.equals(activePerson)) return;
                activePerson = name;
                render();
                renderPeople();
            });
            if (editable) {
                chip.setOnLongClickListener(v -> {
                    showPersonMenu(name);
                    return true;
                });
            }
            bar.addView(chip);
        }
    }

    private void showPersonMenu(String name) {
        PopupMenu menu = new PopupMenu(fragment.requireContext(), root.findViewById(R.id.schedule_person_add));
        menu.getMenu().add("查看 " + name);
        menu.getMenu().add("重命名");
        menu.getMenu().add("删除该人员");
        menu.setOnMenuItemClickListener(item -> {
            String title = item.getTitle().toString();
            if (title.startsWith("查看")) {
                activePerson = name;
                render();
                renderPeople();
            } else if ("重命名".equals(title)) {
                promptRenamePerson(name);
            } else if ("删除该人员".equals(title)) {
                confirmDeletePerson(name);
            }
            return true;
        });
        menu.show();
    }

    private EditText dialogField(String hint, String value, boolean multiline) {
        Context context = fragment.requireContext();
        EditText input = new EditText(context);
        input.setHint(hint);
        input.setSingleLine(!multiline);
        input.setBackgroundResource(R.drawable.bg_schedule_field);
        int pad = dp(14);
        input.setPadding(pad, multiline ? dp(12) : 0, pad, multiline ? dp(12) : 0);
        input.setMinHeight(dp(48));
        input.setTextSize(14);
        input.setTextColor(context.getColor(R.color.schedule_ink));
        input.setHintTextColor(context.getColor(R.color.schedule_faint));
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        if (multiline) {
            input.setMinLines(3);
            input.setMaxLines(6);
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            input.setGravity(Gravity.TOP | Gravity.START);
        }
        if (value != null && !value.isEmpty()) {
            input.setText(value);
            input.setSelection(input.getText().length());
        }
        return input;
    }

    private void promptAddPerson() {
        EditText input = dialogField("例如 高赫远", "", false);
        new AlertDialog.Builder(fragment.requireContext(), R.style.AppDialogStyle)
                .setTitle("添加人员")
                .setMessage("新名字会立即用于手工填写；导入时也会识别这个人。")
                .setView(input)
                .setNegativeButton("取消", null)
                .setPositiveButton("添加", (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) return;
                    if (!people.contains(name)) people.add(name);
                    activePerson = name;
                    render();
                    renderPeople();
                })
                .show();
    }

    private void promptRenamePerson(String name) {
        EditText input = dialogField("新的名字", name, false);
        new AlertDialog.Builder(fragment.requireContext(), R.style.AppDialogStyle)
                .setTitle("重命名 " + name)
                .setMessage("该人员所有月份的班表都会改名，别名里指向旧名字的配置也会同步更新。")
                .setView(input)
                .setNegativeButton("取消", null)
                .setPositiveButton("确认改名", (dialog, which) -> {
                    String target = input.getText().toString().trim();
                    if (target.isEmpty() || target.equals(name)) return;
                    executor.execute(() -> {
                        try {
                            api.renameSchedulePerson(session.getBaseUrl(), session.getAccessToken(), name, target);
                            fragment.requireActivity().runOnUiThread(() -> {
                                if (activePerson.equals(name)) activePerson = target;
                                showMessage("已重命名为 " + target);
                                loadAll(true);
                            });
                        } catch (IOException error) {
                            showMessage("改名失败：" + message(error));
                        }
                    });
                })
                .show();
    }

    private void confirmDeletePerson(String name) {
        new AlertDialog.Builder(fragment.requireContext(), R.style.AppDialogStyle_Danger)
                .setTitle("删除 " + name + " 的班表？")
                .setMessage("该人员所有月份的班表都会移除，之后可以重新导入恢复。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, which) -> executor.execute(() -> {
                    try {
                        api.deleteSchedulePerson(session.getBaseUrl(), session.getAccessToken(), name);
                        fragment.requireActivity().runOnUiThread(() -> {
                            if (activePerson.equals(name)) activePerson = "";
                            showMessage("已删除 " + name);
                            loadAll(true);
                        });
                    } catch (IOException error) {
                        showMessage("删除失败：" + message(error));
                    }
                }))
                .show();
    }

    private void promptProfile() {
        LinearLayout container = new LinearLayout(fragment.requireContext());
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(0, dp(10), 0, 0);
        EditText self = new EditText(fragment.requireContext());
        self.setHint("本人姓名，例如 高赫远");
        self.setSingleLine(true);
        self.setText(selfName);
        EditText aliasInput = new EditText(fragment.requireContext());
        aliasInput.setHint("别名=正式姓名，每行一条\nGHY=高赫远\n小于=于鹏洋");
        aliasInput.setMinLines(3);
        aliasInput.setMaxLines(6);
        aliasInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        StringBuilder aliasBuilder = new StringBuilder();
        for (Map.Entry<String, String> entry : aliases.entrySet()) {
            if (aliasBuilder.length() > 0) aliasBuilder.append('\n');
            aliasBuilder.append(entry.getKey()).append('=').append(entry.getValue());
        }
        aliasInput.setText(aliasBuilder.toString());
        container.addView(self);
        LinearLayout.LayoutParams aliasParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aliasParams.topMargin = dp(10);
        container.addView(aliasInput, aliasParams);
        new AlertDialog.Builder(fragment.requireContext(), R.style.AppDialogStyle)
                .setTitle("名字与别名")
                .setMessage("本人姓名用于导入时优先选中你；别名让不同写法归到同一个人。")
                .setView(container)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (dialog, which) -> {
                    JsonObject body = new JsonObject();
                    JsonObject aliasObject = new JsonObject();
                    for (String line : aliasInput.getText().toString().split("\n")) {
                        String[] parts = line.split("[=：]", 2);
                        if (parts.length == 2 && !parts[0].trim().isEmpty() && !parts[1].trim().isEmpty()) {
                            aliasObject.addProperty(parts[0].trim(), parts[1].trim());
                        }
                    }
                    executor.execute(() -> {
                        try {
                            api.putScheduleProfile(session.getBaseUrl(), session.getAccessToken(),
                                    self.getText().toString().trim(), aliasObject);
                            fragment.requireActivity().runOnUiThread(() -> {
                                showMessage("人员配置已保存");
                                loadAll(true);
                            });
                        } catch (IOException error) {
                            showMessage("保存失败：" + message(error));
                        }
                    });
                })
                .show();
    }

    private void updateChrome() {
        TextView title = root.findViewById(R.id.schedule_title);
        title.setText(sharedMode && sharedOwnerName != null ? sharedOwnerName + " · 班表" : "班表");
        root.findViewById(R.id.schedule_readonly).setVisibility(sharedMode ? View.VISIBLE : View.GONE);

        boolean week = mode == ScheduleBoardView.MODE_WEEK;
        TextView weekText = root.findViewById(R.id.schedule_tab_week_text);
        TextView monthText = root.findViewById(R.id.schedule_tab_month_text);
        weekText.setTextColor(color(week ? R.color.schedule_ink : R.color.schedule_muted));
        monthText.setTextColor(color(week ? R.color.schedule_muted : R.color.schedule_ink));
        weekText.setTypeface(null, week ? Typeface.BOLD : Typeface.NORMAL);
        monthText.setTypeface(null, week ? Typeface.NORMAL : Typeface.BOLD);
        root.findViewById(R.id.schedule_tab_week_indicator).setVisibility(week ? View.VISIBLE : View.INVISIBLE);
        root.findViewById(R.id.schedule_tab_month_indicator).setVisibility(week ? View.INVISIBLE : View.VISIBLE);

        root.findViewById(R.id.schedule_week_summary).setVisibility(week ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.schedule_month_summary).setVisibility(week ? View.GONE : View.VISIBLE);
        root.findViewById(R.id.schedule_import).setVisibility(hasFeature && !sharedMode ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.schedule_person_add).setVisibility(hasFeature && !sharedMode ? View.VISIBLE : View.GONE);

        TextView sharedButton = root.findViewById(R.id.schedule_shared);
        boolean showShared = hasFeature || (hasShared && !sharedMode);
        sharedButton.setVisibility(showShared ? View.VISIBLE : View.GONE);
        sharedButton.setText(sharedMode ? "返回我的班表" : (hasFeature ? "共享" : "查看共享班表"));
        root.findViewById(R.id.schedule_action_bar).setVisibility(
                showShared || (hasFeature && !sharedMode) ? View.VISIBLE : View.GONE);
    }

    private void render() {
        JsonObject payload = payloadForMonth();
        board.setData(mode, anchor, visiblePayloads(), sharedMode);
        updateRange(payload);
        updateSummaries();
        updateHint(payload);
        updateChrome();
    }

    private void updateRange(JsonObject payload) {
        TextView range = root.findViewById(R.id.schedule_range);
        TextView sub = root.findViewById(R.id.schedule_range_sub);
        String person = payload != null ? string(payload, "person") : activePerson;
        if (mode == ScheduleBoardView.MODE_WEEK) {
            LocalDate monday = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            LocalDate sunday = monday.plusDays(6);
            range.setText(RANGE.format(monday) + " – " + RANGE.format(sunday));
            int week = monday.get(WeekFields.ISO.weekOfWeekBasedYear());
            sub.setText("第 " + week + " 周" + (person == null || person.isEmpty() ? "" : " · " + person));
        } else {
            range.setText(MONTH_TITLE.format(anchor));
            sub.setText(person == null ? "" : person);
        }
    }

    private void updateSummaries() {
        Map<String, JsonObject> visible = visiblePayloads();
        if (mode == ScheduleBoardView.MODE_WEEK) {
            LocalDate monday = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            LocalDate sunday = monday.plusDays(6);
            List<JsonObject> entries = entriesBetween(visible, monday, sunday);
            double hours = 0;
            for (JsonObject entry : entries) hours += entryHours(entry);
            setText(R.id.schedule_week_hours, formatHours(hours) + "h");
            setText(R.id.schedule_week_shifts, entries.size() + " 班");

            JsonObject next = nextShift(entries);
            if (next == null) {
                setText(R.id.schedule_week_next, "--:--");
                setText(R.id.schedule_week_next_sub, "本周已无班次");
            } else {
                setText(R.id.schedule_week_next, string(next, "start"));
                LocalDate date = LocalDate.parse(string(next, "date"), ISO);
                setText(R.id.schedule_week_next_sub, "下个班 · 周" + "一二三四五六日".charAt(date.getDayOfWeek().getValue() - 1));
            }
        } else {
            YearMonth ym = YearMonth.from(anchor);
            List<JsonObject> entries = entriesBetween(visible, ym.atDay(1), ym.atEndOfMonth());
            double hours = 0;
            Map<String, Boolean> days = new LinkedHashMap<>();
            for (JsonObject entry : entries) {
                hours += entryHours(entry);
                days.put(string(entry, "date"), Boolean.TRUE);
            }
            setText(R.id.schedule_month_hours, formatHours(hours) + "h");
            setText(R.id.schedule_month_shifts, entries.size() + " 班");
            setText(R.id.schedule_month_days, days.size() + " 天");
        }
    }

    private void updateHint(JsonObject payload) {
        TextView hint = root.findViewById(R.id.schedule_hint);
        if (!hasFeature && !sharedMode) {
            hint.setText("当前账号没有班表访问权限");
            return;
        }
        if (loading) {
            hint.setText("正在加载班表…");
            return;
        }
        if (payload == null) {
            hint.setText(sharedMode ? "对方本月还没有班表" : "本月还没有班表，点日期手动添加，或粘贴导入");
            return;
        }
        String base = sharedMode ? "点按日期查看当天详情" : "点按日期查看或编辑当天班次";
        if (!offlineNote.isEmpty()) base = offlineNote + " · " + base;
        hint.setText(base);
    }

    private List<JsonObject> entriesBetween(Map<String, JsonObject> source, LocalDate start, LocalDate end) {
        List<JsonObject> result = new ArrayList<>();
        for (JsonObject payload : source.values()) {
            if (!payload.has("entries") || !payload.get("entries").isJsonArray()) continue;
            for (JsonElement element : payload.getAsJsonArray("entries")) {
                if (!element.isJsonObject()) continue;
                JsonObject entry = element.getAsJsonObject();
                if (!entry.has("date") || !entry.has("start") || !entry.has("end")) continue;
                try {
                    LocalDate date = LocalDate.parse(entry.get("date").getAsString(), ISO);
                    if (!date.isBefore(start) && !date.isAfter(end)) result.add(entry);
                } catch (RuntimeException ignored) {
                    // 跳过无法解析的日期
                }
            }
        }
        result.sort((a, b) -> {
            int byDate = a.get("date").getAsString().compareTo(b.get("date").getAsString());
            if (byDate != 0) return byDate;
            return Integer.compare(minutes(a.get("start").getAsString()), minutes(b.get("start").getAsString()));
        });
        return result;
    }

    private JsonObject nextShift(List<JsonObject> entries) {
        LocalDate today = LocalDate.now();
        int nowMinutes = LocalDateTime.now().getHour() * 60 + LocalDateTime.now().getMinute();
        for (JsonObject entry : entries) {
            LocalDate date;
            try {
                date = LocalDate.parse(entry.get("date").getAsString(), ISO);
            } catch (RuntimeException ignored) {
                continue;
            }
            if (date.isBefore(today)) continue;
            int start = minutes(entry.get("start").getAsString());
            if (date.equals(today) && start < nowMinutes) continue;
            return entry;
        }
        return null;
    }

    private void showDay(String iso) {
        LocalDate date;
        try {
            date = LocalDate.parse(iso, ISO);
        } catch (RuntimeException ignored) {
            return;
        }
        JsonObject payload = sharedMode ? payloads.get(YearMonth.from(date).toString())
                : payloads.get(key(YearMonth.from(date).toString(), activePerson));
        if (!sharedMode && hasFeature) {
            showDayEditor(date, iso, payload);
        } else {
            showDayReadonly(date, iso, payload);
        }
    }

    private void showDayReadonly(LocalDate date, String iso, JsonObject payload) {
        List<JsonObject> entries = entriesForDay(payload, iso);
        double hours = 0;
        for (JsonObject entry : entries) hours += entryHours(entry);

        BottomSheetDialog dialog = new BottomSheetDialog(fragment.requireContext());
        View content = LayoutInflater.from(fragment.requireContext()).inflate(R.layout.dialog_schedule_day, null, false);
        dialog.setContentView(content);
        ScheduleSheet.prepare(dialog);

        TextView dateView = content.findViewById(R.id.day_sheet_date);
        TextView weekdayView = content.findViewById(R.id.day_sheet_weekday);
        TextView todayView = content.findViewById(R.id.day_sheet_today);
        TextView summaryView = content.findViewById(R.id.day_sheet_summary);
        LinearLayout list = content.findViewById(R.id.day_sheet_entries);
        TextView empty = content.findViewById(R.id.day_sheet_empty);
        View noteSection = content.findViewById(R.id.day_sheet_note_section);
        TextView noteView = content.findViewById(R.id.day_sheet_note);
        TextView sourceView = content.findViewById(R.id.day_sheet_source);

        dateView.setText(RANGE.format(date));
        weekdayView.setText("周" + "一二三四五六日".charAt(date.getDayOfWeek().getValue() - 1));
        todayView.setVisibility(date.equals(LocalDate.now()) ? View.VISIBLE : View.GONE);
        summaryView.setText(entries.size() + " 个班次 · " + formatHours(hours) + " 小时");
        empty.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);

        for (JsonObject entry : entries) {
            View row = LayoutInflater.from(fragment.requireContext())
                    .inflate(R.layout.item_schedule_day_entry, list, false);
            TextView time = row.findViewById(R.id.day_entry_time);
            TextView hourView = row.findViewById(R.id.day_entry_hours);
            TextView note = row.findViewById(R.id.day_entry_note);
            time.setText(string(entry, "start") + " – " + string(entry, "end"));
            hourView.setText(formatHours(entryHours(entry)) + "h");
            String text = string(entry, "note");
            note.setText(text);
            note.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
            list.addView(row);
        }

        String dayNote = dayNote(payload, iso);
        noteSection.setVisibility(dayNote.isEmpty() ? View.GONE : View.VISIBLE);
        noteView.setText(dayNote);

        if (sharedMode) {
            sourceView.setVisibility(View.VISIBLE);
            sourceView.setText("只读 · 由 " + (sharedOwnerName == null ? "对方" : sharedOwnerName) + " 共享");
        }

        View.OnClickListener close = v -> dialog.dismiss();
        content.findViewById(R.id.day_sheet_close).setOnClickListener(close);
        content.findViewById(R.id.day_sheet_footer_close).setOnClickListener(close);
        dialog.show();
    }

    private static final class EditRow {
        String start;
        String end;
        TextView startView;
        TextView endView;
        EditText noteView;
    }

    private void showDayEditor(LocalDate date, String iso, JsonObject payload) {
        if (activePerson.isEmpty()) {
            activePerson = selfName.isEmpty() ? "本人" : selfName;
        }
        BottomSheetDialog dialog = new BottomSheetDialog(fragment.requireContext());
        View content = LayoutInflater.from(fragment.requireContext())
                .inflate(R.layout.dialog_schedule_edit_day, null, false);
        dialog.setContentView(content);
        ScheduleSheet.prepare(dialog);

        TextView dateView = content.findViewById(R.id.edit_day_date);
        TextView personView = content.findViewById(R.id.edit_day_person);
        LinearLayout list = content.findViewById(R.id.edit_day_entries);
        TextView empty = content.findViewById(R.id.edit_day_empty);
        EditText noteInput = content.findViewById(R.id.edit_day_note);
        TextView errorView = content.findViewById(R.id.edit_day_error);
        TextView addButton = content.findViewById(R.id.edit_day_add);

        dateView.setText(RANGE.format(date));
        personView.setText("周" + "一二三四五六日".charAt(date.getDayOfWeek().getValue() - 1)
                + (activePerson.isEmpty() ? "" : " · " + activePerson));
        noteInput.setText(dayNote(payload, iso));

        List<EditRow> rows = new ArrayList<>();
        for (JsonObject entry : entriesForDay(payload, iso)) {
            addEditRow(list, rows, empty, string(entry, "start"), string(entry, "end"), string(entry, "note"));
        }
        refreshEmpty(empty, rows);

        addButton.setOnClickListener(v -> {
            addEditRow(list, rows, empty, "09:00", "18:00", "");
        });
        content.findViewById(R.id.edit_day_close).setOnClickListener(v -> dialog.dismiss());
        content.findViewById(R.id.edit_day_cancel).setOnClickListener(v -> dialog.dismiss());
        content.findViewById(R.id.edit_day_save).setOnClickListener(v -> {
            String invalid = validateRows(rows);
            if (invalid != null) {
                errorView.setVisibility(View.VISIBLE);
                errorView.setText(invalid);
                return;
            }
            saveDay(dialog, iso, payload, rows, noteInput.getText().toString().trim());
        });
        dialog.show();
    }

    private void addEditRow(LinearLayout list, List<EditRow> rows, TextView empty,
                            String start, String end, String note) {
        View row = LayoutInflater.from(fragment.requireContext())
                .inflate(R.layout.item_schedule_edit_entry, list, false);
        EditRow holder = new EditRow();
        holder.start = start;
        holder.end = end;
        holder.startView = row.findViewById(R.id.edit_entry_start);
        holder.endView = row.findViewById(R.id.edit_entry_end);
        holder.noteView = row.findViewById(R.id.edit_entry_note);
        holder.startView.setText(start);
        holder.endView.setText(end);
        holder.noteView.setText(note);
        holder.startView.setOnClickListener(v -> pickTime(holder.startView, holder, true));
        holder.endView.setOnClickListener(v -> pickTime(holder.endView, holder, false));
        row.findViewById(R.id.edit_entry_remove).setOnClickListener(v -> {
            list.removeView(row);
            rows.remove(holder);
            refreshEmpty(empty, rows);
        });
        rows.add(holder);
        list.addView(row);
        refreshEmpty(empty, rows);
    }

    private void refreshEmpty(TextView empty, List<EditRow> rows) {
        if (empty != null) empty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void pickTime(TextView target, EditRow holder, boolean isStart) {
        String current = isStart ? holder.start : holder.end;
        int hour = 9;
        int minute = 0;
        try {
            String[] parts = current.split(":");
            hour = Integer.parseInt(parts[0]) % 24;
            minute = Integer.parseInt(parts[1]);
        } catch (RuntimeException ignored) {
            // 使用默认时间
        }
        new android.app.TimePickerDialog(fragment.requireContext(),
                (TimePicker view, int h, int m) -> {
                    String value = String.format(Locale.US, "%02d:%02d", h, m);
                    if (isStart) holder.start = value;
                    else holder.end = value;
                    target.setText(value);
                }, hour, minute, true).show();
    }

    private String validateRows(List<EditRow> rows) {
        for (EditRow row : rows) {
            if (row.start == null || row.end == null) return "请选择开始和结束时间";
            if (row.start.equals(row.end)) return "开始和结束时间不能相同";
        }
        return null;
    }

    private void saveDay(BottomSheetDialog dialog, String iso, JsonObject payload,
                         List<EditRow> rows, String note) {
        rows.sort((a, b) -> a.start.compareTo(b.start));
        JsonArray entries = new JsonArray();
        JsonArray kept = new JsonArray();
        if (payload != null && payload.has("entries") && payload.get("entries").isJsonArray()) {
            for (JsonElement element : payload.getAsJsonArray("entries")) {
                if (!element.isJsonObject()) continue;
                JsonObject entry = element.getAsJsonObject();
                if (!iso.equals(string(entry, "date"))) kept.add(entry);
            }
        }
        for (EditRow row : rows) {
            JsonObject entry = new JsonObject();
            entry.addProperty("date", iso);
            entry.addProperty("person", activePerson);
            entry.addProperty("code", "T" + row.start.replace(":", "") + "-" + row.end.replace(":", ""));
            entry.addProperty("label", row.start + "-" + row.end);
            entry.addProperty("start", row.start);
            entry.addProperty("end", row.end);
            entry.addProperty("overnight", row.end.compareTo(row.start) <= 0);
            entry.addProperty("note", row.noteView.getText().toString().trim());
            kept.add(entry);
        }
        List<JsonObject> list = new ArrayList<>();
        for (JsonElement element : kept) {
            if (element.isJsonObject()) list.add(element.getAsJsonObject());
        }
        list.sort((a, b) -> {
            int byDate = string(a, "date").compareTo(string(b, "date"));
            return byDate != 0 ? byDate : string(a, "start").compareTo(string(b, "start"));
        });
        for (JsonObject entry : list) entries.add(entry);

        JsonObject body = new JsonObject();
        body.addProperty("schema", 1);
        body.addProperty("month", iso.substring(0, 7));
        body.addProperty("person", activePerson);
        JsonObject notes = new JsonObject();
        if (payload != null && payload.has("day_notes") && payload.get("day_notes").isJsonObject()) {
            notes = payload.getAsJsonObject("day_notes").deepCopy();
        }
        if (note.isEmpty()) notes.remove(iso);
        else notes.addProperty(iso, note);
        body.add("day_notes", notes);
        body.add("legend", payload != null && payload.has("legend") ? payload.get("legend") : new JsonArray());
        body.add("entries", entries);
        int revision = payload != null && payload.has("revision") ? payload.get("revision").getAsInt() : 0;

        dialog.dismiss();
        executor.execute(() -> {
            try {
                api.saveScheduleMonth(session.getBaseUrl(), session.getAccessToken(),
                        iso.substring(0, 7), body, revision);
                fragment.requireActivity().runOnUiThread(() -> {
                    showMessage("班表已更新");
                    loadAll(true);
                });
            } catch (IOException error) {
                showMessage("保存失败：" + message(error));
            }
        });
    }

    private List<JsonObject> entriesForDay(JsonObject payload, String iso) {
        List<JsonObject> entries = new ArrayList<>();
        if (payload != null && payload.has("entries") && payload.get("entries").isJsonArray()) {
            for (JsonElement element : payload.getAsJsonArray("entries")) {
                if (!element.isJsonObject()) continue;
                JsonObject entry = element.getAsJsonObject();
                if (iso.equals(string(entry, "date"))) entries.add(entry);
            }
        }
        entries.sort((a, b) -> string(a, "start").compareTo(string(b, "start")));
        return entries;
    }

    private String dayNote(JsonObject payload, String iso) {
        if (payload != null && payload.has("day_notes") && payload.get("day_notes").isJsonObject()) {
            JsonObject notes = payload.getAsJsonObject("day_notes");
            if (notes.has(iso) && !notes.get(iso).isJsonNull()) return notes.get(iso).getAsString();
        }
        return "";
    }

    private void showImport() {
        if (!hasFeature || sharedMode) return;
        JsonObject revisions = new JsonObject();
        for (Map.Entry<String, JsonObject> entry : payloads.entrySet()) {
            JsonObject payload = entry.getValue();
            if (payload.has("revision")) revisions.addProperty(entry.getKey(), payload.get("revision").getAsInt());
        }
        ScheduleImportSheet sheet = ScheduleImportSheet.newInstance(
                session.getBaseUrl(), session.getAccessToken(), monthKey(), revisions.toString());
        sheet.setOnImported(month -> {
            anchor = LocalDate.parse(month + "-01", ISO);
            if (mode == ScheduleBoardView.MODE_WEEK) anchor = anchor.withDayOfMonth(1);
            loadAll(true);
        });
        sheet.show(fragment.getParentFragmentManager(), "schedule-import");
    }

    private void chooseShared() {
        executor.execute(() -> {
            try {
                JsonArray owners = api.listSharedSchedules(session.getBaseUrl(), session.getAccessToken());
                if (owners == null || owners.size() == 0) {
                    showMessage("还没有账号把班表共享给你");
                    return;
                }
                String[] names = new String[owners.size()];
                String[] ids = new String[owners.size()];
                for (int i = 0; i < owners.size(); i++) {
                    JsonObject owner = owners.get(i).getAsJsonObject();
                    names[i] = owner.has("display_name") ? owner.get("display_name").getAsString() : "对方";
                    ids[i] = owner.get("owner_id").getAsString();
                }
                fragment.requireActivity().runOnUiThread(() -> {
                    if (names.length == 1) {
                        enterShared(ids[0], names[0]);
                        return;
                    }
                    new AlertDialog.Builder(fragment.requireContext(), R.style.AppDialogStyle)
                            .setTitle("查看谁的班表")
                            .setItems(names, (dialog, which) -> enterShared(ids[which], names[which]))
                            .setNegativeButton("取消", null)
                            .show();
                });
            } catch (IOException error) {
                showMessage("无法读取共享班表：" + message(error));
            }
        });
    }

    private void enterShared(String ownerId, String ownerName) {
        sharedMode = true;
        sharedOwnerId = ownerId;
        sharedOwnerName = ownerName;
        people.clear();
        activePerson = "";
        anchor = LocalDate.now();
        if (mode == ScheduleBoardView.MODE_MONTH) anchor = anchor.withDayOfMonth(1);
        updateChrome();
        renderPeople();
        loadAll(true);
    }

    private void exitShared() {
        sharedMode = false;
        sharedOwnerId = null;
        sharedOwnerName = null;
        anchor = LocalDate.now();
        if (mode == ScheduleBoardView.MODE_MONTH) anchor = anchor.withDayOfMonth(1);
        updateChrome();
        loadAll(false);
    }

    private void showOverflow(View anchorView) {
        PopupMenu menu = new PopupMenu(fragment.requireContext(), anchorView);
        menu.getMenu().add("刷新");
        if (hasFeature && !sharedMode) {
            menu.getMenu().add("人员与别名");
            menu.getMenu().add("添加人员");
        }
        if (hasShared && !sharedMode) menu.getMenu().add("查看共享班表");
        if (sharedMode) menu.getMenu().add(hasFeature ? "返回我的班表" : "切换共享班表");
        menu.setOnMenuItemClickListener(item -> {
            String title = item.getTitle().toString();
            if ("刷新".equals(title)) {
                loadAll(true);
            } else if ("人员与别名".equals(title)) {
                promptProfile();
            } else if ("添加人员".equals(title)) {
                promptAddPerson();
            } else if ("查看共享班表".equals(title) || "切换共享班表".equals(title)) {
                chooseShared();
            } else if ("返回我的班表".equals(title)) {
                exitShared();
            }
            return true;
        });
        menu.show();
    }

    private double entryHours(JsonObject entry) {
        try {
            int start = minutes(string(entry, "start"));
            int end = minutes(string(entry, "end"));
            if (end <= start) end += 24 * 60;
            return (end - start) / 60.0;
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    private int minutes(String value) {
        String[] parts = value.split(":");
        return Integer.parseInt(parts[0]) * 60 + Integer.parseInt(parts[1]);
    }

    private String formatHours(double hours) {
        if (Math.abs(hours - Math.rint(hours)) < 0.01) return String.valueOf((int) Math.rint(hours));
        return String.format(Locale.US, "%.1f", hours);
    }

    private static String string(JsonObject object, String key) {
        if (object == null || !object.has(key) || object.get(key).isJsonNull()) return "";
        try {
            return object.get(key).getAsString();
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    private String message(IOException error) {
        String text = error.getMessage();
        return text == null || text.isEmpty() ? "网络错误" : text;
    }

    private void setText(int id, String text) {
        ((TextView) root.findViewById(id)).setText(text);
    }

    private int color(int resId) {
        return androidx.core.content.ContextCompat.getColor(fragment.requireContext(), resId);
    }

    private int dp(int value) {
        return Math.round(fragment.getResources().getDisplayMetrics().density * value);
    }

    private void showMessage(String message) {
        if (destroyed) return;
        fragment.requireActivity().runOnUiThread(() ->
                Toast.makeText(fragment.requireContext(), message, Toast.LENGTH_LONG).show());
    }

    public void onDestroy() {
        destroyed = true;
        executor.shutdownNow();
    }
}
