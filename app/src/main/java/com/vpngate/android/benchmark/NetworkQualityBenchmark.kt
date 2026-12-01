package com.vpngate.android.benchmark

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import com.vpngate.android.model.BaselineConnectionMetrics
import com.vpngate.android.model.ConnectionQualityGrade
import com.vpngate.android.model.ServerBenchmarkResult
import com.vpngate.android.model.TunnelBenchmarkComparison
import com.vpngate.android.model.VpnProtocol
import com.vpngate.android.model.VpnServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import kotlin.math.abs
import kotlin.math.roundToInt

class NetworkQualityBenchmark {

    companion object {
        private val BASELINE_PING_HOSTS = listOf(
            "1.1.1.1" to 443,
            "8.8.8.8" to 443,
            "9.9.9.9" to 443
        )
        private val SPEED_TEST_URLS = listOf(
            "https://speed.cloudflare.com/__down?bytes=1000000",
            "https://proof.ovh.net/files/1Mb.dat",
            "https://ash-speed.hetzner.com/1MB.bin"
        )
        private const val PROBE_TIMEOUT_MS = 1800
        private const val SPEED_CONNECT_TIMEOUT_MS = 3500
        private const val SPEED_READ_TIMEOUT_MS = 5000
        private const val MAX_SPEED_TEST_DURATION_MS = 4000L
        private const val PROBES_PER_SERVER = 3
    }

