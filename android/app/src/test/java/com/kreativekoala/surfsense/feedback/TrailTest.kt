package com.kreativekoala.surfsense.feedback

import com.kreativekoala.enjoy.SessionTrail
import com.kreativekoala.surfsense.net.ApiFailure
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * A plain "Enjoying SurfSense?" No (no reasons, no text) used to arrive with placement only (fix harness h-db7886b2b1): the app
 * never set a context provider, so nothing said what the person had just done. These check the trail is wired and says it.
 */
class TrailTest {
    private val records = mutableListOf<List<Any?>>()
    private val original = Trail.sink

    @Before fun capture() { Trail.sink = { a, o, d, c -> records += listOf(a, o, d, c) } }
    @After fun restore() { Trail.sink = original }

    @Test fun errorCodesAreShortAndStable() {
        assertEquals("http_503", Trail.code(ApiFailure(503, "Service Unavailable")))
        assertEquals("http_400:LINK_CODE_INVALID", Trail.code(ApiFailure(400, "bad code", "LINK_CODE_INVALID")))
        assertEquals("http_500", Trail.code(ApiFailure(500, null, "has spaces and a very long text that is not a code at all")))
        assertEquals("timeout", Trail.code(SocketTimeoutException("read timed out")))
        assertEquals("no_host", Trail.code(UnknownHostException("api.example")))
        assertEquals("io", Trail.code(IOException("x")))
        assertEquals("IllegalStateException", Trail.code(IllegalStateException("private message")))
        assertEquals("error", Trail.code(null))
    }

    @Test fun neverCarriesAMessage() {
        Trail.failed(Trail.TODAY_LOAD, 1200, IllegalStateException("user@example.com Pixel of Sam"))
        assertEquals(listOf(Trail.TODAY_LOAD, SessionTrail.FAILED, 1200L, "IllegalStateException"), records.single())
    }

    @Test fun weekOutcome() {
        Trail.week(900, 0, 14); Trail.week(900, 3, 14); Trail.week(900, 14, 14)
        assertEquals(listOf(SessionTrail.OK, SessionTrail.FAILED, SessionTrail.FAILED), records.map { it[1] })
        assertEquals(listOf(null, "days_failed_3", "all_days_failed"), records.map { it[3] })
    }

    @Test fun recordsReachSessionTrailSnapshot() {
        Trail.sink = original
        Trail.failed(Trail.LINK_DEVICE, 2500, ApiFailure(400, null, "LINK_CODE_INVALID"))
        val snap = SessionTrail.snapshot()
        assertEquals(Trail.LINK_DEVICE, snap["last_action"])
        assertEquals(SessionTrail.FAILED, snap["last_outcome"])
        assertEquals("http_400:LINK_CODE_INVALID", snap["last_error_code"])
    }

    /** The trail rides on Yes / No only if the app hands it to Enjoy, and only if the main actions record into it. */
    @Test fun wiredIntoTheAppAndEveryMainAction() {
        val app = File("src/main/java/com/kreativekoala/surfsense/SurfSenseApp.kt").readText()
        assertTrue(app.contains("com.kreativekoala.enjoy.SessionTrail.init(this)"))
        assertTrue(app.contains("com.kreativekoala.enjoy.Enjoy.setContextProvider { com.kreativekoala.enjoy.SessionTrail.snapshot() }"))
        assertTrue(app.indexOf("Enjoy.setContextProvider") > app.indexOf("Enjoy.init("))
        val vm = File("src/main/java/com/kreativekoala/surfsense/viewmodel/MainViewModel.kt").readText()
        for (needle in listOf(
            "Trail.failed(Trail.TODAY_LOAD, waited, firstError)",
            "Trail.ok(Trail.TODAY_LOAD, waited)",
            "\"linked:\" + Trail.code(linkedError)",
            "Trail.failed(Trail.TODAY_LOAD, SystemClock.elapsedRealtime() - startedAt, e)",
            "Trail.week(SystemClock.elapsedRealtime() - startedAt, week.failedDays, WEEK_HISTORY_DAYS)",
            "Trail.failed(Trail.SYNC, waited, \"timeout\")",
            "Trail.ok(Trail.LINK_DEVICE, waited) else Trail.failed(Trail.LINK_DEVICE, waited, result.exceptionOrNull())",
        )) assertTrue(needle, vm.contains(needle))
    }
}
