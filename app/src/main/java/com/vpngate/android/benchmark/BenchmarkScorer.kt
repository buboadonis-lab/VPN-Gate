package com.vpngate.android.benchmark

import com.vpngate.android.model.BaselineConnectionMetrics
import com.vpngate.android.model.BenchmarkStatus
import com.vpngate.android.model.ConnectionQualityGrade
import com.vpngate.android.model.ServerBenchmarkResult
import com.vpngate.android.model.VpnProtocol
import com.vpngate.android.model.VpnServer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object BenchmarkScorer {

    fun gradeBaseline(
        latencyMs: Int,
        downloadMbps: Double,
        packetSuccessRate: Double
    ): ConnectionQualityGrade {
        if (packetSuccessRate <= 0.0 || latencyMs <= 0) return ConnectionQualityGrade.OFFLINE
        return when {
            latencyMs <= 35 && downloadMbps >= 35.0 && packetSuccessRate >= 0.9 ->
                ConnectionQualityGrade.EXCELLENT
            latencyMs <= 75 && downloadMbps >= 12.0 && packetSuccessRate >= 0.75 ->
                ConnectionQualityGrade.GOOD
            latencyMs <= 160 && downloadMbps >= 3.0 ->
                ConnectionQualityGrade.FAIR
            else ->
                ConnectionQualityGrade.POOR
        }
    }

    fun evaluateServer(
        server: VpnServer,
        baseline: BaselineConnectionMetrics,
        probeSamplesMs: List<Int>,
        totalProbeCount: Int,
        probeEndpoint: String
    ): ServerBenchmarkResult {
        if (probeSamplesMs.isEmpty() || totalProbeCount <= 0) {
            return ServerBenchmarkResult(
                serverId = server.id,
                status = BenchmarkStatus.UNREACHABLE,
                reachable = false,
                measuredPingMs = null,
                measuredJitterMs = null,
                packetLossPercent = 100,
                latencyOverheadMs = null,
                estimatedSpeedMbps = 0.0,
                speedRetentionPercent = 0,
                benchmarkScore = 0.0,
                recommendationLabel = "Unreachable",
                probeEndpoint = probeEndpoint
            )
        }

        val sorted = probeSamplesMs.sorted()
        val medianPing = sorted[sorted.size / 2].coerceAtLeast(1)
        val jitter = if (sorted.size <= 1) {
            0
        } else {
            sorted.map { abs(it - medianPing) }.average().roundToInt()
        }

        val lossFraction = 1.0 - (probeSamplesMs.size.toDouble() / totalProbeCount.toDouble())
        val lossPercent = (lossFraction * 100.0).roundToInt().coerceIn(0, 100)

        val baselinePing = baseline.latencyMs.coerceAtLeast(1)
        val overheadMs = medianPing - baselinePing

        // Estimate realistic effective VPN throughput relative to user's baseline download speed
        val userBaselineMbps = baseline.downloadMbps.coerceAtLeast(0.5)
        val serverCapacityMbps = server.speedMbps.coerceAtLeast(0.5)

        // Protocol overhead & latency efficiency factor
        val protocolEfficiency = when (server.selectedProtocol) {
            VpnProtocol.UDP -> 0.90
            VpnProtocol.IKEV2_IPSEC -> 0.88
            VpnProtocol.MS_SSTP, VpnProtocol.SSL_VPN -> 0.83
            VpnProtocol.L2TP_IPSEC -> 0.82
            VpnProtocol.TCP -> 0.80
            VpnProtocol.UNKNOWN -> 0.82
        }
        val latencyFactor = when {
            medianPing <= 40 -> 0.96
            medianPing <= 90 -> 0.88
            medianPing <= 160 -> 0.74
            medianPing <= 260 -> 0.58
            else -> 0.40
        }
        val lossFactor = (1.0 - lossFraction * 0.8).coerceIn(0.2, 1.0)
        val congestionFactor = when {
            server.numVpnSessions <= 40 -> 1.0
            server.numVpnSessions <= 100 -> 0.94
            server.numVpnSessions <= 200 -> 0.86
            else -> 0.78
        }

        val rawServerEffective = serverCapacityMbps * protocolEfficiency * congestionFactor
        val rawUserBound = userBaselineMbps * protocolEfficiency * latencyFactor * lossFactor
        val estimatedSpeed = min(rawServerEffective, rawUserBound).coerceAtLeast(0.1)

        val retentionPct = ((estimatedSpeed / userBaselineMbps) * 100.0)
            .roundToInt()
            .coerceIn(1, 100)

        // Score components (0..100):
        // 1) Latency vs baseline (35 pts)
        val positiveOverhead = max(0, overheadMs)
        val latencyScore = 35.0 * (1.0 - min(1.0, positiveOverhead / 250.0))

        // 2) Speed retention vs user baseline (30 pts)
        val speedScore = 30.0 * (retentionPct / 100.0)

        // 3) Probe reliability & jitter (20 pts)
        val reliabilityScore = 15.0 * (1.0 - lossFraction) +
            5.0 * (1.0 - min(1.0, jitter / 60.0))

        // 4) Active sessions & line quality from VPN Gate (15 pts)
        val siteQualityScore = 15.0 * (server.sessionsAndQualityScore / 100.0).coerceIn(0.0, 1.0)

        val totalScore = (latencyScore + speedScore + reliabilityScore + siteQualityScore)
            .coerceIn(0.0, 100.0)

        val status = if (positiveOverhead > 220 || lossPercent >= 50) {
            BenchmarkStatus.SLOW
        } else {
            BenchmarkStatus.PASS
        }

        val label = when {
            totalScore >= 82.0 && status == BenchmarkStatus.PASS -> "Optimal"
            totalScore >= 65.0 && status == BenchmarkStatus.PASS -> "Fast"
            status == BenchmarkStatus.PASS -> "Good"
            else -> "High Latency"
        }

        return ServerBenchmarkResult(
            serverId = server.id,
            status = status,
            reachable = true,
            measuredPingMs = medianPing,
            measuredJitterMs = jitter,
            packetLossPercent = lossPercent,
            latencyOverheadMs = overheadMs,
            estimatedSpeedMbps = estimatedSpeed,
            speedRetentionPercent = retentionPct,
            benchmarkScore = totalScore,
            recommendationLabel = label,
            probeEndpoint = probeEndpoint
        )
    }
}
