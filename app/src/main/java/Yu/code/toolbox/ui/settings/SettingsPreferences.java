package Yu.code.toolbox.ui.settings;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

/**
 * Small, local-only preferences that shape the app experience.
 */
public final class SettingsPreferences {

    private static final String PREFS = "appearance_prefs";
    private static final String KEY_THEME = "theme_mode";
    private static final String KEY_START_PAGE = "start_page";

    public static final int THEME_SYSTEM = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_DARK = 2;

    public static final int START_HOME = 0;
    public static final int START_MINE = 1;

    private SettingsPreferences() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static int getThemeMode(Context context) {
        int value = prefs(context).getInt(KEY_THEME, THEME_SYSTEM);
        return value < THEME_SYSTEM || value > THEME_DARK ? THEME_SYSTEM : value;
    }

    public static void setThemeMode(Context context, int mode) {
        prefs(context).edit().putInt(KEY_THEME, mode).apply();
        applyTheme(context);
    }

    public static void applyTheme(Context context) {
        int mode;
        switch (getThemeMode(context)) {
            case THEME_LIGHT:
                mode = AppCompatDelegate.MODE_NIGHT_NO;
                break;
            case THEME_DARK:
                mode = AppCompatDelegate.MODE_NIGHT_YES;
                break;
            default:
                mode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
                break;
        }
        AppCompatDelegate.setDefaultNightMode(mode);
    }

    public static String themeLabel(Context context) {
        switch (getThemeMode(context)) {
            case THEME_LIGHT:
                return "浅色";
            case THEME_DARK:
                return "深色";
            default:
                return "跟随系统";
        }
    }

    public static int getStartPage(Context context) {
        int value = prefs(context).getInt(KEY_START_PAGE, START_HOME);
        return value == START_MINE ? START_MINE : START_HOME;
    }

    public static void setStartPage(Context context, int page) {
        prefs(context).edit()
                .putInt(KEY_START_PAGE, page == START_MINE ? START_MINE : START_HOME)
                .apply();
    }

    public static String startPageLabel(Context context) {
        return getStartPage(context) == START_MINE ? "我的" : "首页";
    }
}
