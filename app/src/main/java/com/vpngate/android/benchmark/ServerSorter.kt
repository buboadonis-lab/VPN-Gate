package com.vpngate.android.benchmark

import com.vpngate.android.model.BenchmarkStatus
import com.vpngate.android.model.BenchmarkedVpnServer
import com.vpngate.android.model.SortOption
import com.vpngate.android.model.VpnServer
import kotlin.math.log10
import kotlin.math.min

object ServerSorter {

    /**
     * Computes a 0..100 line quality score from VPN Gate's reported throughput,
     * ping latency, and composite server score.
     */
    fun computeLineQualityScore(server: VpnServer): Double {
        val speedMbps = server.speedBps / 1_000_000.0
        val speedScore = if (speedMbps <= 0.0) {
            0.0
        } else {
            50.0 * min(1.0, log10(1.0 + speedMbps) / log10(1.0 + 500.0))
        }

        val pingScore = when (val ping = server.pingMs) {
            null -> 0.0
            else -> 30.0 * (1.0 - min(1.0, ping / 300.0))
        }

        val gateScoreComponent = if (server.score <= 0L) {
            0.0
        } else {
            20.0 * min(1.0, log10(1.0 + server.score.toDouble()) / 7.0)
        }

        return speedScore + pingScore + gateScoreComponent
    }

    /**
     * Computes a 0..100 score combining active VPN sessions and line quality.
     * Servers with active sessions and strong line quality rank highest.
     */
    fun computeSessionsAndQualityScore(server: VpnServer): Double {
        val lineQuality = computeLineQualityScore(server)
        val sessionsScore = if (server.numVpnSessions <= 0) {
            0.0
        } else {
            100.0 * min(1.0, log10(1.0 + server.numVpnSessions.toDouble()) / log10(1.0 + 200.0))
        }

        // Prioritize servers with valid ping and throughput measurements
        val healthMultiplier = if (server.pingMs != null && server.speedBps > 0L) 1.0 else 0.55
        return ((0.40 * sessionsScore) + (0.60 * lineQuality)) * healthMultiplier
    }

    fun sortInitialBySessionsAndQuality(servers: List<VpnServer>): List<VpnServer> {
        return servers.sortedWith(
            compareByDescending<VpnServer> { it.pingMs != null && it.speedBps > 0L }
                .thenByDescending { it.sessionsAndQualityScore }
                .thenByDescending { it.numVpnSessions }
                .thenBy { it.pingMs ?: Int.MAX_VALUE }
                .thenByDescending { it.speedBps }
                .thenByDescending { it.score }
        )
    }

    fun sortBenchmarked(
        items: List<BenchmarkedVpnServer>,
        sortOption: SortOption
    ): List<BenchmarkedVpnServer> {
        return when (sortOption) {
            SortOption.BENCHMARK_SCORE -> items.sortedWith(
                compareByDescending<BenchmarkedVpnServer> { it.benchmark.reachable }
                    .thenByDescending { it.benchmark.status == BenchmarkStatus.PASS }
                    .thenByDescending { it.benchmark.benchmarkScore }
                    .thenByDescending { it.server.sessionsAndQualityScore }
            )
            SortOption.SESSIONS_AND_QUALITY -> items.sortedWith(
                compareByDescending<BenchmarkedVpnServer> { it.server.pingMs != null && it.server.speedBps > 0L }
                    .thenByDescending { it.server.sessionsAndQualityScore }
                    .thenByDescending { it.server.numVpnSessions }
                    .thenBy { it.server.pingMs ?: Int.MAX_VALUE }
            )
            SortOption.LOWEST_PING -> items.sortedWith(
                compareBy<BenchmarkedVpnServer> {
                    when {
                        it.benchmark.measuredPingMs != null -> 0
                        it.server.pingMs != null -> 1
                        else -> 2
                    }
                }.thenBy {
                    it.benchmark.measuredPingMs ?: it.server.pingMs ?: Int.MAX_VALUE
                }.thenByDescending { it.server.sessionsAndQualityScore }
            )
            SortOption.HIGHEST_SPEED -> items.sortedWith(
                compareByDescending<BenchmarkedVpnServer> {
                    if (it.benchmark.reachable && it.benchmark.estimatedSpeedMbps > 0.0) {
                        it.benchmark.estimatedSpeedMbps
                    } else {
                        it.server.speedMbps
                    }
                }.thenByDescending { it.server.sessionsAndQualityScore }
            )
            SortOption.MOST_SESSIONS -> items.sortedWith(
                compareByDescending<BenchmarkedVpnServer> { it.server.numVpnSessions }
                    .thenByDescending { it.server.lineQualityScore }
            )
        }
    }
}
