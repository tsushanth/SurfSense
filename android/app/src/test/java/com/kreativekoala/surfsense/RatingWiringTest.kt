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

    @Test fun enjoyQuestionOnlyFromTheCalmDataMomentAfterTheReviewAsk() {
        val callers = File("src/main/java/com/kreativekoala/surfsense").walkTopDown()
            .filter { it.extension == "kt" && it.readText().contains("Enjoy.maybeShow") }.map { it.name }.toSet()
        assertTrue(callers.toString(), callers == setOf("RatingMomentWhenSeen.kt"))
        val effect = screen("RatingMomentWhenSeen.kt")
        assertTrue(effect.indexOf("RatingKit.trackAction") < effect.indexOf("Enjoy.maybeShow"))
        for (p in listOf(RatingMoments.PLACEMENT_TODAY, RatingMoments.PLACEMENT_WEEK)) {
            assertTrue(p, Regex("[a-z0-9_]{1,40}").matches(p))
        }
    }
}
