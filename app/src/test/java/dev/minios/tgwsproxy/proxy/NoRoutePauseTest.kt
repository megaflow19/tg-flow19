package dev.minios.tgwsproxy.proxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoRoutePauseTest {
    private var now = 1_000L
    private val pause = NoRoutePause({ now })

    @Test fun attemptsRightAfterNoRouteAreSkippedForAMoment() {
        assertFalse(pause.shouldSkip(epoch = 5))
        pause.noRoute(epoch = 5)
        assertTrue(pause.shouldSkip(epoch = 5))
        now += NoRoutePause.PAUSE_MS - 1
        assertTrue(pause.shouldSkip(epoch = 5))
        now += 1
        assertFalse("the pause is short: the next attempt dials again", pause.shouldSkip(epoch = 5))
    }

    @Test fun anotherNetworkOrAWorkingConnectionEndsThePause() {
        pause.noRoute(epoch = 5)
        assertFalse(pause.shouldSkip(epoch = 6))
        assertTrue(pause.shouldSkip(epoch = 5))
        pause.worked()
        assertFalse(pause.shouldSkip(epoch = 5))
        pause.noRoute(epoch = 5)
        pause.reset()
        assertFalse(pause.shouldSkip(epoch = 5))
    }

    @Test fun skippedAttemptsAreReportedAtMostEveryTenSeconds() {
        assertNull(pause.takeReport())
        pause.noRoute(epoch = 1)
        repeat(3) { pause.shouldSkip(epoch = 1) }
        assertEquals(3, pause.takeReport())
        pause.shouldSkip(epoch = 1)
        assertNull(pause.takeReport())
        now += NoRoutePause.REPORT_INTERVAL_MS
        pause.noRoute(epoch = 1)
        pause.shouldSkip(epoch = 1)
        assertEquals(2, pause.takeReport())
    }
}
