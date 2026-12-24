package dev.minios.tgwsproxy.proxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectRouteMemoryTest {
    private var now = 1_000L
    private val net = "cellular:2"

    private class MemoryStore(var value: String? = null) : CfTransportSelector.Store {
        override fun load() = value
        override fun save(value: String) { this.value = value }
    }

    private fun timeOut(memory: DirectRouteMemory, times: Int = DirectRouteMemory.TIMEOUTS, key: String = net) =
        repeat(times) { now += 1_000; memory.timedOut(key) }

    @Test fun repeatedTimeoutsMoveDirectBehindCloudflareOnThatNetworkOnly() {
        val memory = DirectRouteMemory({ now })
        timeOut(memory, DirectRouteMemory.TIMEOUTS - 1)
        assertFalse(memory.isBlocked(net))
        timeOut(memory, 1)
        assertTrue(memory.isBlocked(net))
        assertFalse(memory.isBlocked("wifi:home"))
        now += DirectRouteMemory.FIRST_BLOCK_MS
        assertFalse("the block ends: live connections try direct again", memory.isBlocked(net))
    }

    @Test fun timeoutsFarApartDoNotBlock() {
        val memory = DirectRouteMemory({ now })
        timeOut(memory, 2)
        now += DirectRouteMemory.WINDOW_MS + 1
        timeOut(memory, 1)
        assertFalse(memory.isBlocked(net))
    }

    @Test fun eachNewBlockLastsLongerUpToADayAndWorkingDirectClearsTheHistory() {
        val memory = DirectRouteMemory({ now })
        for (expected in listOf(30L, 60L, 120L, 240L, 480L, 960L, 1440L, 1440L)) {
            timeOut(memory)
            val blockedAt = now
            assertTrue(memory.isBlocked(net))
            now = blockedAt + expected * 60_000L - 1
            assertTrue(memory.isBlocked(net))
            now += 1
            assertFalse(memory.isBlocked(net))
        }
        memory.worked(net)
        timeOut(memory)
        now += DirectRouteMemory.FIRST_BLOCK_MS
        assertFalse("history cleared: back to 30 minutes", memory.isBlocked(net))
    }

    @Test fun blocksSurviveRestartForStableKeysOnly() {
        val store = MemoryStore()
        val first = DirectRouteMemory({ now }, store)
        timeOut(first)
        timeOut(first, key = CfTransportSelector.TRANSIENT_KEY_PREFIX + "7")
        val restarted = DirectRouteMemory({ now }, store)
        assertTrue(restarted.isBlocked(net))
        assertFalse(restarted.isBlocked(CfTransportSelector.TRANSIENT_KEY_PREFIX + "7"))
    }

    @Test fun rekeyCopiesWhatThePartialKeyLearned() {
        val memory = DirectRouteMemory({ now })
        timeOut(memory, key = "wifi:partial")
        memory.rekey("wifi:partial", "wifi:full")
        assertTrue(memory.isBlocked("wifi:full"))
        assertEquals(30L * 60_000L, DirectRouteMemory.blockDuration(1))
    }
}
