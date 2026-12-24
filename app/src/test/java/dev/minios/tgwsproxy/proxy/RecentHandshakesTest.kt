package dev.minios.tgwsproxy.proxy

import dev.minios.tgwsproxy.ui.screens.shouldWarnRejectedConnections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentHandshakesTest {
    private var now = 1_000L
    private val recent = RecentHandshakes { now }

    private fun warns(): Boolean = recent.counts().let { (total, bad) -> shouldWarnRejectedConnections(total, bad) }

    @Test fun oldRejectionsStopWarningAfterFiveMinutes() {
        repeat(15) { recent.record(ok = false) }
        repeat(10) { recent.record(ok = true) }
        assertTrue(warns())
        // The old entries were deleted in Telegram: only good handshakes from now on.
        now += RecentHandshakes.WINDOW_MS + 1
        repeat(30) { recent.record(ok = true) }
        assertEquals(30 to 0, recent.counts())
        assertFalse(warns())
    }

    @Test fun onlyTheLastHundredCount() {
        repeat(50) { recent.record(ok = false) }
        repeat(100) { recent.record(ok = true) }
        assertEquals(100 to 0, recent.counts())
    }

    @Test fun aNetworkChangeStartsOver() {
        repeat(30) { recent.record(ok = false) }
        recent.reset()
        assertEquals(0 to 0, recent.counts())
    }
}
