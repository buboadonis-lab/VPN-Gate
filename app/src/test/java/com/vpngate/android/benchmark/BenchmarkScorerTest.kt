package com.vpngate.android.benchmark

import com.vpngate.android.model.BaselineConnectionMetrics
import com.vpngate.android.model.BenchmarkStatus
import com.vpngate.android.model.ConnectionQualityGrade
import com.vpngate.android.model.OvpnConfigInfo
import com.vpngate.android.model.VpnProtocol
import com.vpngate.android.model.VpnServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchmarkScorerTest {

    private val sampleServer = VpnServer(
        hostName = "public-vpn-118",
        ip = "219.100.37.87",
        score = 2_886_534L,
        pingMs = 15,
        speedBps = 250_000_000L,
        countryLong = "Japan",
        countryShort = "JP",
        numVpnSessions = 60,
        uptimeMs = 1_000_000_000L,
        totalUsers = 500_000L,
        totalTrafficBytes = 10_000_000_000L,
        logType = "2weeks",
        operator = "TestOp",
        message = "",
        ovpnConfig = OvpnConfigInfo(
            rawConfig = "remote 219.100.37.87 443",
            protocol = VpnProtocol.UDP,
            remoteHost = "219.100.37.87",
            remotePort = 443,
            cipher = "AES-128-CBC",
            authAlgorithm = "SHA1",
            hasAuthUserPassDirective = true
        ),
        lineQualityScore = 92.0,
        sessionsAndQualityScore = 88.0
    )

    @Test
    fun `evaluates reachable server against user baseline connection`() {
        val baseline = BaselineConnectionMetrics(
            latencyMs = 20,
            jitterMs = 2,
            downloadMbps = 80.0,
            packetSuccessRate = 1.0,
            networkType = "Wi-Fi",
            qualityGrade = ConnectionQualityGrade.EXCELLENT,
            measuredAtEpochMs = 0L,
            probeTarget = "1.1.1.1:443"
        )

        val result = BenchmarkScorer.evaluateServer(
            server = sampleServer,
            baseline = baseline,
            probeSamplesMs = listOf(35, 38, 42),
            totalProbeCount = 3,
            probeEndpoint = "219.100.37.87:443"
        )

        assertTrue(result.reachable)
        assertEquals(BenchmarkStatus.PASS, result.status)
        assertEquals(38, result.measuredPingMs)
        assertEquals(18, result.latencyOverheadMs)
        assertEquals(0, result.packetLossPercent)
        assertTrue(result.estimatedSpeedMbps <= baseline.downloadMbps)
        assertTrue(result.speedRetentionPercent in 50..100)
        assertTrue(result.benchmarkScore >= 75.0)
    }

    @Test
    fun `marks server with no probe responses as unreachable`() {
        val baseline = BaselineConnectionMetrics(
            latencyMs = 20,
            jitterMs = 2,
            downloadMbps = 80.0,
            packetSuccessRate = 1.0,
            networkType = "Wi-Fi",
            qualityGrade = ConnectionQualityGrade.EXCELLENT,
            measuredAtEpochMs = 0L,
            probeTarget = "1.1.1.1:443"
        )

        val result = BenchmarkScorer.evaluateServer(
            server = sampleServer,
            baseline = baseline,
            probeSamplesMs = emptyList(),
            totalProbeCount = 3,
            probeEndpoint = "219.100.37.87:443"
        )

        assertFalse(result.reachable)
        assertEquals(BenchmarkStatus.UNREACHABLE, result.status)
        assertEquals(100, result.packetLossPercent)
        assertEquals(0.0, result.benchmarkScore, 0.001)
    }

    @Test
    fun `grades baseline connection quality accurately`() {
        assertEquals(
            ConnectionQualityGrade.EXCELLENT,
            BenchmarkScorer.gradeBaseline(latencyMs = 18, downloadMbps = 95.0, packetSuccessRate = 1.0)
        )
        assertEquals(
            ConnectionQualityGrade.FAIR,
            BenchmarkScorer.gradeBaseline(latencyMs = 110, downloadMbps = 8.0, packetSuccessRate = 1.0)
        )
        assertEquals(
            ConnectionQualityGrade.OFFLINE,
            BenchmarkScorer.gradeBaseline(latencyMs = 0, downloadMbps = 0.0, packetSuccessRate = 0.0)
        )
    }
}
