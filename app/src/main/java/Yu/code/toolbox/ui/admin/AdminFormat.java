package Yu.code.toolbox.ui.admin;

import android.content.Context;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public final class AdminFormat {
    private static final DateTimeFormatter SHORT =
            DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA);
    private static final DateTimeFormatter DAY =
            DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.CHINA);

    private AdminFormat() {
    }

    public static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    public static String bytes(long value) {
        if (value < 1024) return value + " B";
        if (value < 1024L * 1024L) return String.format(Locale.CHINA, "%.1f KB", value / 1024.0);
        if (value < 1024L * 1024L * 1024L) {
            return String.format(Locale.CHINA, "%.1f MB", value / 1024.0 / 1024.0);
        }
        return String.format(Locale.CHINA, "%.1f GB", value / 1024.0 / 1024.0 / 1024.0);
    }

    public static String hours(long minutes) {
        double value = minutes / 60.0;
        if (Math.abs(value - Math.rint(value)) < 0.01) {
            return String.format(Locale.CHINA, "%.0fh", value);
        }
        return String.format(Locale.CHINA, "%.1fh", value);
    }

    public static String shortTime(String raw) {
        Instant instant = parse(raw);
        if (instant == null) return raw == null ? "" : raw;
        return SHORT.format(instant.atZone(ZoneId.systemDefault()));
    }

    public static String day(String raw) {
        Instant instant = parse(raw);
        if (instant == null) return raw == null ? "" : raw;
        return DAY.format(instant.atZone(ZoneId.systemDefault()));
    }

    public static String expiry(String raw) {
        if (raw == null || raw.isEmpty()) return "永久有效";
        Instant instant = parse(raw);
        if (instant == null) return raw;
        return "到期 " + DAY.format(instant.atZone(ZoneId.systemDefault()));
    }

    public static boolean expired(String raw) {
        if (raw == null || raw.isEmpty()) return false;
        Instant instant = parse(raw);
        return instant != null && instant.isBefore(Instant.now());
    }

    public static String actionLabel(String action) {
        if (action == null) return "";
        switch (action) {
            case "schedule.share.create":
                return "创建只读共享";
            case "schedule.share.revoke":
                return "撤销共享";
            case "schedule.share.owner_deactivated":
                return "停用账号（共享保留）";
            case "schedule.share.viewer_deactivated":
                return "停用查看账号";
            case "schedule.view":
                return "查看用户班表";
            case "user.role":
                return "调整账号角色";
            case "user.status":
                return "修改账号状态";
            case "user.delete":
                return "删除账号";
            case "feature.grant":
                return "开放功能权限";
            case "feature.revoke":
                return "收回功能权限";
            case "changelog.create":
                return "新建更新日志";
            case "changelog.update":
                return "编辑更新日志";
            case "changelog.delete":
                return "删除更新日志";
            case "release.create":
                return "新增客户端版本";
            case "release.update":
                return "修改客户端版本";
            case "release.delete":
                return "删除客户端版本";
            default:
                return action;
        }
    }

    public static String roleLabel(String role) {
        return "admin".equals(role) ? "管理员" : "普通用户";
    }

    private static Instant parse(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        try {
            return Instant.parse(raw);
        } catch (Exception ignored) {
        }
        try {
            return OffsetDateTime.parse(raw).toInstant();
        } catch (Exception ignored) {
        }
        try {
            return LocalDateTime.parse(raw).toInstant(ZoneOffset.UTC);
        } catch (Exception ignored) {
        }
        try {
            return LocalDate.parse(raw).atStartOfDay(ZoneId.systemDefault()).toInstant();
        } catch (Exception ignored) {
            return null;
        }
    }
}
