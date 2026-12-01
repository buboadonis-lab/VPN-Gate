package com.vpngate.android.model

data class ConnectionHistoryEntry(
    val server: VpnServer,
    val connectedProtocol: VpnProtocol,
    val connectedAtEpochMs: Long,
    val publicIpAtConnect: String? = null,
    val geoSummary: String? = null
) {
    companion object {
        const val MAX_HISTORY_ITEMS = 5
    }
}
