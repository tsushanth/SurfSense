package com.kreativekoala.surfsense.feedback

import android.content.Context
import android.os.Build
import com.kreativekoala.surfsense.BuildConfig
import com.kreativekoala.usersignal.CounterEvent
import com.kreativekoala.usersignal.FormFamily
import com.kreativekoala.usersignal.LifecycleEvent
import com.kreativekoala.usersignal.Payload
import com.kreativekoala.usersignal.TransportResult
import com.kreativekoala.usersignal.Transports
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors

/**
 * Which screens and features are used (owner Yes 2026-12-26, feature events). Each feature name goes out at most once per
 * install per UTC day, so a day's count is the number of installs that used it that day. Same endpoint, key and shape as
 * [RatingCounters] (Supabase app_lifecycle.prompt_counters, app "surfsense", family pulse, event shown): the body holds the
 * feature name, the day and the WireExtras device facts. No install id, no app names, no minutes, no text. Debug builds send
 * nothing; store robots and non-Play installs are tagged ".robot" on the trigger. A send that fails for a network reason is
 * retried the next time the same feature is used that day.
 */
object FeatureCounters {
    const val TODAY_VIEWED = "feat_today_viewed"
    const val WEEK_VIEWED = "feat_week_viewed"
    const val DEVICES_VIEWED = "feat_devices_viewed"
    const val SETTINGS_OPENED = "feat_settings_opened"
    /** An app row on Today was tapped (its category sheet opened). */
    const val INSIGHT_OPENED = "feat_insight_opened"
    const val CATEGORY_SET = "feat_category_set"
    const val SCOPE_SELECTED = "feat_scope_selected"
    const val WEEK_SHARED = "feat_week_shared"
    const val EXPORT_SAVED = "feat_export_saved"
    const val GOAL_SET = "feat_goal_set"
    /** Week history loaded with every day fetched (failure counts, owner 2026-12-26). */
    const val WEEK_LOADED = "feat_week_loaded"
    /** Week history load threw, or at least one day's get-summary-history fetch failed. */
    const val WEEK_FAILED = "feat_week_failed"

    val ALL = listOf(TODAY_VIEWED, WEEK_VIEWED, DEVICES_VIEWED, SETTINGS_OPENED, INSIGHT_OPENED, CATEGORY_SET, SCOPE_SELECTED,
        WEEK_SHARED, EXPORT_SAVED, GOAL_SET, WEEK_LOADED, WEEK_FAILED)

    /** The Week tab's outcome counter from the number of days whose history fetch failed. */
    fun forWeekLoad(failedDays: Int): String = if (failedDays > 0) WEEK_FAILED else WEEK_LOADED

    /** The counter for a bottom tab, by its enum name (Today, Week, Devices, Settings), or null. */
    fun forTab(name: String): String? = when (name) {
        "Today" -> TODAY_VIEWED
        "Week" -> WEEK_VIEWED
        "Devices" -> DEVICES_VIEWED
        "Settings" -> SETTINGS_OPENED
        else -> null
    }

    /** Storage the [Gate] needs: the last day each name was sent. */
    interface Store {
        fun get(key: String): String?
        fun put(key: String, value: String)
    }

    /** Pure once-per-day logic (unit tested). [send] returns true when the counter is done (sent or refused for good). */
    class Gate(private val store: Store, private val send: (String) -> Boolean) {
        fun use(name: String, day: String) {
            if (name !in ALL || store.get(name) == day) return
            if (send(name)) store.put(name, day)
        }
    }

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "feature-counters").apply { isDaemon = true } }
    @Volatile private var gate: Gate? = null

    /** Call once from Application.onCreate (after the WireExtras supplier is set). Never throws, never blocks. */
    fun init(context: Context) {
        try {
            if (BuildConfig.DEBUG || Build.VERSION.SDK_INT < 26 || BuildConfig.EXIT_FEEDBACK_KEY.isBlank()) return
            val app = context.applicationContext
            val prefs = app.getSharedPreferences("feature_counters", Context.MODE_PRIVATE)
            val store = object : Store {
                override fun get(key: String): String? = prefs.getString(key, null)
                override fun put(key: String, value: String) { prefs.edit().putString(key, value).apply() }
            }
            val robot = com.kreativekoala.ratingkit.RobotDevice.reason(app)
            gate = Gate(store) { name -> deliver(com.kreativekoala.ratingkit.RobotDevice.tagTrigger(name, robot)) }
        } catch (_: Throwable) {
        }
    }

    /** [name] (one of the constants) was used. Safe from any thread, including the UI thread; never throws. */
    fun use(name: String) {
        val g = gate ?: return
        try { io.execute { try { g.use(name, today()) } catch (_: Throwable) {} } } catch (_: Throwable) {}
    }

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())

    private fun deliver(trigger: String): Boolean {
        val payload = Payload.CounterPayload(CounterEvent(ExitFeedback.APP_ID, today(), FormFamily.PULSE, trigger, LifecycleEvent.SHOWN))
        return when (Transports.create(ExitFeedback.BASE_URL, BuildConfig.EXIT_FEEDBACK_KEY).send(payload)) {
            is TransportResult.Retry -> false
            else -> true
        }
    }
}
