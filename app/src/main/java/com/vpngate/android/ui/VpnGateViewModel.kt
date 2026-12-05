package com.vpngate.android.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vpngate.android.benchmark.NetworkQualityBenchmark
import com.vpngate.android.benchmark.ServerSorter
import com.vpngate.android.data.AppStateStore
import com.vpngate.android.data.PublicIpLookupClient
import com.vpngate.android.data.VpnGateApiClient
import com.vpngate.android.model.BaselineConnectionMetrics
import com.vpngate.android.model.BenchmarkStatus
import com.vpngate.android.model.BenchmarkedVpnServer
import com.vpngate.android.model.ConnectionHistoryEntry
import com.vpngate.android.model.CredentialSource
import com.vpngate.android.model.NetworkSettings
import com.vpngate.android.model.PublicIpInfo
import com.vpngate.android.model.ServerBenchmarkResult
import com.vpngate.android.model.SortOption
import com.vpngate.android.model.TunnelBenchmarkComparison
import com.vpngate.android.model.VpnCredentials
import com.vpngate.android.model.VpnProtocol
import com.vpngate.android.model.VpnServer
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PipelineStage {
    IDLE,
    FETCHING_SERVERS,
    SORTED_INITIAL,
    MEASURING_BASELINE,
    BENCHMARKING_SERVERS,
    READY,
    ERROR
}

enum class ProtocolFilter(val label: String) {
    ALL("All"),
    OPENVPN_TCP("OpenVPN TCP"),
    OPENVPN_UDP("OpenVPN UDP"),
    MS_SSTP("MS-SSTP"),
    SSL_VPN("SSL-VPN"),
    L2TP_IPSEC("L2TP/IPsec"),
    IKEV2_IPSEC("IKEv2"),
    MANUAL("Manual")
}

data class VpnGateUiState(
    val stage: PipelineStage = PipelineStage.IDLE,
    val stageMessage: String = "Manual mode: tap Fetch to retrieve VPN Gate configurations.",
    val sourceUrl: String? = null,
    val lastFetchedAtMs: Long = 0L,
    val totalServersRetrieved: Int = 0,
    val benchmarkCompletedCount: Int = 0,
    val benchmarkTargetCount: Int = 0,
    val allServers: List<VpnServer> = emptyList(),
    val benchmarkResults: Map<String, ServerBenchmarkResult> = emptyMap(),
    val baselineMetrics: BaselineConnectionMetrics? = null,
    val tunnelComparison: TunnelBenchmarkComparison? = null,
    val isTestingTunnel: Boolean = false,
    val credentials: VpnCredentials = VpnCredentials.siteDefault(),
    val networkSettings: NetworkSettings = NetworkSettings(),
    val recentHistory: List<ConnectionHistoryEntry> = emptyList(),
    val lastConnectedServerId: String? = null,
    val lastConnectedProtocol: VpnProtocol? = null,
    val lastConnectionWasActive: Boolean = false,
    val publicIpInfo: PublicIpInfo? = null,
    val sortOption: SortOption = SortOption.SESSIONS_AND_QUALITY,
    val userSelectedSort: Boolean = false,
    val protocolFilter: ProtocolFilter = ProtocolFilter.ALL,
    val reachableOnly: Boolean = false,
    val selectedCountry: String? = null,
    val searchQuery: String = "",
    val errorBanner: String? = null,
    val selectedServerForDetails: BenchmarkedVpnServer? = null,
    val showCredentialsDialog: Boolean = false,
    val showNetworkSettingsDialog: Boolean = false,
    val editorTargetServer: VpnServer? = null,
    val showEditorDialog: Boolean = false
) {
    val availableCountries: List<String>
        get() = allServers.map { it.countryLong }.distinct().sorted()

    val lastConnectedServer: VpnServer?
        get() = allServers.firstOrNull { it.id == lastConnectedServerId }
            ?: recentHistory.firstOrNull()?.server

    val displayedServers: List<BenchmarkedVpnServer>
        get() {
            val paired = allServers.map { server ->
                BenchmarkedVpnServer(
                    server = server,
                    benchmark = benchmarkResults[server.id] ?: ServerBenchmarkResult.untested(server)
                )
            }

            val filtered = paired.filter { item ->
                val protocols = item.server.effectiveProtocols.map { it.protocol }
                val matchesProtocol = when (protocolFilter) {
                    ProtocolFilter.ALL -> true
                    ProtocolFilter.OPENVPN_TCP -> VpnProtocol.TCP in protocols || item.server.selectedProtocol == VpnProtocol.TCP
                    ProtocolFilter.OPENVPN_UDP -> VpnProtocol.UDP in protocols || item.server.selectedProtocol == VpnProtocol.UDP
                    ProtocolFilter.MS_SSTP -> VpnProtocol.MS_SSTP in protocols || item.server.selectedProtocol == VpnProtocol.MS_SSTP
                    ProtocolFilter.SSL_VPN -> VpnProtocol.SSL_VPN in protocols || item.server.selectedProtocol == VpnProtocol.SSL_VPN
                    ProtocolFilter.L2TP_IPSEC -> VpnProtocol.L2TP_IPSEC in protocols || item.server.l2tpSupported || item.server.selectedProtocol == VpnProtocol.L2TP_IPSEC
                    ProtocolFilter.IKEV2_IPSEC -> VpnProtocol.IKEV2_IPSEC in protocols || item.server.selectedProtocol == VpnProtocol.IKEV2_IPSEC
                    ProtocolFilter.MANUAL -> item.server.isManual || item.server.isEdited
                }
                val matchesReachable = !reachableOnly || item.benchmark.reachable
                val matchesCountry = selectedCountry == null ||
                    item.server.countryLong.equals(selectedCountry, ignoreCase = true)
                val q = searchQuery.trim()
                val matchesQuery = q.isEmpty() ||
                    item.server.countryLong.contains(q, ignoreCase = true) ||
                    item.server.countryShort.contains(q, ignoreCase = true) ||
                    item.server.hostName.contains(q, ignoreCase = true) ||
                    item.server.ip.contains(q, ignoreCase = true) ||
                    item.server.operator.contains(q, ignoreCase = true)
                matchesProtocol && matchesReachable && matchesCountry && matchesQuery
            }

            return ServerSorter.sortBenchmarked(filtered, sortOption)
        }

    val benchmarkedCount: Int
        get() = benchmarkResults.values.count {
            it.status != BenchmarkStatus.UNTESTED && it.status != BenchmarkStatus.TESTING
        }

    val reachableCount: Int
        get() = benchmarkResults.values.count { it.reachable }
}

