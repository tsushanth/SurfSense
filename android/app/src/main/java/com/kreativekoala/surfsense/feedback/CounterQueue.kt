package com.kreativekoala.surfsense.feedback

/**
 * Daily counters that could not be sent (offline, timeout, 5xx), kept until the next try. Pure logic, unit tested; the
 * Android side is [CounterOutbox].
 *
 * Each item is only the counter's trigger (already robot-tagged) and its event wire name: no install id, no day, no text.
 * The queue holds at most [cap] items; when full, the oldest is dropped. The server counts an item on the day it arrives.
 */
class CounterQueue(private val store: Store, private val cap: Int = CAP) {
    interface Store {
        fun read(): String?
        fun write(value: String)
    }

    enum class Outcome { SENT, RETRY, DROP }

    data class Item(val trigger: String, val event: String)

    @Synchronized
    fun add(item: Item) {
        if (!valid(item)) return
        save((load() + item).takeLast(cap))
    }

    @Synchronized
    fun items(): List<Item> = load()

    /**
     * Tries the queued items oldest first. SENT and DROP remove an item; the first RETRY (or a throw) stops the pass and
     * keeps that item and everything after it. Returns how many were sent.
     */
    @Synchronized
    fun flush(send: (Item) -> Outcome): Int {
        val items = load()
        var done = 0
        var sent = 0
        while (done < items.size) {
            val outcome = try { send(items[done]) } catch (_: Throwable) { Outcome.RETRY }
            if (outcome == Outcome.RETRY) break
            if (outcome == Outcome.SENT) sent++
            done++
        }
        if (done > 0) save(items.drop(done))
        return sent
    }

    private fun valid(item: Item): Boolean =
        item.trigger.isNotBlank() && item.event.isNotBlank() && item.trigger.length <= MAX_LEN && item.event.length <= MAX_LEN &&
            listOf(item.trigger, item.event).none { s -> s.any { it == '\t' || it == '\n' || it == '\r' } }

    private fun load(): List<Item> =
        (store.read() ?: "").lineSequence()
            .mapNotNull { line -> line.split('\t').takeIf { it.size == 2 }?.let { Item(it[0], it[1]) } }
            .filter(::valid)
            .toList()
            .takeLast(cap)

    private fun save(items: List<Item>) = store.write(items.joinToString("\n") { "${it.trigger}\t${it.event}" })

    companion object {
        const val CAP = 50
        private const val MAX_LEN = 100
    }
}
