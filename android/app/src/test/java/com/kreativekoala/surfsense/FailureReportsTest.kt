package com.kreativekoala.surfsense

import com.kreativekoala.surfsense.net.ApiFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.CancellationException

class FailureReportsTest {

    @Test
    fun `real failures are reported`() {
        assertTrue(FailureReports.shouldReport(IllegalStateException("x")))
        assertTrue(FailureReports.shouldReport(RuntimeException(NullPointerException())))
    }

    @Test
    fun `no network, cancellation and backend answers are not reported`() {
        assertFalse(FailureReports.shouldReport(UnknownHostException("api.example")))
        assertFalse(FailureReports.shouldReport(RuntimeException("wrapped", IOException("reset"))))
        assertFalse(FailureReports.shouldReport(CancellationException()))
        assertFalse(FailureReports.shouldReport(ApiFailure(503, "down")))
        assertFalse(FailureReports.shouldReport(ApiFailure(400, "bad", "BAD_REQUEST")))
    }

    @Test
    fun `an IOException is a failure in a flow without network`() {
        assertTrue(FailureReports.shouldReport(FileNotFoundException("content://x/My Report.csv"), network = false))
        assertFalse(FailureReports.shouldReport(CancellationException(), network = false))
    }

    @Test
    fun `message and context carry class names only, never the exception message`() {
        val secret = "My Phone of Alice, content://downloads/surfsense-2026.csv"
        val t = IllegalStateException(secret, IllegalArgumentException(secret))
        val message = FailureReports.message("Export save", t)
        val context = FailureReports.context(t)

        assertEquals("Export save failed: IllegalStateException", message)
        assertEquals("java.lang.IllegalStateException < java.lang.IllegalArgumentException", context["causes"])
        assertFalse(context.values.any { it.contains("Alice") || it.contains("content://") })
    }

    @Test
    fun `first app frame is class, method and line`() {
        val t = RuntimeException("x").apply {
            stackTrace = arrayOf(
                StackTraceElement("java.util.HashMap", "get", "HashMap.java", 10),
                StackTraceElement("com.kreativekoala.surfsense.usage.UsageCollector", "todayApps", "UsageCollector.kt", 42),
            )
        }
        assertEquals("usage.UsageCollector.todayApps:42", FailureReports.firstAppFrame(t))
        assertNull(FailureReports.firstAppFrame(RuntimeException().apply { stackTrace = emptyArray() }))
    }

    @Test
    fun `a cause cycle does not loop`() {
        val a = RuntimeException("a")
        val b = IllegalStateException("b", a)
        a.initCause(b)
        assertTrue(FailureReports.shouldReport(a))
    }

    @Test
    fun `report paths keep endpoint words and hide ids`() {
        assertEquals("/client/:id", FailureReports.redactedPath(listOf("client", "3f2b9c1e-7a4d-4e0b-9b8a-0c6f1d2e3a4b")))
        assertEquals("/get-summary-history", FailureReports.redactedPath(listOf("get-summary-history")))
        assertEquals("/api/:id/submit-category-summary", FailureReports.redactedPath(listOf("api", "v2", "submit-category-summary")))
    }
}
