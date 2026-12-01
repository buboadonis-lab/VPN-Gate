package com.vpngate.android.model

enum class ConnectionQualityGrade(val label: String) {
    EXCELLENT("Excellent"),
    GOOD("Good"),
    FAIR("Fair"),
    POOR("Poor"),
    OFFLINE("Offline")
}

data class BaselineConnectionMetrics(
    val latencyMs: Int,
    val jitterMs: Int,
    val downloadMbps: Double,
    val packetSuccessRate: Double,
    val networkType: String,
    val qualityGrade: ConnectionQualityGrade,
    val measuredAtEpochMs: Long,
    val probeTarget: String
) {
    val isUsable: Boolean
        get() = packetSuccessRate > 0.0 && latencyMs > 0
}
