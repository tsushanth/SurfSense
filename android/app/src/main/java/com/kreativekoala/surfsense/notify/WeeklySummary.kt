package com.kreativekoala.surfsense.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.kreativekoala.surfsense.MainActivity
import com.kreativekoala.surfsense.R
import com.kreativekoala.surfsense.feedback.RatingCounters
import java.util.Calendar

/**
 * Weekly summary notice (owner Yes 2026-12-25; wording proposed 2026-12-25, awaiting owner OK).
 *
 * - Offered once, as a card on the Week screen the first time it shows a week with data (never at launch).
 *   "Turn on" asks Android 13+ for the notification permission; on older Android it just turns the notice on.
 * - Posted by [com.kreativekoala.surfsense.UsageSummaryWorker] (runs every 15 min) on Sunday evening local time
 *   (18:00-21:59), at most once per week, only when this phone synced usage on at least 3 of the last 7 days.
 * - The text is neutral ("Your weekly summary is ready" / "Tap to see your week."): no hours, sites or apps on the lock screen,
 *   and the notice is VISIBILITY_PRIVATE. Tapping opens the Week tab.
 * - Off switch: Settings > Sync > Weekly summary.
 * - Events (id-free daily counters, same pipeline as [RatingCounters]): see [NotifEvents]. No content.
 */
object WeeklySummaryRules {
    const val MIN_DAYS_WITH_DATA = 3
    const val WINDOW_START_HOUR = 18
    const val WINDOW_END_HOUR = 22 // exclusive

    /** Sunday, 18:00-21:59 local. */
    fun inWindow(dayOfWeek: Int, hourOfDay: Int): Boolean =
        dayOfWeek == Calendar.SUNDAY && hourOfDay in WINDOW_START_HOUR until WINDOW_END_HOUR

    /** A key per local week (year*100 + week of year), so "once per week" survives restarts. */
    fun weekKey(cal: Calendar): Int = cal.get(Calendar.YEAR) * 100 + cal.get(Calendar.WEEK_OF_YEAR)

    /** Distinct sync days (yyyy-MM-dd) that fall within the 7 days ending [today] (inclusive). */
    fun daysWithData(syncDays: Set<String>, last7: List<String>): Int = last7.count { it in syncDays }

    /** The single rule for posting. All inputs are plain values so it can be unit tested. */
    fun shouldPost(
        enabled: Boolean,
        permitted: Boolean,
        dayOfWeek: Int,
        hourOfDay: Int,
        thisWeekKey: Int,
        lastPostedWeekKey: Int,
        daysWithData: Int,
    ): Boolean = enabled && permitted && inWindow(dayOfWeek, hourOfDay) &&
        thisWeekKey != lastPostedWeekKey && daysWithData >= MIN_DAYS_WITH_DATA

    /** Offer card: once ever, only on a week with data, and not when the notice is already on. */
    fun shouldOffer(offerDone: Boolean, enabled: Boolean, weekHasData: Boolean): Boolean =
        !offerDone && !enabled && weekHasData

    /** Keeps the newest [keep] day strings (they sort as dates). */
    fun trimDays(days: Set<String>, keep: Int = 14): Set<String> = days.sortedDescending().take(keep).toSet()
}

/** Local state for the weekly summary notice. */
class WeeklySummaryPrefs(private val prefs: SharedPreferences) {
    constructor(c: Context) : this(c.getSharedPreferences(NAME, Context.MODE_PRIVATE))

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(v) { prefs.edit().putBoolean(KEY_ENABLED, v).apply() }

    var offerDone: Boolean
        get() = prefs.getBoolean(KEY_OFFER_DONE, false)
        set(v) { prefs.edit().putBoolean(KEY_OFFER_DONE, v).apply() }

    var lastPostedWeek: Int
        get() = prefs.getInt(KEY_LAST_WEEK, 0)
        set(v) { prefs.edit().putInt(KEY_LAST_WEEK, v).apply() }

    val syncDays: Set<String> get() = prefs.getStringSet(KEY_SYNC_DAYS, emptySet())?.toSet() ?: emptySet()

    fun recordSyncDay(day: String) {
        val days = syncDays
        if (day in days) return
        prefs.edit().putStringSet(KEY_SYNC_DAYS, WeeklySummaryRules.trimDays(days + day)).apply()
    }

