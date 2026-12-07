package com.kreativekoala.surfsense.insights

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DailyGoalTest {
    @Test fun noGoalShowsNothing() {
        assertNull(DailyGoal.progress(5000, 0))
    }

    @Test fun underGoalShowsTimeUsed() {
        assertEquals(DailyGoal.Progress(over = false, shownSeconds = 4800, goalSeconds = 10800), DailyGoal.progress(4800, 180))
    }

    @Test fun exactlyAtGoalIsNotOver() {
        assertEquals(DailyGoal.Progress(over = false, shownSeconds = 10800, goalSeconds = 10800), DailyGoal.progress(10800, 180))
    }

    @Test fun overGoalShowsHowFarOver() {
        assertEquals(DailyGoal.Progress(over = true, shownSeconds = 2400, goalSeconds = 10800), DailyGoal.progress(13200, 180))
    }
}
