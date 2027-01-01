package com.kreativekoala.surfsense

import android.app.Application
import timber.log.Timber

class SurfSenseApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Device facts on every UserSignalKit answer and counter (robot filtering, owner 2026-12-25). Evaluated on the sender's thread.
        com.kreativekoala.usersignal.WireExtras.supplier = { com.kreativekoala.ratingkit.DeviceTags.fields(this) }
        // Crashes and handled failures go to app-failure-reporter (no user content; see FailureReports).
        FailureReporter.init(this, "surfsense", "afr_1afa524d338d15aa3ac2e0b82d0a1a5b", BuildConfig.VERSION_NAME)
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
        com.kreativekoala.surfsense.identity.Identity.init(this)
        // Ratings (RatingKit v2): asked rarely, only after the user has looked at real usage data on several days; never at launch.
        com.kreativekoala.ratingkit.RatingKit.init(this, appId = "surfsense", config = RATING_CONFIG)
        // "Enjoying SurfSense?" (RatingKit-Android :enjoy): answers go to kreativekoala.llc/api/feedback; never decides whether
        // Play's review card shows.
        com.kreativekoala.enjoy.Enjoy.init(this, com.kreativekoala.enjoy.Enjoy.Config(appName = getString(R.string.app_name), replyEmail = "support@kreativekoala.llc"))
        // What the person just did (Today / Week loads, sync, linking: outcome, short error code, wait) rides on every Yes / No,
        // so a No without reasons still says what happened (feedback/Trail.kt). Ids, codes and timings only.
        com.kreativekoala.enjoy.SessionTrail.init(this)
        com.kreativekoala.enjoy.Enjoy.setContextProvider { com.kreativekoala.enjoy.SessionTrail.snapshot() }
        // Counters that fail offline are queued and retried on the next start or when a network comes back (both below use it).
        com.kreativekoala.surfsense.feedback.CounterOutbox.init(this)
        // Review card and "Enjoying?" events as id-free daily counters (app_lifecycle.prompt_counters): is the card ever reached?
        com.kreativekoala.surfsense.feedback.RatingCounters.init(this)
        // Which tabs and features are used: names only, once per install per day (same counters endpoint).
        com.kreativekoala.surfsense.feedback.FeatureCounters.init(this)
        // In-app updates (RatingKit-Android :update): Play's update dialog at a calm moment, behind the remote flag
        // kreativekoala.llc/app-flags/<pkg>.json (missing = off), plus the "Update available / What's new" card (:whatsnew,
        // new to this app: cards only while that flag file says "whats_new": true; no update notification). Events go to the
        // same id-free prompt counters as the review card (update_prompt_shown, ...; names only).
        com.kreativekoala.update.InAppUpdate.init(this, com.kreativekoala.update.InAppUpdate.Config(
            gateWhatsNew = true,
            whatsNewConfig = com.kreativekoala.whatsnew.WhatsNew.Config(notificationSmallIcon = R.drawable.ic_notification, notifications = false),
            analytics = { name, _ -> com.kreativekoala.surfsense.feedback.RatingCounters.forUpdate(name)?.let { com.kreativekoala.surfsense.feedback.RatingCounters.count(it.first, it.second) } },
        ))
        // Fix notices (RatingKit-Android :notices): "we're fixing a problem you ran into" / "it's fixed", from the fix harness via the
        // failure-reporter Worker. Inert until the Worker serves notices. No ids passed: this app sends no app_lifecycle install id
        // and sets no failure-reporter user_ref (the kit still uses its own id and broadcasts).
        com.kreativekoala.notices.Notices.init(this, com.kreativekoala.notices.Notices.Config(
            appId = "surfsense",
            analytics = { name, _ -> com.kreativekoala.surfsense.feedback.RatingCounters.forUpdate(name)?.let { com.kreativekoala.surfsense.feedback.RatingCounters.count(it.first, it.second) } },
        ))
    }
}

/**
 * Review card: the first time real usage data is on screen, on the first day too (owner 2026-12-23/24: ask at the first
 * success, minDays 0). Android keeps usage history from before install, so day 0 already shows real data. Gaps (60, then 120 days), 3 lifetime asks and the error quiet period stay the defaults.
 */
val RATING_CONFIG = com.kreativekoala.ratingkit.RatingPolicy.Config(minMoments = 1, minDaysSinceFirstOpen = 0)
