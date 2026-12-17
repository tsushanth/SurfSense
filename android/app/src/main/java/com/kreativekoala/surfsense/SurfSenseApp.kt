package com.kreativekoala.surfsense

import android.app.Application
import timber.log.Timber

class SurfSenseApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // First, so a crash while the rest starts is reported too. Inactive without a build key, in debug builds and in test runs.
        com.kreativekoala.surfsense.diagnostics.FailureReporter.init(this, BuildConfig.REPORTER_KEY, BuildConfig.VERSION_NAME, BuildConfig.DEBUG)
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
        com.kreativekoala.surfsense.identity.Identity.init(this)
        // Ratings (RatingKit v2): asked rarely, only after the user has looked at real usage data on several days; never at launch.
        com.kreativekoala.ratingkit.RatingKit.init(this, appId = "surfsense")
    }
}
