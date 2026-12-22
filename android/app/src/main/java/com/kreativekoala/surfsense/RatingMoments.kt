package com.kreativekoala.surfsense

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** At most one rating "moment" per calendar day, however often Today or Week is opened. */
object RatingMoments {
    /** Where "Enjoying SurfSense?" was offered (sent with every answer and event). */
    const val PLACEMENT_TODAY = "today"
    const val PLACEMENT_WEEK = "week"

    private const val PREFS = "surfsense_rating"
    private const val KEY_LAST_DAY = "last_moment_day"

    fun markToday(context: Context): Boolean {
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // java.time needs API 26 and the app supports API 24; same yyyy-MM-dd text in the local time zone.
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (p.getString(KEY_LAST_DAY, null) == today) return false
        p.edit().putString(KEY_LAST_DAY, today).apply()
        return true
    }

    /**
     * [failures] is how many failures [screen] is showing now (Week: failed days in view; Today: 1 while its error line shows).
     * True only when that number went up since the screen was last seen, i.e. a NEW failure. An old failed day that stays in
     * the week's view no longer restarts RatingKit's quiet period on every visit (rating audit 2026-12-22).
     */
    fun isNewFailure(context: Context, screen: String, failures: Int): Boolean {
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "failures_$screen"
        val before = p.getInt(key, 0)
        if (before != failures) p.edit().putInt(key, failures).apply()
        return failureIsNew(before, failures)
    }

    internal fun failureIsNew(before: Int, now: Int) = now > before
}
