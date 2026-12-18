package com.kreativekoala.surfsense

import android.app.Application
import timber.log.Timber

class SurfSenseApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Crashes and handled failures go to app-failure-reporter (no user content; see FailureReports).
        FailureReporter.init(this, "surfsense", "afr_1afa524d338d15aa3ac2e0b82d0a1a5b", BuildConfig.VERSION_NAME)
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
        com.kreativekoala.surfsense.identity.Identity.init(this)
        // Ratings (RatingKit v2): asked rarely, only after the user has looked at real usage data on several days; never at launch.
        com.kreativekoala.ratingkit.RatingKit.init(this, appId = "surfsense")
    }
}
