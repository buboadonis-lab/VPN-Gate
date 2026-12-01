package com.vpngate.android.data

import android.content.Context
import com.vpngate.android.model.BaselineConnectionMetrics
import com.vpngate.android.model.BenchmarkStatus
import com.vpngate.android.model.ConnectionHistoryEntry
import com.vpngate.android.model.ConnectionQualityGrade
import com.vpngate.android.model.CredentialSource
import com.vpngate.android.model.NetworkSettings
import com.vpngate.android.model.OvpnConfigInfo
import com.vpngate.android.model.ProtocolEndpoint
import com.vpngate.android.model.PublicIpInfo
import com.vpngate.android.model.ServerBenchmarkResult
import com.vpngate.android.model.SortOption
import com.vpngate.android.model.VpnCredentials
import com.vpngate.android.model.VpnProtocol
import com.vpngate.android.model.VpnServer
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class PersistedAppState(
    val servers: List<VpnServer> = emptyList(),
    val fetchedAtEpochMs: Long = 0L,
    val sourceUrl: String = "",
    val lastConnectedServerId: String? = null,
    val lastConnectedProtocol: VpnProtocol? = null,
    val lastConnectionWasActive: Boolean = false,
    val recentHistory: List<ConnectionHistoryEntry> = emptyList(),
    val publicIpInfo: PublicIpInfo? = null,
    val baselineMetrics: BaselineConnectionMetrics? = null,
    val benchmarks: Map<String, ServerBenchmarkResult> = emptyMap(),
    val credentials: VpnCredentials = VpnCredentials.siteDefault(),
    val networkSettings: NetworkSettings = NetworkSettings(),
    val sortOption: SortOption = SortOption.SESSIONS_AND_QUALITY
)

class AppStateStore(context: Context) {

    private val prefs = context.getSharedPreferences("vpngate_prefs", Context.MODE_PRIVATE)
    private val serversFile = File(context.filesDir, "vpngate_servers_state.json")
    private val historyFile = File(context.filesDir, "vpngate_history_state.json")
    private val benchmarksFile = File(context.filesDir, "vpngate_benchmarks_state.json")
    private val legacyCache = ServerCache(context)

    fun saveServers(servers: List<VpnServer>, fetchedAtEpochMs: Long, sourceUrl: String) {
        runCatching {
            val arr = JSONArray()
            servers.forEach { arr.put(serverToJson(it)) }
            serversFile.writeText(arr.toString(), Charsets.UTF_8)
            prefs.edit()
                .putLong(KEY_FETCHED_AT, fetchedAtEpochMs)
                .putString(KEY_SOURCE_URL, sourceUrl)
                .apply()
        }
    }

    fun saveRecentHistory(history: List<ConnectionHistoryEntry>) {
        runCatching {
            val arr = JSONArray()
            history.take(ConnectionHistoryEntry.MAX_HISTORY_ITEMS).forEach { entry ->
                arr.put(JSONObject().apply {
                    put("server", serverToJson(entry.server))
                    put("connectedProtocol", entry.connectedProtocol.name)
                    put("connectedAtEpochMs", entry.connectedAtEpochMs)
                    put("publicIpAtConnect", entry.publicIpAtConnect ?: "")
                    put("geoSummary", entry.geoSummary ?: "")
                })
            }
            historyFile.writeText(arr.toString(), Charsets.UTF_8)
        }
    }

    fun saveActiveConnectionMarker(serverId: String?, protocol: VpnProtocol?, isActive: Boolean) {
        prefs.edit()
            .putString(KEY_LAST_CONNECTED_ID, serverId)
            .putString(KEY_LAST_CONNECTED_PROTOCOL, protocol?.name)
            .putBoolean(KEY_LAST_CONNECTION_ACTIVE, isActive)
            .apply()
    }

