package com.kreativekoala.surfsense.feedback

import com.kreativekoala.enjoy.SessionTrail
import com.kreativekoala.surfsense.net.ApiFailure
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * SurfSense's glue for RatingKit-Android's [SessionTrail]: what the person just did rides on an "Enjoying SurfSense?" Yes / No
 * (via `Enjoy.setContextProvider` in SurfSenseApp). Without it a plain No arrives with placement only and says nothing about
 * what went wrong (fix harness h-db7886b2b1).
 *
 * Action ids, outcomes, short codes and timings only: never an app name, a device name, a linking code, typed text or an
 * exception message. Memory only, like [SessionTrail.record]: no disk, no network.
 */
object Trail {
    /** Today's usage (this device plus linked devices) loaded from the server. */
    const val TODAY_LOAD = "today_load"
    /** This week vs last week (14 days of history). */
    const val WEEK_LOAD = "week_load"
    /** "Sync now" (or the sync after usage access was granted / a category change). */
    const val SYNC = "sync"
    /** Entering another device's pairing code. */
    const val LINK_DEVICE = "link_device"

    private val CODE_OK = Regex("^[A-Za-z0-9_.:-]{1,40}$")
    private val CODE_CHARS = Regex("[^A-Za-z0-9_.:-]")

    /** Where records go. Tests swap it; the app always uses [SessionTrail.record]. */
    @Volatile internal var sink: (action: String, outcome: String, durationMs: Long, code: String?) -> Unit =
        { a, o, d, c -> SessionTrail.record(a, o, d, c) }

    /** A short, stable code for [t]: `http_503`, `http_400:LINK_CODE_INVALID`, `timeout`, `no_host`, `connect`, `ssl`, `io`, or the class name. */
    fun code(t: Throwable?): String {
        if (t == null) return "error"
        val raw = when (t) {
            is ApiFailure -> t.serverCode?.takeIf { CODE_OK.matches(it) }?.let { "http_${t.code}:$it" } ?: "http_${t.code}"
            is SocketTimeoutException -> "timeout"
            is UnknownHostException -> "no_host"
            is ConnectException -> "connect"
            is SSLException -> "ssl"
            is IOException -> "io"
            else -> t.javaClass.simpleName.ifEmpty { "error" }
        }
        return sanitize(raw)
    }

    internal fun sanitize(raw: String): String = raw.replace(CODE_CHARS, "_").take(40).ifEmpty { "error" }

    fun ok(action: String, durationMs: Long) = record(action, SessionTrail.OK, durationMs, null)

    fun failed(action: String, durationMs: Long, code: String) = record(action, SessionTrail.FAILED, durationMs, sanitize(code))

    fun failed(action: String, durationMs: Long, error: Throwable?) = failed(action, durationMs, code(error))

    fun cancelled(action: String, durationMs: Long) = record(action, SessionTrail.CANCELLED, durationMs, null)

    /**
     * Week: ok when every day loaded, `days_failed_N` when some did (the screen then shows a partial week), `all_days_failed`
     * when none did.
     */
    fun week(durationMs: Long, failedDays: Int, totalDays: Int) = when {
        failedDays <= 0 -> ok(WEEK_LOAD, durationMs)
        failedDays >= totalDays -> failed(WEEK_LOAD, durationMs, "all_days_failed")
        else -> failed(WEEK_LOAD, durationMs, "days_failed_$failedDays")
    }

    private fun record(action: String, outcome: String, durationMs: Long, code: String?) {
        try { sink(action, outcome, durationMs.coerceAtLeast(0L), code) } catch (_: Throwable) {}
    }
}
