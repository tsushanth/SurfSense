package com.kreativekoala.surfsense.ui.screens

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.kreativekoala.ratingkit.RatingKit
import com.kreativekoala.surfsense.RatingMoments
import kotlinx.coroutines.delay

private const val RATING_DELAY_MS = 1_500L

/**
 * One rating moment a day, from whichever screen first shows real usage data for about 1.5 s (Today or Week).
 * RatingKit decides whether to ask: it needs several such days and a few days of use first. [failed] (an error on the
 * screen) silences it for a while.
 */
@Composable
internal fun RatingMomentWhenSeen(hasData: Boolean, failed: Boolean) {
    val context = LocalContext.current
    LaunchedEffect(hasData, failed) {
        if (failed) {
            RatingKit.reportError()
            return@LaunchedEffect
        }
        if (!hasData) return@LaunchedEffect
        val activity = context.findRatingActivity() ?: return@LaunchedEffect
        activity.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(RATING_DELAY_MS)
            if (RatingMoments.markToday(context)) RatingKit.trackAction(activity)
        }
    }
}

private tailrec fun Context.findRatingActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findRatingActivity()
    else -> null
}