    companion object {
        private const val NAME = "weekly_summary_notif"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_OFFER_DONE = "offer_done"
        private const val KEY_LAST_WEEK = "last_posted_week"
        private const val KEY_SYNC_DAYS = "sync_days"
    }
}

object WeeklySummaryNotifier {
    const val KIND = "weekly_summary"
    const val EXTRA_NOTIF_KIND = "com.kreativekoala.surfsense.NOTIF_KIND"
    private const val CHANNEL = "weekly_summary"
    private const val NOTIF_ID = 4101

    fun needsRuntimePermission(c: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    fun canPost(c: Context): Boolean = !needsRuntimePermission(c) && NotificationManagerCompat.from(c).areNotificationsEnabled()

    /** Worker hook: called after each successful sync. [force] (debug builds only) skips the day/time/week/data checks. */
    fun onSynced(c: Context, today: String, last7: List<String>, now: Calendar = Calendar.getInstance(), force: Boolean = false) {
        try {
            val prefs = WeeklySummaryPrefs(c)
            prefs.recordSyncDay(today)
            val key = WeeklySummaryRules.weekKey(now)
            val ok = if (force) prefs.enabled && canPost(c) else WeeklySummaryRules.shouldPost(
                enabled = prefs.enabled,
                permitted = canPost(c),
                dayOfWeek = now.get(Calendar.DAY_OF_WEEK),
                hourOfDay = now.get(Calendar.HOUR_OF_DAY),
                thisWeekKey = key,
                lastPostedWeekKey = prefs.lastPostedWeek,
                daysWithData = WeeklySummaryRules.daysWithData(prefs.syncDays, last7),
            )
            timber.log.Timber.d("weekly notice check: post=%s force=%s enabled=%s canPost=%s", ok, force, prefs.enabled, canPost(c))
            if (!ok) return
            post(c)
            prefs.lastPostedWeek = key
        } catch (e: Throwable) {
            timber.log.Timber.w(e, "weekly notice check failed")
        }
    }

    private fun post(c: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            c.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(CHANNEL, c.getString(R.string.notif_weekly_setting), NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val open = Intent(c, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_NOTIF_KIND, KIND)
        val pi = PendingIntent.getActivity(c, NOTIF_ID, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_chart)
            .setContentTitle(c.getString(R.string.notif_weekly_title))
            .setContentText(c.getString(R.string.notif_weekly_body))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        @Suppress("MissingPermission") // canPost checked by the caller
        NotificationManagerCompat.from(c).notify(NOTIF_ID, n)
        NotifEvents.shown(KIND)
    }

    /** MainActivity: true when this launch came from the weekly notice (logs notif_opened once and clears the marker). */
    fun consumeLaunch(intent: Intent?): Boolean {
        val kind = intent?.getStringExtra(EXTRA_NOTIF_KIND) ?: return false
        intent.removeExtra(EXTRA_NOTIF_KIND)
        if (kind != KIND) return false
        NotifEvents.opened(KIND)
        return true
    }
}

/**
 * notif_shown {kind}, notif_opened {kind}, notif_permission {result, source}, notif_setting {enabled}, sent as id-free daily
 * counters through the app's existing lifecycle pipeline (app_lifecycle.prompt_counters, family "pulse"). The server stores
 * (trigger, event) pairs, so the label is folded into the trigger name. Names and closed labels only.
 */
object NotifEvents {
    val SOURCES = setOf("week_offer", "settings")

    fun triggerShown(kind: String) = "notif_shown_$kind"
    fun triggerOpened(kind: String) = "notif_opened_$kind"
    fun triggerPermission(granted: Boolean, source: String) =
        "notif_permission_${if (granted) "granted" else "denied"}_${if (source in SOURCES) source else "other"}"
    fun triggerSetting(enabled: Boolean) = "notif_setting_${if (enabled) "on" else "off"}"

    fun shown(kind: String) = RatingCounters.count(triggerShown(kind), com.kreativekoala.usersignal.LifecycleEvent.SHOWN)
    fun opened(kind: String) = RatingCounters.count(triggerOpened(kind), com.kreativekoala.usersignal.LifecycleEvent.ANSWERED)
    fun permission(granted: Boolean, source: String) =
        RatingCounters.count(triggerPermission(granted, source), com.kreativekoala.usersignal.LifecycleEvent.ANSWERED)
    fun setting(enabled: Boolean) = RatingCounters.count(triggerSetting(enabled), com.kreativekoala.usersignal.LifecycleEvent.ANSWERED)
}
