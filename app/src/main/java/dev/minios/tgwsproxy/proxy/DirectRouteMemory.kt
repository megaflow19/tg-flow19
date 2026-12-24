package dev.minios.tgwsproxy.proxy

import dev.minios.tgwsproxy.diagnostics.DiagnosticLogger
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * Remembers, per network ([ConnectivitySnapshot.transportKey]), that direct connections to
 * Telegram time out there, so new connections go to Cloudflare first instead of waiting.
 *
 * Seen 2026-11-25 on a mobile network: after every switch to it, Telegram's connections spent
 * ~17 s on direct WebSocket attempts (10 s each) before Cloudflare; the memory of failed direct
 * addresses was cleared with every network change. Idea after Alexingin v1.3.3 ("dead direct
 * path" per network), built on this app's stable network keys and saved like the CF steps.
 *
 * [TIMEOUTS] timeouts within [WINDOW_MS] block the direct route first on that network for
 * [blockDuration] (30 min, doubling with each new block up to a day). A blocked route is only
 * moved behind Cloudflare: when Cloudflare fails, direct is still tried. Once the block ends,
 * live connections try direct again; a direct session that carries real data clears the count.
 */
internal class DirectRouteMemory(
    private val clock: () -> Long = System::currentTimeMillis,
    private var store: CfTransportSelector.Store? = null,
) {
    @Serializable
    private data class Saved(val key: String, val blocks: Int, val blockedUntil: Long)

    private class NetState {
        var blocks = 0
        var blockedUntil = 0L
        val timeouts = ArrayDeque<Long>()
    }

    private val lock = Any()
    private val states = LinkedHashMap<String?, NetState>()

    init {
        store?.let { load(it) }
    }

    fun attachStore(store: CfTransportSelector.Store) = synchronized(lock) {
        if (this.store != null) return
        this.store = store
        load(store)
    }

    fun isBlocked(networkKey: String?): Boolean = synchronized(lock) {
        (states[networkKey]?.blockedUntil ?: 0L) > clock()
    }

    /** A direct connection attempt timed out on this network (with internet confirmed). */
    fun timedOut(networkKey: String?) = synchronized(lock) {
        val state = state(networkKey)
        val now = clock()
        if (state.blockedUntil > now) return
        while (state.timeouts.isNotEmpty() && now - state.timeouts.first() > WINDOW_MS) state.timeouts.removeFirst()
        state.timeouts.addLast(now)
        if (state.timeouts.size < TIMEOUTS) return
        state.timeouts.clear()
        state.blocks = (state.blocks + 1).coerceAtMost(MAX_BLOCKS)
        val duration = blockDuration(state.blocks)
        state.blockedUntil = now + duration
        persist()
        DiagnosticLogger.event("direct_route_blocked", "blocks" to state.blocks, "forMin" to duration / 60_000L)
    }

    /** A direct session carried real data here: the route works, forget the history. */
    fun worked(networkKey: String?) = synchronized(lock) {
        val state = states[networkKey] ?: return
        state.timeouts.clear()
        if (state.blockedUntil <= clock() && state.blocks > 0) {
            state.blocks = 0
            persist()
        }
    }

    fun rekey(from: String?, to: String) = synchronized(lock) {
        if (from == to || to in states) return
        val partial = states[from] ?: return
        state(to).apply {
            blocks = partial.blocks
            blockedUntil = partial.blockedUntil
            timeouts.addAll(partial.timeouts)
        }
        persist()
    }

    fun reset() = synchronized(lock) {
        states.clear()
        persist()
    }

    private fun state(networkKey: String?): NetState = states.getOrPut(networkKey) {
        if (states.size >= MAX_NETWORKS) states.remove(states.keys.first())
        NetState()
    }

    private fun load(store: CfTransportSelector.Store) {
        val saved = try {
            store.load()?.let { json.decodeFromString<List<Saved>>(it) }
        } catch (_: Exception) {
            null
        } ?: return
        for (entry in saved) {
            if (entry.key in states) continue
            state(entry.key).apply {
                blocks = entry.blocks
                blockedUntil = entry.blockedUntil
            }
        }
    }

    private fun persist() {
        val store = store ?: return
        val saved = states.mapNotNull { (key, state) ->
            if (key == null || key.startsWith(CfTransportSelector.TRANSIENT_KEY_PREFIX) || state.blocks == 0) null
            else Saved(key, state.blocks, state.blockedUntil)
        }
        try {
            store.save(json.encodeToString(saved))
        } catch (_: Exception) {
        }
    }

    companion object {
        /** Process-wide: runtimes restart often on the same network. */
        val shared: DirectRouteMemory by lazy { DirectRouteMemory() }

        private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

        const val TIMEOUTS = 3
        const val WINDOW_MS = 2 * 60_000L
        const val FIRST_BLOCK_MS = 30 * 60_000L
        const val MAX_BLOCK_MS = 24 * 60 * 60_000L
        private const val MAX_BLOCKS = 16
        private const val MAX_NETWORKS = 16

        fun blockDuration(blocks: Int): Long =
            (FIRST_BLOCK_MS shl (blocks - 1).coerceIn(0, 16)).coerceAtMost(MAX_BLOCK_MS)
    }
}
