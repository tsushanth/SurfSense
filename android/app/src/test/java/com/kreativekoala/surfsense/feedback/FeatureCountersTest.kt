package com.kreativekoala.surfsense.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureCountersTest {
    private class MapStore : FeatureCounters.Store {
        val m = HashMap<String, String>()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: String) { m[key] = value }
    }

    @Test fun eachNameGoesOutOncePerDay() {
        val sent = mutableListOf<String>()
        val gate = FeatureCounters.Gate(MapStore()) { sent += it; true }
        gate.use(FeatureCounters.WEEK_VIEWED, "2026-12-26")
        gate.use(FeatureCounters.WEEK_VIEWED, "2026-12-26")
        gate.use(FeatureCounters.SETTINGS_OPENED, "2026-12-26")
        gate.use(FeatureCounters.WEEK_VIEWED, "2026-12-27")
        assertEquals(listOf(FeatureCounters.WEEK_VIEWED, FeatureCounters.SETTINGS_OPENED, FeatureCounters.WEEK_VIEWED), sent)
    }

    @Test fun aFailedSendIsRetriedOnTheNextUse() {
        var ok = false
        val sent = mutableListOf<String>()
        val gate = FeatureCounters.Gate(MapStore()) { sent += it; ok }
        gate.use(FeatureCounters.EXPORT_SAVED, "2026-12-26")
        ok = true
        gate.use(FeatureCounters.EXPORT_SAVED, "2026-12-26")
        gate.use(FeatureCounters.EXPORT_SAVED, "2026-12-26")
        assertEquals(2, sent.size)
    }

    @Test fun unknownNamesAreNeverSent() {
        val sent = mutableListOf<String>()
        FeatureCounters.Gate(MapStore()) { sent += it; true }.use("com.example.someapp", "2026-12-26")
        assertTrue(sent.isEmpty())
    }

    @Test fun everyTabHasACounter() {
        assertTrue(com.kreativekoala.surfsense.ui.Tab.entries.all { FeatureCounters.forTab(it.name) != null })
    }

    @Test fun namesFitTheServerTriggerRule() {
        val rule = Regex("^[A-Za-z0-9][A-Za-z0-9_.-]{0,47}$")
        assertTrue(FeatureCounters.ALL.all { rule.matches("$it.robot") })
        assertEquals(FeatureCounters.ALL.size, FeatureCounters.ALL.toSet().size)
    }

    @Test fun weekLoadFailureHasItsOwnCounter() {
        assertEquals(FeatureCounters.WEEK_LOADED, FeatureCounters.forWeekLoad(0))
        assertEquals(FeatureCounters.WEEK_FAILED, FeatureCounters.forWeekLoad(1))
        assertEquals(FeatureCounters.WEEK_FAILED, FeatureCounters.forWeekLoad(14))
        val sent = mutableListOf<String>()
        val gate = FeatureCounters.Gate(MapStore()) { sent += it; true }
        gate.use(FeatureCounters.forWeekLoad(3), "2026-12-26")
        gate.use(FeatureCounters.forWeekLoad(0), "2026-12-26")
        assertEquals(listOf("feat_week_failed", "feat_week_loaded"), sent)
    }
}
