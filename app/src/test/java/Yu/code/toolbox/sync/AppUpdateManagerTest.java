package Yu.code.toolbox.sync;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AppUpdateManagerTest {
    @Test
    public void optionalUpdateIsShownOncePerVersion() {
        assertTrue(AppUpdateManager.shouldPrompt(false, 124, 0, 0L, 1_000L));
        assertFalse(AppUpdateManager.shouldPrompt(false, 124, 124, 0L, 1_000L));
        assertTrue(AppUpdateManager.shouldPrompt(false, 125, 124, 0L, 1_000L));
    }

    @Test
    public void forcedUpdateReappearsAfterCooldown() {
        long now = 10_000_000L;
        assertTrue(AppUpdateManager.shouldPrompt(true, 124, 0, 0L, now));
        assertFalse(AppUpdateManager.shouldPrompt(true, 124, 124, now - 1_000L, now));
        assertTrue(AppUpdateManager.shouldPrompt(true, 124, 124,
                now - 11 * 60 * 1000L, now));
    }
}
