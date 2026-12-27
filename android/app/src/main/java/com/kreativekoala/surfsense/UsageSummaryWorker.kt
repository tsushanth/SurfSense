package com.kreativekoala.surfsense

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.kreativekoala.surfsense.identity.Identity
import com.kreativekoala.surfsense.usage.CategoryMapper
import com.kreativekoala.surfsense.usage.CategoryOverrides
import com.kreativekoala.surfsense.usage.Day
import com.kreativekoala.surfsense.usage.UsageAccess
import com.kreativekoala.surfsense.usage.UsageCollector
import com.kreativekoala.surfsense.usage.UsageSyncer
import kotlinx.coroutines.CancellationException
import timber.log.Timber
import java.util.TimeZone

class UsageSummaryWorker(appContext: Context, workerParams: WorkerParameters) :
    CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        Identity.init(applicationContext)
        // Without Usage Access there is nothing to read; succeed quietly so the schedule keeps running.
        if (!UsageAccess.isGranted(applicationContext)) return Result.success()

        val syncer = UsageSyncer(
            clock = System::currentTimeMillis,
            collect = { UsageCollector(applicationContext).todaySeconds(it) },
            mapper = CategoryMapper { ApiClient.create().getAppCategoryMapping(AppCategoryRequest(it)) },
            submit = { day, summary ->
                ApiClient.create().submitUsageReport(
                    UsageReportRequest(Identity.identity().clientId, day, summary.toMutableMap())
                )
            },
            ensureRegistered = { Identity.registrar().ensureRegistered() },
            dayOf = { Day.dayString(it, TimeZone.getDefault()) },
            applyOverrides = CategoryOverrides.applier(CategoryOverrides.SharedPrefsStore(applicationContext)),
        )

        return try {
            val outcome = syncer.run()
            Timber.d("usage sync outcome %s", outcome)
            // Debug phone tests: show the notice even when this run's sync did not succeed (e.g. rate limited).
            if (outcome != UsageSyncer.Outcome.SUCCESS && BuildConfig.DEBUG && inputData.getBoolean(KEY_DEBUG_FORCE, false)) notifyWeekly()
            when (outcome) {
                UsageSyncer.Outcome.SUCCESS -> {
                    notifyWeekly()
                    Result.success()
                }
                UsageSyncer.Outcome.RETRY -> if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
                UsageSyncer.Outcome.FAIL -> Result.failure()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Usage sync crashed")
            FailureReports.report("Usage sync", e)
            if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
        }
    }

    /** Weekly summary notice: records today as a day with data and posts on Sunday evening when the rules allow. Never throws. */
    private fun notifyWeekly() {
        try {
            val now = System.currentTimeMillis()
            val zone = TimeZone.getDefault()
            val last7 = (0 until 7).map { Day.dayString(now - it * 86_400_000L, zone) }
            val force = BuildConfig.DEBUG && inputData.getBoolean(KEY_DEBUG_FORCE, false)
            com.kreativekoala.surfsense.notify.WeeklySummaryNotifier.onSynced(applicationContext, last7.first(), last7, force = force)
        } catch (e: Exception) {
            Timber.w(e, "Weekly summary check failed")
        }
    }

    companion object {
        private const val MAX_RETRIES = 3
        /** Debug builds only: post the weekly notice now (switch and permission still apply). For phone tests. */
        const val KEY_DEBUG_FORCE = "debug_force_weekly_notice"
    }
}
