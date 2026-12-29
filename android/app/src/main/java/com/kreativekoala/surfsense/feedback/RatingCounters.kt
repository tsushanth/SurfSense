package com.kreativekoala.surfsense.feedback

import android.content.Context
import android.os.Build
import com.kreativekoala.ratingkit.RatingEvent
import com.kreativekoala.surfsense.BuildConfig
import com.kreativekoala.surfsense.FailureReporter
import com.kreativekoala.usersignal.LifecycleEvent
import java.util.concurrent.Executors

/**
 * Play review card and "Enjoying SurfSense?" events as id-free daily counters, so we can see whether the card is ever
 * reached. Same server and key as [ExitFeedback] (Supabase app_lifecycle.prompt_counters, app "surfsense"): each event adds 1
 * to a (day, family, trigger, event) row. No install id, no version, no text. Debug builds send nothing; store robots, emulators and non-Play installs send with the trigger tagged ".robot".
 *
 * A counter that cannot be sent for a network reason is queued in [CounterOutbox] and retried on the next app start or when
 * a network comes back (capped queue, so the counts stay a floor).
 */
object RatingCounters {
    /** (trigger, event) for a RatingKit event, or null when it is not counted. Triggers sit under family "pulse". */
    fun forRating(event: RatingEvent): Pair<String, LifecycleEvent>? = when (event) {
        is RatingEvent.AskAttempted -> "rating_ask" to LifecycleEvent.SHOWN
        is RatingEvent.FlowResult -> "rating_card" to if (event.likelyShown) LifecycleEvent.SHOWN else LifecycleEvent.IGNORED
        is RatingEvent.FlowRequestFailed -> "rating_request_failed" to LifecycleEvent.SHOWN
        is RatingEvent.MomentRecorded, is RatingEvent.Eligible, is RatingEvent.Blocked -> null
    }

    /** (trigger, event) for a RatingKit-Android :enjoy event, or null when it is not counted. [params] carries `step` for enjoy_abandoned. */
    fun forEnjoy(name: String, params: Map<String, String> = emptyMap()): Pair<String, LifecycleEvent>? = when (name) {
        "enjoy_prompt_shown" -> "enjoy" to LifecycleEvent.SHOWN
        "enjoy_yes" -> "enjoy_yes" to LifecycleEvent.ANSWERED
        "enjoy_no" -> "enjoy_no" to LifecycleEvent.ANSWERED
        "enjoy_dismissed" -> "enjoy" to LifecycleEvent.DISMISSED
        "enjoy_skip" -> "enjoy_feedback" to LifecycleEvent.DISMISSED
        "enjoy_feedback_sent" -> "enjoy_feedback_sent" to LifecycleEvent.ANSWERED
        "enjoy_email_opened" -> "enjoy_email_opened" to LifecycleEvent.ANSWERED
        "enjoy_abandoned" -> (if (params["step"] == "feedback") "enjoy_feedback" else "enjoy") to LifecycleEvent.IGNORED
        else -> null
    }

    /** (trigger, event) for a RatingKit-Android :update event (Play's update dialog, WhatsNew's card), or null when not counted. */
    fun forUpdate(name: String): Pair<String, LifecycleEvent>? = when (name) {
        "update_prompt_shown", "whats_new_shown" -> name to LifecycleEvent.SHOWN
        "update_accepted", "update_installed", "fallback_store_opened" -> name to LifecycleEvent.ANSWERED
        "update_dismissed", "whats_new_dismissed" -> name to LifecycleEvent.DISMISSED
        else -> null
    }

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "rating-counters").apply { isDaemon = true } }
    @Volatile private var enabled = false
    /** Why this install looks like a store robot or a non-Play install (RobotDevice), or null. Robots are tagged, not dropped. */
    @Volatile private var robot: String? = null

    /** Call once from Application.onCreate, before RatingKit.init. */
    fun init(context: Context) {
        robot = com.kreativekoala.ratingkit.RobotDevice.reason(context)
        enabled = !BuildConfig.DEBUG && Build.VERSION.SDK_INT >= 26 && BuildConfig.EXIT_FEEDBACK_KEY.isNotBlank()
        com.kreativekoala.ratingkit.RatingKit.setEventListener { e -> forRating(e)?.let { send(it) } }
        com.kreativekoala.enjoy.Enjoy.setEventListener { name, params -> forEnjoy(name, params)?.let { send(it) } }
    }

    /** Any other id-free counter on the same pipeline (used by notify.NotifEvents). Same robot tagging; debug builds send nothing. */
    fun count(trigger: String, event: LifecycleEvent) {
        timber.log.Timber.d("counter %s %s", trigger, event)
        send(trigger to event)
    }

    private fun send(counter: Pair<String, LifecycleEvent>) {
        if (!enabled) return
        val trigger = com.kreativekoala.ratingkit.RobotDevice.tagTrigger(counter.first, robot)
        try {
            io.execute { CounterOutbox.sendOrQueue(trigger, counter.second) }
        } catch (_: Throwable) {
        }
    }
}
