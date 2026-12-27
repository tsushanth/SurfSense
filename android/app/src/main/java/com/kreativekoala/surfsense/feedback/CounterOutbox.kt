package com.kreativekoala.surfsense.feedback

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import com.kreativekoala.surfsense.BuildConfig
import com.kreativekoala.usersignal.CounterEvent
import com.kreativekoala.usersignal.FormFamily
import com.kreativekoala.usersignal.LifecycleEvent
import com.kreativekoala.usersignal.Payload
import com.kreativekoala.usersignal.TransportResult
import com.kreativekoala.usersignal.Transports
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors

/**
 * Sends the id-free daily counters ([RatingCounters], [FeatureCounters]) and keeps the ones that fail for a network reason
 * in a [CounterQueue] (SharedPreferences "counter_outbox", at most [CounterQueue.CAP] items, trigger and event only). The
 * queue is retried when the app starts, when a network comes back or the app's network is unblocked, and after any counter goes through. Debug builds,
 * Android below 8 and builds without the key send nothing and queue nothing.
 */
object CounterOutbox {
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "counter-outbox").apply { isDaemon = true } }
    @Volatile private var queue: CounterQueue? = null

    /** Call once from Application.onCreate, before [RatingCounters.init] and [FeatureCounters.init]. Never throws. */
    fun init(context: Context) {
        try {
            if (BuildConfig.DEBUG || Build.VERSION.SDK_INT < 26 || BuildConfig.EXIT_FEEDBACK_KEY.isBlank()) return
            val app = context.applicationContext
            val prefs = app.getSharedPreferences("counter_outbox", Context.MODE_PRIVATE)
            queue = CounterQueue(object : CounterQueue.Store {
                override fun read(): String? = prefs.getString("items", null)
                override fun write(value: String) { prefs.edit().putString("items", value).apply() }
            })
            flushAsync()
            val cm = app.getSystemService(ConnectivityManager::class.java)
            cm?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = flushAsync()
                // Android 10+: the app's own network was blocked (Data Saver, background or per-app restriction) and is free again.
                override fun onBlockedStatusChanged(network: Network, blocked: Boolean) { if (!blocked) flushAsync() }
            })
        } catch (_: Throwable) {
        }
    }

    /**
     * Sends one counter now, on the caller's (background) thread. When it cannot be sent for a network reason it is queued;
     * when it goes through, the queue is retried. Never throws.
     */
    fun sendOrQueue(trigger: String, event: LifecycleEvent) {
        val q = queue ?: return
        try {
            when (deliver(trigger, event.wire)) {
                CounterQueue.Outcome.RETRY -> q.add(CounterQueue.Item(trigger, event.wire))
                CounterQueue.Outcome.SENT -> if (q.items().isNotEmpty()) flushAsync()
                CounterQueue.Outcome.DROP -> Unit
            }
        } catch (_: Throwable) {
        }
    }

    private fun flushAsync() {
        val q = queue ?: return
        try { io.execute { try { q.flush { deliver(it.trigger, it.event) } } catch (_: Throwable) {} } } catch (_: Throwable) {}
    }

    private fun deliver(trigger: String, eventWire: String): CounterQueue.Outcome {
        val event = LifecycleEvent.values().firstOrNull { it.wire == eventWire } ?: return CounterQueue.Outcome.DROP
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
        val payload = Payload.CounterPayload(CounterEvent(ExitFeedback.APP_ID, day, FormFamily.PULSE, trigger, event))
        return when (Transports.create(ExitFeedback.BASE_URL, BuildConfig.EXIT_FEEDBACK_KEY).send(payload)) {
            is TransportResult.Success -> CounterQueue.Outcome.SENT
            is TransportResult.Retry -> CounterQueue.Outcome.RETRY
            else -> CounterQueue.Outcome.DROP
        }
    }
}
