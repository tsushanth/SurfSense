package com.kreativekoala.surfsense.usage

import com.kreativekoala.surfsense.diagnostics.ReportFlow
import com.kreativekoala.surfsense.diagnostics.ReportReason
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Response
import java.io.IOException

/** What the syncer tells the failure reporter: a status number for a rejected request, nothing else, nothing for noise. */
class UsageSyncerReportsTest {
    private class Problem(val flow: ReportFlow, val reason: ReportReason, val status: Int?)

    private fun run(
        mapping: () -> Response<Map<String, String>> = { Response.success(mapOf("com.a" to "News")) },
        submit: () -> Response<Unit> = { Response.success(Unit) },
    ): Pair<UsageSyncer.Outcome, List<Problem>> {
        val problems = ArrayList<Problem>()
        val syncer = UsageSyncer(
            clock = { 1_000L },
            collect = { mapOf("com.a" to 100) },
            mapper = CategoryMapper { mapping() },
            submit = { _, _ -> submit() },
            ensureRegistered = { true },
            dayOf = { "2026-10-12" },
            onProblem = { flow, reason, status -> problems.add(Problem(flow, reason, status)) },
        )
        return runBlocking { syncer.run() } to problems
    }

    private fun <T> http(code: Int) = Response.error<T>(code, "".toResponseBody(null))

    @Test fun aSuccessfulSyncReportsNothing() {
        assertEquals(0, run().second.size)
    }

    @Test fun aServerErrorOnSubmitIsReportedWithItsStatusOnly() {
        val (outcome, problems) = run(submit = { http(503) })
        assertEquals(UsageSyncer.Outcome.RETRY, outcome)
        val p = problems.single()
        assertEquals(ReportFlow.USAGE_SUBMIT, p.flow)
        assertEquals(ReportReason.HTTP_STATUS, p.reason)
        assertEquals(503, p.status)
    }

    @Test fun aRejectedSubmitIsReported() {
        val (outcome, problems) = run(submit = { http(400) })
        assertEquals(UsageSyncer.Outcome.FAIL, outcome)
        assertEquals(400, problems.single().status)
    }

    @Test fun rateLimitingAndBeingOfflineAreNotReported() {
        assertEquals(0, run(submit = { http(429) }).second.size)
        assertEquals(0, run(submit = { throw IOException("offline") }).second.size)
        assertEquals(0, run(mapping = { http(429) }).second.size)
        assertEquals(0, run(mapping = { throw IOException("offline") }).second.size)
    }

    @Test fun aFailedCategoryLookupIsReportedWithItsStatus() {
        val (outcome, problems) = run(mapping = { http(500) })
        assertEquals(UsageSyncer.Outcome.RETRY, outcome)
        val p = problems.single()
        assertEquals(ReportFlow.USAGE_CATEGORIES, p.flow)
        assertEquals(500, p.status)
    }
}
