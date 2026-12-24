package dev.minios.tgwsproxy.proxy

/**
 * The last [LIMIT] MTProto handshakes within [WINDOW_MS] on the current network, for the warning
 * about old proxy entries in Telegram. Counting since the proxy started kept the warning on
 * screen long after the old entries were deleted; after crim50n v2.1.5.
 */
internal class RecentHandshakes(private val clock: () -> Long = { System.nanoTime() / 1_000_000L }) {
    private val times = ArrayDeque<Long>()
    private val rejected = ArrayDeque<Boolean>()

    @Synchronized
    fun record(ok: Boolean) {
        times.addLast(clock())
        rejected.addLast(!ok)
        while (times.size > LIMIT) drop()
    }

    /** (handshakes, rejected) within the window. */
    @Synchronized
    fun counts(): Pair<Int, Int> {
        val now = clock()
        while (times.isNotEmpty() && now - times.first() > WINDOW_MS) drop()
        return times.size to rejected.count { it }
    }

    @Synchronized
    fun reset() {
        times.clear()
        rejected.clear()
    }

    private fun drop() {
        times.removeFirst()
        rejected.removeFirst()
    }

    companion object {
        const val LIMIT = 100
        const val WINDOW_MS = 5 * 60_000L
    }
}
