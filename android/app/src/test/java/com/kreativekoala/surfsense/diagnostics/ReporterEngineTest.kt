package com.kreativekoala.surfsense.diagnostics

import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ReporterEngineTest {
    private var original: Thread.UncaughtExceptionHandler? = null
    private val reachedPrevious = mutableListOf<Throwable>()

    @Before
    fun setUp() {
        original = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, t -> reachedPrevious.add(t) }
    }

    @After
    fun tearDown() = Thread.setDefaultUncaughtExceptionHandler(original)

    private fun crashNow(t: Throwable) =
        Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), t)

    @Test
    fun aHandledFailureIsSent() {
        val transport = FakeTransport()
        testEngine(transport).failure(ReportFlow.USAGE_SUBMIT, reason = ReportReason.HTTP_STATUS, context = mapOf("status" to "503"))
        val report = transport.reports.single()
        assertEquals("failure", report.getString("kind"))
        assertEquals("usage.submit", report.getString("flow"))
        assertEquals("http_status", report.getString("message"))
        assertEquals("503", report.ctx("status"))
        assertEquals("10.2.2", report.getString("version"))
    }

    @Test
    fun cancellationsAndOfflineErrorsAreNotFailures() {
        val transport = FakeTransport()
        val engine = testEngine(transport)
        listOf(
            CancellationException("left the screen"),
            IOException("wrapped", CancellationException()),
            UnknownHostException("host"),
            ConnectException("refused"),
            SocketTimeoutException("timeout"),
            IOException("wrapped", UnknownHostException())
        ).forEach { engine.failure(ReportFlow.USAGE_SYNC, it, ReportReason.EXCEPTION) }
        assertEquals(emptyList<String>(), transport.bodies)
    }

    @Test
    fun aRepeatedFailureIsSentOnce() {
        val transport = FakeTransport()
        val engine = testEngine(transport)
        repeat(50) { engine.failure(ReportFlow.USAGE_SYNC, reason = ReportReason.RETRIES_EXHAUSTED) }
        assertEquals(1, transport.bodies.size)
    }

    @Test
    fun aFailingTransportNeverThrowsIntoTheCaller() {
        val engine = testEngine(FakeTransport(error = IOException("boom")))
        engine.failure(ReportFlow.USAGE_SYNC, RuntimeException("x"), ReportReason.EXCEPTION)
    }

    @Test
    fun aCrashIsSavedThenSentAndStillReachesTheSystemHandler() {
        val transport = FakeTransport()
        val store = MapStore()
        testEngine(transport, store).start()
        val crash = IllegalStateException("could not read ${USAGE_DATA[0]}")
        crashNow(crash)
        val report = transport.reports.single()
        assertEquals("crash", report.getString("kind"))
        assertEquals("uncaught", report.getString("flow"))
        assertEquals("IllegalStateException", report.getString("message"))
        assertEquals("background", report.ctx("thread")) // the JUnit thread is not "main"
        assertNull("sent, so nothing stays pending", store.read(ReporterEngine.KEY_PENDING_CRASH))
        assertEquals(listOf<Throwable>(crash), reachedPrevious)
        USAGE_DATA.forEach { assertTrue(!transport.bodies.single().contains(it, ignoreCase = true)) }
    }

    @Test
    fun aCrashThatCouldNotBeSentIsKeptAndSentAtTheNextStart() {
        val store = MapStore()
        val offline = FakeTransport(error = IOException("no network"))
        testEngine(offline, store).start()
        crashNow(RuntimeException("x"))
        assertNotNull(store.read(ReporterEngine.KEY_PENDING_CRASH))

        val online = FakeTransport()
        testEngine(online, store).start()
        assertEquals(1, online.bodies.size)
        assertNull(store.read(ReporterEngine.KEY_PENDING_CRASH))
    }

    @Test
    fun aCrashLoopIsReportedOnceAnHour() {
        val transport = FakeTransport()
        testEngine(transport).start()
        repeat(5) { crashNow(RuntimeException("x")) }
        assertEquals(1, transport.bodies.size)
        assertEquals(5, reachedPrevious.size)
    }
}
