package com.vpngate.android.model

enum class VpnProtocol(val label: String) {
    TCP("TCP"),
    UDP("UDP"),
    UNKNOWN("OpenVPN")
}

data class OvpnConfigInfo(
    val rawConfig: String,
    val protocol: VpnProtocol,
    val remoteHost: String,
    val remotePort: Int,
    val cipher: String?,
    val authAlgorithm: String?,
    val hasAuthUserPassDirective: Boolean
)
