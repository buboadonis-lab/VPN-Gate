package com.vpngate.android.vpn

import com.vpngate.android.model.VpnServer

enum class VpnStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTING,
    ERROR
}

data class VpnTrafficStats(
    val downloadBytes: Long = 0L,
    val uploadBytes: Long = 0L,
    val downloadSpeedBps: Long = 0L,
    val uploadSpeedBps: Long = 0L
)

data class VpnConnectionSnapshot(
    val status: VpnStatus = VpnStatus.DISCONNECTED,
    val activeServer: VpnServer? = null,
    val statusDetail: String = "Not connected",
    val errorMessage: String? = null,
    val traffic: VpnTrafficStats = VpnTrafficStats()
)
