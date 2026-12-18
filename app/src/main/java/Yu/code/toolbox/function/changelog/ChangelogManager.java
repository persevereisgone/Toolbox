package Yu.code.toolbox.function.changelog;

import android.content.Context;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import Yu.code.toolbox.BuildConfig;
import Yu.code.toolbox.R;
import Yu.code.toolbox.sync.AppContentRepository;
import Yu.code.toolbox.sync.CloudApiClient;

public class ChangelogManager {
    private final Context context;
    private final View rootView;
    private final LinearLayout changelogContainer;

    public ChangelogManager(Context context, View rootView) {
        this.context = context;
        this.rootView = rootView;
        this.changelogContainer = rootView.findViewById(R.id.ll_changelog_container);
        renderChangelogEntries();
        refreshFromServer();
    }

    private void renderChangelogEntries() {
        JSONArray local = loadLocalEntries();
        JSONArray cached = loadCachedEntries();
        renderEntries(chooseEntries(local, cached));
    }

    private void renderEntries(JSONArray entries) {
        changelogContainer.removeAllViews();
        if (entries.length() == 0) {
            addFallbackEntry("暂无更新日志", "当前没有可展示的版本记录。");
            return;
        }

        // 仅展示当前版本（默认取第一条）
        changelogContainer.addView(createEntryView(entries.optJSONObject(0)));

        // 历史版本折叠区域
        if (entries.length() > 1) {
            addHistorySection(entries);
        }
    }

    private void refreshFromServer() {
        AppContentRepository.refreshChangelog(context, false, (entries, refreshed) -> {
            if (!refreshed || entries.isEmpty() || !rootView.isAttachedToWindow()) return;
            renderEntries(chooseEntries(loadLocalEntries(), toJson(entries)));
        });
    }

    /**
     * 服务端日志可能落后于当前安装包。服务端最新版本低于 App 版本时，
     * 使用随包日志，保证当前版本和补录的历史版本可见；服务端追平后自动切回。
     */
    private JSONArray chooseEntries(JSONArray local, JSONArray remote) {
        if (local.length() == 0) return remote;
        if (remote.length() == 0) return local;
        return compareVersion(newestVersion(remote), BuildConfig.VERSION_NAME) >= 0 ? remote : local;
    }

    private JSONArray loadLocalEntries() {
        try {
            return loadEntriesFromRaw();
        } catch (Exception ignored) {
            return new JSONArray();
        }
    }

    private String newestVersion(JSONArray entries) {
        String newest = "";
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.optJSONObject(i);
            if (entry == null) continue;
            String version = entry.optString("version", "");
            if (newest.isEmpty() || compareVersion(version, newest) > 0) newest = version;
        }
        return newest;
    }

    private int compareVersion(String left, String right) {
        int[] a = parseVersion(left);
        int[] b = parseVersion(right);
        for (int i = 0; i < 3; i++) {
            if (a[i] != b[i]) return Integer.compare(a[i], b[i]);
        }
        return 0;
    }

    private int[] parseVersion(String version) {
        int[] result = new int[3];
        if (version == null) return result;
        String cleaned = version.replaceAll("[^0-9.]", "");
        String[] parts = cleaned.split("[.]");
        for (int i = 0; i < result.length && i < parts.length; i++) {
            try {
                result[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException ignored) {
                result[i] = 0;
            }
        }
        return result;
    }

    private JSONArray loadCachedEntries() {
        try {
            return toJson(AppContentRepository.getCachedChangelog(context));
        } catch (RuntimeException ignored) {
            return new JSONArray();
        }
    }

    private JSONArray toJson(List<CloudApiClient.ChangelogEntry> entries) {
        JSONArray array = new JSONArray();
        for (CloudApiClient.ChangelogEntry entry : entries) {
            try {
                JSONObject item = new JSONObject();
                String version = entry.version == null ? "" : entry.version;
                if (version.isEmpty() && entry.title != null) version = entry.title;
                item.put("version", version);
                item.put("content", entry.content == null ? "" : entry.content);
                array.put(item);
            } catch (Exception ignored) {
            }
        }
        return array;
    }

    private void addHistorySection(JSONArray entries) {
        LinearLayout historyCard = new LinearLayout(context);
        historyCard.setOrientation(LinearLayout.VERTICAL);
        historyCard.setBackgroundResource(R.drawable.app_card_bg);
        historyCard.setPadding(dp(16), dp(16), dp(16), dp(16));

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        cardParams.topMargin = dp(12);
        historyCard.setLayoutParams(cardParams);

        TextView title = new TextView(context);
        title.setText("历史版本");
        title.setTextSize(18);
        title.setTextColor(context.getResources().getColor(R.color.app_text_primary));
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);

        TextView toggle = new TextView(context);
        toggle.setText("展开历史版本");
        toggle.setTextSize(14);
        toggle.setTextColor(context.getResources().getColor(R.color.app_primary_dark));
        toggle.setMinHeight(dp(48));
        toggle.setGravity(Gravity.CENTER_VERTICAL);
        toggle.setPadding(0, dp(4), 0, dp(4));
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        toggleParams.topMargin = dp(4);
        toggle.setLayoutParams(toggleParams);

        LinearLayout historyContainer = new LinearLayout(context);
        historyContainer.setOrientation(LinearLayout.VERTICAL);
        historyContainer.setVisibility(View.GONE);
        LinearLayout.LayoutParams historyParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        historyParams.topMargin = dp(10);
        historyContainer.setLayoutParams(historyParams);

        for (int i = 1; i < entries.length(); i++) {
            historyContainer.addView(createEntryView(entries.optJSONObject(i)));
        }

        toggle.setOnClickListener(v -> {
            boolean expanded = historyContainer.getVisibility() == View.VISIBLE;
            historyContainer.setVisibility(expanded ? View.GONE : View.VISIBLE);
            toggle.setText(expanded ? "展开历史版本" : "收起历史版本");
        });

        historyCard.addView(title);
        historyCard.addView(toggle);
        historyCard.addView(historyContainer);
        changelogContainer.addView(historyCard);
    }

    private View createEntryView(JSONObject entry) {
        View itemView = LayoutInflater.from(context).inflate(R.layout.item_changelog_entry, changelogContainer, false);
        TextView tvVersion = itemView.findViewById(R.id.tv_changelog_version);
        TextView tvContent = itemView.findViewById(R.id.tv_changelog_content);
        tvVersion.setText(entry == null ? "" : entry.optString("version", ""));
        tvContent.setText(entry == null ? "" : entry.optString("content", ""));
        return itemView;
    }

    private void addFallbackEntry(String title, String content) {
        try {
            JSONObject fallback = new JSONObject();
            fallback.put("version", title);
            fallback.put("content", content);
            changelogContainer.addView(createEntryView(fallback));
        } catch (Exception ignored) {
        }
    }

    private int dp(int value) {
        float density = context.getResources().getDisplayMetrics().density;
        return (int) (value * density);
    }

    private JSONArray loadEntriesFromRaw() throws Exception {
        InputStream inputStream = context.getResources().openRawResource(R.raw.changelog_entries);
        BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8));
        StringBuilder builder = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            builder.append(line);
        }
        reader.close();
        inputStream.close();
        return new JSONArray(builder.toString());
    }
}
