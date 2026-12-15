package com.kreativekoala.surfsense.usage

import org.junit.Assert.assertEquals
import org.junit.Test

class UnlocksTest {
    private val start = 1_000_000L
    private val end = 2_000_000L

    @Test fun countsKeyguardHiddenEventsSinceMidnight() {
        val events = listOf(Unlocks.KEYGUARD_HIDDEN to start + 1, Unlocks.KEYGUARD_HIDDEN to start + 500)
        assertEquals(2, Unlocks.count(events, start, end))
    }

    @Test fun ignoresEventsBeforeMidnightAndAfterNow() {
        val events = listOf(
            Unlocks.KEYGUARD_HIDDEN to start - 1,
            Unlocks.KEYGUARD_HIDDEN to start,
            Unlocks.KEYGUARD_HIDDEN to end + 1,
        )
        assertEquals(1, Unlocks.count(events, start, end))
    }

    @Test fun ignoresOtherEventTypes() {
        val keyguardShown = 17
        val events = listOf(keyguardShown to start + 1, 1 to start + 2, 2 to start + 3)
        assertEquals(0, Unlocks.count(events, start, end))
    }

    @Test fun noEventsIsZero() {
        assertEquals(0, Unlocks.count(emptyList(), start, end))
    }
}
