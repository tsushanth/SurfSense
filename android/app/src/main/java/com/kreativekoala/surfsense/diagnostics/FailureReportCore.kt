package com.kreativekoala.surfsense.diagnostics

import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.CancellationException

/*
 * The pure parts of failure reporting (no Android classes, so they run in plain JVM unit tests): when the reporter
 * may start, what is allowed to leave the device, how it is shaped, and how often it may be sent.
 * [FailureReporter] is the thin Android shell around this file.
 */

/** Stable flow names. Reports are counted by [code], so do not change one casually. */
enum class ReportFlow(val code: String) {
    CRASH("uncaught"),
    DEVICE_REGISTER("device.register"),
    USAGE_CATEGORIES("usage.categories"),
    USAGE_SUBMIT("usage.submit"),
    USAGE_SYNC("usage.sync")
}

/** Why a flow failed. An enum so that no free text can be passed as a reason. */
enum class ReportReason {
    EXCEPTION, OUT_OF_MEMORY, HTTP_STATUS, BAD_RESPONSE, PARSE_FAILED, NO_KEY_ISSUED, RETRIES_EXHAUSTED;

    val code: String get() = name.lowercase(Locale.ROOT)
}

/** Whether the reporter may start at all. When this is false there is no crash handler, no storage and no network. */
object ReportGate {
    fun allows(ingestKey: String, debugBuild: Boolean, testEnvironment: () -> Boolean): Boolean =
        ingestKey.isNotBlank() && !debugBuild && !testEnvironment()
}

/**
 * Privacy contract, enforced here and covered by FailureSanitizerTest. SurfSense is a screen-time tracker, so nothing
 * about what the person uses may ever leave through this path: no package names, app names, websites, window titles,
 * URLs, categories, durations, device name, device id or API key.
 *
 * Exception messages are where such things end up (a SecurityException names a package, a parse error quotes JSON, a
 * network error names a host), and free text cannot be recognised reliably by pattern. So a message is never
 * forwarded as written: only the fixed technical messages listed in [SAFE_MESSAGES] and POSIX error codes survive.
 * What identifies a failure is the exception class and the code locations (class, method, file, line), which are
 * properties of the app's own code and never of the user's data.
 */
object FailureSanitizer {

    const val MAX_STACK = 5800
    private const val MAX_FRAMES = 18
    private const val MAX_CAUSES = 4

    /** Whole-message patterns. The replacement is used when the original has a variable part; null keeps the match. */
    private val SAFE_MESSAGES: List<Pair<Regex, String?>> = listOf(
        // ApiFailure: "HTTP <status>" and nothing else (the server's own text is never part of the message)
        Regex("HTTP [1-5]\\d{2}") to null,
        Regex("Failed to allocate a \\d+ byte allocation.*") to "Failed to allocate memory"
    )

    private val ERRNO = Regex(
        "\\b(?:ENOSPC|EACCES|ENOENT|EIO|EPERM|EROFS|ENOMEM|EBUSY|EAGAIN|EMFILE|ENFILE|EEXIST|EISDIR|ENOTDIR|EDQUOT|" +
            "EFBIG|EPIPE|EINVAL|EBADF|ENODEV|ENXIO)\\b"
    )
    private val NON_ASCII = Regex("[^\\x20-\\x7E]")
    private val SPACES = Regex("\\s+")

    /** Class, method and file names in a stack frame: identifier characters only. Anything else is replaced. */
    private val CODE_NAME = Regex("[A-Za-z0-9_.$<>\\-]{1,200}")
    private val FILE_NAME = Regex("[A-Za-z0-9_.\\-]{1,100}")
    private val STATUS = Regex("[1-5]\\d{2}")

    /** Context keys the app may attach, each with the values it may have. Anything else is dropped. */
    private fun allowed(key: String, value: String): Boolean = when (key) {
        "thread" -> value == "main" || value == "background"
        "status" -> STATUS.matches(value)
        else -> false
    }

    /** The part of an exception message that is safe to send, or "" when none of it is. */
    fun safeDetail(raw: String?): String {
        val message = raw?.trim().orEmpty()
        if (message.isEmpty()) return ""
        for ((pattern, replacement) in SAFE_MESSAGES) {
            if (pattern.matches(message)) return replacement ?: message
        }
        val codes = LinkedHashSet<String>()
        ERRNO.findAll(message).forEach { codes.add(it.value) }
        if (message.contains("No space left on device", ignoreCase = true)) codes.add("ENOSPC")
        return codes.joinToString(" ")
    }

    private fun className(t: Throwable): String {
        val name = t.javaClass.name
        return if (CODE_NAME.matches(name)) name else "?"
    }

    /** "ClassName" or "ClassName: safe detail", or "" when there is no throwable. */
    fun describe(t: Throwable?): String {
        if (t == null) return ""
        val simple = t.javaClass.simpleName
        val name = if (simple.isNotEmpty() && CODE_NAME.matches(simple)) simple else className(t)
        val detail = safeDetail(t.message)
        return if (detail.isEmpty()) name else "$name: $detail"
    }

    /** Class names and code locations only, for the throwable and its causes. No messages. */
    fun stack(t: Throwable?): String {
        val sb = StringBuilder()
        var current = t
        var depth = 0
        val seen = HashSet<Throwable>()
        while (current != null && depth < MAX_CAUSES && seen.add(current)) {
            if (depth > 0) sb.append("Caused by: ")
            sb.append(className(current)).append('\n')
            for (frame in current.stackTrace.take(MAX_FRAMES)) {
                val cls = frame.className.takeIf { CODE_NAME.matches(it) } ?: "?"
                val method = frame.methodName.takeIf { CODE_NAME.matches(it) } ?: "?"
                val file = frame.fileName?.takeIf { FILE_NAME.matches(it) } ?: "Unknown"
                sb.append("\tat ").append(cls).append('.').append(method)
                    .append('(').append(file).append(':').append(frame.lineNumber).append(")\n")
            }
            current = current.cause
            depth++
        }
        return sb.toString().take(MAX_STACK)
    }