class VpnGateViewModel(application: Application) : AndroidViewModel(application) {

    val apiClient = VpnGateApiClient()
    private val benchmarkEngine = NetworkQualityBenchmark()
    private val stateStore = AppStateStore(application.applicationContext)

    private val _uiState = MutableStateFlow(VpnGateUiState())
    val uiState: StateFlow<VpnGateUiState> = _uiState.asStateFlow()

    private var pipelineJob: Job? = null
    private var ipLookupJob: Job? = null

    init {
        restoreSavedState()
    }

    private fun restoreSavedState() {
        val saved = stateStore.loadState()
        val defaultProto = saved.networkSettings.defaultProtocol
        val sortedServers = ServerSorter.sortInitialBySessionsAndQuality(saved.servers)
            .map { applyPreferredProtocol(it, defaultProto) }
        val stageMsg = if (sortedServers.isEmpty()) {
            "Tap \"Update List\" to download servers, or + to add manually."
        } else {
            "Saved ${sortedServers.size} configurations"
        }

        _uiState.update {
            it.copy(
                stage = if (sortedServers.isEmpty()) PipelineStage.IDLE else PipelineStage.READY,
                stageMessage = stageMsg,
                sourceUrl = saved.sourceUrl.ifBlank { null },
                lastFetchedAtMs = saved.fetchedAtEpochMs,
                totalServersRetrieved = sortedServers.size,
                allServers = sortedServers,
                benchmarkResults = saved.benchmarks,
                baselineMetrics = saved.baselineMetrics,
                credentials = saved.credentials,
                networkSettings = saved.networkSettings,
                recentHistory = saved.recentHistory,
                lastConnectedServerId = saved.lastConnectedServerId,
                lastConnectedProtocol = saved.lastConnectedProtocol,
                lastConnectionWasActive = saved.lastConnectionWasActive,
                publicIpInfo = saved.publicIpInfo,
                sortOption = saved.sortOption
            )
        }
    }

