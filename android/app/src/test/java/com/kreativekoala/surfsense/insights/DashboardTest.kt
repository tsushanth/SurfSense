package com.kreativekoala.surfsense.insights

import com.kreativekoala.surfsense.history.DeviceDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class DashboardTest {
    private val phone = DeviceToday("p", "Pixel", "ANDROID", true, mapOf("Social Media" to 600, "News" to 60))
    private val laptop = DeviceToday("l", "Laptop", "CHROME_EXTENSION", false, mapOf("News" to 300, "Games" to 40))
    private val idle = DeviceToday("t", "Tablet", "ANDROID", false, emptyMap())
    private val devices = listOf(phone, laptop, idle)

    @Test fun orderPutsThisDeviceFirstAndDropsDuplicates() {
        val ordered = TodayModel.orderDevices(phone, listOf(laptop, phone.copy(isThisDevice = false), laptop, idle))
        assertEquals(listOf("p", "l", "t"), ordered.map { it.id })
    }

    @Test fun scopeFallsBackToAllWhenDeviceDisappears() {
        assertEquals("l", TodayModel.resolveScope(devices, "l"))
        assertNull(TodayModel.resolveScope(devices, "gone"))
        assertNull(TodayModel.resolveScope(devices, null))
    }

    @Test fun scopeCategoriesCombineOrPick() {
        assertEquals(mapOf("Social Media" to 600, "News" to 360, "Games" to 40), TodayModel.scopeCategories(devices, null))
        assertEquals(mapOf("News" to 300, "Games" to 40), TodayModel.scopeCategories(devices, "l"))
        assertEquals(emptyMap<String, Int>(), TodayModel.scopeCategories(devices, "t"))
    }

    @Test fun unlocksShowOnlyForThisPhoneAndWhenPositive() {
        assertEquals(5, TodayModel.shownUnlocks(5, "p", "p", 3))
        assertEquals(5, TodayModel.shownUnlocks(5, null, "p", 1))
        assertNull(TodayModel.shownUnlocks(5, null, "p", 3))
        assertNull(TodayModel.shownUnlocks(5, null, null, 3))
        assertNull(TodayModel.shownUnlocks(5, "l", "p", 3))
        assertNull(TodayModel.shownUnlocks(0, "p", "p", 1))
        assertNull(TodayModel.shownUnlocks(null, "p", "p", 1))
    }

    @Test fun emptyDevicesHaveNoDataAndZeroWidthRows() {
        assertFalse(TodayModel.hasAnyData(listOf(idle, idle.copy(id = "x", byCategory = mapOf("News" to 0)))))
        assertTrue(TodayModel.hasAnyData(devices))
        val row = TodayModel.scopeRow(listOf(idle), null)
        assertEquals(0, row.totalSeconds)
        assertTrue(row.segments.isEmpty())
    }

    @Test fun deviceRowsShareTheLargestDeviceScale() {
        val rows = TodayModel.deviceRows(devices)
        assertEquals(listOf("Pixel", "Laptop", "Tablet"), rows.map { it.label })
        assertEquals(1f, rows[0].segments.sumOf { it.fraction.toDouble() }.toFloat(), 0.001f)
        assertEquals(340f / 660f, rows[1].segments.sumOf { it.fraction.toDouble() }.toFloat(), 0.001f)
        assertEquals(0, rows[2].totalSeconds)
    }

    @Test fun overrideWinsThenServerThenUnknown() {
        val server = mapOf("a" to "News", "b" to "Social Media")
        assertEquals("Health", TodayModel.currentCategory("a", mapOf("a" to "Health"), server))
        assertEquals("Social Media", TodayModel.currentCategory("b", emptyMap(), server))
        assertNull(TodayModel.currentCategory("c", emptyMap(), server))
    }

    @Test fun weekCombinesDevicesPerDayAndAddsGhostTotals() {
        val rows = listOf(
            DeviceDay("p", "Pixel", "2026-10-13", mapOf("News" to 100)),
            DeviceDay("l", "Laptop", "2026-10-13", mapOf("News" to 50, "Food" to 10)),
            DeviceDay("p", "Pixel", "2026-10-07", mapOf("Social Media" to 200)),
            DeviceDay("p", "Pixel", "2026-10-06", mapOf("Social Media" to 120)), // last week, same weekday as 10-13
            DeviceDay("l", "Laptop", "2026-09-30", mapOf("News" to 999)), // last week too: 10-07 minus 7
        )
        val v = WeekModel.build(rows, "2026-10-13")
        assertEquals(7, v.days.size)
        assertEquals("2026-10-07", v.days.first().date)
        assertEquals("2026-10-13", v.days.last().date)
        assertEquals(mapOf("News" to 150, "Food" to 10), v.days.last().byCategory)
        assertEquals(160, v.days.last().total)
        assertEquals(120, v.days.last().lastWeekTotal)
        assertEquals(999, v.days.first().lastWeekTotal)
        assertNull(v.days[1].lastWeekTotal)
        assertEquals(360, v.comparison.thisWeekSeconds)
        assertEquals(1119, v.comparison.lastWeekSeconds)
        assertEquals(mapOf("News" to 150, "Food" to 10, "Social Media" to 200), v.categories)
        assertEquals(999, WeekModel.scale(v.days))
    }

    @Test fun categoriesForSelectedDayOrWholeWeek() {
        val rows = listOf(
            DeviceDay("p", "Pixel", "2026-10-13", mapOf("News" to 100)),
            DeviceDay("p", "Pixel", "2026-10-07", mapOf("Social Media" to 200)),
        )
        val v = WeekModel.build(rows, "2026-10-13")
        assertEquals(mapOf("News" to 100), WeekModel.categoriesFor(v, 6))
        assertEquals(mapOf("Social Media" to 200), WeekModel.categoriesFor(v, 0))
        assertEquals(emptyMap<String, Int>(), WeekModel.categoriesFor(v, 3))
        assertEquals(v.categories, WeekModel.categoriesFor(v, null))
        assertEquals(v.categories, WeekModel.categoriesFor(v, 7))
    }

    @Test fun emptyWeekHasNoDeltaAndZeroScale() {
        val v = WeekModel.build(emptyList(), "2026-03-01")
        assertEquals(0, v.comparison.thisWeekSeconds)
        assertNull(v.comparison.lastWeekSeconds)
        assertNull(v.comparison.deltaPercent)
        assertEquals("2026-02-23", v.days.first().date)
        assertTrue(v.days.all { it.total == 0 && it.lastWeekTotal == null })
        assertEquals(0, WeekModel.scale(v.days))
    }

    @Test fun categoryDeltaComparesWithTheSevenDaysBefore() {
        val rows = listOf(
            DeviceDay("p", "Pixel", "2026-10-13", mapOf("News" to 300, "Games" to 600)),
            DeviceDay("l", "Laptop", "2026-10-08", mapOf("News" to 100)),
            DeviceDay("p", "Pixel", "2026-10-06", mapOf("News" to 500, "Social Media" to 400)), // last week
            DeviceDay("p", "Pixel", "2026-09-30", mapOf("News" to 100)), // last week, first day
            DeviceDay("p", "Pixel", "2026-09-29", mapOf("News" to 9999)), // two weeks ago: ignored
        )
        val v = WeekModel.build(rows, "2026-10-13")
        assertEquals(mapOf("News" to 600, "Social Media" to 400), v.lastWeekCategories)
        assertEquals(-200, WeekModel.categoryDelta(v, "News"))
        assertEquals(600, WeekModel.categoryDelta(v, "Games")) // appeared this week
        assertEquals(-400, WeekModel.categoryDelta(v, "Social Media")) // disappeared this week
        assertNull(WeekModel.categoryDelta(v, "News", selected = 6))
    }

    @Test fun categoryDeltaIsNullWithoutLastWeek() {
        val v = WeekModel.build(listOf(DeviceDay("p", "Pixel", "2026-10-13", mapOf("News" to 300))), "2026-10-13")
        assertNull(v.lastWeekCategories)
        assertNull(WeekModel.categoryDelta(v, "News"))
        val same = WeekModel.build(
            listOf(
                DeviceDay("p", "Pixel", "2026-10-13", mapOf("News" to 300)),
                DeviceDay("p", "Pixel", "2026-10-06", mapOf("News" to 300)),
            ),
            "2026-10-13",
        )
        assertEquals(0, WeekModel.categoryDelta(same, "News"))
    }

    private fun day(date: String, total: Int) = WeekDay(date, emptyMap(), total, null)

    @Test fun dailyAverageSkipsEmptyDays() {
        val days = listOf(day("2026-10-07", 0), day("2026-10-08", 3600), day("2026-10-09", 0), day("2026-10-10", 1800))
        assertEquals(2700, WeekModel.dailyAverage(days))
        assertEquals(3600, WeekModel.dailyAverage(listOf(day("2026-10-13", 3600))))
    }

    @Test fun busiestDayPicksLargestTotalEarliestOnTie() {
        val days = listOf(day("2026-10-07", 100), day("2026-10-08", 500), day("2026-10-09", 500), day("2026-10-10", 0))
        assertEquals("2026-10-08", WeekModel.busiestDay(days)?.date)
    }

    @Test fun allZeroWeekHasNoAverageOrBusiestDay() {
        val v = WeekModel.build(emptyList(), "2026-03-01")
        assertNull(WeekModel.dailyAverage(v.days))
        assertNull(WeekModel.busiestDay(v.days))
        assertNull(WeekModel.dailyAverage(emptyList()))
        assertNull(WeekModel.busiestDay(emptyList()))
    }

    @Test fun daysWithinGoalCountsDaysWithDataAtOrUnderGoal() {
        val days = listOf(day("2026-10-07", 7200), day("2026-10-08", 0), day("2026-10-09", 14400), day("2026-10-10", 3600))
        assertEquals(2 to 3, WeekModel.daysWithinGoal(days, 180))
        // A total exactly equal to the goal counts as within.
        assertEquals(1 to 1, WeekModel.daysWithinGoal(listOf(day("2026-10-13", 10800)), 180))
        assertEquals(0 to 1, WeekModel.daysWithinGoal(listOf(day("2026-10-13", 10801)), 180))
    }

    @Test fun daysWithinGoalNullWhenGoalOffOrNoData() {
        val days = listOf(day("2026-10-07", 3600))
        assertNull(WeekModel.daysWithinGoal(days, 0))
        assertNull(WeekModel.daysWithinGoal(WeekModel.build(emptyList(), "2026-03-01").days, 180))
        assertNull(WeekModel.daysWithinGoal(emptyList(), 180))
    }

    private val summary = { total: Int, average: Int -> "My week: $total total, about $average a day" }
    private val change = { delta: Int -> "delta $delta" }

    @Test fun shareTextWithoutChangeFromLastWeek() {
        val rows = listOf(
            DeviceDay("p", "Pixel", "2026-10-13", mapOf("News" to 100)),
            DeviceDay("l", "Laptop", "2026-10-12", mapOf("Social Media" to 300)),
        )
        val text = WeekModel.shareText(WeekModel.build(rows, "2026-10-13"), summary, change)
        assertEquals("My week: 400 total, about 200 a day", text)
        assertFalse(text!!.contains("Pixel") || text.contains("Laptop") || text.contains("News"))
    }

    @Test fun shareTextWithChangeFromLastWeek() {
        // Three completed days last week (100 each) against the same weekdays this week (50 each): -50%.
        val rows = listOf("2026-10-07", "2026-10-08", "2026-10-09").flatMap { d ->
            listOf(
                DeviceDay("p", "Pixel", d, mapOf("News" to 50)),
                DeviceDay("p", "Pixel", com.kreativekoala.surfsense.history.dayMinus(d, 7), mapOf("News" to 100)),
            )
        }
        val text = WeekModel.shareText(WeekModel.build(rows, "2026-10-13"), summary, change)
        assertEquals("My week: 150 total, about 50 a day · delta -50", text)
    }

    @Test fun shareTextIsNullForAnEmptyWeek() {
        assertNull(WeekModel.shareText(WeekModel.build(emptyList(), "2026-03-01"), summary, change))
    }

    @Test fun weekdayLabels() {
        assertEquals("T", WeekModel.weekdayLetter("2026-10-13", Locale.US))
        assertEquals("Tuesday", WeekModel.weekdayName("2026-10-13", Locale.US))
        assertEquals("bad", WeekModel.weekdayLetter("bad", Locale.US))
    }
}