    fun context(raw: Map<String, String>): Map<String, String> = raw.filter { (key, value) -> allowed(key, value) }

    /** Device strings from the OS: ASCII, short, no control characters. Only ever the maker and model, never the device name. */
    fun device(raw: String?): String = NON_ASCII.replace(raw.orEmpty(), "?").replace(SPACES, " ").trim().take(60)
}

/** Which throwables are expected events rather than defects. */
object FailureClassifier {
    private fun chain(t: Throwable?): Sequence<Throwable> = generateSequence(t) { it.cause }.take(8)

    /** Coroutine or worker cancellation is control flow, never a failure. */
    fun isCancellation(t: Throwable?): Boolean = chain(t).any { it is CancellationException }

    /**
     * The phone is offline or the connection dropped. A bad server certificate is not counted here: that points at the
     * server (or a network that intercepts it) and is worth knowing about.
     */
    fun isOffline(t: Throwable?): Boolean {
        val causes = chain(t).toList()
        if (causes.any { it is java.security.cert.CertificateException || it is javax.net.ssl.SSLPeerUnverifiedException }) return false
        return causes.any {
            it is java.net.UnknownHostException || it is java.net.SocketException ||
                it is java.net.SocketTimeoutException || it is javax.net.ssl.SSLException ||
                (it is java.net.ProtocolException && it.message.orEmpty().contains("unexpected end of stream", ignoreCase = true))
        }
    }

    /** HTTP statuses worth a report: server errors and rejected requests, not rate limiting. */
    fun isReportableStatus(status: Int): Boolean = status in 400..599 && status != 429
}

data class DeviceInfo(val device: String, val androidRelease: String, val sdk: Int)

/** Builds the JSON body of one report. Every field passes through [FailureSanitizer]. */
object ReportPayload {
    fun failureMessage(t: Throwable?, reason: ReportReason?): String = listOf(
        reason?.code.orEmpty(),
        FailureSanitizer.describe(t)
    ).filter { it.isNotEmpty() }.joinToString(" | ").ifEmpty { "failure" }

    fun build(
        kind: String,
        version: String,
        flow: ReportFlow,
        t: Throwable?,
        reason: ReportReason?,
        context: Map<String, String>,
        device: DeviceInfo
    ): String {
        val ctx = JSONObject()
        FailureSanitizer.context(context).forEach { (k, v) -> ctx.put(k, v) }
        ctx.put("device", FailureSanitizer.device(device.device))
        ctx.put("android", FailureSanitizer.device(device.androidRelease))
        ctx.put("sdk", device.sdk.toString())
        return JSONObject()
            .put("kind", kind)
            .put("platform", "android")
            .put("version", FailureSanitizer.device(version).ifEmpty { "unknown" })
            .put("flow", flow.code)
            .put("message", failureMessage(t, reason))
            .put("stack", FailureSanitizer.stack(t))
            .put("context", ctx)
            .toString()
    }
}

/**
 * Client-side throttle so a failure loop (or a crash loop) cannot hammer the network or the battery. The history is
 * saved through [save], so the limits hold across app restarts:
 *  - the same flow and message at most once an hour,
 *  - one flow at most [perFlowPerHour] times an hour,
 *  - everything together at most [perMinute] a minute and [perDay] a day (crashes are exempt from the daily cap).
 */
class ReportLimiter(
    private val load: () -> String?,
    private val save: (String) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    private val perFlowPerHour: Int = 3,
    private val perMinute: Int = 10,
    private val perDay: Int = 30
) {
    private data class Sent(val at: Long, val flow: String, val fingerprint: Int)

    @Synchronized
    fun allow(flow: String, message: String, crash: Boolean = false): Boolean {
        val t = now()
        // Entries from the future (the clock was moved back) are dropped so they cannot block reporting for long.
        val history = parse(load()).filter { t - it.at < DAY_MS && it.at - t < MINUTE_MS }
        val fingerprint = (flow + "|" + message.replace(DIGITS, "#")).hashCode()
        val lastHour = history.filter { t - it.at < HOUR_MS }
        if (lastHour.any { it.fingerprint == fingerprint }) return false
        if (lastHour.count { it.flow == flow } >= perFlowPerHour) return false
        if (lastHour.count { t - it.at < MINUTE_MS } >= perMinute) return false
        if (!crash && history.size >= perDay) return false
        save((history + Sent(t, flow, fingerprint)).joinToString("\n") { "${it.at},${it.flow},${it.fingerprint}" })
        return true
    }

    private fun parse(raw: String?): List<Sent> = raw.orEmpty().split('\n').mapNotNull { line ->
        val parts = line.split(',')
        if (parts.size != 3) return@mapNotNull null
        Sent(parts[0].toLongOrNull() ?: return@mapNotNull null, parts[1], parts[2].toIntOrNull() ?: return@mapNotNull null)
    }

    private companion object {
        const val MINUTE_MS = 60_000L
        const val HOUR_MS = 60 * MINUTE_MS
        const val DAY_MS = 24 * HOUR_MS
        val DIGITS = Regex("\\d+")
    }
}
