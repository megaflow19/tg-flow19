package dev.minios.tgwsproxy.proxy

/**
 * A short pause for new upstream attempts after the phone had no route at all on the current
 * network (EHOSTUNREACH/ENETUNREACH, see [CfEdgeRouter.isLocalNetworkFailure]).
 *
 * Seen 2026-11-24 and 2026-11-25: a fading home Wi-Fi lost its route for a minute or two while the
 * phone stayed on it, and Telegram retried several times a second; every retry dialed and failed
 * the same way (~400 attempts a minute). During the pause new attempts fail at once without
 * dialing. A network change (new epoch) ends the pause, and so does a working connection.
 */
internal class NoRoutePause(
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val pauseMs: Long = PAUSE_MS,
) {
    private var epoch = NO_EPOCH
    private var until = 0L
    private var skipped = 0
    private var reportedAt = 0L
    private var reported = false

    /** An attempt on [epoch] found no route: pause new attempts on it. */
    @Synchronized
    fun noRoute(epoch: Long) {
        this.epoch = epoch
        until = clock() + pauseMs
    }

    /** A connection worked: the route is back. */
    @Synchronized
    fun worked() {
        until = 0L
    }

    /** True when a new attempt on [epoch] should fail at once (counted for [takeReport]). */
    @Synchronized
    fun shouldSkip(epoch: Long): Boolean {
        if (epoch != this.epoch || clock() >= until) return false
        skipped++
        return true
    }

    /** Attempts skipped since the last report, at most once per [REPORT_INTERVAL_MS]; else null. */
    @Synchronized
    fun takeReport(): Int? {
        val now = clock()
        if (skipped == 0 || (reported && now - reportedAt < REPORT_INTERVAL_MS)) return null
        reported = true
        reportedAt = now
        return skipped.also { skipped = 0 }
    }

    @Synchronized
    fun reset() {
        epoch = NO_EPOCH
        until = 0L
        skipped = 0
        reported = false
    }

    companion object {
        const val PAUSE_MS = 2_000L
        const val REPORT_INTERVAL_MS = 10_000L
        private const val NO_EPOCH = Long.MIN_VALUE
    }
}

/** Thrown instead of dialing while [NoRoutePause] is active: the phone had no route a moment ago. */
class NoRouteException : Exception("No route on this network a moment ago; not dialing")
