package com.kreativekoala.surfsense

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The rating moment comes from whichever screen shows real data first: Today (the default tab) or Week. */
class RatingWiringTest {
    private fun screen(name: String) = File("src/main/java/com/kreativekoala/surfsense/ui/screens/$name").readText()

    @Test fun todayAndWeekBothCount() {
        assertTrue(screen("TodayScreen.kt").contains("RatingMomentWhenSeen("))
        assertTrue(screen("WeekScreen.kt").contains("RatingMomentWhenSeen("))
    }

    @Test fun oneMomentADayAfterTheDataHasBeenOnScreen() {
        val effect = screen("RatingMomentWhenSeen.kt")
        assertTrue(effect.contains("delay(RATING_DELAY_MS)"))
        assertTrue(effect.contains("RatingMoments.markToday(context)"))
    }
}
