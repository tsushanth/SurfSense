package com.kreativekoala.surfsense.feedback

import com.kreativekoala.surfsense.feedback.CounterQueue.Item
import com.kreativekoala.surfsense.feedback.CounterQueue.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CounterQueueTest {
    private class MemStore : CounterQueue.Store {
        var value: String? = null
        override fun read(): String? = value
        override fun write(value: String) { this.value = value }
    }

    private val failed = Item("feat_week_failed", "shown")
    private val viewed = Item("feat_week_viewed", "shown")

    @Test fun offlineCounterIsKeptAndSentOnTheNextFlush() {
        val store = MemStore()
        val q = CounterQueue(store)
        q.add(failed)
        q.add(viewed)

        // Still offline: nothing is lost and the order is kept.
        assertEquals(0, q.flush { Outcome.RETRY })
        assertEquals(listOf(failed, viewed), q.items())

        // Network back (next app open or network callback): both go out, oldest first, and the queue empties.
        val sent = ArrayList<Item>()
        assertEquals(2, q.flush { sent += it; Outcome.SENT })
        assertEquals(listOf(failed, viewed), sent)
        assertTrue(q.items().isEmpty())
    }

    @Test fun survivesARestartThroughTheStore() {
        val store = MemStore()
        CounterQueue(store).add(failed)
        assertEquals(listOf(failed), CounterQueue(store).items())
    }

    @Test fun stopsAtTheFirstRetryAndKeepsTheRest() {
        val q = CounterQueue(MemStore())
        q.add(failed); q.add(viewed); q.add(Item("rating_ask", "shown"))
        var calls = 0
        val sent = q.flush { calls++; if (calls == 2) Outcome.RETRY else Outcome.SENT }
        assertEquals(1, sent)
        assertEquals(listOf(viewed, Item("rating_ask", "shown")), q.items())
    }

    @Test fun droppedItemsLeaveTheQueueAndAThrowCountsAsRetry() {
        val q = CounterQueue(MemStore())
        q.add(failed); q.add(viewed)
        assertEquals(0, q.flush { if (it == failed) Outcome.DROP else throw IllegalStateException("offline") })
        assertEquals(listOf(viewed), q.items())
    }

    @Test fun capDropsTheOldest() {
        val q = CounterQueue(MemStore(), cap = 3)
        (1..5).forEach { q.add(Item("c$it", "shown")) }
        assertEquals(listOf("c3", "c4", "c5"), q.items().map { it.trigger })
    }

    @Test fun defaultCapIsFifty() {
        val q = CounterQueue(MemStore())
        repeat(80) { q.add(Item("c$it", "shown")) }
        assertEquals(CounterQueue.CAP, q.items().size)
        assertEquals(50, CounterQueue.CAP)
    }

    @Test fun storesOnlyTriggerAndEvent() {
        val store = MemStore()
        val q = CounterQueue(store)
        q.add(Item("feat_week_failed.robot", "shown"))
        assertEquals("feat_week_failed.robot\tshown", store.value)
    }

    @Test fun rejectsBlankOversizedOrMultilineItemsAndIgnoresCorruptLines() {
        val store = MemStore()
        val q = CounterQueue(store)
        q.add(Item("", "shown"))
        q.add(Item("a\nb", "shown"))
        q.add(Item("x".repeat(101), "shown"))
        assertTrue(q.items().isEmpty())
        store.value = "garbage line\nfeat_week_failed\tshown\n\ttoo\tmany"
        assertEquals(listOf(failed), q.items())
        assertFalse(q.items().any { it.trigger.isBlank() })
    }
}
