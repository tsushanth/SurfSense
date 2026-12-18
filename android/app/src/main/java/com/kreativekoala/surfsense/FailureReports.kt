package com.kreativekoala.surfsense

import com.kreativekoala.surfsense.net.ApiFailure
import java.io.IOException
import java.util.concurrent.CancellationException

/**
 * Handled failures of SurfSense's main flows, sent through [FailureReporter] with no user content.
 *
 * Only code facts leave the phone: the fixed flow name, the exception class names and the first SurfSense stack frame
 * (class.method:line). Never the exception message or stack text, which can carry device names, server text or file names.
 * Not reported: cancellation, no network ([IOException] anywhere in the cause chain of a network flow) and backend answers ([ApiFailure],
 * [retrofit2.HttpException]): 5xx are reported by [FailureReporterInterceptor], 4xx by the backend itself.
 */
object FailureReports {
    private const val APP_PACKAGE = "com.kreativekoala.surfsense"
    private const val MAX_CAUSES = 4
    private val STATIC_SEGMENT = Regex("^[a-z]+(-[a-z]+)*$")

    /** [network] false for a flow with no network call (writing a file), where an [IOException] is a real failure. */
    fun report(flow: String, t: Throwable, network: Boolean = true) {
        if (!shouldReport(t, network)) return
        FailureReporter.failure(flow, message = message(flow, t), context = context(t))
    }

    fun shouldReport(t: Throwable, network: Boolean = true): Boolean = causes(t).none {
        it is CancellationException || (network && it is IOException) || it is ApiFailure || it is retrofit2.HttpException
    }

    /**
     * A request path for a report: every segment that is not a plain lowercase endpoint word (letters and hyphens) becomes ":id",
     * so ids such as the device id in client/{id} are never sent.
     */
    fun redactedPath(segments: List<String>): String =
        "/" + segments.joinToString("/") { if (it.isEmpty() || STATIC_SEGMENT.matches(it)) it else ":id" }

    fun message(flow: String, t: Throwable): String = "$flow failed: ${t.javaClass.simpleName}"

    fun context(t: Throwable): Map<String, String> {
        val out = linkedMapOf("causes" to causes(t).take(MAX_CAUSES).joinToString(" < ") { it.javaClass.name })
        firstAppFrame(t)?.let { out["at"] = it }
        return out
    }

    /** The innermost-cause-first search for the first frame in SurfSense code, as "Class.method:line". */
    fun firstAppFrame(t: Throwable): String? {
        for (c in causes(t).reversed()) {
            val frame = c.stackTrace.firstOrNull { it.className.startsWith(APP_PACKAGE) } ?: continue
            return "${frame.className.removePrefix("$APP_PACKAGE.")}.${frame.methodName}:${frame.lineNumber}"
        }
        return null
    }

    private fun causes(t: Throwable): List<Throwable> {
        val seen = mutableListOf<Throwable>()
        var c: Throwable? = t
        while (c != null && seen.none { it === c } && seen.size < 16) {
            seen += c
            c = c.cause
        }
        return seen
    }
}