    fun savePublicIpInfo(info: PublicIpInfo?) {
        val editor = prefs.edit()
        if (info == null || !info.hasData) {
            editor.remove(KEY_PUBLIC_IP_JSON)
        } else {
            val json = JSONObject().apply {
                put("ipAddress", info.ipAddress)
                put("country", info.country)
                put("countryCode", info.countryCode)
                put("region", info.region)
                put("city", info.city)
                put("isp", info.isp)
                put("provider", info.provider)
                put("fetchedAtEpochMs", info.fetchedAtEpochMs)
            }
            editor.putString(KEY_PUBLIC_IP_JSON, json.toString())
        }
        editor.apply()
    }

    fun saveBenchmarks(
        baseline: BaselineConnectionMetrics?,
        results: Map<String, ServerBenchmarkResult>
    ) {
        runCatching {
            val root = JSONObject()
            if (baseline != null) {
                root.put("baseline", JSONObject().apply {
                    put("latencyMs", baseline.latencyMs)
                    put("jitterMs", baseline.jitterMs)
                    put("downloadMbps", baseline.downloadMbps)
                    put("packetSuccessRate", baseline.packetSuccessRate)
                    put("networkType", baseline.networkType)
                    put("qualityGrade", baseline.qualityGrade.name)
                    put("measuredAtEpochMs", baseline.measuredAtEpochMs)
                    put("probeTarget", baseline.probeTarget)
                })
            }
            val mapArr = JSONArray()
            results.values.forEach { r ->
                mapArr.put(JSONObject().apply {
                    put("serverId", r.serverId)
                    put("status", r.status.name)
                    put("reachable", r.reachable)
                    put("measuredPingMs", r.measuredPingMs ?: -1)
                    put("measuredJitterMs", r.measuredJitterMs ?: -1)
                    put("packetLossPercent", r.packetLossPercent)
                    put("latencyOverheadMs", r.latencyOverheadMs ?: -1)
                    put("estimatedSpeedMbps", r.estimatedSpeedMbps)
                    put("speedRetentionPercent", r.speedRetentionPercent)
                    put("benchmarkScore", r.benchmarkScore)
                    put("recommendationLabel", r.recommendationLabel)
                    put("probeEndpoint", r.probeEndpoint)
                })
            }
            root.put("results", mapArr)
            benchmarksFile.writeText(root.toString(), Charsets.UTF_8)
        }
    }

    fun saveCredentials(credentials: VpnCredentials) {
        prefs.edit()
            .putString(KEY_USERNAME, credentials.username)
            .putString(KEY_PASSWORD, credentials.password)
            .putString(KEY_CRED_SOURCE, credentials.source.name)
            .putString(KEY_CRED_NOTICE, credentials.siteNotice)
            .apply()
    }

    fun saveNetworkSettings(settings: NetworkSettings) {
        prefs.edit()
            .putBoolean(KEY_USE_CUSTOM_DNS, settings.useCustomDns)
            .putString(KEY_PRIMARY_DNS, settings.primaryDns)
            .putString(KEY_SECONDARY_DNS, settings.secondaryDns)
            .putBoolean(KEY_USE_SNI_SPOOFING, settings.useSniSpoofing)
            .putString(KEY_SNI_HOSTNAME, settings.sniHostname)
            .putBoolean(KEY_PREFER_DIRECT_IP, settings.preferDirectIp)
            .putString(KEY_DEFAULT_PROTOCOL, settings.defaultProtocol?.name ?: "")
            .apply()
    }

    fun saveSortOption(sortOption: SortOption) {
        prefs.edit().putString(KEY_SORT_OPTION, sortOption.name).apply()
    }

