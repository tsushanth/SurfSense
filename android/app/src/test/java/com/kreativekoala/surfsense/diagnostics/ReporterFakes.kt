package com.kreativekoala.surfsense.diagnostics

import org.json.JSONObject

internal class MapStore : ReportStore {
    val values = mutableMapOf<String, String>()
    override fun read(key: String) = values[key]
    override fun write(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}

internal class FakeTransport(var accept: Boolean = true, var error: Exception? = null) : ReportTransport {
    val bodies = mutableListOf<String>()
    override fun post(body: String, timeoutMs: Int): Boolean {
        synchronized(bodies) { bodies.add(body) }
        error?.let { throw it }
        return accept
    }

    val reports: List<JSONObject> get() = synchronized(bodies) { bodies.map { JSONObject(it) } }
}

internal val TEST_DEVICE = DeviceInfo("Google Pixel 9 Pro", "16", 36)

/** An engine that sends on the calling thread, so tests need no waiting. */
internal fun testEngine(
    transport: FakeTransport,
    store: MapStore = MapStore(),
    now: () -> Long = System::currentTimeMillis
) = ReporterEngine("10.2.2", TEST_DEVICE, store, transport, { it.run() }, now = now)

internal fun JSONObject.ctx(key: String): String? = getJSONObject("context").optString(key).ifEmpty { null }

/**
 * Things a screen-time tracker knows about its user. None of these may ever appear in a report. They are written so that
 * no test method or class name contains them (a stack trace contains those names).
 */
internal val USAGE_DATA = listOf(
    "com.instagram.android",
    "com.whatsapp.w4b",
    "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
    "news.ycombinator.com",
    "Inbox (3) - jane.doe@example.org - Gmail",
    "Sushanth's Pixel 9 Pro",
    "Social Media",
    "7384 seconds",
    "3f9c1d2e-77aa-4c1e-9b0d-5a6b7c8d9e0f",
    "device-key-7f3a9c1d2b8e4f60",
    "usage-tracker-backend.fly.dev"
)
