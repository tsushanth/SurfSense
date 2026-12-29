package com.kreativekoala.surfsense.ui.screens

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.kreativekoala.enjoy.Enjoy
import com.kreativekoala.ratingkit.RatingKit
import com.kreativekoala.surfsense.RatingMoments
import com.kreativekoala.surfsense.feedback.ExitFeedback
import kotlinx.coroutines.delay

private const val RATING_DELAY_MS = 1_500L

/**
 * One rating moment a day, from whichever screen first shows real usage data for about 1.5 s (Today or Week).
 * RatingKit decides whether to ask (from the first such moment, on the first day too). [failures] (errors on the
 * screen) silence it for a while, but only when they are new (see [RatingMoments.isNewFailure]).
 *
 * For "Enjoying SurfSense?" (RatingKit-Android :enjoy) every time real usage data is on screen is a success this session
 * (not just the first of the day: the library needs one in the session and owns the rest of eligibility, from the first
 * success, at most once per session, 14 days after Yes, 3 after No). It is offered right after the review ask on the same
 * calm screen ([placement]). It stays away if the review flow was requested or the "What kept you away?" check-in
 * showed this session. Feedback only: the answer never decides whether Play's review card shows.
 */
@Composable
internal fun RatingMomentWhenSeen(hasData: Boolean, failures: Int, placement: String) {
    val context = LocalContext.current
    LaunchedEffect(hasData, failures) {
        if (RatingMoments.isNewFailure(context, placement, failures)) { RatingKit.reportError(); Enjoy.noteError("stats_failed") }
        if (failures > 0) return@LaunchedEffect
        if (!hasData) return@LaunchedEffect
        val activity = context.findRatingActivity() ?: return@LaunchedEffect
        activity.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(RATING_DELAY_MS)
            // Usage data seen: the next return to the app's main screen is a calm moment for Play's update dialog.
            com.kreativekoala.update.InAppUpdate.noteCalmMoment()
            if (RatingMoments.markToday(context)) RatingKit.trackAction(activity)
            Enjoy.recordSuccess(context, "stats_seen")
            if (!ExitFeedback.returnPromptThisProcess) Enjoy.maybeShow(activity, placement)
        }
    }
}

private tailrec fun Context.findRatingActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findRatingActivity()
    else -> null
}
