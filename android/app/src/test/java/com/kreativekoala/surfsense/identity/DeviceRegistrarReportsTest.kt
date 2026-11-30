package com.kreativekoala.surfsense.identity

import com.kreativekoala.surfsense.RegisterClientResponse
import com.google.gson.JsonParseException
import com.kreativekoala.surfsense.diagnostics.ReportReason
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Response
import java.io.IOException

class DeviceRegistrarReportsTest {
    private val problems = ArrayList<Pair<ReportReason, Int?>>()

    private fun registrar(vararg replies: () -> Response<RegisterClientResponse>): DeviceRegistrar {
        var ids = 0
        val queue = ArrayDeque(replies.toList())
        return DeviceRegistrar(
            DeviceIdentity(FakeSecretStore(), newId = { "install-${++ids}-bbbb" }),
            { "Test Phone" },
            onProblem = { reason, status -> problems.add(reason to status) },
        ) { queue.removeFirst().invoke() }
    }

    private fun http(code: Int) = { Response.error<RegisterClientResponse>(code, "".toResponseBody(null)) }

    @Test fun aServerErrorIsReportedWithItsStatus() = runBlocking {
        registrar(http(500)).ensureRegistered()
        assertEquals(listOf(ReportReason.HTTP_STATUS to 500), problems)
    }

    @Test fun offlineAndRateLimitingAreNotReported() = runBlocking {
        registrar({ throw IOException("offline") }).ensureRegistered()
        registrar(http(429)).ensureRegistered()
        assertEquals(emptyList<Pair<ReportReason, Int?>>(), problems)
    }

    @Test fun anUnreadableAnswerIsReported() = runBlocking {
        registrar({ throw JsonParseException("bad") }).ensureRegistered()
        assertEquals(listOf(ReportReason.PARSE_FAILED to null), problems)
    }

    @Test fun anAnswerWithoutAKeyIsReportedEachTimeTheIdIsRenewed() = runBlocking {
        val noKey = { Response.success(RegisterClientResponse(true, null, null)) }
        registrar(noKey, noKey).ensureRegistered()
        assertEquals(listOf(ReportReason.NO_KEY_ISSUED to null, ReportReason.NO_KEY_ISSUED to null), problems)
    }

    @Test fun aSuccessfulRegistrationReportsNothing() = runBlocking {
        registrar({ Response.success(RegisterClientResponse(true, "k", null)) }).ensureRegistered()
        assertEquals(emptyList<Pair<ReportReason, Int?>>(), problems)
    }
}
