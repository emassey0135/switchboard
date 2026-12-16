package dev.emassey0135.switchboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForegroundActivityTest {
    private val activity = ForegroundActivity()
    private val launcher = "com.jawon.han.launcher"
    private val settings = "com.android.settings"

    @Test fun lateHomeAfterFallbackAndSeveralEmptyReads() {
        assertEquals(1000L, activity.since(1100, 100))
        activity.resumed(1050, settings, "com.android.settings.FallbackHome")
        assertNull(activity.current)
        activity.since(1400, 400)
        assertEquals(1050L, activity.since(1800, 800))
        activity.resumed(1200, launcher, "LauncherActivity")
        assertEquals(launcher, activity.current)
        assertEquals(1200L, activity.since(2000, 1000))
    }

    @Test fun realSettingsAndReturningToHome() {
        activity.resumed(1100, settings, "Settings")
        assertEquals(settings, activity.current)
        activity.paused(1200, settings, "Settings")
        assertNull(activity.current)
        activity.resumed(1200, launcher, "LauncherActivity")
        assertEquals(launcher, activity.current)
    }

    @Test fun oldActivityPausingDoesNotClearItsReplacement() {
        activity.resumed(1300, settings, "Details")
        activity.paused(1301, settings, "Settings")
        assertEquals(settings, activity.current)
    }

    @Test fun clockMovingBackDiscardsStaleActivity() {
        activity.since(2000, 1000)
        activity.resumed(1800, settings, "Settings")
        assertEquals(400L, activity.since(1500, 1100))
        assertNull(activity.current)
    }
}
