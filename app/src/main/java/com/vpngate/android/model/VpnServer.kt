package com.vpngate.android.model

data class VpnServer(
    val hostName: String,
    val ip: String,
    val score: Long,
    val pingMs: Int?,
    val speedBps: Long,
    val countryLong: String,
    val countryShort: String,
    val numVpnSessions: Int,
    val uptimeMs: Long,
    val totalUsers: Long,
    val totalTrafficBytes: Long,
    val logType: String,
    val operator: String,
    val message: String,
    val ovpnConfig: OvpnConfigInfo,
    val lineQualityScore: Double = 0.0,
    val sessionsAndQualityScore: Double = 0.0,
    val supportedProtocols: List<ProtocolEndpoint> = emptyList(),
    val selectedProtocol: VpnProtocol = ovpnConfig.protocol,
    val openVpnDownloadPageUrl: String? = null,
    val sstpHostname: String? = null,
    val sstpPort: Int? = null,
    val sslVpnPort: Int? = null,
    val l2tpSupported: Boolean = false,
    val isManual: Boolean = false,
    val isEdited: Boolean = false,
    val customUsername: String? = null,
    val customPassword: String? = null,
    val ipsecPsk: String? = null,
    val customDnsOverride: String? = null,
    val customSniOverride: String? = null,
    val stableId: String? = null
) {
    val id: String
        get() = stableId ?: "$hostName|$ip:${ovpnConfig.remotePort}:${ovpnConfig.protocol.name}"

    val effectiveProtocols: List<ProtocolEndpoint>
        get() = if (supportedProtocols.isNotEmpty()) {
            supportedProtocols
        } else {
            listOf(ProtocolEndpoint(ovpnConfig.protocol, ovpnConfig.remotePort, ovpnConfig.remoteHost))
        }

    fun endpointFor(protocol: VpnProtocol): ProtocolEndpoint {
        return effectiveProtocols.firstOrNull { it.protocol == protocol }
            ?: when (protocol) {
                VpnProtocol.MS_SSTP -> ProtocolEndpoint(
                    VpnProtocol.MS_SSTP,
                    sstpPort ?: sslVpnPort ?: 443,
                    sstpHostname ?: ip
                )
                VpnProtocol.SSL_VPN -> ProtocolEndpoint(
                    VpnProtocol.SSL_VPN,
                    sslVpnPort ?: sstpPort ?: 443,
                    sstpHostname ?: ip
                )
                VpnProtocol.L2TP_IPSEC -> ProtocolEndpoint(
                    VpnProtocol.L2TP_IPSEC,
                    1701,
                    ip
                )
                VpnProtocol.IKEV2_IPSEC -> ProtocolEndpoint(
                    VpnProtocol.IKEV2_IPSEC,
                    500,
                    hostName.ifBlank { ip }
                )
                else -> ProtocolEndpoint(
                    protocol,
                    ovpnConfig.remotePort,
                    ovpnConfig.remoteHost.ifBlank { ip }
                )
            }
    }

    val primaryPort: Int
        get() = endpointFor(selectedProtocol).port

    val speedMbps: Double
        get() = speedBps / 1_000_000.0

    val uptimeHours: Long
        get() = uptimeMs / 3_600_000L

    val countryFlagEmoji: String
        get() {
            val code = countryShort.trim().uppercase()
            if (code.length != 2 || !code[0].isLetter() || !code[1].isLetter()) return "\uD83C\uDF10"
            val first = Character.toChars(0x1F1E6 + (code[0] - 'A'))
            val second = Character.toChars(0x1F1E6 + (code[1] - 'A'))
            return String(first) + String(second)
        }
}
