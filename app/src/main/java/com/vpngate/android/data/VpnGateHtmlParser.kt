package com.vpngate.android.data

import com.vpngate.android.benchmark.ServerSorter
import com.vpngate.android.model.OvpnConfigInfo
import com.vpngate.android.model.ProtocolEndpoint
import com.vpngate.android.model.VpnProtocol
import com.vpngate.android.model.VpnServer
import java.util.Locale

data class HtmlParsedServerInfo(
    val hostName: String,
    val ip: String,
    val countryLong: String,
    val countryShort: String,
    val numVpnSessions: Int,
    val uptimeMs: Long,
    val totalUsers: Long,
    val speedBps: Long,
    val pingMs: Int?,
    val totalTrafficBytes: Long,
    val logType: String,
    val operator: String,
    val score: Long,
    val sslVpnTcpPort: Int?,
    val sslVpnUdpSupported: Boolean,
    val l2tpSupported: Boolean,
    val openVpnTcpPort: Int?,
    val openVpnUdpPort: Int?,
    val openVpnPageUrl: String?,
    val sstpSupported: Boolean,
    val sstpHostname: String?,
    val sstpPort: Int?
) {
    fun toEndpoints(): List<ProtocolEndpoint> {
        val list = mutableListOf<ProtocolEndpoint>()
        if (openVpnTcpPort != null && openVpnTcpPort > 0) {
            list.add(ProtocolEndpoint(VpnProtocol.TCP, openVpnTcpPort, ip))
        }
        if (openVpnUdpPort != null && openVpnUdpPort > 0) {
            list.add(ProtocolEndpoint(VpnProtocol.UDP, openVpnUdpPort, ip))
        }
        if (sstpSupported) {
            val host = sstpHostname?.takeIf { it.isNotBlank() } ?: hostName.ifBlank { ip }
            val port = sstpPort ?: sslVpnTcpPort ?: 443
            list.add(ProtocolEndpoint(VpnProtocol.MS_SSTP, port, host))
        }
        if (sslVpnTcpPort != null && sslVpnTcpPort > 0) {
            val note = if (sslVpnUdpSupported) "TCP + UDP" else "TCP"
            list.add(ProtocolEndpoint(VpnProtocol.SSL_VPN, sslVpnTcpPort, hostName.ifBlank { ip }, note))
        }
        if (l2tpSupported) {
            list.add(ProtocolEndpoint(VpnProtocol.L2TP_IPSEC, 1701, ip, "PSK: vpn"))
        }
        return list
    }
}

object VpnGateHtmlParser {