    /**
     * Manual retrieval of server info & multi-protocol configurations from VPN Gate.
     * Never called automatically on launch.
     */
    fun fetchFromVpnGateManually(runBenchmarkAfter: Boolean = false, benchmarkTopN: Int = 30) {
        pipelineJob?.cancel()
        pipelineJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    stage = PipelineStage.FETCHING_SERVERS,
                    stageMessage = "Crawling VPN Gate servers & multi-protocol endpoints...",
                    errorBanner = null,
                    tunnelComparison = null
                )
            }

            val fetchResult = apiClient.fetchServersAndDefaults()
            val response = fetchResult.getOrElse { err ->
                _uiState.update { state ->
                    state.copy(
                        stage = if (state.allServers.isNotEmpty()) PipelineStage.READY else PipelineStage.ERROR,
                        stageMessage = if (state.allServers.isNotEmpty()) {
                            "Kept ${state.allServers.size} saved configs (fetch failed: ${err.message})"
                        } else {
                            "Failed to retrieve VPN Gate servers"
                        },
                        errorBanner = err.message ?: "Network error while fetching VPN Gate feed"
                    )
                }
                return@launch
            }

            // Preserve user's manual & edited configurations when refreshing crawled servers
            val defaultProto = _uiState.value.networkSettings.defaultProtocol
            val preservedCustom = _uiState.value.allServers.filter { it.isManual || it.isEdited }
            val preservedIds = preservedCustom.map { it.id }.toSet()
            val combinedServers = preservedCustom + response.servers.filter { it.id !in preservedIds }
                .map { applyPreferredProtocol(it, defaultProto) }
            val sortedServers = ServerSorter.sortInitialBySessionsAndQuality(combinedServers)

            val currentCreds = _uiState.value.credentials
            val updatedCreds = if (currentCreds.source == CredentialSource.USER_CUSTOM) {
                currentCreds
            } else {
                response.credentials.also { stateStore.saveCredentials(it) }
            }

            val fetchedAt = System.currentTimeMillis()
            stateStore.saveServers(sortedServers, fetchedAt, response.sourceUrl)

            _uiState.update { state ->
                state.copy(
                    stage = if (runBenchmarkAfter) PipelineStage.SORTED_INITIAL else PipelineStage.READY,
                    stageMessage = "Retrieved ${sortedServers.size} configurations (${response.htmlEnhancedCount} multi-protocol nodes) sorted by sessions & quality.",
                    sourceUrl = response.sourceUrl,
                    lastFetchedAtMs = fetchedAt,
                    totalServersRetrieved = sortedServers.size,
                    allServers = sortedServers,
                    benchmarkResults = emptyMap(),
                    credentials = updatedCreds,
                    sortOption = if (state.userSelectedSort) state.sortOption else SortOption.SESSIONS_AND_QUALITY
                )
            }

            if (runBenchmarkAfter) {
                runBenchmarkPipeline(sortedServers, benchmarkTopN)
            }
        }
    }

    fun runManualBenchmark(benchmarkTopN: Int = 30) {
        val servers = _uiState.value.allServers
        if (servers.isEmpty()) {
            _uiState.update {
                it.copy(errorBanner = "Fetch configurations or add a manual configuration first.")
            }
            return
        }
        pipelineJob?.cancel()
        pipelineJob = viewModelScope.launch {
            runBenchmarkPipeline(servers, benchmarkTopN)
        }
    }

    fun benchmarkRemainingServers() {
        val state = _uiState.value
        val baseline = state.baselineMetrics ?: return
        val untested = state.allServers.filter { !state.benchmarkResults.containsKey(it.id) }
        if (untested.isEmpty()) return

        pipelineJob?.cancel()
        pipelineJob = viewModelScope.launch {
            benchmarkServerList(untested, baseline)
        }
    }

    fun benchmarkSingleServer(server: VpnServer) {
        viewModelScope.launch {
            val baseline = _uiState.value.baselineMetrics ?: run {
                val netType = benchmarkEngine.detectNetworkType(getApplication())
                benchmarkEngine.measureBaselineQuality(netType).also { measured ->
                    _uiState.update { it.copy(baselineMetrics = measured) }
                }
            }
            val result = benchmarkEngine.benchmarkServer(server, baseline)
            _uiState.update { state ->
                val updatedMap = state.benchmarkResults + (server.id to result)
                stateStore.saveBenchmarks(state.baselineMetrics, updatedMap)
                val updatedDetail = state.selectedServerForDetails?.let { detail ->
                    if (detail.server.id == server.id) detail.copy(benchmark = result) else detail
                }
                state.copy(
                    benchmarkResults = updatedMap,
                    selectedServerForDetails = updatedDetail
                )
            }
        }
    }

    fun testActiveTunnel(serverName: String) {
        val baseline = _uiState.value.baselineMetrics ?: return
        if (_uiState.value.isTestingTunnel) return

        viewModelScope.launch {
            _uiState.update { it.copy(isTestingTunnel = true) }
            val comparison = benchmarkEngine.measureTunnelComparison(serverName, baseline)
            _uiState.update {
                it.copy(
                    isTestingTunnel = false,
                    tunnelComparison = comparison
                )
            }
        }
    }

    fun onVpnConnected(server: VpnServer, protocol: VpnProtocol) {
        stateStore.saveActiveConnectionMarker(server.id, protocol, isActive = true)
        val entry = ConnectionHistoryEntry(
            server = server.copy(selectedProtocol = protocol),
            connectedProtocol = protocol,
            connectedAtEpochMs = System.currentTimeMillis()
        )
        val updatedHistory = (listOf(entry) + _uiState.value.recentHistory.filterNot {
            it.server.id == server.id && it.connectedProtocol == protocol
        }).take(ConnectionHistoryEntry.MAX_HISTORY_ITEMS)

        stateStore.saveRecentHistory(updatedHistory)
        _uiState.update {
            it.copy(
                lastConnectedServerId = server.id,
                lastConnectedProtocol = protocol,
                recentHistory = updatedHistory
            )
        }

        // Automatically query public IP and geographic location API after successful connection
        lookupPublicIpAndGeo(delayBeforeLookupMs = 800L)
    }

    fun onVpnDisconnectedByUser() {
        stateStore.saveActiveConnectionMarker(
            _uiState.value.lastConnectedServerId,
            _uiState.value.lastConnectedProtocol,
            isActive = false
        )
    }

    fun lookupPublicIpAndGeo(delayBeforeLookupMs: Long = 0L) {
        ipLookupJob?.cancel()
        ipLookupJob = viewModelScope.launch {
            if (delayBeforeLookupMs > 0L) delay(delayBeforeLookupMs)
            _uiState.update { state ->
                val current = state.publicIpInfo ?: PublicIpInfo()
                state.copy(publicIpInfo = current.copy(isLoading = true, errorMessage = null))
            }
            val result = PublicIpLookupClient.fetchPublicIpAndGeo()
            result.onSuccess { info ->
                stateStore.savePublicIpInfo(info)
                _uiState.update { state ->
                    val updatedHistory = state.recentHistory.mapIndexed { idx, entry ->
                        if (idx == 0) {
                            entry.copy(
                                publicIpAtConnect = info.ipAddress,
                                geoSummary = info.locationSummary.ifBlank { info.country }
                            )
                        } else {
                            entry
                        }
                    }
                    stateStore.saveRecentHistory(updatedHistory)
                    state.copy(
                        publicIpInfo = info,
                        recentHistory = updatedHistory
                    )
                }
            }.onFailure { err ->
                _uiState.update { state ->
                    val current = state.publicIpInfo ?: PublicIpInfo()
                    state.copy(
                        publicIpInfo = current.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Unable to fetch public IP"
                        )
                    )
                }
            }
        }
    }

    fun updateServerProtocol(serverId: String, protocol: VpnProtocol) {
        val updatedList = _uiState.value.allServers.map { server ->
            if (server.id == serverId) server.copy(selectedProtocol = protocol) else server
        }
        stateStore.saveServers(updatedList, _uiState.value.lastFetchedAtMs, _uiState.value.sourceUrl.orEmpty())
        _uiState.update { state ->
            val updatedDetail = state.selectedServerForDetails?.let { detail ->
                if (detail.server.id == serverId) {
                    detail.copy(server = detail.server.copy(selectedProtocol = protocol))
                } else detail
            }
            state.copy(allServers = updatedList, selectedServerForDetails = updatedDetail)
        }
    }

    fun saveManualOrEditedServer(server: VpnServer, isNew: Boolean) {
        val currentList = _uiState.value.allServers
        val updatedList = if (isNew) {
            listOf(server) + currentList.filterNot { it.id == server.id }
        } else {
            currentList.map { if (it.id == server.id) server else it }
        }
        val sorted = ServerSorter.sortInitialBySessionsAndQuality(updatedList)
        stateStore.saveServers(sorted, _uiState.value.lastFetchedAtMs, _uiState.value.sourceUrl.orEmpty())

        // Also update history entry if it matches this server
        val updatedHistory = _uiState.value.recentHistory.map { entry ->
            if (entry.server.id == server.id) entry.copy(server = server) else entry
        }
        stateStore.saveRecentHistory(updatedHistory)

        _uiState.update { state ->
            val updatedDetail = state.selectedServerForDetails?.let { detail ->
                if (detail.server.id == server.id) detail.copy(server = server) else detail
            }
            state.copy(
                allServers = sorted,
                totalServersRetrieved = sorted.size,
                recentHistory = updatedHistory,
                selectedServerForDetails = updatedDetail,
                showEditorDialog = false,
                editorTargetServer = null
            )
        }
    }

    fun deleteServer(serverId: String) {
        val updatedList = _uiState.value.allServers.filterNot { it.id == serverId }
        stateStore.saveServers(updatedList, _uiState.value.lastFetchedAtMs, _uiState.value.sourceUrl.orEmpty())
        _uiState.update {
            it.copy(
                allServers = updatedList,
                totalServersRetrieved = updatedList.size,
                selectedServerForDetails = null
            )
        }
    }

    private suspend fun runBenchmarkPipeline(servers: List<VpnServer>, topN: Int) {
        _uiState.update {
            it.copy(
                stage = PipelineStage.MEASURING_BASELINE,
                stageMessage = "Measuring your current internet connection quality..."
            )
        }

        val networkType = benchmarkEngine.detectNetworkType(getApplication())
        val baseline = benchmarkEngine.measureBaselineQuality(networkType)

        _uiState.update { it.copy(baselineMetrics = baseline) }

        if (!baseline.isUsable) {
            stateStore.saveBenchmarks(baseline, _uiState.value.benchmarkResults)
            _uiState.update {
                it.copy(
                    stage = PipelineStage.READY,
                    stageMessage = "Internet baseline probe failed; showing servers sorted by sessions & line quality.",
                    errorBanner = "Could not measure baseline internet speed. Check network connectivity."
                )
            }
            return
        }

        val targets = servers.take(topN.coerceAtMost(servers.size))
        benchmarkServerList(targets, baseline)
    }

    private suspend fun benchmarkServerList(
        targets: List<VpnServer>,
        baseline: BaselineConnectionMetrics
    ) {
        _uiState.update {
            it.copy(
                stage = PipelineStage.BENCHMARKING_SERVERS,
                benchmarkCompletedCount = 0,
                benchmarkTargetCount = targets.size,
                stageMessage = "Testing & benchmarking top ${targets.size} servers against your connection..."
            )
        }

        benchmarkEngine.benchmarkServersBatch(
            servers = targets,
            baseline = baseline,
            maxConcurrent = 6
        ) { done, total, latest ->
            _uiState.update { state ->
                val updatedMap = state.benchmarkResults + (latest.serverId to latest)
                state.copy(
                    benchmarkCompletedCount = done,
                    benchmarkTargetCount = total,
                    benchmarkResults = updatedMap,
                    stageMessage = "Benchmarked $done/$total configurations against your connection..."
                )
            }
        }

        _uiState.update { state ->
            stateStore.saveBenchmarks(state.baselineMetrics, state.benchmarkResults)
            val nextSort = if (state.userSelectedSort) state.sortOption else SortOption.BENCHMARK_SCORE
            stateStore.saveSortOption(nextSort)
            state.copy(
                stage = PipelineStage.READY,
                sortOption = nextSort,
                stageMessage = "Ready · ${state.reachableCount}/${state.benchmarkedCount} tested servers reachable"
            )
        }
    }

    fun setSortOption(option: SortOption) {
        stateStore.saveSortOption(option)
        _uiState.update { it.copy(sortOption = option, userSelectedSort = true) }
    }

    fun setProtocolFilter(filter: ProtocolFilter) {
        val targetProto = when (filter) {
            ProtocolFilter.OPENVPN_TCP -> VpnProtocol.TCP
            ProtocolFilter.OPENVPN_UDP -> VpnProtocol.UDP
            ProtocolFilter.MS_SSTP -> VpnProtocol.MS_SSTP
            ProtocolFilter.SSL_VPN -> VpnProtocol.SSL_VPN
            ProtocolFilter.L2TP_IPSEC -> VpnProtocol.L2TP_IPSEC
            ProtocolFilter.IKEV2_IPSEC -> VpnProtocol.IKEV2_IPSEC
            ProtocolFilter.ALL, ProtocolFilter.MANUAL -> null
        }
        _uiState.update { state ->
            val updatedServers = if (targetProto != null) {
                state.allServers.map { server ->
                    val hasEp = server.effectiveProtocols.any { it.protocol == targetProto }
                    if (hasEp) server.copy(selectedProtocol = targetProto) else server
                }
            } else {
                state.allServers
            }
            state.copy(
                protocolFilter = filter,
                allServers = updatedServers
            )
        }
    }

    fun toggleReachableOnly() {
        _uiState.update { it.copy(reachableOnly = !it.reachableOnly) }
    }

    fun setSelectedCountry(country: String?) {
        _uiState.update { it.copy(selectedCountry = country) }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun dismissErrorBanner() {
        _uiState.update { it.copy(errorBanner = null) }
    }

    fun openServerDetails(item: BenchmarkedVpnServer) {
        _uiState.update { it.copy(selectedServerForDetails = item) }
    }

    fun dismissServerDetails() {
        _uiState.update { it.copy(selectedServerForDetails = null) }
    }

    fun openCredentialsDialog() {
        _uiState.update { it.copy(showCredentialsDialog = true) }
    }

    fun dismissCredentialsDialog() {
        _uiState.update { it.copy(showCredentialsDialog = false) }
    }

    fun openNetworkSettingsDialog() {
        _uiState.update { it.copy(showNetworkSettingsDialog = true) }
    }

    fun dismissNetworkSettingsDialog() {
        _uiState.update { it.copy(showNetworkSettingsDialog = false) }
    }

    fun updateNetworkSettings(settings: NetworkSettings) {
        stateStore.saveNetworkSettings(settings)
        _uiState.update { it.copy(networkSettings = settings, showNetworkSettingsDialog = false) }
    }

    fun setDefaultProtocol(protocol: VpnProtocol?) {
        val updatedSettings = _uiState.value.networkSettings.copy(defaultProtocol = protocol)
        stateStore.saveNetworkSettings(updatedSettings)
        val updatedServers = _uiState.value.allServers.map { server ->
            applyPreferredProtocol(server, protocol)
        }
        stateStore.saveServers(updatedServers, _uiState.value.lastFetchedAtMs, _uiState.value.sourceUrl.orEmpty())
        _uiState.update { state ->
            val updatedDetail = state.selectedServerForDetails?.let { detail ->
                detail.copy(server = applyPreferredProtocol(detail.server, protocol))
            }
            state.copy(
                networkSettings = updatedSettings,
                allServers = updatedServers,
                selectedServerForDetails = updatedDetail
            )
        }
    }

    private fun applyPreferredProtocol(server: VpnServer, preferred: VpnProtocol?): VpnServer {
        val devicePreferred = preferred?.takeIf { it.isSupportedOnAndroidDevice() }
        if (devicePreferred != null && devicePreferred != VpnProtocol.UNKNOWN) {
            val hasEndpoint = server.effectiveProtocols.any { it.protocol == devicePreferred }
            if (hasEndpoint) return server.copy(selectedProtocol = devicePreferred)
        }
        if (!server.selectedProtocol.isSupportedOnAndroidDevice()) {
            val fallback = server.effectiveProtocols
                .firstOrNull { it.protocol.isSupportedOnAndroidDevice() }
                ?.protocol ?: VpnProtocol.TCP
            return server.copy(selectedProtocol = fallback)
        }
        return server
    }

    fun openCreateConfigDialog() {
        _uiState.update { it.copy(editorTargetServer = null, showEditorDialog = true) }
    }

    fun openEditConfigDialog(server: VpnServer) {
        _uiState.update { it.copy(editorTargetServer = server, showEditorDialog = true) }
    }

    fun dismissEditorDialog() {
        _uiState.update { it.copy(editorTargetServer = null, showEditorDialog = false) }
    }

    fun updateCredentials(username: String, password: String) {
        val creds = VpnCredentials(
            username = username.trim().ifBlank { VpnCredentials.DEFAULT_USERNAME },
            password = password.trim().ifBlank { VpnCredentials.DEFAULT_PASSWORD },
            source = CredentialSource.USER_CUSTOM,
            siteNotice = "Custom credentials saved (VPN Gate default is 'vpn' / 'vpn')."
        )
        stateStore.saveCredentials(creds)
        _uiState.update { it.copy(credentials = creds, showCredentialsDialog = false) }
    }

    fun resetCredentialsToSiteDefault() {
        viewModelScope.launch {
            val fetched = apiClient.fetchSiteDefaultCredentials()
            stateStore.saveCredentials(fetched)
            _uiState.update { it.copy(credentials = fetched, showCredentialsDialog = false) }
        }
    }
}
