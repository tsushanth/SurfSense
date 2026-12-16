package com.kreativekoala.surfsense.usage

/** Counts phone unlocks from raw usage event types, kept free of Android types so it can be unit tested. */
object Unlocks {
    /** Same value as UsageEvents.Event.KEYGUARD_HIDDEN (API 28+): the lock screen was dismissed. */
    const val KEYGUARD_HIDDEN = 18

    /** Number of keyguard-hidden events in [startMs, endMs]; [events] are (eventType, timestampMs) pairs. */
    fun count(events: List<Pair<Int, Long>>, startMs: Long, endMs: Long): Int =
        events.count { (type, ts) -> type == KEYGUARD_HIDDEN && ts in startMs..endMs }
}
