package com.kreativekoala.surfsense.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportLimiterTest {
    private var now = 1_000_000_000_000L
    private var saved: String? = null
    private fun limiter() = ReportLimiter({ saved }, { saved = it }, { now })

    @Test
    fun theSameFailureIsSentOnceAnHour() {
        val l = limiter()
        assertTrue(l.allow("usage.sync", "exception | IOException"))
        assertFalse(l.allow("usage.sync", "exception | IOException"))
        now += 59 * 60_000L
        assertFalse(l.allow("usage.sync", "exception | IOException"))
        now += 2 * 60_000L
        assertTrue(l.allow("usage.sync", "exception | IOException"))
    }

    @Test
    fun numbersInAMessageDoNotMakeItANewFailure() {
        val l = limiter()
        assertTrue(l.allow("usage.submit", "http_status 500"))
        assertFalse(l.allow("usage.submit", "http_status 502"))
    }

    @Test
    fun oneFlowIsLimitedToThreeAnHour() {
        val l = limiter()
        assertTrue(l.allow("usage.sync", "a"))
        assertTrue(l.allow("usage.sync", "b"))
        assertTrue(l.allow("usage.sync", "c"))
        assertFalse(l.allow("usage.sync", "d"))
        assertTrue(l.allow("device.register", "d"))
    }

    @Test
    fun theHistorySurvivesARestart() {
        assertTrue(limiter().allow("usage.sync", "a"))
        assertFalse(limiter().allow("usage.sync", "a"))
    }

    @Test
    fun crashesAreExemptFromTheDailyCapOnly() {
        val l = limiter()
        repeat(30) { i -> assertTrue(l.allow("flow$i", "m", crash = false)); now += 5 * 60_000L }
        assertFalse(l.allow("another", "m", crash = false))
        assertTrue(l.allow("uncaught", "m", crash = true))
    }

    @Test
    fun entriesFromTheFutureDoNotBlockReporting() {
        val l = limiter()
        now += 10 * 3_600_000L
        assertTrue(l.allow("usage.sync", "a"))
        now -= 10 * 3_600_000L
        assertTrue(l.allow("usage.sync", "a"))
    }
}
