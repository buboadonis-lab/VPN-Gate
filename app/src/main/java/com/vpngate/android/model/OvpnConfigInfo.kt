package com.vpngate.android.model

enum class VpnProtocol(val label: String, val shortLabel: String) {
    TCP("OpenVPN TCP", "OVPN-TCP"),
    UDP("OpenVPN UDP", "OVPN-UDP"),
    MS_SSTP("MS-SSTP", "MS-SSTP"),
    SSL_VPN("SSL-VPN", "SSL-VPN"),
    L2TP_IPSEC("L2TP/IPsec", "L2TP/IPsec"),
    IKEV2_IPSEC("IKEv2/IPsec", "IKEv2"),
    UNKNOWN("OpenVPN", "OpenVPN");

    val isOpenVpn: Boolean
        get() = this == TCP || this == UDP || this == UNKNOWN

    val isSstpEngine: Boolean
        get() = this == MS_SSTP || this == SSL_VPN
}

data class ProtocolEndpoint(
    val protocol: VpnProtocol,
    val port: Int,
    val hostname: String = "",
    val extraNote: String = ""
)

data class OvpnConfigInfo(
    val rawConfig: String,
    val protocol: VpnProtocol,
    val remoteHost: String,
    val remotePort: Int,
    val cipher: String?,
    val authAlgorithm: String?,
    val hasAuthUserPassDirective: Boolean
)
