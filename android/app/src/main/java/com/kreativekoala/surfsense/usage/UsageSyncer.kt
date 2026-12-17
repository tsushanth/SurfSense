package com.kreativekoala.surfsense.usage

import com.kreativekoala.surfsense.diagnostics.FailureClassifier
import com.kreativekoala.surfsense.diagnostics.ReportFlow
import com.kreativekoala.surfsense.diagnostics.ReportReason
import retrofit2.Response
import java.io.IOException

class UsageSyncer(
    private val clock: () -> Long,
    private val collect: (nowMs: Long) -> Map<String, Int>,
    private val mapper: CategoryMapper,
    private val submit: suspend (day: String, summary: Map<String, Int>) -> Response<Unit>,
    private val ensureRegistered: suspend () -> Boolean,
    private val dayOf: (nowMs: Long) -> String,
    private val applyOverrides: (Map<String, String>, Collection<String>) -> Map<String, String> = { m, _ -> m },
    /** Called for a rejected request (status number only, never a body, package or category). Rate limiting and offline are not reported. */
    private val onProblem: (flow: ReportFlow, reason: ReportReason, status: Int?) -> Unit = { _, _, _ -> },
) {
    enum class Outcome { SUCCESS, RETRY, FAIL }

    suspend fun run(): Outcome {
        // One instant for both the usage window and the day label.
        val now = clock()
        if (!ensureRegistered()) return Outcome.RETRY

        val usage = collect(now)
        if (usage.isEmpty()) return Outcome.SUCCESS

        val mapping = when (val m = mapper.map(usage.keys.toList())) {
            is CategoryMapper.Outcome.Mapped -> m.categories
            is CategoryMapper.Outcome.Failed -> {
                m.status?.let { if (FailureClassifier.isReportableStatus(it)) onProblem(ReportFlow.USAGE_CATEGORIES, ReportReason.HTTP_STATUS, it) }
                return if (m.retryable) Outcome.RETRY else Outcome.FAIL
            }
        }

        val effective = applyOverrides(mapping, usage.keys)
        val summary = HashMap<String, Int>()
        for ((pkg, seconds) in usage) {
            val category = effective[pkg] ?: "Other"
            if (category == CategoryOverrides.EXCLUDED) continue
            summary[category] = (summary[category] ?: 0) + seconds
        }

        val response = try {
            submit(dayOf(now), summary)
        } catch (e: IOException) {
            return Outcome.RETRY
        }
        val code = response.code()
        if (!response.isSuccessful && FailureClassifier.isReportableStatus(code)) onProblem(ReportFlow.USAGE_SUBMIT, ReportReason.HTTP_STATUS, code)
        return when {
            response.isSuccessful -> Outcome.SUCCESS
            code == 429 || code >= 500 -> Outcome.RETRY
            else -> Outcome.FAIL
        }
    }
}