    fun detectNetworkType(context: Context): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return "Unknown"
        val network = cm.activeNetwork ?: return "Offline"
        val caps = cm.getNetworkCapabilities(network) ?: return "Unknown"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "Network"
        }
    }

    suspend fun measureBaselineQuality(networkType: String): BaselineConnectionMetrics =
        withContext(Dispatchers.IO) {
            val samples = mutableListOf<Int>()
            var probeTarget = "1.1.1.1:443"

            for ((host, port) in BASELINE_PING_HOSTS) {
                val rtt = probeTcpRttMs(host, port, PROBE_TIMEOUT_MS)
                if (rtt != null) {
                    samples.add(rtt)
                    probeTarget = "$host:$port"
                }
            }
            // Take extra samples against the responsive primary target for jitter calculation
            val primaryHost = probeTarget.substringBefore(":")
            val primaryPort = probeTarget.substringAfter(":").toIntOrNull() ?: 443
            repeat(2) {
                probeTcpRttMs(primaryHost, primaryPort, PROBE_TIMEOUT_MS)?.let { samples.add(it) }
            }

            if (samples.isEmpty()) {
                return@withContext BaselineConnectionMetrics(
                    latencyMs = 0,
                    jitterMs = 0,
                    downloadMbps = 0.0,
                    packetSuccessRate = 0.0,
                    networkType = networkType,
                    qualityGrade = ConnectionQualityGrade.OFFLINE,
                    measuredAtEpochMs = System.currentTimeMillis(),
                    probeTarget = probeTarget
                )
            }

            val sorted = samples.sorted()
            val medianLatency = sorted[sorted.size / 2].coerceAtLeast(1)
            val jitter = sorted.map { abs(it - medianLatency) }.average().roundToInt()
            val successRate = (samples.size.toDouble() / (BASELINE_PING_HOSTS.size + 2).toDouble())
                .coerceIn(0.0, 1.0)

            val downloadMbps = measureDownloadSpeedMbps()
            val grade = BenchmarkScorer.gradeBaseline(medianLatency, downloadMbps, successRate)

            BaselineConnectionMetrics(
                latencyMs = medianLatency,
                jitterMs = jitter,
                downloadMbps = downloadMbps,
                packetSuccessRate = successRate,
                networkType = networkType,
                qualityGrade = grade,
                measuredAtEpochMs = System.currentTimeMillis(),
                probeTarget = probeTarget
            )
        }

    suspend fun benchmarkServer(
        server: VpnServer,
        baseline: BaselineConnectionMetrics
    ): ServerBenchmarkResult = withContext(Dispatchers.IO) {
        val (probeHost, probePort) = selectProbeEndpoint(server)
        val samples = mutableListOf<Int>()
        repeat(PROBES_PER_SERVER) {
            probeTcpRttMs(probeHost, probePort, PROBE_TIMEOUT_MS)?.let { samples.add(it) }
        }
        // If hostname probe failed and server IP differs, retry directly with IP
        if (samples.isEmpty() && probeHost != server.ip && server.ip.isNotBlank()) {
            repeat(PROBES_PER_SERVER) {
                probeTcpRttMs(server.ip, probePort, PROBE_TIMEOUT_MS)?.let { samples.add(it) }
            }
        }

        BenchmarkScorer.evaluateServer(
            server = server,
            baseline = baseline,
            probeSamplesMs = samples,
            totalProbeCount = PROBES_PER_SERVER,
            probeEndpoint = "$probeHost:$probePort"
        )
    }

    suspend fun benchmarkServersBatch(
        servers: List<VpnServer>,
        baseline: BaselineConnectionMetrics,
        maxConcurrent: Int = 6,
        onProgress: (completedCount: Int, totalCount: Int, latestResult: ServerBenchmarkResult) -> Unit
    ): Map<String, ServerBenchmarkResult> = coroutineScope {
        val semaphore = Semaphore(maxConcurrent)
        val total = servers.size
        var completed = 0
        val lock = Any()

        val deferreds = servers.map { server ->
            async(Dispatchers.IO) {
                val result = semaphore.withPermit {
                    benchmarkServer(server, baseline)
                }
                val currentDone = synchronized(lock) {
                    completed++
                    completed
                }
                onProgress(currentDone, total, result)
                server.id to result
            }
        }
        deferreds.awaitAll().toMap()
    }

    suspend fun measureTunnelComparison(
        serverName: String,
        baseline: BaselineConnectionMetrics
    ): TunnelBenchmarkComparison? = withContext(Dispatchers.IO) {
        val samples = mutableListOf<Int>()
        for ((host, port) in BASELINE_PING_HOSTS) {
            probeTcpRttMs(host, port, 2500)?.let { samples.add(it) }
        }
        if (samples.isEmpty()) return@withContext null

        val sorted = samples.sorted()
        val tunnelLatency = sorted[sorted.size / 2].coerceAtLeast(1)
        val tunnelDownload = measureDownloadSpeedMbps()
        val baseDownload = baseline.downloadMbps.coerceAtLeast(0.1)
        val retention = ((tunnelDownload / baseDownload) * 100.0).roundToInt().coerceIn(0, 200)

        TunnelBenchmarkComparison(
            serverName = serverName,
            baselineLatencyMs = baseline.latencyMs,
            tunnelLatencyMs = tunnelLatency,
            baselineDownloadMbps = baseline.downloadMbps,
            tunnelDownloadMbps = tunnelDownload,
            retentionPercent = retention,
            measuredAtEpochMs = System.currentTimeMillis()
        )
    }

    private fun selectProbeEndpoint(server: VpnServer): Pair<String, Int> {
        val ep = server.endpointFor(server.selectedProtocol)
        val host = server.ip.ifBlank { ep.hostname.ifBlank { server.hostName } }
        return when (server.selectedProtocol) {
            VpnProtocol.TCP -> host to ep.port
            VpnProtocol.MS_SSTP, VpnProtocol.SSL_VPN -> (ep.hostname.ifBlank { host }) to ep.port
            VpnProtocol.L2TP_IPSEC, VpnProtocol.IKEV2_IPSEC -> {
                val tcpPort = server.sslVpnPort ?: server.sstpPort ?: 443
                host to tcpPort
            }
            VpnProtocol.UDP, VpnProtocol.UNKNOWN -> {
                // UDP OpenVPN servers run on SoftEther which exposes TCP 443/992/5555 for RTT probing
                val port = if (ep.port in listOf(443, 992, 5555)) {
                    ep.port
                } else {
                    server.sslVpnPort ?: 443
                }
                host to port
            }
        }
    }

    private fun probeTcpRttMs(host: String, port: Int, timeoutMs: Int): Int? {
        return runCatching {
            Socket().use { socket ->
                val startNs = SystemClock.elapsedRealtimeNanos()
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                val elapsedMs = ((SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000L).toInt()
                elapsedMs.coerceAtLeast(1)
            }
        }.getOrNull()
    }

    private fun measureDownloadSpeedMbps(): Double {
        for (urlString in SPEED_TEST_URLS) {
            val mbps = runSingleDownloadTest(urlString)
            if (mbps != null && mbps > 0.0) {
                return mbps
            }
        }
        return 0.0
    }

    private fun runSingleDownloadTest(urlString: String): Double? {
        return runCatching {
            val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = SPEED_CONNECT_TIMEOUT_MS
                readTimeout = SPEED_READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "VPNGate-Android-Benchmark/1.0")
            }
            try {
                if (connection.responseCode !in 200..299) return@runCatching null
                val input: InputStream = connection.inputStream
                val buffer = ByteArray(16 * 1024)
                var totalBytes = 0L
                val startNs = SystemClock.elapsedRealtimeNanos()
                val deadlineMs = SystemClock.elapsedRealtime() + MAX_SPEED_TEST_DURATION_MS

                while (SystemClock.elapsedRealtime() < deadlineMs) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    totalBytes += read
                }
                val elapsedSec = (SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000_000.0
                if (totalBytes < 8_192L || elapsedSec <= 0.01) return@runCatching null
                (totalBytes * 8.0) / (elapsedSec * 1_000_000.0)
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }
}
