package Yu.code.toolbox.function.schedule;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import Yu.code.toolbox.R;
import Yu.code.toolbox.sync.CloudApiClient;

/**
 * 两步导入：粘贴文本 → 解析后勾选要保存的人员 → 一次写入。
 *
 * <p>解析不了的行不影响保存，会作为 skipped 跳过。</p>
 */
public final class ScheduleImportSheet extends BottomSheetDialogFragment {

    public interface OnImported {
        void onImported(String month);
    }

    private static final String ARG_BASE_URL = "base_url";
    private static final String ARG_TOKEN = "token";
    private static final String ARG_MONTH = "month";
    private static final String ARG_REVISIONS = "revisions";

    private final CloudApiClient api = new CloudApiClient();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private EditText textView;
    private TextView actionView;
    private TextView warningView;
    private TextView peopleLabel;
    private LinearLayout peopleGroup;
    private TextView subtitleView;

    private String baseUrl;
    private String token;
    private String month;
    private JsonObject revisions = new JsonObject();
    private final Set<String> selected = new LinkedHashSet<>();
    private final Map<String, Integer> draftCounts = new LinkedHashMap<>();
    private final List<CheckBox> boxes = new ArrayList<>();
    private String previewText;
    private int unresolvedCount;
    private boolean parsed;
    private boolean busy;
    private OnImported onImported;

    public static ScheduleImportSheet newInstance(String baseUrl, String token, String month,
                                                  String revisionsJson) {
        ScheduleImportSheet sheet = new ScheduleImportSheet();
        Bundle args = new Bundle();
        args.putString(ARG_BASE_URL, baseUrl);
        args.putString(ARG_TOKEN, token);
        args.putString(ARG_MONTH, month);
        args.putString(ARG_REVISIONS, revisionsJson);
        sheet.setArguments(args);
        return sheet;
    }

    public void setOnImported(OnImported listener) {
        this.onImported = listener;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Bundle args = getArguments();
        if (args != null) {
            baseUrl = args.getString(ARG_BASE_URL, "");
            token = args.getString(ARG_TOKEN, "");
            month = args.getString(ARG_MONTH, "");
            try {
                JsonElement element = JsonParser.parseString(args.getString(ARG_REVISIONS, "{}"));
                if (element.isJsonObject()) revisions = element.getAsJsonObject();
            } catch (RuntimeException ignored) {
                revisions = new JsonObject();
            }
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.dialog_schedule_import, container, false);
        textView = view.findViewById(R.id.import_text);
        actionView = view.findViewById(R.id.import_action);
        warningView = view.findViewById(R.id.import_warning);
        peopleLabel = view.findViewById(R.id.import_people_label);
        peopleGroup = view.findViewById(R.id.import_people);
        subtitleView = view.findViewById(R.id.import_subtitle);

        view.findViewById(R.id.import_paste).setOnClickListener(v -> pasteFromClipboard());
        view.findViewById(R.id.import_cancel).setOnClickListener(v -> dismiss());
        actionView.setOnClickListener(v -> {
            if (busy) return;
            if (!parsed) parse();
            else commit();
        });
        return view;
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() instanceof BottomSheetDialog) {
            ScheduleSheet.prepare((BottomSheetDialog) getDialog());
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void pasteFromClipboard() {
        ClipboardManager clipboard = (ClipboardManager) requireContext()
                .getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null || !clipboard.hasPrimaryClip() || clipboard.getPrimaryClip() == null) {
            toast("剪贴板里没有文本");
            return;
        }
        ClipData.Item item = clipboard.getPrimaryClip().getItemAt(0);
        if (item.getText() != null) {
            textView.setText(item.getText());
            textView.setSelection(textView.getText().length());
        }
    }

    private void parse() {
        String text = textView.getText().toString().trim();
        if (text.isEmpty()) {
            toast("先粘贴班表文本");
            return;
        }
        previewText = text;
        setBusy(true, "解析中…");
        executor.execute(() -> {
            try {
                JsonObject preview = api.previewSchedule(baseUrl, token, text, month, null);
                if (!isAdded()) return;
                requireActivity().runOnUiThread(() -> {
                    setBusy(false, "解析班表");
                    applyPreview(preview);
                });
            } catch (IOException error) {
                if (!isAdded()) return;
                requireActivity().runOnUiThread(() -> {
                    setBusy(false, "解析班表");
                    toast("解析失败：" + message(error));
                });
            }
        });
    }

