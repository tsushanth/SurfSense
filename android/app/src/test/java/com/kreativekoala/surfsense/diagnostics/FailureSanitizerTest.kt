package com.kreativekoala.surfsense.diagnostics

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class FailureSanitizerTest {

    /** An exception whose every text accessor returns [text], as a hostile or careless library might. */
    private class LeakyException(private val text: String, cause: Throwable? = null) : RuntimeException(text, cause) {
        override fun toString() = text
        override fun getLocalizedMessage() = text
    }

    private fun assertNoUsageData(body: String) {
        for (leak in USAGE_DATA) {
            assertFalse("report contains \"$leak\": $body", body.contains(leak, ignoreCase = true))
        }
    }

    private fun payloadFor(t: Throwable?, reason: ReportReason? = ReportReason.EXCEPTION, context: Map<String, String> = emptyMap()) =
        ReportPayload.build("failure", "10.2.2", ReportFlow.USAGE_SYNC, t, reason, context, TEST_DEVICE)

    @Test
    fun noMessageLeavesTheDevice() {
        for (leak in USAGE_DATA) {
            val body = payloadFor(IllegalStateException("could not read $leak today"))
            assertNoUsageData(body)
            assertEquals("exception | IllegalStateException", JSONObject(body).getString("message"))
        }
    }

    @Test
    fun noCauseMessageSuppressedMessageOrToStringLeaves() {
        val chain = LeakyException(
            USAGE_DATA[0],
            IOException(USAGE_DATA[2], LeakyException(USAGE_DATA[3], SecurityException(USAGE_DATA[4])))
        ).apply { addSuppressed(IllegalArgumentException(USAGE_DATA[5])) }
        val body = payloadFor(chain)
        assertNoUsageData(body)
        val stack = JSONObject(body).getString("stack")
        assertTrue(stack.contains("Caused by: java.io.IOException"))
        assertTrue(stack.contains("Caused by: java.lang.SecurityException"))
    }

    @Test
    fun allUsageDataInOneMessageIsStillDropped() {
        val body = payloadFor(IllegalStateException(USAGE_DATA.joinToString(" | ")))
        assertNoUsageData(body)
    }

    @Test
    fun errnoCodesSurviveButTheRestOfThatMessageDoesNot() {
        val detail = FailureSanitizer.safeDetail("open /data/user/0/${USAGE_DATA[0]}/files/day.json failed: ENOENT (No such file)")
        assertEquals("ENOENT", detail)
        assertEquals("ENOSPC", FailureSanitizer.safeDetail("write failed: ${USAGE_DATA[1]} No space left on device"))
    }

    @Test
    fun onlyAFixedHttpStatusMessageIsForwarded() {
        assertEquals("HTTP 500", FailureSanitizer.safeDetail("HTTP 500"))
        assertEquals("", FailureSanitizer.safeDetail("HTTP 500 from ${USAGE_DATA[10]}"))
        assertEquals("", FailureSanitizer.safeDetail("HTTP 999"))
        assertEquals("", FailureSanitizer.safeDetail("   "))
        assertEquals("", FailureSanitizer.safeDetail(null))
        assertEquals("Failed to allocate memory", FailureSanitizer.safeDetail("Failed to allocate a 33554448 byte allocation with 1 free bytes"))
    }

    @Test
    fun stackFramesHoldOnlyCodeLocationNames() {
        val t = IllegalStateException(USAGE_DATA[0])
        t.stackTrace = arrayOf(
            StackTraceElement("com.kreativekoala.surfsense.usage.UsageSyncer", "run", "UsageSyncer.kt", 42),
            StackTraceElement("com.example.${USAGE_DATA[2]}", "load ${USAGE_DATA[4]}", "${USAGE_DATA[5]}.kt", 7),
            StackTraceElement("com.kreativekoala.surfsense.usage.UsageSyncer\$run\$1", "invokeSuspend", null, -2)
        )
        val stack = FailureSanitizer.stack(t)
        assertNoUsageData(stack)
        assertTrue(stack.contains("at com.kreativekoala.surfsense.usage.UsageSyncer.run(UsageSyncer.kt:42)"))
        assertTrue(stack.contains("at ?.?(Unknown:7)"))
        assertTrue(stack.contains("UsageSyncer\$run\$1.invokeSuspend(Unknown:-2)"))
    }

    @Test
    fun theStackIsCappedAndCauseLoopsEnd() {
        val a = RuntimeException("a")
        val b = RuntimeException("b", a)
        a.initCause(b)
        val deep = RuntimeException("deep", a)
        deep.stackTrace = Array(500) { StackTraceElement("com.kreativekoala.surfsense.X$it", "m", "X.kt", it) }
        val stack = FailureSanitizer.stack(deep)
        assertTrue(stack.length <= FailureSanitizer.MAX_STACK)
        assertTrue(stack.lines().count { it.startsWith("\tat ") } <= 18 * 4)
        assertEquals("", FailureSanitizer.stack(null))
    }

    @Test
    fun onlyKnownContextKeysWithKnownValuesAreKept() {
        val kept = FailureSanitizer.context(
            mapOf(
                "status" to "503", "thread" to "main",
                "package" to USAGE_DATA[0], "url" to USAGE_DATA[2], "title" to USAGE_DATA[4], "device_name" to USAGE_DATA[5],
                "category" to USAGE_DATA[6], "seconds" to "7384"
            )
        )
        assertEquals(mapOf("status" to "503", "thread" to "main"), kept)
    }

    @Test
    fun aKnownKeyWithAnUnexpectedValueIsDropped() {
        assertEquals(emptyMap<String, String>(), FailureSanitizer.context(mapOf("status" to USAGE_DATA[0], "thread" to "Thread-${USAGE_DATA[0]}")))
        assertEquals(emptyMap<String, String>(), FailureSanitizer.context(mapOf("status" to "7384", "thread" to "pool-3-thread-1")))
    }

    @Test
    fun theDeviceNameIsNeverPartOfAReport() {
        // The OS device name ("Sushanth's Pixel") is not what DeviceInfo carries: only maker and model.
        val body = ReportPayload.build("crash", "10.2.2", ReportFlow.CRASH, RuntimeException(), null, mapOf("thread" to "main"), TEST_DEVICE)
        assertEquals("Google Pixel 9 Pro", JSONObject(body).getJSONObject("context").getString("device"))
        assertNoUsageData(body)
    }

    @Test
    fun deviceStringsAreAsciiShortAndSingleLine() {
        // each non-ASCII or control character becomes "?", then runs of spaces collapse
        assertEquals("Caf?? Phone", FailureSanitizer.device("Caf\u00e9\n  Phone"))
        assertEquals(60, FailureSanitizer.device("x".repeat(500)).length)
        assertEquals("", FailureSanitizer.device(null))
    }

    @Test
    fun aReportHasExactlyTheDocumentedFields() {
        val body = JSONObject(payloadFor(IOException(USAGE_DATA[0]), ReportReason.HTTP_STATUS, mapOf("status" to "500", "package" to USAGE_DATA[0])))
        assertEquals(setOf("kind", "platform", "version", "flow", "message", "stack", "context"), body.keys().asSequence().toSet())
        assertEquals(setOf("status", "device", "android", "sdk"), body.getJSONObject("context").keys().asSequence().toSet())
        assertEquals("android", body.getString("platform"))
        assertEquals("usage.sync", body.getString("flow"))
        assertEquals("http_status | IOException", body.getString("message"))
        assertEquals("36", body.getJSONObject("context").getString("sdk"))
    }

    @Test
    fun aHandledFailureWithoutAThrowableStillHasAMessageAndNoStack() {
        val body = JSONObject(payloadFor(null, ReportReason.RETRIES_EXHAUSTED))
        assertEquals("retries_exhausted", body.getString("message"))
        assertEquals("", body.getString("stack"))
    }

    @Test
    fun anAnonymousOrWeirdlyNamedClassStillGivesATechnicalName() {
        val anonymous = object : RuntimeException(USAGE_DATA[0]) {}
        val described = FailureSanitizer.describe(anonymous)
        assertTrue(described, described.startsWith("com.kreativekoala.surfsense.diagnostics.FailureSanitizerTest"))
        assertNoUsageData(described)
    }
}
