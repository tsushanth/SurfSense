package com.kreativekoala.surfsense.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class WeeklySummaryRulesTest {
    private fun post(
        enabled: Boolean = true,
        permitted: Boolean = true,
        day: Int = Calendar.SUNDAY,
        hour: Int = 19,
        week: Int = 202652,
        lastWeek: Int = 202651,
        days: Int = 3,
    ) = WeeklySummaryRules.shouldPost(enabled, permitted, day, hour, week, lastWeek, days)

    @Test fun postsSundayEveningWithThreeDaysOfData() = assertTrue(post())

    @Test fun onlySundayEvening() {
        assertFalse(post(day = Calendar.SATURDAY))
        assertFalse(post(day = Calendar.MONDAY))
        assertFalse(post(hour = 17))
        assertFalse(post(hour = 22))
        assertTrue(post(hour = 18))
        assertTrue(post(hour = 21))
    }

    @Test fun onceAWeek() = assertFalse(post(week = 202652, lastWeek = 202652))

    @Test fun needsThreeDaysOfData() {
        assertFalse(post(days = 2))
        assertTrue(post(days = 7))
    }

    @Test fun switchAndPermissionRequired() {
        assertFalse(post(enabled = false))
        assertFalse(post(permitted = false))
    }

    @Test fun daysWithDataCountsOnlyTheLastSeven() {
        val last7 = listOf("2026-12-27", "2026-12-26", "2026-12-25", "2026-12-24", "2026-12-23", "2026-12-22", "2026-12-21")
        assertEquals(2, WeeklySummaryRules.daysWithData(setOf("2026-12-27", "2026-12-21", "2026-12-20", "2026-12-01"), last7))
    }

    @Test fun trimKeepsNewestDays() {
        val days = (1..20).map { "2026-12-%02d".format(it) }.toSet()
        val kept = WeeklySummaryRules.trimDays(days, keep = 14)
        assertEquals(14, kept.size)
        assertTrue("2026-12-20" in kept)
        assertFalse("2026-12-06" in kept)
    }

    @Test fun weekKeyChangesAcrossWeeks() {
        val a = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 20, 19, 0) }
        val b = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 27, 19, 0) }
        assertTrue(WeeklySummaryRules.weekKey(a) != WeeklySummaryRules.weekKey(b))
    }

    @Test fun offerOnceOnlyWithDataAndWhenOff() {
        assertTrue(WeeklySummaryRules.shouldOffer(offerDone = false, enabled = false, weekHasData = true))
        assertFalse(WeeklySummaryRules.shouldOffer(offerDone = true, enabled = false, weekHasData = true))
        assertFalse(WeeklySummaryRules.shouldOffer(offerDone = false, enabled = true, weekHasData = true))
        assertFalse(WeeklySummaryRules.shouldOffer(offerDone = false, enabled = false, weekHasData = false))
    }

    @Test fun eventTriggersAreClosedNamesWithinServerLimit() {
        val all = listOf(
            NotifEvents.triggerShown(WeeklySummaryNotifier.KIND),
            NotifEvents.triggerOpened(WeeklySummaryNotifier.KIND),
            NotifEvents.triggerPermission(true, "week_offer"),
            NotifEvents.triggerPermission(false, "settings"),
            NotifEvents.triggerSetting(true),
            NotifEvents.triggerSetting(false),
        )
        // Server: ^[A-Za-z0-9][A-Za-z0-9_.-]{0,47}$, and robot installs append ".robot_maybe" (12 chars).
        all.forEach { assertTrue(it, Regex("^[A-Za-z0-9][A-Za-z0-9_.-]{0,47}$").matches(it + ".robot_maybe")) }
        assertEquals("notif_permission_denied_other", NotifEvents.triggerPermission(false, "free text"))
    }
}
