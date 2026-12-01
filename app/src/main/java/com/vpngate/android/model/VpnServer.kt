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
    val sessionsAndQualityScore: Double = 0.0
) {
    val id: String
        get() = "$hostName|$ip:${ovpnConfig.remotePort}:${ovpnConfig.protocol.name}"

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
