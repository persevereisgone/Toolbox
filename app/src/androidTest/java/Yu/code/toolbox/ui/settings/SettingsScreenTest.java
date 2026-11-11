package Yu.code.toolbox.ui.settings;

import androidx.test.espresso.matcher.ViewMatchers;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import Yu.code.toolbox.MainActivity;
import Yu.code.toolbox.R;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;

@RunWith(AndroidJUnit4.class)
public class SettingsScreenTest {

    @Rule
    public ActivityScenarioRule<MainActivity> activityRule =
            new ActivityScenarioRule<>(MainActivity.class);

    @Test
    public void settingsShowsCorePreferences() {
        navigateToSettings();

        onView(ViewMatchers.withId(R.id.text_theme_value))
                .check(matches(isDisplayed()));
        onView(ViewMatchers.withId(R.id.text_start_page_value))
                .check(matches(isDisplayed()));
        onView(ViewMatchers.withId(R.id.text_cache_size))
                .check(matches(isDisplayed()));
    }

    @Test
    public void themeDialogShowsAllModes() {
        navigateToSettings();

        onView(ViewMatchers.withId(R.id.item_theme))
                .perform(scrollTo(), click());

        onView(allOf(withId(android.R.id.text1), withText("浅色")))
                .check(matches(isDisplayed()));
        onView(allOf(withId(android.R.id.text1), withText("深色")))
                .check(matches(isDisplayed()));
    }

    private void navigateToSettings() {
        onView(ViewMatchers.withId(R.id.nav_slideshow))
                .perform(click());
        onView(ViewMatchers.withId(R.id.mine_item_settings))
                .perform(scrollTo(), click());
    }
}
