package com.kreativekoala.surfsense

import com.kreativekoala.ratingkit.RatingPolicy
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

    /** 2026-12-22 audit: Week reported an error on every visit while any day in view had failed. Only a rise counts now. */
    @Test fun onlyANewFailureSilencesTheAsk() {
        assertTrue(RatingMoments.failureIsNew(0, 1))
        assertTrue(RatingMoments.failureIsNew(1, 2))
        assertTrue(!RatingMoments.failureIsNew(1, 1))
        assertTrue(!RatingMoments.failureIsNew(2, 1))
        assertTrue(!RatingMoments.failureIsNew(0, 0))
        val effect = screen("RatingMomentWhenSeen.kt")
        assertTrue(effect.contains("if (RatingMoments.isNewFailure(context, placement, failures)) { RatingKit.reportError(); Enjoy.noteError(\"stats_failed\") }"))
        assertTrue(!effect.contains("if (failed) {"))
    }

    @Test fun cardAsksAtTheFirstDataDayFromDayZero() {
        val now = 1_800_000_000_000L
        val day = 86_400_000L
        assertTrue(RatingPolicy.decide(RatingPolicy.State(firstOpenAt = now - day - 1, moments = 1), now, RATING_CONFIG, RatingPolicy.Trigger.MOMENT) == RatingPolicy.Decision.Ask)
        assertTrue(RatingPolicy.decide(RatingPolicy.State(firstOpenAt = now - 60_000, moments = 1), now, RATING_CONFIG, RatingPolicy.Trigger.MOMENT) == RatingPolicy.Decision.Ask)
    }

    /** Every time data settles on screen counts for "Enjoying?" (once a day only for the review card). */
    @Test fun enjoySuccessRecordedEveryTimeDataIsSeen() {
        val effect = screen("RatingMomentWhenSeen.kt")
        assertTrue(effect.contains("if (RatingMoments.markToday(context)) RatingKit.trackAction(activity)\n            Enjoy.recordSuccess(context, \"stats_seen\")"))
        assertTrue(effect.indexOf("Enjoy.recordSuccess(context, \"stats_seen\")") < effect.indexOf("Enjoy.maybeShow"))
    }
}
