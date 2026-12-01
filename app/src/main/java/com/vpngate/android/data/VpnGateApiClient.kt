package com.vpngate.android.data

import com.vpngate.android.model.OvpnConfigInfo
import com.vpngate.android.model.VpnCredentials
import com.vpngate.android.model.VpnProtocol
import com.vpngate.android.model.VpnServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class VpnGateFetchResponse(
    val servers: List<VpnServer>,
    val skippedRows: Int,
    val sourceUrl: String,
    val rawCsv: String,
    val credentials: VpnCredentials,
    val htmlEnhancedCount: Int = 0
)

class VpnGateApiClient {

    companion object {
        private const val PRIMARY_API_HTTPS = "https://www.vpngate.net/api/iphone/"
        private const val PRIMARY_API_HTTP = "http://www.vpngate.net/api/iphone/"
        private const val SITE_HOME_URL = "https://www.vpngate.net/en/"
        private const val MIRRORS_PAGE_URL = "https://www.vpngate.net/en/sites.aspx"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 20_000
        private const val USER_AGENT = "VPNGate-Android-Client/2.0"
    }

    suspend fun fetchServersAndDefaults(): Result<VpnGateFetchResponse> = withContext(Dispatchers.IO) {
        val htmlDeferred = async {
            runCatching { downloadText(SITE_HOME_URL, timeoutMs = 12_000) }.getOrNull()
        }

        val siteHtml = htmlDeferred.await()
        val siteCredentials = if (!siteHtml.isNullOrBlank()) {
            VpnGateSiteDefaultsParser.parseDefaultCredentials(siteHtml)
        } else {
            VpnCredentials.siteDefault()
        }
        val htmlServers = if (!siteHtml.isNullOrBlank()) {
            VpnGateHtmlParser.parseDirectoryHtml(siteHtml, SITE_HOME_URL)
        } else {
            emptyList()
        }

        val candidateUrls = mutableListOf(PRIMARY_API_HTTPS, PRIMARY_API_HTTP)
        val errors = mutableListOf<String>()

        for (url in candidateUrls) {
            val attempt = tryFetchCsv(url, siteCredentials, htmlServers)
            if (attempt.isSuccess) return@withContext attempt
            errors.add("$url -> ${attempt.exceptionOrNull()?.message}")
        }

        // Fallback: dynamically check VPN Gate mirror sites list
        val mirrorUrls = fetchMirrorApiUrls()
        for (mirrorUrl in mirrorUrls.take(5)) {
            val attempt = tryFetchCsv(mirrorUrl, siteCredentials, htmlServers)
            if (attempt.isSuccess) return@withContext attempt
            errors.add("$mirrorUrl -> ${attempt.exceptionOrNull()?.message}")
        }

        // Last fallback: if CSV feed failed everywhere, still return HTML-crawled servers if available
        if (htmlServers.isNotEmpty()) {
            val merged = VpnGateHtmlParser.mergeCsvAndHtml(emptyList(), htmlServers, maxHtmlOnlyServers = 200)
            if (merged.isNotEmpty()) {
                return@withContext Result.success(
                    VpnGateFetchResponse(
                        servers = merged,
                        skippedRows = 0,
                        sourceUrl = SITE_HOME_URL,
                        rawCsv = "",
                        credentials = siteCredentials,
                        htmlEnhancedCount = htmlServers.size
                    )
                )
            }
        }

        Result.failure(
            IllegalStateException("Unable to retrieve VPN Gate server list. Attempts: ${errors.joinToString("; ")}")
        )
    }

    suspend fun fetchOvpnConfigOnDemand(
        server: VpnServer,
        targetProtocol: VpnProtocol,
        preferDirectIp: Boolean
    ): Result<OvpnConfigInfo> = withContext(Dispatchers.IO) {
        val pageUrl = server.openVpnDownloadPageUrl
            ?: return@withContext Result.failure(IllegalStateException("No OpenVPN download URL available for ${server.hostName}"))

        runCatching {
            val pageHtml = downloadText(pageUrl, timeoutMs = 10_000)
            val downloadUrls = VpnGateHtmlParser.extractOvpnDownloadUrls(pageHtml, pageUrl)
            if (downloadUrls.isEmpty()) error("No .ovpn download link found on VPN Gate page")

            val wantProto = if (targetProtocol == VpnProtocol.UDP) "udp=1" else "tcp=1"
            val wantHost = if (preferDirectIp && server.ip.isNotBlank()) server.ip else server.hostName

            val preferredUrl = downloadUrls.firstOrNull {
                it.contains(wantProto, ignoreCase = true) && it.contains(wantHost, ignoreCase = true)
            } ?: downloadUrls.firstOrNull {
                it.contains(wantProto, ignoreCase = true)
            } ?: downloadUrls.first()

            val rawOvpn = downloadText(preferredUrl, timeoutMs = 15_000)
            OvpnConfigDecoder.parseOvpnText(rawOvpn, fallbackHost = server.ip)
                ?: error("Downloaded .ovpn configuration could not be parsed")
        }
    }

    suspend fun fetchSiteDefaultCredentials(): VpnCredentials = withContext(Dispatchers.IO) {
        val html = runCatching { downloadText(SITE_HOME_URL, timeoutMs = 6_000) }.getOrNull()
        if (!html.isNullOrBlank()) {
            VpnGateSiteDefaultsParser.parseDefaultCredentials(html)
        } else {
            VpnCredentials.siteDefault()
        }
    }

    private fun fetchMirrorApiUrls(): List<String> {
        val html = runCatching { downloadText(MIRRORS_PAGE_URL, timeoutMs = 6_000) }.getOrNull()
            ?: return emptyList()
        return VpnGateSiteDefaultsParser.parseMirrorApiUrls(html)
    }

    private fun tryFetchCsv(
        url: String,
        credentials: VpnCredentials,
        htmlServers: List<HtmlParsedServerInfo>
    ): Result<VpnGateFetchResponse> {
        return runCatching {
            val body = downloadText(url, timeoutMs = READ_TIMEOUT_MS)
            if (!VpnGateCsvParser.isValidVpnGateCsv(body)) {
                error("Response is not a valid VPN Gate CSV feed")
            }
            val parsed = VpnGateCsvParser.parse(body)
            if (parsed.servers.isEmpty()) {
                error("CSV feed returned 0 valid OpenVPN servers")
            }
            val merged = VpnGateHtmlParser.mergeCsvAndHtml(parsed.servers, htmlServers)
            VpnGateFetchResponse(
                servers = merged,
                skippedRows = parsed.skippedRows,
                sourceUrl = url,
                rawCsv = body,
                credentials = credentials,
                htmlEnhancedCount = htmlServers.size
            )
        }
    }

    private fun downloadText(urlString: String, timeoutMs: Int): String {
        val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "text/csv,text/plain,text/html,*/*")
        }
        return try {
            val code = connection.responseCode
            if (code !in 200..299) {
                error("HTTP $code")
            }
            BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { reader ->
                reader.readText()
            }
        } finally {
            connection.disconnect()
        }
    }
}
