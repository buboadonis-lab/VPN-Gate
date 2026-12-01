package com.vpngate.android.model

enum class BenchmarkStatus {
    UNTESTED,
    TESTING,
    PASS,
    SLOW,
    UNREACHABLE
}

data class ServerBenchmarkResult(
    val serverId: String,
    val status: BenchmarkStatus,
    val reachable: Boolean,
    val measuredPingMs: Int?,
    val measuredJitterMs: Int?,
    val packetLossPercent: Int,
    val latencyOverheadMs: Int?,
    val estimatedSpeedMbps: Double,
    val speedRetentionPercent: Int,
    val benchmarkScore: Double,
    val recommendationLabel: String,
    val probeEndpoint: String
) {
    companion object {
        fun untested(server: VpnServer) = ServerBenchmarkResult(
            serverId = server.id,
            status = BenchmarkStatus.UNTESTED,
            reachable = false,
            measuredPingMs = null,
            measuredJitterMs = null,
            packetLossPercent = 0,
            latencyOverheadMs = null,
            estimatedSpeedMbps = 0.0,
            speedRetentionPercent = 0,
            benchmarkScore = 0.0,
            recommendationLabel = "Pending",
            probeEndpoint = "${server.ovpnConfig.remoteHost}:${server.ovpnConfig.remotePort}"
        )
    }
}

data class BenchmarkedVpnServer(
    val server: VpnServer,
    val benchmark: ServerBenchmarkResult
)

data class TunnelBenchmarkComparison(
    val serverName: String,
    val baselineLatencyMs: Int,
    val tunnelLatencyMs: Int,
    val baselineDownloadMbps: Double,
    val tunnelDownloadMbps: Double,
    val retentionPercent: Int,
    val measuredAtEpochMs: Long
)
