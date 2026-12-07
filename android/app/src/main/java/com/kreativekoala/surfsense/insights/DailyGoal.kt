package com.kreativekoala.surfsense.insights

import android.content.Context

/** An optional daily screen-time goal in minutes, kept on this phone only. 0 means no goal. */
object DailyGoal {
    /** Choices offered in Settings; 0 is "Off". */
    val PRESETS = listOf(0, 60, 120, 180, 240, 360)

    /**
     * Today's time against the goal. Up to and including the goal, [shownSeconds] is the time used; past it,
     * [over] is true and [shownSeconds] is how far over.
     */
    data class Progress(val over: Boolean, val shownSeconds: Int, val goalSeconds: Int)

    /** null when no goal is set. */
    fun progress(usedSeconds: Int, goalMinutes: Int): Progress? {
        if (goalMinutes <= 0) return null
        val goal = goalMinutes * 60
        return if (usedSeconds > goal) Progress(true, usedSeconds - goal, goal) else Progress(false, usedSeconds, goal)
    }

    class PrefsStore(context: Context) {
        private val prefs = context.applicationContext.getSharedPreferences("surfsense_daily_goal", Context.MODE_PRIVATE)
        fun load(): Int = prefs.getInt(KEY, 0)
        fun save(minutes: Int) = prefs.edit().putInt(KEY, minutes.coerceAtLeast(0)).apply()
        fun clear() = prefs.edit().remove(KEY).apply()
    }

    private const val KEY = "minutes"
}
