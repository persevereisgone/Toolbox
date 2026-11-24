package Yu.code.toolbox.function.schedule;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import Yu.code.toolbox.R;

/**
 * 班表主画布：周视图是 24 小时时间轨，月视图是 7×6 网格加微型时间轨。
 * 只负责绘制与点击命中，数据由 ScheduleManager 注入。
 */
public class ScheduleBoardView extends View {

    public static final int MODE_WEEK = 0;
    public static final int MODE_MONTH = 1;

    public interface OnDayClickListener {
        void onDayClick(String isoDate);
    }

    private static final DateTimeFormatter MONTH_KEY = DateTimeFormatter.ofPattern("yyyy-MM", Locale.US);
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE;

    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lineSoftPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blockTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blockNotePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dayFaintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint weekdayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint restPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint restFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint restBadgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint todayFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint amberPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint noticePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int mode = MODE_WEEK;
    private LocalDate anchor = LocalDate.now();
    private LocalDate today = LocalDate.now();
    private boolean shared;
    private Map<String, JsonObject> payloads = Collections.emptyMap();
    private final Map<String, List<Entry>> entriesByDate = new HashMap<>();
    private final Map<String, String> dayNotes = new HashMap<>();
    private OnDayClickListener listener;

    private final float density;
    private final float scaledDensity;

    private final int paper;
    private final int ink;
    private final int muted;
    private final int faint;
    private final int line;
    private final int lineSoft;
    private final int blue;
    private final int blueSoft;
    private final int amber;
    private final int amberSoft;

    public ScheduleBoardView(Context context) {
        this(context, null);
    }

    public ScheduleBoardView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ScheduleBoardView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;
        scaledDensity = getResources().getDisplayMetrics().scaledDensity;
        paper = color(R.color.schedule_paper);
        ink = color(R.color.schedule_ink);
        muted = color(R.color.schedule_muted);
        faint = color(R.color.schedule_faint);
        line = color(R.color.schedule_line);
        lineSoft = color(R.color.schedule_line_soft);
        blue = color(R.color.schedule_blue);
        blueSoft = color(R.color.schedule_blue_soft);
        amber = color(R.color.schedule_amber);
        amberSoft = color(R.color.schedule_amber_soft);

