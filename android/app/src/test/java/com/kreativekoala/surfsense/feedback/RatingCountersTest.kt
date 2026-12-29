package com.kreativekoala.surfsense.feedback

import com.kreativekoala.ratingkit.RatingEvent
import com.kreativekoala.ratingkit.RatingEvent.Source
import com.kreativekoala.usersignal.LifecycleEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RatingCountersTest {
    @Test fun reviewCardEventsBecomeCounters() {
        assertEquals("rating_ask" to LifecycleEvent.SHOWN, RatingCounters.forRating(RatingEvent.AskAttempted(Source.TRACK_ACTION, 1)))
        assertEquals("rating_card" to LifecycleEvent.SHOWN, RatingCounters.forRating(RatingEvent.FlowResult(Source.TRACK_ACTION, 1500, true)))
        assertEquals("rating_card" to LifecycleEvent.IGNORED, RatingCounters.forRating(RatingEvent.FlowResult(Source.TRACK_ACTION, 80, false)))
        assertEquals("rating_request_failed" to LifecycleEvent.SHOWN, RatingCounters.forRating(RatingEvent.FlowRequestFailed(Source.TRACK_ACTION)))
        assertNull(RatingCounters.forRating(RatingEvent.MomentRecorded(Source.TRACK_ACTION, 2)))
        assertNull(RatingCounters.forRating(RatingEvent.Blocked(Source.TRACK_ACTION, RatingEvent.BlockReason.TOO_EARLY)))
    }

    @Test fun enjoyAnswersBecomeCounters() {
        assertEquals("enjoy" to LifecycleEvent.SHOWN, RatingCounters.forEnjoy("enjoy_prompt_shown"))
        assertEquals("enjoy_yes" to LifecycleEvent.ANSWERED, RatingCounters.forEnjoy("enjoy_yes"))
        assertEquals("enjoy_no" to LifecycleEvent.ANSWERED, RatingCounters.forEnjoy("enjoy_no"))
    }

    @Test fun triggersPassTheServerPattern() {
        val events = listOf(RatingEvent.AskAttempted(Source.TRACK_ACTION, 1), RatingEvent.FlowRequestFailed(Source.TRACK_ACTION))
        val triggers = events.mapNotNull { RatingCounters.forRating(it)?.first } +
            listOf("enjoy_prompt_shown", "enjoy_yes", "enjoy_no").mapNotNull { RatingCounters.forEnjoy(it)?.first }
        for (t in triggers) assertTrue(t, Regex("^[A-Za-z0-9][A-Za-z0-9_.-]{0,47}$").matches(t))
    }

    @Test fun updateEventsBecomeCounters() {
        assertEquals("update_prompt_shown" to LifecycleEvent.SHOWN, RatingCounters.forUpdate("update_prompt_shown"))
        assertEquals("update_accepted" to LifecycleEvent.ANSWERED, RatingCounters.forUpdate("update_accepted"))
        assertEquals("update_dismissed" to LifecycleEvent.DISMISSED, RatingCounters.forUpdate("update_dismissed"))
        assertEquals("whats_new_shown" to LifecycleEvent.SHOWN, RatingCounters.forUpdate("whats_new_shown"))
        assertNull(RatingCounters.forUpdate("something_else"))
        val names = listOf("update_prompt_shown", "update_accepted", "update_dismissed", "update_installed",
            "fallback_store_opened", "whats_new_shown", "whats_new_dismissed")
        for (n in names) assertTrue(n, Regex("^[A-Za-z0-9][A-Za-z0-9_.-]{0,47}$").matches(RatingCounters.forUpdate(n)!!.first))
    }

    @Test fun wiredInApplication() {
        val app = File("src/main/java/com/kreativekoala/surfsense/SurfSenseApp.kt").readText()
        assertTrue(app.indexOf("RatingCounters.init(this)") > app.indexOf("Enjoy.init("))
    }

    @Test fun enjoyFeedbackStepAndAbandonedBecomeCounters() {
        assertEquals("enjoy_feedback" to LifecycleEvent.DISMISSED, RatingCounters.forEnjoy("enjoy_skip", mapOf("via" to "button")))
        assertEquals("enjoy_feedback" to LifecycleEvent.DISMISSED, RatingCounters.forEnjoy("enjoy_skip", mapOf("via" to "close")))
        assertEquals("enjoy_feedback_sent" to LifecycleEvent.ANSWERED, RatingCounters.forEnjoy("enjoy_feedback_sent", mapOf("has_text" to "true")))
        assertEquals("enjoy_email_opened" to LifecycleEvent.ANSWERED, RatingCounters.forEnjoy("enjoy_email_opened", mapOf("has_text" to "false")))
        assertEquals("enjoy" to LifecycleEvent.IGNORED, RatingCounters.forEnjoy("enjoy_abandoned", mapOf("step" to "question", "how" to "detached")))
        assertEquals("enjoy_feedback" to LifecycleEvent.IGNORED, RatingCounters.forEnjoy("enjoy_abandoned", mapOf("step" to "feedback", "how" to "process_ended")))
        assertEquals("enjoy" to LifecycleEvent.IGNORED, RatingCounters.forEnjoy("enjoy_abandoned"))
        assertNull(RatingCounters.forEnjoy("enjoy_something_new"))
        for (t in listOf("enjoy_feedback", "enjoy_feedback_sent", "enjoy_email_opened")) {
            assertTrue(t, Regex("^[A-Za-z0-9][A-Za-z0-9_.-]{0,47}$").matches(t))
        }
    }
}
