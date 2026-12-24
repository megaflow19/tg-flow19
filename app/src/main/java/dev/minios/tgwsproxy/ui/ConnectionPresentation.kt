package dev.minios.tgwsproxy.ui

import dev.minios.tgwsproxy.proxy.ConnectivitySnapshot
import dev.minios.tgwsproxy.proxy.NetworkStatus
import dev.minios.tgwsproxy.proxy.RoutePhase

internal enum class ConnectionSummary {
    WAITING_FOR_NETWORK_STATE, OFFLINE, CHECKING, CAPTIVE_PORTAL, BLOCKED, UNCERTAIN,
    WAITING_FOR_TELEGRAM, WORKING, WAITING_FOR_DATA, CONNECTING, RETRYING, UNREACHABLE, DEGRADED,
    SEARCHING_ALTERNATE_ROUTE, NETWORK_UNRESPONSIVE,
}

internal fun presentConnectivity(snapshot: ConnectivitySnapshot): ConnectionSummary {
    val responding = snapshot.routes.values.any { it.phase == RoutePhase.RESPONDING && it.responses > 0 }
    return when {
        snapshot.stopped -> ConnectionSummary.WAITING_FOR_NETWORK_STATE
        snapshot.network == NetworkStatus.OFFLINE -> ConnectionSummary.OFFLINE
        snapshot.network == NetworkStatus.CHECKING -> ConnectionSummary.CHECKING
        snapshot.network == NetworkStatus.CAPTIVE_PORTAL -> ConnectionSummary.CAPTIVE_PORTAL
        snapshot.network == NetworkStatus.BLOCKED -> ConnectionSummary.BLOCKED
        // Before WORKING: old connections may still trickle while new ones cannot get through
        // (seen 2026-12-22 on an overloaded mobile cell), so "working" would mislead.
        snapshot.networkUnresponsive -> ConnectionSummary.NETWORK_UNRESPONSIVE
        responding && snapshot.exhausted.isNotEmpty() -> ConnectionSummary.DEGRADED
        responding -> ConnectionSummary.WORKING
        // Before UNCERTAIN/UNREACHABLE: the usual Cloudflare address failed and alternates are
        // being tried; tell the user it may take a while instead of looking stuck.
        snapshot.searchingAlternateRoute -> ConnectionSummary.SEARCHING_ALTERNATE_ROUTE
        snapshot.network != NetworkStatus.ONLINE -> ConnectionSummary.UNCERTAIN
        snapshot.exhausted.isNotEmpty() -> ConnectionSummary.UNREACHABLE
        snapshot.routes.values.any { it.phase == RoutePhase.CONNECTING } -> ConnectionSummary.CONNECTING
        snapshot.routes.values.any { it.phase == RoutePhase.CONNECTED } -> ConnectionSummary.WAITING_FOR_DATA
        snapshot.routes.isNotEmpty() -> ConnectionSummary.RETRYING
        else -> ConnectionSummary.WAITING_FOR_TELEGRAM
    }
}
