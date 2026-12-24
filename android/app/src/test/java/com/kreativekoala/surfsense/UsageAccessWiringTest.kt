package com.kreativekoala.surfsense

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Usage access refused ("Usage access refused" on the 2026-12-22 digest, 4 people in 7 days): every screen that would show this
 * phone's numbers says why they are missing and offers the switch again. Week used to show a bare "Nothing recorded in the last 7 days".
 */
class UsageAccessWiringTest {
    private val root = "src/main/java/com/kreativekoala/surfsense"
    private fun src(path: String) = File("$root/$path").readText()

    @Test fun weekShowsTheNoticeWithTheButtonWhenAccessIsOff() {
        val week = src("ui/screens/WeekScreen.kt")
        assertTrue(week.contains("if (!usageAccessGranted) item { UsageAccessNotice(usageAccessStillOff, onOpenUsageAccess) }"))
        // Before the loading / failed branch, so it shows even when the week cannot load.
        assertTrue(week.indexOf("UsageAccessNotice(") < week.indexOf("if (view == null)"))
    }

    @Test fun theAppPassesTheLiveStateAndTheSameButtonAsToday() {
        val app = src("ui/SurfSenseApp.kt")
        val week = app.substring(app.indexOf("Tab.Week -> WeekScreen("), app.indexOf("Tab.Devices"))
        assertTrue(week, week.contains("usageAccessGranted = uiState.usageAccessGranted"))
        assertTrue(week, week.contains("usageAccessStillOff = uiState.usageAccessStillOff"))
        assertTrue(week, week.contains("viewModel.openUsageAccess(context)"))
    }

    @Test fun todayStillExplainsAndRetries() {
        val today = src("ui/screens/TodayScreen.kt")
        assertTrue(today.contains("if (!state.usageAccessGranted) item { UsageAccessNotice("))
        assertTrue(today.contains("UsageAccessWhy(usageAccessStillOff)"))
    }
}
