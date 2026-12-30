package com.kreativekoala.surfsense

import com.kreativekoala.surfsense.usage.UsageAccess
import com.kreativekoala.surfsense.usage.UsageAccessPolicy
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.kreativekoala.surfsense.ui.SurfSenseApp
import com.kreativekoala.surfsense.ui.theme.SurfSenseTheme
import com.kreativekoala.surfsense.viewmodel.MainViewModel
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private var usageAccessDialog: androidx.appcompat.app.AlertDialog? = null
    private lateinit var viewModel: MainViewModel
    /** Bumped when the weekly summary notice is tapped; the UI switches to the Week tab. */
    private val openWeekSignal = androidx.compose.runtime.mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) com.kreativekoala.ratingkit.RatingKit.trackAppOpen(this) // records the first launch; never asks
        // "What kept you away?" after 14+ days away (asked once, dismissible).
        if (savedInstanceState == null) com.kreativekoala.surfsense.feedback.ExitFeedback.onColdStart(this)

        viewModel = ViewModelProvider(this)[MainViewModel::class.java]

        if (savedInstanceState == null) requestUsageAccessPermission()
        schedulePeriodicWork()

        viewModel.initialize()
        if (savedInstanceState == null) handleNotifIntent(intent)

        setContent {
            SurfSenseTheme {
                SurfSenseApp(viewModel = viewModel, openWeekSignal = openWeekSignal.intValue)
                com.kreativekoala.surfsense.feedback.ExitFeedbackHost()
            }
        }
    }

    private fun requestUsageAccessPermission() {
        // At most two showings in total; after that the Today screen carries an "Allow usage access" button.
        val policy = UsageAccessPolicy(UsageAccessPolicy.PrefsStore(this))
        if (!policy.shouldShowDialog(UsageAccess.isGranted(this))) return
        policy.recordDialogShown()
        usageAccessDialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(R.string.usage_access_title)
            .setMessage(R.string.usage_access_message)
            .setPositiveButton(R.string.usage_access_continue) { _, _ -> viewModel.openUsageAccess(this) }
            .setNegativeButton(R.string.usage_access_not_now) { _, _ -> viewModel.declineUsageAccess() }
            .setOnCancelListener { viewModel.declineUsageAccess() }
            .show()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotifIntent(intent)
    }

    private fun handleNotifIntent(intent: android.content.Intent?) {
        if (com.kreativekoala.surfsense.notify.WeeklySummaryNotifier.consumeLaunch(intent)) openWeekSignal.intValue++
        // Debug builds only (phone tests): `adb shell am start -n <pkg>/com.kreativekoala.surfsense.MainActivity --ez debug_weekly_notice true`
        // runs the sync worker once in ~15 s with the day/time/week/data checks skipped, so the notice can be seen with the app closed.
        if (BuildConfig.DEBUG && intent?.getBooleanExtra(DEBUG_WEEKLY_NOTICE, false) == true) {
            intent.removeExtra(DEBUG_WEEKLY_NOTICE)
            WorkManager.getInstance(this).enqueue(
                androidx.work.OneTimeWorkRequestBuilder<UsageSummaryWorker>()
                    .setInitialDelay(15, TimeUnit.SECONDS)
                    .setInputData(androidx.work.workDataOf(UsageSummaryWorker.KEY_DEBUG_FORCE to true))
                    .build()
            )
        }
    }

    override fun onResume() {
        super.onResume()
        com.kreativekoala.surfsense.feedback.ExitFeedback.onVisible(this, true)
        // Home: after usage data was seen (calm moment), Play's update dialog may open here (behind the remote flag);
        // otherwise the "Update available / What's new" card, 1.5 s later (at most one per process).
        com.kreativekoala.update.InAppUpdate.onHomeResumed(this)
        // Fix notice card, after the other prompts; never in a session where one of them showed (the kit enforces it).
        com.kreativekoala.notices.Notices.maybeShow(this)
    }

    override fun onPause() {
        com.kreativekoala.surfsense.feedback.ExitFeedback.onVisible(this, false)
        super.onPause()
    }

    override fun onDestroy() {
        usageAccessDialog?.dismiss()
        usageAccessDialog = null
        super.onDestroy()
    }

    private companion object {
        const val DEBUG_WEEKLY_NOTICE = "debug_weekly_notice"
    }

    private fun schedulePeriodicWork() {
        val usageWorkRequest = PeriodicWorkRequestBuilder<UsageSummaryWorker>(
            Config.USAGE_SYNC_INTERVAL_MINUTES, TimeUnit.MINUTES
        ).setConstraints(
            Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
        ).build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "DailyUsageSummary",
            ExistingPeriodicWorkPolicy.KEEP,
            usageWorkRequest
        )
    }
}