        linePaint.setColor(line);
        linePaint.setStrokeWidth(Math.max(1f, dp(0.7f)));
        lineSoftPaint.setColor(lineSoft);
        lineSoftPaint.setStrokeWidth(Math.max(1f, dp(0.7f)));
        blockPaint.setColor(blue);
        blockTextPaint.setColor(ContextCompat.getColor(context, R.color.white));
        blockTextPaint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        blockTextPaint.setTextAlign(Paint.Align.CENTER);
        blockNotePaint.setColor(0xD9FFFFFF);
        blockNotePaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        blockNotePaint.setTextAlign(Paint.Align.CENTER);
        axisPaint.setColor(muted);
        axisPaint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.NORMAL));
        axisPaint.setTextAlign(Paint.Align.CENTER);
        dayPaint.setColor(ink);
        dayPaint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        dayFaintPaint.setColor(faint);
        dayFaintPaint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.NORMAL));
        weekdayPaint.setColor(muted);
        weekdayPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        restPaint.setColor(faint);
        restPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        restFillPaint.setColor(color(R.color.schedule_rest_bg));
        restBadgePaint.setColor(line);
        restBadgePaint.setStyle(Paint.Style.FILL);
        todayFillPaint.setColor(amberSoft);
        amberPaint.setColor(amber);
        noticePaint.setColor(muted);
        noticePaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        noticePaint.setTextAlign(Paint.Align.CENTER);

        setClickable(true);
        setFocusable(true);
        setContentDescription("班表");
    }

    public void setOnDayClickListener(OnDayClickListener listener) {
        this.listener = listener;
    }

    public void setData(int mode, LocalDate anchor, Map<String, JsonObject> payloads, boolean shared) {
        this.mode = mode;
        this.anchor = anchor == null ? LocalDate.now() : anchor;
        this.payloads = payloads == null ? Collections.emptyMap() : payloads;
        this.shared = shared;
        this.today = LocalDate.now();
        rebuildIndex();
        setContentDescription((mode == MODE_WEEK ? "周视图，" : "月视图，")
                + this.anchor.getYear() + "年" + this.anchor.getMonthValue() + "月");
        invalidate();
    }

    public void setMode(int mode) {
        this.mode = mode;
        invalidate();
    }

    private void rebuildIndex() {
        entriesByDate.clear();
        dayNotes.clear();
        for (JsonObject payload : payloads.values()) {
            if (payload == null) continue;
            if (payload.has("day_notes") && payload.get("day_notes").isJsonObject()) {
                JsonObject notes = payload.getAsJsonObject("day_notes");
                for (String key : notes.keySet()) {
                    if (notes.get(key).isJsonPrimitive()) dayNotes.put(key, notes.get(key).getAsString());
                }
            }
            if (!payload.has("entries") || !payload.get("entries").isJsonArray()) continue;
            JsonArray entries = payload.getAsJsonArray("entries");
            for (int i = 0; i < entries.size(); i++) {
                JsonObject raw = entries.get(i).getAsJsonObject();
                if (!raw.has("date") || !raw.has("start") || !raw.has("end")) continue;
                Entry entry = new Entry();
                entry.date = raw.get("date").getAsString();
                entry.start = minutes(raw.get("start").getAsString());
                entry.end = minutes(raw.get("end").getAsString());
                if (entry.end <= entry.start) entry.end += 24 * 60;
                entry.startLabel = shortTime(raw.get("start").getAsString());
                entry.endLabel = shortTime(raw.get("end").getAsString());
                entry.note = raw.has("note") && !raw.get("note").isJsonNull()
                        ? raw.get("note").getAsString() : "";
                entriesByDate.computeIfAbsent(entry.date, key -> new ArrayList<>()).add(entry);
            }
        }
        for (List<Entry> list : entriesByDate.values()) {
            list.sort((a, b) -> Integer.compare(a.start, b.start));
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(paper);
        if (mode == MODE_WEEK) drawWeek(canvas);
        else drawMonth(canvas);
    }

    private void drawWeek(Canvas canvas) {
        float axisH = dp(22);
        float gutter = dp(58);
        float railLeft = gutter;
        float railRight = getWidth() - dp(8);
        LocalDate monday = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        float rowH = (getHeight() - axisH) / 7f;

        drawWeekAxis(canvas, railLeft, railRight, axisH);

        for (int i = 0; i < 7; i++) {
            LocalDate date = monday.plusDays(i);
            float top = axisH + i * rowH;
            float bottom = top + rowH;
            boolean isToday = date.equals(today);
            List<Entry> entries = entriesByDate.getOrDefault(ISO.format(date), Collections.emptyList());
            boolean rest = entries.isEmpty() && payloads.containsKey(YearMonth.from(date).toString());
            if (rest && !isToday) {
                canvas.drawRect(0, top, getWidth(), bottom, restFillPaint);
            }
            if (isToday) {
                canvas.drawRect(0, top, getWidth(), bottom, todayFillPaint);
                canvas.drawRect(0, top, dp(3), bottom, amberPaint);
            }
            canvas.drawLine(0, top, getWidth(), top, linePaint);
            if (i == 6) canvas.drawLine(0, bottom - linePaint.getStrokeWidth(), getWidth(), bottom - linePaint.getStrokeWidth(), linePaint);

            String iso = ISO.format(date);
            boolean weekend = date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY;

            weekdayPaint.setTextSize(sp(9));
            weekdayPaint.setColor(isToday ? amber : muted);
            canvas.drawText("周" + "一二三四五六日".charAt(date.getDayOfWeek().getValue() - 1),
                    dp(8), top + dp(13), weekdayPaint);

            dayPaint.setTextSize(sp(22));
            dayPaint.setColor(isToday ? amber : (weekend ? muted : ink));
            canvas.drawText(String.valueOf(date.getDayOfMonth()), dp(7), top + dp(36), dayPaint);

            float labelY = top + dp(48);
            if (isToday) {
                weekdayPaint.setTextSize(sp(8));
                weekdayPaint.setColor(amber);
                canvas.drawText("今天", dp(8), labelY, weekdayPaint);
                labelY += dp(10);
            }
            String note = dayNotes.get(iso);
            if (note != null && !note.isEmpty()) {
                weekdayPaint.setTextSize(sp(8));
                weekdayPaint.setColor(amber);
                canvas.drawText(note, dp(8), labelY, weekdayPaint);
            }

            if (entries.isEmpty()) {
                if (rest) {
                    float badgeW = dp(38);
                    float badgeH = dp(20);
                    float badgeRight = getWidth() - dp(8);
                    float badgeTop = top + dp(10);
                    RectF badge = new RectF(badgeRight - badgeW, badgeTop, badgeRight, badgeTop + badgeH);
                    canvas.drawRoundRect(badge, dp(10), dp(10), restBadgePaint);
                    restPaint.setTextSize(sp(10));
                    restPaint.setColor(muted);
                    restPaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
                    restPaint.setTextAlign(Paint.Align.CENTER);
                    canvas.drawText("休", badge.centerX(), badge.centerY() + dp(3.5f), restPaint);
                    restPaint.setTextAlign(Paint.Align.LEFT);
                    restPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
                }
            } else {
                drawWeekBlocks(canvas, entries, railLeft, railRight, top, rowH);
            }
        }
    }

    private void drawWeekAxis(Canvas canvas, float left, float right, float axisH) {
        axisPaint.setTextSize(sp(9));
        for (int hour = 0; hour <= 24; hour += 6) {
            float x = left + (right - left) * hour / 24f;
            canvas.drawText(String.format(Locale.US, "%02d", hour), x, axisH - dp(5), axisPaint);
            if (hour > 0 && hour < 24) {
                canvas.drawLine(x, axisH, x, getHeight(), lineSoftPaint);
            }
        }
    }

    private void drawWeekBlocks(Canvas canvas, List<Entry> entries, float left, float right,
                                float top, float rowH) {
        float railWidth = right - left;
        float blockHeight = Math.min(dp(34), rowH - dp(8));
        float blockTop = top + (rowH - blockHeight) / 2f;
        for (Entry entry : entries) {
            int start = Math.max(0, Math.min(24 * 60, entry.start));
            int end = Math.max(start + 1, Math.min(24 * 60, entry.end));
            float x1 = left + railWidth * start / (24f * 60f);
            float x2 = left + railWidth * end / (24f * 60f);
            float width = Math.max(dp(26), x2 - x1);
            if (x1 + width > right) x1 = Math.max(left, right - width);
            RectF rect = new RectF(x1, blockTop, x1 + width, blockTop + blockHeight);
            canvas.drawRoundRect(rect, dp(2), dp(2), blockPaint);

            canvas.save();
            canvas.clipRect(rect);
            String label = entry.startLabel + "–" + entry.endLabel;
            float textSize = width >= dp(96) ? sp(12) : sp(10);
            blockTextPaint.setTextSize(textSize);
            boolean hasNote = !entry.note.isEmpty() && width >= dp(86);
            Paint.FontMetrics metrics = blockTextPaint.getFontMetrics();
            float centerY = rect.centerY();
            float baseline = centerY - (metrics.ascent + metrics.descent) / 2f;
            if (hasNote) {
                baseline -= dp(4);
            }
            canvas.drawText(label, rect.centerX(), baseline, blockTextPaint);
            if (hasNote) {
                blockNotePaint.setTextSize(sp(8));
                canvas.drawText(entry.note, rect.centerX(), rect.bottom - dp(5), blockNotePaint);
            }
            canvas.restore();
        }
    }

    private void drawMonth(Canvas canvas) {
        float headerH = dp(22);
        float cellW = getWidth() / 7f;
        float cellH = (getHeight() - headerH) / 6f;
        String[] weekdays = {"一", "二", "三", "四", "五", "六", "日"};

        weekdayPaint.setTextSize(sp(10));
        weekdayPaint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < 7; i++) {
            canvas.drawText(weekdays[i], cellW * (i + 0.5f), headerH - dp(6), weekdayPaint);
        }
        weekdayPaint.setTextAlign(Paint.Align.LEFT);

        LocalDate first = anchor.withDayOfMonth(1);
        int offset = (first.getDayOfWeek().getValue() + 6) % 7;
        LocalDate gridStart = first.minusDays(offset);

        for (int i = 0; i <= 7; i++) {
            float x = Math.min(getWidth() - 0.5f, cellW * i);
            canvas.drawLine(x, headerH, x, getHeight(), linePaint);
        }
        for (int r = 0; r <= 6; r++) {
            float y = Math.min(getHeight() - 0.5f, headerH + cellH * r);
            canvas.drawLine(0, y, getWidth(), y, linePaint);
        }

        for (int i = 0; i < 42; i++) {
            int col = i % 7;
            int row = i / 7;
            LocalDate date = gridStart.plusDays(i);
            boolean current = date.getYear() == anchor.getYear() && date.getMonth() == anchor.getMonth();
            boolean isToday = date.equals(today);
            float left = col * cellW;
            float top = headerH + row * cellH;

            if (current) {
                String iso = ISO.format(date);
                List<Entry> entries = entriesByDate.getOrDefault(iso, Collections.emptyList());
                float railLeft = left + dp(7);
                float railRight = left + cellW - dp(7);
                float railY = top + cellH - dp(11);
                lineSoftPaint.setStrokeWidth(Math.max(1f, dp(2)));
                canvas.drawLine(railLeft, railY, railRight, railY, lineSoftPaint);
                lineSoftPaint.setStrokeWidth(Math.max(1f, dp(0.7f)));
                if (!entries.isEmpty()) {
                    float span = railRight - railLeft;
                    for (Entry entry : entries) {
                        int start = Math.max(0, Math.min(24 * 60, entry.start));
                        int end = Math.max(start + 1, Math.min(24 * 60, entry.end));
                        float x1 = railLeft + span * start / (24f * 60f);
                        float x2 = railLeft + span * end / (24f * 60f);
                        Canvas rail = canvas;
                        rail.drawRoundRect(new RectF(x1, railY - dp(2), Math.max(x1 + dp(2), x2), railY + dp(1)), dp(1), dp(1), blockPaint);
                    }
                }
            }

            dayPaint.setTextSize(current ? sp(12) : sp(9));
            dayFaintPaint.setTextSize(sp(9));
            Paint paint = current ? dayPaint : dayFaintPaint;
            paint.setColor(isToday ? amber : (current ? ink : faint));
            canvas.drawText(String.valueOf(date.getDayOfMonth()), left + dp(7), top + dp(16), paint);

            if (current && isToday) {
                canvas.drawCircle(left + cellW - dp(9), top + dp(9), dp(2.4f), amberPaint);
            }
            if (isToday) {
                canvas.drawRect(left + dp(7), top + cellH - dp(3.5f),
                        left + cellW - dp(7), top + cellH - dp(1.5f), amberPaint);
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_UP) {
            LocalDate date = dateAt(event.getX(), event.getY());
            if (date != null) {
                performClick();
                if (listener != null) listener.onDayClick(ISO.format(date));
                return true;
            }
        }
        return super.onTouchEvent(event);
    }

    private LocalDate dateAt(float x, float y) {
        if (mode == MODE_WEEK) {
            float axisH = dp(22);
            float rowH = (getHeight() - axisH) / 7f;
            if (y < axisH || rowH <= 0) return null;
            int row = (int) ((y - axisH) / rowH);
            if (row < 0 || row > 6) return null;
            return anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusDays(row);
        }
        float headerH = dp(22);
        float cellW = getWidth() / 7f;
        float cellH = (getHeight() - headerH) / 6f;
        if (y < headerH || cellW <= 0 || cellH <= 0) return null;
        int col = (int) (x / cellW);
        int row = (int) ((y - headerH) / cellH);
        if (col < 0 || col > 6 || row < 0 || row > 5) return null;
        LocalDate first = anchor.withDayOfMonth(1);
        int offset = (first.getDayOfWeek().getValue() + 6) % 7;
        LocalDate date = first.minusDays(offset).plusDays(row * 7L + col);
        if (date.getMonth() != anchor.getMonth()) return null;
        return date;
    }

    private JsonObject payloadFor(LocalDate date) {
        return payloads.get(YearMonth.from(date).toString());
    }

    private int minutes(String value) {
        String[] parts = value.split(":");
        if (parts.length < 2) return 0;
        try {
            return Integer.parseInt(parts[0]) * 60 + Integer.parseInt(parts[1]);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private String shortTime(String value) {
        return value.endsWith(":00") ? value.substring(0, value.length() - 3) : value;
    }

    private int color(int resId) {
        return ContextCompat.getColor(getContext(), resId);
    }

    private float dp(float value) {
        return value * density;
    }

    private float sp(float value) {
        return value * scaledDensity;
    }

    private static final class Entry {
        String date;
        String startLabel;
        String endLabel;
        String note = "";
        int start;
        int end;
    }
}