    private void applyPreview(JsonObject preview) {
        JsonArray drafts = preview.has("drafts") && preview.get("drafts").isJsonArray()
                ? preview.getAsJsonArray("drafts") : new JsonArray();
        draftCounts.clear();
        for (JsonElement element : drafts) {
            if (!element.isJsonObject()) continue;
            JsonObject draft = element.getAsJsonObject();
            String person = string(draft, "person");
            int count = draft.has("entries") && draft.get("entries").isJsonArray()
                    ? draft.getAsJsonArray("entries").size() : 0;
            if (!person.isEmpty()) draftCounts.merge(person, count, Integer::sum);
        }
        unresolvedCount = preview.has("unresolved") && preview.get("unresolved").isJsonArray()
                ? preview.getAsJsonArray("unresolved").size() : 0;

        boxes.clear();
        selected.clear();
        peopleGroup.removeAllViews();
        for (Map.Entry<String, Integer> entry : draftCounts.entrySet()) {
            CheckBox box = new CheckBox(requireContext());
            box.setTag(entry.getKey());
            box.setText(entry.getKey() + "  ·  " + entry.getValue() + " 个班次");
            box.setTextSize(14);
            box.setTextColor(requireContext().getColor(R.color.schedule_ink));
            box.setChecked(false);
            box.setButtonTintList(android.content.res.ColorStateList.valueOf(
                    requireContext().getColor(R.color.schedule_blue)));
            android.widget.LinearLayout row = new android.widget.LinearLayout(requireContext());
            row.setBackgroundResource(R.drawable.bg_schedule_option);
            row.setPadding(dp(10), 0, dp(12), 0);
            row.addView(box, new android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
            box.setOnCheckedChangeListener((button, checked) -> {
                String name = String.valueOf(button.getTag());
                if (checked) selected.add(name);
                else selected.remove(name);
                row.setBackgroundResource(checked
                        ? R.drawable.bg_schedule_option_selected
                        : R.drawable.bg_schedule_option);
                updateAction();
            });
            android.widget.LinearLayout.LayoutParams rowParams =
                    new android.widget.LinearLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            rowParams.topMargin = dp(8);
            peopleGroup.addView(row, rowParams);
            boxes.add(box);
        }
        peopleLabel.setVisibility(boxes.isEmpty() ? View.GONE : View.VISIBLE);
        peopleGroup.setVisibility(boxes.isEmpty() ? View.GONE : View.VISIBLE);
        if (boxes.size() > 1) {
            peopleLabel.setText("识别到 " + boxes.size() + " 个人，勾选要保存的（默认不选）：");
        } else {
            peopleLabel.setText("识别到 1 个人，勾选后保存：");
        }

        if (unresolvedCount > 0) {
            warningView.setVisibility(View.VISIBLE);
            warningView.setText("有 " + unresolvedCount + " 行无法解析，保存时会自动跳过，其余正常写入。");
        } else {
            warningView.setVisibility(View.GONE);
        }
        if (boxes.isEmpty()) {
            warningView.setVisibility(View.VISIBLE);
            warningView.setText("没有识别到可导入的班次。请检查「姓名 + 开始-结束」的格式，也可以手动添加。");
        }
        parsed = true;
        subtitleView.setText("勾选要保存的人员；多个人员的班表会分别归档。");
        updateAction();
    }

    private void updateAction() {
        if (draftCounts.isEmpty()) {
            actionView.setText("没有可导入的班次");
            actionView.setAlpha(0.5f);
            actionView.setEnabled(false);
            return;
        }
        int count = 0;
        for (String name : selected) count += draftCounts.getOrDefault(name, 0);
        actionView.setEnabled(!busy && !selected.isEmpty());
        actionView.setAlpha(selected.isEmpty() ? 0.5f : 1f);
        actionView.setText("保存 " + selected.size() + " 人 · " + count + " 个班次");
    }

    private void commit() {
        if (selected.isEmpty()) {
            toast("先选择要保存的人员");
            return;
        }
        setBusy(true, "保存中…");
        JsonArray persons = new JsonArray();
        for (String name : selected) persons.add(name);
        JsonObject bodyRevisions = revisions.deepCopy();
        for (String name : selected) {
            String key = month + "~" + name;
            if (!bodyRevisions.has(key)) bodyRevisions.addProperty(key, revisionFor(month, name));
        }
        String text = previewText;
        executor.execute(() -> {
            try {
                JsonObject result = api.commitSchedule(baseUrl, token, text, month, persons, bodyRevisions);
                if (!isAdded()) return;
                int saved = result.has("saved") && result.get("saved").isJsonArray()
                        ? result.get("saved").getAsJsonArray().size() : persons.size();
                int skipped = result.has("skipped") && result.get("skipped").isJsonArray()
                        ? result.get("skipped").getAsJsonArray().size() : 0;
                requireActivity().runOnUiThread(() -> {
                    setBusy(false, "");
                    toast("已保存 " + saved + " 份班表" + (skipped > 0 ? "，跳过 " + skipped + " 行" : ""));
                    if (onImported != null) onImported.onImported(month);
                    dismissAllowingStateLoss();
                });
            } catch (IOException error) {
                if (!isAdded()) return;
                requireActivity().runOnUiThread(() -> {
                    setBusy(false, "");
                    updateAction();
                    toast("保存失败：" + message(error));
                });
            }
        });
    }

    private int revisionFor(String targetMonth, String person) {
        String[] keys = {targetMonth + "~" + person, targetMonth + ":" + person, targetMonth};
        for (String key : keys) {
            if (revisions.has(key) && !revisions.get(key).isJsonNull()) {
                try {
                    return revisions.get(key).getAsInt();
                } catch (RuntimeException ignored) {
                    return 0;
                }
            }
        }
        return 0;
    }

    private void setBusy(boolean value, String label) {
        busy = value;
        actionView.setEnabled(!value);
        actionView.setAlpha(value ? 0.6f : 1f);
        if (label != null && !label.isEmpty()) actionView.setText(label);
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

    private void toast(String message) {
        if (isAdded()) Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        executor.shutdownNow();
    }
}
