package com.vpngate.android.data

import com.vpngate.android.benchmark.ServerSorter
import com.vpngate.android.model.VpnServer

data class CsvParseResult(
    val servers: List<VpnServer>,
    val skippedRows: Int
)

object VpnGateCsvParser {

    private val defaultColumns = listOf(
        "HostName",
        "IP",
        "Score",
        "Ping",
        "Speed",
        "CountryLong",
        "CountryShort",
        "NumVpnSessions",
        "Uptime",
        "TotalUsers",
        "TotalTraffic",
        "LogType",
        "Operator",
        "Message",
        "OpenVPN_ConfigData_Base64"
    )

    fun isValidVpnGateCsv(rawBody: String): Boolean {
        val head = rawBody.take(512)
        return head.contains("*vpn_servers") ||
            (head.contains("#HostName") && head.contains("OpenVPN_ConfigData_Base64"))
    }

    fun parse(csvContent: String): CsvParseResult {
        val lines = csvContent.lineSequence()
            .map { it.trimEnd('\r') }
            .filter { it.isNotBlank() }
            .toList()

        if (lines.isEmpty()) return CsvParseResult(emptyList(), 0)

        var headerMap: Map<String, Int>? = null
        val servers = mutableListOf<VpnServer>()
        var skipped = 0

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed == "*vpn_servers" || trimmed == "*") {
                continue
            }
            if (trimmed.startsWith("#")) {
                val headerCols = parseCsvRow(trimmed.removePrefix("#"))
                headerMap = headerCols.withIndex().associate { (idx, name) -> name.trim() to idx }
                continue
            }

            val cols = parseCsvRow(line)
            val map = headerMap ?: defaultColumns.withIndex().associate { (idx, name) -> name to idx }
            val server = parseServerRow(cols, map)
            if (server != null) {
                servers.add(server)
            } else {
                skipped++
            }
        }

        return CsvParseResult(servers = servers.distinctBy { it.id }, skippedRows = skipped)
    }

    private fun parseServerRow(cols: List<String>, colIndex: Map<String, Int>): VpnServer? {
        fun col(name: String): String {
            val idx = colIndex[name] ?: return ""
            return cols.getOrNull(idx)?.trim().orEmpty()
        }

        val ip = col("IP")
        val base64Config = col("OpenVPN_ConfigData_Base64")
        if (ip.isBlank() || base64Config.isBlank()) return null

        val ovpnConfig = OvpnConfigDecoder.decodeAndParse(base64Config, fallbackHost = ip)
            ?: return null

        val hostName = col("HostName").ifBlank { ip }
        val score = col("Score").toLongOrNull() ?: 0L
        val rawPing = col("Ping").toIntOrNull()
        val pingMs = if (rawPing != null && rawPing > 0) rawPing else null
        val speedBps = col("Speed").toLongOrNull() ?: 0L
        val countryLong = col("CountryLong").ifBlank { "Unknown" }
        val countryShort = col("CountryShort").ifBlank { "??" }
        val numVpnSessions = col("NumVpnSessions").toIntOrNull() ?: 0
        val uptimeMs = col("Uptime").toLongOrNull() ?: 0L
        val totalUsers = col("TotalUsers").toLongOrNull() ?: 0L
        val totalTrafficBytes = col("TotalTraffic").toLongOrNull() ?: 0L
        val logType = col("LogType").ifBlank { "Unknown" }
        val operator = col("Operator")
        val message = col("Message")

        val baseServer = VpnServer(
            hostName = hostName,
            ip = ip,
            score = score,
            pingMs = pingMs,
            speedBps = speedBps,
            countryLong = countryLong,
            countryShort = countryShort,
            numVpnSessions = numVpnSessions,
            uptimeMs = uptimeMs,
            totalUsers = totalUsers,
            totalTrafficBytes = totalTrafficBytes,
            logType = logType,
            operator = operator,
            message = message,
            ovpnConfig = ovpnConfig
        )

        val lineQuality = ServerSorter.computeLineQualityScore(baseServer)
        val combined = ServerSorter.computeSessionsAndQualityScore(baseServer)

        return baseServer.copy(
            lineQualityScore = lineQuality,
            sessionsAndQualityScore = combined
        )
    }

    internal fun parseCsvRow(line: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == ',' && !inQuotes -> {
                    result.add(current.toString())
                    current.clear()
                }
                else -> current.append(ch)
            }
            i++
        }
        result.add(current.toString())
        return result
    }
}