    private val TD_REGEX = Regex("<td[^>]*>(.*?)</td>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val TAG_REGEX = Regex("<[^>]+>")
    private val FLAG_REGEX = Regex("flags/([A-Za-z]{2})\\.png", RegexOption.IGNORE_CASE)
    private val IP_REGEX = Regex("\\b((?:\\d{1,3}\\.){3}\\d{1,3})\\b")
    private val SESSIONS_REGEX = Regex("(\\d[\\d,]*)\\s*sessions?", RegexOption.IGNORE_CASE)
    private val SPEED_REGEX = Regex("([\\d,]+(?:\\.\\d+)?)\\s*Mbps", RegexOption.IGNORE_CASE)
    private val PING_REGEX = Regex("Ping:\\s*(\\d+)\\s*ms", RegexOption.IGNORE_CASE)
    private val TRAFFIC_REGEX = Regex("([\\d,]+(?:\\.\\d+)?)\\s*GB", RegexOption.IGNORE_CASE)
    private val USERS_REGEX = Regex("Total\\s+([\\d,]+)\\s+users", RegexOption.IGNORE_CASE)
    private val UPTIME_REGEX = Regex("(\\d+)\\s*(days?|hours?|mins?|minutes?|secs?)", RegexOption.IGNORE_CASE)
    private val LOGGING_REGEX = Regex("Logging\\s+policy:\\s*([^\\n<]+)", RegexOption.IGNORE_CASE)
    private val TCP_PORT_REGEX = Regex("TCP:\\s*(\\d+)", RegexOption.IGNORE_CASE)
    private val UDP_PORT_REGEX = Regex("UDP:\\s*(\\d+)", RegexOption.IGNORE_CASE)
    private val OPENVPN_LINK_REGEX = Regex("href=['\"]?([^'\">\\s]*do_openvpn\\.aspx[^'\">\\s]*)", RegexOption.IGNORE_CASE)
    private val SSTP_HOST_REGEX = Regex("SSTP\\s+Hostname\\s*:?\\s*(?:<[^>]*>|\\s)*([a-zA-Z0-9.\\-]+)(?::(\\d+))?", RegexOption.IGNORE_CASE)
    private val OVPN_DOWNLOAD_LINK_REGEX = Regex("href=['\"]?([^'\">\\s]*openvpn_download\\.aspx[^'\">\\s]*)", RegexOption.IGNORE_CASE)

    /**
     * Linear O(N) leaf-<tr> extractor that works accurately even when vpngate.net wraps
     * the server table inside multiple nested layout <table>/<tr> elements.
     */
    internal fun extractLeafTableRows(html: String): List<String> {
        val rows = mutableListOf<String>()
        val lower = html.lowercase(Locale.US)
        val stack = ArrayDeque<Int>()
        var idx = 0
        val n = lower.length

        while (idx < n) {
            val openTr = lower.indexOf("<tr", idx)
            val closeTr = lower.indexOf("</tr>", idx)

            if (openTr == -1 && closeTr == -1) break

            if (openTr != -1 && (closeTr == -1 || openTr < closeTr)) {
                val afterTag = openTr + 3
                val isValidTag = afterTag < n && (lower[afterTag] == '>' || lower[afterTag].isWhitespace())
                if (isValidTag) {
                    val tagEnd = lower.indexOf('>', afterTag)
                    if (tagEnd == -1) break
                    stack.addLast(tagEnd + 1)
                    idx = tagEnd + 1
                } else {
                    idx = afterTag
                }
            } else {
                val start = stack.removeLastOrNull()
                if (start != null && closeTr > start) {
                    val content = html.substring(start, closeTr)
                    // Only treat as a leaf row if it doesn't wrap an inner table
                    if (!content.contains("<table", ignoreCase = true)) {
                        rows.add(content)
                    }
                }
                idx = closeTr + 5
            }
        }
        return rows
    }

    fun parseDirectoryHtml(html: String, baseUrl: String = "https://www.vpngate.net/en/"): List<HtmlParsedServerInfo> {
        if (html.isBlank()) return emptyList()
        val baseRoot = extractBaseRoot(baseUrl)
        val results = mutableListOf<HtmlParsedServerInfo>()

        for (rowHtml in extractLeafTableRows(html)) {
            if (!rowHtml.contains("do_openvpn.aspx", ignoreCase = true) &&
                !rowHtml.contains("howto_softether.aspx", ignoreCase = true) &&
                !rowHtml.contains("howto_sstp.aspx", ignoreCase = true)
            ) {
                continue
            }

            val cells = TD_REGEX.findAll(rowHtml).map { it.groupValues[1] }.toList()
            if (cells.size < 9) continue

            val parsed = parseRowCells(cells, baseRoot) ?: continue
            results.add(parsed)
        }

        return results.distinctBy { "${it.hostName}|${it.ip}" }
    }

    private fun parseRowCells(cells: List<String>, baseRoot: String): HtmlParsedServerInfo? {
        val countryCell = cells[0]
        val hostCell = cells[1]
        val sessionCell = cells[2]
        val qualityCell = cells[3]
        val sslCell = cells[4]
        val l2tpCell = cells[5]
        val ovpnCell = cells[6]
        val sstpCell = cells[7]
        val operatorCell = cells[8]
        val scoreCell = cells.getOrNull(9).orEmpty()

        val ip = IP_REGEX.find(stripTags(hostCell))?.groupValues?.get(1) ?: return null
        val hostLines = cleanLines(hostCell)
        val hostName = hostLines.firstOrNull { it != ip && !it.startsWith("(") }
            ?: hostLines.firstOrNull()
            ?: ip

        val countryShort = FLAG_REGEX.find(countryCell)?.groupValues?.get(1)?.uppercase(Locale.US) ?: "??"
        val countryLong = cleanLines(countryCell).lastOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"

        val sessionText = stripTags(sessionCell)
        val numSessions = SESSIONS_REGEX.find(sessionText)?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull() ?: 0
        val totalUsers = USERS_REGEX.find(sessionText)?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull() ?: 0L
        val uptimeMs = parseUptimeMs(sessionText)

        val qualityText = stripTags(qualityCell)
        val speedMbps = SPEED_REGEX.find(qualityText)?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull() ?: 0.0
        val speedBps = (speedMbps * 1_000_000.0).toLong()
        val pingMs = PING_REGEX.find(qualityText)?.groupValues?.get(1)?.toIntOrNull()
        val trafficGb = TRAFFIC_REGEX.find(qualityText)?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull() ?: 0.0
        val totalTrafficBytes = (trafficGb * 1_000_000_000.0).toLong()
        val logType = LOGGING_REGEX.find(qualityText)?.groupValues?.get(1)?.trim()?.ifBlank { "Unknown" } ?: "Unknown"

        val sslText = stripTags(sslCell)
        val sslSupported = sslCell.contains("howto_softether.aspx", ignoreCase = true)
        val sslTcpPort = if (sslSupported) TCP_PORT_REGEX.find(sslText)?.groupValues?.get(1)?.toIntOrNull() ?: 443 else null
        val sslUdpSupported = sslSupported && sslText.contains("UDP: Supported", ignoreCase = true)

        val l2tpSupported = l2tpCell.contains("howto_l2tp.aspx", ignoreCase = true)

        val ovpnText = stripTags(ovpnCell)
        val rawOvpnLink = OPENVPN_LINK_REGEX.find(ovpnCell)?.groupValues?.get(1)?.replace("&amp;", "&")
        val openVpnPageUrl = rawOvpnLink?.let { resolveUrl(baseRoot, it) }
        val openVpnTcpPort = TCP_PORT_REGEX.find(ovpnText)?.groupValues?.get(1)?.toIntOrNull()
        val openVpnUdpPort = UDP_PORT_REGEX.find(ovpnText)?.groupValues?.get(1)?.toIntOrNull()

        val sstpSupported = sstpCell.contains("howto_sstp.aspx", ignoreCase = true)
        val sstpMatch = SSTP_HOST_REGEX.find(sstpCell)
        val sstpHostname = sstpMatch?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
        val sstpPort = sstpMatch?.groupValues?.getOrNull(2)?.toIntOrNull() ?: if (sstpSupported) sslTcpPort ?: 443 else null

        val operator = cleanLines(operatorCell).joinToString(" ").removePrefix("By ").trim()
        val score = stripTags(scoreCell).replace(",", "").trim().toLongOrNull() ?: 0L

        return HtmlParsedServerInfo(
            hostName = hostName,
            ip = ip,
            countryLong = countryLong,
            countryShort = countryShort,
            numVpnSessions = numSessions,
            uptimeMs = uptimeMs,
            totalUsers = totalUsers,
            speedBps = speedBps,
            pingMs = pingMs,
            totalTrafficBytes = totalTrafficBytes,
            logType = logType,
            operator = operator,
            score = score,
            sslVpnTcpPort = sslTcpPort,
            sslVpnUdpSupported = sslUdpSupported,
            l2tpSupported = l2tpSupported,
            openVpnTcpPort = openVpnTcpPort,
            openVpnUdpPort = openVpnUdpPort,
            openVpnPageUrl = openVpnPageUrl,
            sstpSupported = sstpSupported,
            sstpHostname = sstpHostname,
            sstpPort = sstpPort
        )
    }

    fun mergeCsvAndHtml(
        csvServers: List<VpnServer>,
        htmlServers: List<HtmlParsedServerInfo>,
        maxHtmlOnlyServers: Int = 150
    ): List<VpnServer> {
        if (htmlServers.isEmpty()) return csvServers

        val htmlByIp = htmlServers.associateBy { it.ip }
        val htmlByHost = htmlServers.associateBy { it.hostName.lowercase(Locale.US) }
        val matchedIps = mutableSetOf<String>()

        val mergedCsv = csvServers.map { server ->
            val html = htmlByIp[server.ip] ?: htmlByHost[server.hostName.lowercase(Locale.US)]
            if (html == null) {
                server
            } else {
                matchedIps.add(html.ip)
                val combinedEndpoints = buildList {
                    add(ProtocolEndpoint(server.ovpnConfig.protocol, server.ovpnConfig.remotePort, server.ovpnConfig.remoteHost))
                    html.toEndpoints().forEach { ep ->
                        if (none { it.protocol == ep.protocol && it.port == ep.port }) {
                            add(ep)
                        }
                    }
                }
                server.copy(
                    supportedProtocols = combinedEndpoints,
                    openVpnDownloadPageUrl = html.openVpnPageUrl ?: server.openVpnDownloadPageUrl,
                    sstpHostname = html.sstpHostname ?: server.sstpHostname,
                    sstpPort = html.sstpPort ?: server.sstpPort,
                    sslVpnPort = html.sslVpnTcpPort ?: server.sslVpnPort,
                    l2tpSupported = html.l2tpSupported || server.l2tpSupported
                )
            }
        }

        val extraHtmlServers = htmlServers
            .asSequence()
            .filter { it.ip !in matchedIps }
            .take(maxHtmlOnlyServers)
            .map { html ->
                val endpoints = html.toEndpoints()
                val defaultEp = endpoints.firstOrNull()
                    ?: ProtocolEndpoint(VpnProtocol.MS_SSTP, 443, html.hostName.ifBlank { html.ip })
                val stubOvpn = OvpnConfigInfo(
                    rawConfig = "",
                    protocol = if (defaultEp.protocol.isOpenVpn) defaultEp.protocol else VpnProtocol.TCP,
                    remoteHost = html.ip,
                    remotePort = html.openVpnTcpPort ?: html.openVpnUdpPort ?: defaultEp.port,
                    cipher = null,
                    authAlgorithm = null,
                    hasAuthUserPassDirective = true
                )
                val base = VpnServer(
                    hostName = html.hostName,
                    ip = html.ip,
                    score = html.score,
                    pingMs = html.pingMs,
                    speedBps = html.speedBps,
                    countryLong = html.countryLong,
                    countryShort = html.countryShort,
                    numVpnSessions = html.numVpnSessions,
                    uptimeMs = html.uptimeMs,
                    totalUsers = html.totalUsers,
                    totalTrafficBytes = html.totalTrafficBytes,
                    logType = html.logType,
                    operator = html.operator,
                    message = "",
                    ovpnConfig = stubOvpn,
                    supportedProtocols = endpoints,
                    selectedProtocol = defaultEp.protocol,
                    openVpnDownloadPageUrl = html.openVpnPageUrl,
                    sstpHostname = html.sstpHostname,
                    sstpPort = html.sstpPort,
                    sslVpnPort = html.sslVpnTcpPort,
                    l2tpSupported = html.l2tpSupported
                )
                base.copy(
                    lineQualityScore = ServerSorter.computeLineQualityScore(base),
                    sessionsAndQualityScore = ServerSorter.computeSessionsAndQualityScore(base)
                )
            }
            .toList()

        return (mergedCsv + extraHtmlServers).distinctBy { it.id }
    }

    fun extractOvpnDownloadUrls(doOpenVpnHtml: String, baseUrl: String = "https://www.vpngate.net/en/"): List<String> {
        val baseRoot = extractBaseRoot(baseUrl)
        return OVPN_DOWNLOAD_LINK_REGEX.findAll(doOpenVpnHtml)
            .map { resolveUrl(baseRoot, it.groupValues[1].replace("&amp;", "&")) }
            .distinct()
            .toList()
    }

    private fun parseUptimeMs(text: String): Long {
        val match = UPTIME_REGEX.find(text) ?: return 0L
        val value = match.groupValues[1].toLongOrNull() ?: return 0L
        val unit = match.groupValues[2].lowercase(Locale.US)
        return when {
            unit.startsWith("day") -> value * 86_400_000L
            unit.startsWith("hour") -> value * 3_600_000L
            unit.startsWith("min") -> value * 60_000L
            else -> value * 1_000L
        }
    }

    private fun stripTags(html: String): String {
        return html
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(TAG_REGEX, " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
    }

    private fun cleanLines(html: String): List<String> {
        return stripTags(html)
            .lineSequence()
            .map { it.trim().replace(Regex("\\s+"), " ") }
            .filter { it.isNotBlank() }
            .toList()
    }

    private fun extractBaseRoot(url: String): String {
        val idx = url.indexOf('/', startIndex = url.indexOf("://").let { if (it >= 0) it + 3 else 0 })
        return if (idx > 0) url.substring(0, idx) else "https://www.vpngate.net"
    }

    private fun resolveUrl(baseRoot: String, path: String): String {
        return when {
            path.startsWith("http://") || path.startsWith("https://") -> path
            path.startsWith("/") -> "$baseRoot$path"
            else -> "$baseRoot/en/$path"
        }
    }
}