    fun loadState(): PersistedAppState {
        var servers = loadServersJson()
        var fetchedAt = prefs.getLong(KEY_FETCHED_AT, 0L)
        var sourceUrl = prefs.getString(KEY_SOURCE_URL, "").orEmpty()

        // Migrate legacy CSV cache if JSON state hasn't been written yet
        if (servers.isEmpty()) {
            legacyCache.loadCachedFeed()?.let { legacy ->
                servers = legacy.servers
                fetchedAt = legacy.fetchedAtEpochMs
                sourceUrl = legacy.sourceUrl
            }
        }

        val lastConnProto = prefs.getString(KEY_LAST_CONNECTED_PROTOCOL, null)?.let { name ->
            runCatching { VpnProtocol.valueOf(name) }.getOrNull()
        }

        val sortOption = prefs.getString(KEY_SORT_OPTION, SortOption.SESSIONS_AND_QUALITY.name)?.let { name ->
            runCatching { SortOption.valueOf(name) }.getOrDefault(SortOption.SESSIONS_AND_QUALITY)
        } ?: SortOption.SESSIONS_AND_QUALITY

        val (baseline, benchmarks) = loadBenchmarksJson()

        return PersistedAppState(
            servers = servers,
            fetchedAtEpochMs = fetchedAt,
            sourceUrl = sourceUrl,
            lastConnectedServerId = prefs.getString(KEY_LAST_CONNECTED_ID, null),
            lastConnectedProtocol = lastConnProto,
            lastConnectionWasActive = prefs.getBoolean(KEY_LAST_CONNECTION_ACTIVE, false),
            recentHistory = loadHistoryJson(),
            publicIpInfo = loadPublicIpJson(),
            baselineMetrics = baseline,
            benchmarks = benchmarks,
            credentials = loadCredentials(),
            networkSettings = loadNetworkSettings(),
            sortOption = sortOption
        )
    }

    private fun loadCredentials(): VpnCredentials {
        val username = prefs.getString(KEY_USERNAME, null)
        val password = prefs.getString(KEY_PASSWORD, null)
        if (username.isNullOrBlank() || password.isNullOrBlank()) {
            return legacyCache.loadCredentials()
        }
        val source = runCatching {
            CredentialSource.valueOf(prefs.getString(KEY_CRED_SOURCE, CredentialSource.SITE_DEFAULT.name)!!)
        }.getOrDefault(CredentialSource.SITE_DEFAULT)
        val notice = prefs.getString(KEY_CRED_NOTICE, VpnCredentials.DEFAULT_SITE_NOTICE)
            ?: VpnCredentials.DEFAULT_SITE_NOTICE
        return VpnCredentials(username = username, password = password, source = source, siteNotice = notice)
    }

    private fun loadNetworkSettings(): NetworkSettings {
        val defaultProtoName = prefs.getString(KEY_DEFAULT_PROTOCOL, "").orEmpty()
        val defaultProto = defaultProtoName.takeIf { it.isNotBlank() }?.let {
            runCatching { VpnProtocol.valueOf(it) }.getOrNull()
        }
        return NetworkSettings(
            useCustomDns = prefs.getBoolean(KEY_USE_CUSTOM_DNS, false),
            primaryDns = prefs.getString(KEY_PRIMARY_DNS, "1.1.1.1") ?: "1.1.1.1",
            secondaryDns = prefs.getString(KEY_SECONDARY_DNS, "8.8.8.8") ?: "8.8.8.8",
            useSniSpoofing = prefs.getBoolean(KEY_USE_SNI_SPOOFING, false),
            sniHostname = prefs.getString(KEY_SNI_HOSTNAME, "www.cloudflare.com") ?: "www.cloudflare.com",
            preferDirectIp = prefs.getBoolean(KEY_PREFER_DIRECT_IP, true),
            defaultProtocol = defaultProto
        )
    }

