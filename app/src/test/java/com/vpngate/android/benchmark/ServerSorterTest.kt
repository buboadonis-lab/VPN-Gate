package com.vpngate.android.benchmark

import com.vpngate.android.model.BaselineConnectionMetrics
import com.vpngate.android.model.BenchmarkedVpnServer
import com.vpngate.android.model.ConnectionQualityGrade
import com.vpngate.android.model.OvpnConfigInfo
import com.vpngate.android.model.ServerBenchmarkResult
import com.vpngate.android.model.SortOption
import com.vpngate.android.model.VpnProtocol
import com.vpngate.android.model.VpnServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerSorterTest {

    private fun makeServer(
        host: String,
        ip: String,
        sessions: Int,
        ping: Int?,
        speedMbps: Double,
        score: Long
    ): VpnServer {
        val base = VpnServer(
            hostName = host,
            ip = ip,
            score = score,
            pingMs = ping,
            speedBps = (speedMbps * 1_000_000.0).toLong(),
            countryLong = "Japan",
            countryShort = "JP",
            numVpnSessions = sessions,
            uptimeMs = 10_000_000L,
            totalUsers = 1000L,
            totalTrafficBytes = 10_000_000L,
            logType = "2weeks",
            operator = "Op",
            message = "",
            ovpnConfig = OvpnConfigInfo(
                rawConfig = "remote $ip 443",
                protocol = VpnProtocol.TCP,
                remoteHost = ip,
                remotePort = 443,
                cipher = "AES-128-CBC",
                authAlgorithm = "SHA1",
                hasAuthUserPassDirective = true
            )
        )
        return base.copy(
            lineQualityScore = ServerSorter.computeLineQualityScore(base),
            sessionsAndQualityScore = ServerSorter.computeSessionsAndQualityScore(base)
        )
    }

    @Test
    fun `initial sort prioritizes active sessions and line quality over zero-ping servers`() {
        val deadProbe = makeServer("dead", "1.1.1.1", sessions = 80, ping = null, speedMbps = 200.0, score = 2_000_000)
        val lowQuality = makeServer("slow", "1.1.1.2", sessions = 5, ping = 180, speedMbps = 8.0, score = 100_000)
        val highSessionsAndQuality = makeServer("top", "1.1.1.3", sessions = 95, ping = 12, speedMbps = 250.0, score = 2_800_000)

        val sorted = ServerSorter.sortInitialBySessionsAndQuality(listOf(deadProbe, lowQuality, highSessionsAndQuality))
        assertEquals("top", sorted[0].hostName)
        assertEquals("slow", sorted[1].hostName)
        assertEquals("dead", sorted[2].hostName)
        assertTrue(sorted[0].sessionsAndQualityScore > sorted[1].sessionsAndQualityScore)
    }

    @Test
    fun `benchmark sort puts reachable higher scoring server first`() {
        val baseline = BaselineConnectionMetrics(
            latencyMs = 20,
            jitterMs = 3,
            downloadMbps = 100.0,
            packetSuccessRate = 1.0,
            networkType = "Wi-Fi",
            qualityGrade = ConnectionQualityGrade.EXCELLENT,
            measuredAtEpochMs = 0L,
            probeTarget = "1.1.1.1:443"
        )

        val s1 = makeServer("fast-near", "1.1.1.1", 50, 25, 180.0, 2_000_000)
        val s2 = makeServer("far-slow", "1.1.1.2", 90, 200, 15.0, 2_500_000)
        val s3 = makeServer("unreachable", "1.1.1.3", 100, 10, 300.0, 3_000_000)

        val b1 = BenchmarkScorer.evaluateServer(s1, baseline, listOf(28, 30, 29), 3, "1.1.1.1:443")
        val b2 = BenchmarkScorer.evaluateServer(s2, baseline, listOf(220, 240, 230), 3, "1.1.1.2:443")
        val b3 = ServerBenchmarkResult.untested(s3).let {
            BenchmarkScorer.evaluateServer(s3, baseline, emptyList(), 3, "1.1.1.3:443")
        }

        val sorted = ServerSorter.sortBenchmarked(
            listOf(
                BenchmarkedVpnServer(s3, b3),
                BenchmarkedVpnServer(s2, b2),
                BenchmarkedVpnServer(s1, b1)
            ),
            SortOption.BENCHMARK_SCORE
        )

        assertEquals("fast-near", sorted[0].server.hostName)
        assertEquals("far-slow", sorted[1].server.hostName)
        assertEquals("unreachable", sorted[2].server.hostName)
    }
}