    private fun loadServersJson(): List<VpnServer> {
        if (!serversFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(serversFile.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    jsonToServer(arr.getJSONObject(i))?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun loadHistoryJson(): List<ConnectionHistoryEntry> {
        if (!historyFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(historyFile.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val server = jsonToServer(obj.optJSONObject("server")) ?: continue
                    val protoName = obj.optString("connectedProtocol", server.selectedProtocol.name)
                    val proto = runCatching { VpnProtocol.valueOf(protoName) }.getOrDefault(server.selectedProtocol)
                    add(
                        ConnectionHistoryEntry(
                            server = server,
                            connectedProtocol = proto,
                            connectedAtEpochMs = obj.optLong("connectedAtEpochMs", 0L),
                            publicIpAtConnect = obj.optString("publicIpAtConnect").takeIf { it.isNotBlank() },
                            geoSummary = obj.optString("geoSummary").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }.take(ConnectionHistoryEntry.MAX_HISTORY_ITEMS)
        }.getOrDefault(emptyList())
    }

    private fun loadPublicIpJson(): PublicIpInfo? {
        val raw = prefs.getString(KEY_PUBLIC_IP_JSON, null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            PublicIpInfo(
                ipAddress = obj.optString("ipAddress"),
                country = obj.optString("country"),
                countryCode = obj.optString("countryCode"),
                region = obj.optString("region"),
                city = obj.optString("city"),
                isp = obj.optString("isp"),
                provider = obj.optString("provider"),
                fetchedAtEpochMs = obj.optLong("fetchedAtEpochMs", 0L)
            )
        }.getOrNull()?.takeIf { it.hasData }
    }

    private fun loadBenchmarksJson(): Pair<BaselineConnectionMetrics?, Map<String, ServerBenchmarkResult>> {
        if (!benchmarksFile.exists()) return null to emptyMap()
        return runCatching {
            val root = JSONObject(benchmarksFile.readText(Charsets.UTF_8))
            val bObj = root.optJSONObject("baseline")
            val baseline = bObj?.let {
                val grade = runCatching {
                    ConnectionQualityGrade.valueOf(it.optString("qualityGrade", ConnectionQualityGrade.GOOD.name))
                }.getOrDefault(ConnectionQualityGrade.GOOD)
                BaselineConnectionMetrics(
                    latencyMs = it.optInt("latencyMs", 0),
                    jitterMs = it.optInt("jitterMs", 0),
                    downloadMbps = it.optDouble("downloadMbps", 0.0),
                    packetSuccessRate = it.optDouble("packetSuccessRate", 0.0),
                    networkType = it.optString("networkType", "Unknown"),
                    qualityGrade = grade,
                    measuredAtEpochMs = it.optLong("measuredAtEpochMs", 0L),
                    probeTarget = it.optString("probeTarget", "")
                )
            }
            val map = mutableMapOf<String, ServerBenchmarkResult>()
            val arr = root.optJSONArray("results")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.optString("serverId")
                    if (id.isBlank()) continue
                    val status = runCatching {
                        BenchmarkStatus.valueOf(o.optString("status", BenchmarkStatus.UNTESTED.name))
                    }.getOrDefault(BenchmarkStatus.UNTESTED)
                    map[id] = ServerBenchmarkResult(
                        serverId = id,
                        status = status,
                        reachable = o.optBoolean("reachable", false),
                        measuredPingMs = o.optInt("measuredPingMs", -1).takeIf { v -> v >= 0 },
                        measuredJitterMs = o.optInt("measuredJitterMs", -1).takeIf { v -> v >= 0 },
                        packetLossPercent = o.optInt("packetLossPercent", 0),
                        latencyOverheadMs = o.optInt("latencyOverheadMs", -1).takeIf { v -> v >= 0 },
                        estimatedSpeedMbps = o.optDouble("estimatedSpeedMbps", 0.0),
                        speedRetentionPercent = o.optInt("speedRetentionPercent", 0),
                        benchmarkScore = o.optDouble("benchmarkScore", 0.0),
                        recommendationLabel = o.optString("recommendationLabel", ""),
                        probeEndpoint = o.optString("probeEndpoint", "")
                    )
                }
            }
            baseline to map
        }.getOrDefault(null to emptyMap())
    }

    private fun serverToJson(s: VpnServer): JSONObject = JSONObject().apply {
        put("hostName", s.hostName)
        put("ip", s.ip)
        put("score", s.score)
        put("pingMs", s.pingMs ?: -1)
        put("speedBps", s.speedBps)
        put("countryLong", s.countryLong)
        put("countryShort", s.countryShort)
        put("numVpnSessions", s.numVpnSessions)
        put("uptimeMs", s.uptimeMs)
        put("totalUsers", s.totalUsers)
        put("totalTrafficBytes", s.totalTrafficBytes)
        put("logType", s.logType)
        put("operator", s.operator)
        put("message", s.message)
        put("lineQualityScore", s.lineQualityScore)
        put("sessionsAndQualityScore", s.sessionsAndQualityScore)
        put("selectedProtocol", s.selectedProtocol.name)
        put("openVpnDownloadPageUrl", s.openVpnDownloadPageUrl ?: "")
        put("sstpHostname", s.sstpHostname ?: "")
        put("sstpPort", s.sstpPort ?: -1)
        put("sslVpnPort", s.sslVpnPort ?: -1)
        put("l2tpSupported", s.l2tpSupported)
        put("isManual", s.isManual)
        put("isEdited", s.isEdited)
        put("customUsername", s.customUsername ?: "")
        put("customPassword", s.customPassword ?: "")
        put("ipsecPsk", s.ipsecPsk ?: "")
        put("customDnsOverride", s.customDnsOverride ?: "")
        put("customSniOverride", s.customSniOverride ?: "")
        put("stableId", s.stableId ?: s.id)
        put("ovpnConfig", JSONObject().apply {
            put("rawConfig", s.ovpnConfig.rawConfig)
            put("protocol", s.ovpnConfig.protocol.name)
            put("remoteHost", s.ovpnConfig.remoteHost)
            put("remotePort", s.ovpnConfig.remotePort)
            put("cipher", s.ovpnConfig.cipher ?: "")
            put("authAlgorithm", s.ovpnConfig.authAlgorithm ?: "")
            put("hasAuthUserPassDirective", s.ovpnConfig.hasAuthUserPassDirective)
        })
        val epArr = JSONArray()
        s.supportedProtocols.forEach { ep ->
            epArr.put(JSONObject().apply {
                put("protocol", ep.protocol.name)
                put("port", ep.port)
                put("hostname", ep.hostname)
                put("extraNote", ep.extraNote)
            })
        }
        put("supportedProtocols", epArr)
    }

    private fun jsonToServer(o: JSONObject?): VpnServer? {
        if (o == null) return null
        val ovpnObj = o.optJSONObject("ovpnConfig") ?: return null
        val ovpnProto = runCatching {
            VpnProtocol.valueOf(ovpnObj.optString("protocol", VpnProtocol.TCP.name))
        }.getOrDefault(VpnProtocol.TCP)
        val ovpn = OvpnConfigInfo(
            rawConfig = ovpnObj.optString("rawConfig"),
            protocol = ovpnProto,
            remoteHost = ovpnObj.optString("remoteHost"),
            remotePort = ovpnObj.optInt("remotePort", 443),
            cipher = ovpnObj.optString("cipher").takeIf { it.isNotBlank() },
            authAlgorithm = ovpnObj.optString("authAlgorithm").takeIf { it.isNotBlank() },
            hasAuthUserPassDirective = ovpnObj.optBoolean("hasAuthUserPassDirective", true)
        )
        val endpoints = mutableListOf<ProtocolEndpoint>()
        val epArr = o.optJSONArray("supportedProtocols")
        if (epArr != null) {
            for (i in 0 until epArr.length()) {
                val epObj = epArr.getJSONObject(i)
                val proto = runCatching {
                    VpnProtocol.valueOf(epObj.optString("protocol", VpnProtocol.TCP.name))
                }.getOrDefault(VpnProtocol.TCP)
                endpoints.add(
                    ProtocolEndpoint(
                        protocol = proto,
                        port = epObj.optInt("port", 443),
                        hostname = epObj.optString("hostname"),
                        extraNote = epObj.optString("extraNote")
                    )
                )
            }
        }
        val selectedProtocol = runCatching {
            VpnProtocol.valueOf(o.optString("selectedProtocol", ovpnProto.name))
        }.getOrDefault(ovpnProto)

        return VpnServer(
            hostName = o.optString("hostName"),
            ip = o.optString("ip"),
            score = o.optLong("score", 0L),
            pingMs = o.optInt("pingMs", -1).takeIf { it > 0 },
            speedBps = o.optLong("speedBps", 0L),
            countryLong = o.optString("countryLong", "Unknown"),
            countryShort = o.optString("countryShort", "??"),
            numVpnSessions = o.optInt("numVpnSessions", 0),
            uptimeMs = o.optLong("uptimeMs", 0L),
            totalUsers = o.optLong("totalUsers", 0L),
            totalTrafficBytes = o.optLong("totalTrafficBytes", 0L),
            logType = o.optString("logType", "Unknown"),
            operator = o.optString("operator"),
            message = o.optString("message"),
            ovpnConfig = ovpn,
            lineQualityScore = o.optDouble("lineQualityScore", 0.0),
            sessionsAndQualityScore = o.optDouble("sessionsAndQualityScore", 0.0),
            supportedProtocols = endpoints,
            selectedProtocol = selectedProtocol,
            openVpnDownloadPageUrl = o.optString("openVpnDownloadPageUrl").takeIf { it.isNotBlank() },
            sstpHostname = o.optString("sstpHostname").takeIf { it.isNotBlank() },
            sstpPort = o.optInt("sstpPort", -1).takeIf { it > 0 },
            sslVpnPort = o.optInt("sslVpnPort", -1).takeIf { it > 0 },
            l2tpSupported = o.optBoolean("l2tpSupported", false),
            isManual = o.optBoolean("isManual", false),
            isEdited = o.optBoolean("isEdited", false),
            customUsername = o.optString("customUsername").takeIf { it.isNotBlank() },
            customPassword = o.optString("customPassword").takeIf { it.isNotBlank() },
            ipsecPsk = o.optString("ipsecPsk").takeIf { it.isNotBlank() },
            customDnsOverride = o.optString("customDnsOverride").takeIf { it.isNotBlank() },
            customSniOverride = o.optString("customSniOverride").takeIf { it.isNotBlank() },
            stableId = o.optString("stableId").takeIf { it.isNotBlank() }
        )
    }

    companion object {
        private const val KEY_FETCHED_AT = "feed_fetched_at"
        private const val KEY_SOURCE_URL = "feed_source_url"
        private const val KEY_LAST_CONNECTED_ID = "last_connected_id"
        private const val KEY_LAST_CONNECTED_PROTOCOL = "last_connected_protocol"
        private const val KEY_LAST_CONNECTION_ACTIVE = "last_connection_active"
        private const val KEY_PUBLIC_IP_JSON = "public_ip_json"
        private const val KEY_USERNAME = "vpn_username"
        private const val KEY_PASSWORD = "vpn_password"
        private const val KEY_CRED_SOURCE = "vpn_cred_source"
        private const val KEY_CRED_NOTICE = "vpn_cred_notice"
        private const val KEY_USE_CUSTOM_DNS = "use_custom_dns"
        private const val KEY_PRIMARY_DNS = "primary_dns"
        private const val KEY_SECONDARY_DNS = "secondary_dns"
        private const val KEY_USE_SNI_SPOOFING = "use_sni_spoofing"
        private const val KEY_SNI_HOSTNAME = "sni_hostname"
        private const val KEY_PREFER_DIRECT_IP = "prefer_direct_ip"
        private const val KEY_DEFAULT_PROTOCOL = "default_protocol"
        private const val KEY_SORT_OPTION = "sort_option"
    }
}
