package com.vpngate.android.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vpngate.android.benchmark.NetworkQualityBenchmark
import com.vpngate.android.benchmark.ServerSorter
import com.vpngate.android.data.ServerCache
import com.vpngate.android.data.VpnGateApiClient
import com.vpngate.android.model.BaselineConnectionMetrics
import com.vpngate.android.model.BenchmarkedVpnServer
import com.vpngate.android.model.CredentialSource
import com.vpngate.android.model.ServerBenchmarkResult
import com.vpngate.android.model.SortOption
import com.vpngate.android.model.TunnelBenchmarkComparison
import com.vpngate.android.model.VpnCredentials
import com.vpngate.android.model.VpnProtocol
import com.vpngate.android.model.VpnServer
import kotlinx.coroutines.Job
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
    TCP("TCP"),
    UDP("UDP")
}

data class VpnGateUiState(
    val stage: PipelineStage = PipelineStage.IDLE,
    val stageMessage: String = "Initializing VPN Gate...",
    val sourceUrl: String? = null,
    val totalServersRetrieved: Int = 0,
    val benchmarkCompletedCount: Int = 0,
    val benchmarkTargetCount: Int = 0,
    val allServers: List<VpnServer> = emptyList(),
    val benchmarkResults: Map<String, ServerBenchmarkResult> = emptyMap(),
    val baselineMetrics: BaselineConnectionMetrics? = null,
    val tunnelComparison: TunnelBenchmarkComparison? = null,
    val isTestingTunnel: Boolean = false,
    val credentials: VpnCredentials = VpnCredentials.siteDefault(),
    val sortOption: SortOption = SortOption.SESSIONS_AND_QUALITY,
    val userSelectedSort: Boolean = false,
    val protocolFilter: ProtocolFilter = ProtocolFilter.ALL,
    val reachableOnly: Boolean = false,
    val selectedCountry: String? = null,
    val searchQuery: String = "",
    val preferDirectIp: Boolean = true,
    val errorBanner: String? = null,
    val selectedServerForDetails: BenchmarkedVpnServer? = null,
    val showCredentialsDialog: Boolean = false
) {
    val availableCountries: List<String>
        get() = allServers.map { it.countryLong }.distinct().sorted()

    val displayedServers: List<BenchmarkedVpnServer>
        get() {
            val paired = allServers.map { server ->
                BenchmarkedVpnServer(
                    server = server,
                    benchmark = benchmarkResults[server.id] ?: ServerBenchmarkResult.untested(server)
                )
            }

            val filtered = paired.filter { item ->
                val matchesProtocol = when (protocolFilter) {
                    ProtocolFilter.ALL -> true
                    ProtocolFilter.TCP -> item.server.ovpnConfig.protocol == VpnProtocol.TCP
                    ProtocolFilter.UDP -> item.server.ovpnConfig.protocol == VpnProtocol.UDP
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
            it.status != com.vpngate.android.model.BenchmarkStatus.UNTESTED &&
                it.status != com.vpngate.android.model.BenchmarkStatus.TESTING
        }

    val reachableCount: Int
        get() = benchmarkResults.values.count { it.reachable }
}

class VpnGateViewModel(application: Application) : AndroidViewModel(application) {

    private val apiClient = VpnGateApiClient()
    private val benchmarkEngine = NetworkQualityBenchmark()
    private val cache = ServerCache(application.applicationContext)

    private val _uiState = MutableStateFlow(
        VpnGateUiState(credentials = cache.loadCredentials())
    )
    val uiState: StateFlow<VpnGateUiState> = _uiState.asStateFlow()

    private var pipelineJob: Job? = null

    init {
        loadCachedThenRefresh()
    }

    private fun loadCachedThenRefresh() {
        val cached = cache.loadCachedFeed()
        if (cached != null) {
            val initialSorted = ServerSorter.sortInitialBySessionsAndQuality(cached.servers)
            _uiState.update {
                it.copy(
                    allServers = initialSorted,
                    totalServersRetrieved = initialSorted.size,
                    sourceUrl = "${cached.sourceUrl} (cached)"
                )
            }
        }
        refreshAndBenchmark()
    }

    fun refreshAndBenchmark(benchmarkTopN: Int = 30) {
        pipelineJob?.cancel()
        pipelineJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    stage = PipelineStage.FETCHING_SERVERS,
                    stageMessage = "Retrieving configurations from VPN Gate website...",
                    errorBanner = null,
                    tunnelComparison = null
                )
            }

            val fetchResult = apiClient.fetchServersAndDefaults()
            val response = fetchResult.getOrElse { err ->
                val existing = _uiState.value.allServers
                if (existing.isNotEmpty()) {
                    _uiState.update {
                        it.copy(
                            stage = PipelineStage.SORTED_INITIAL,
                            stageMessage = "Using cached servers (refresh failed: ${err.message})",
                            errorBanner = "Live fetch failed (${err.message}). Using cached list."
                        )
                    }
                    runBenchmarkPipeline(existing, benchmarkTopN)
                } else {
                    _uiState.update {
                        it.copy(
                            stage = PipelineStage.ERROR,
                            stageMessage = "Failed to retrieve VPN Gate servers",
                            errorBanner = err.message ?: "Network error while fetching VPN Gate feed"
                        )
                    }
                }
                return@launch
            }

            cache.saveFeed(response.rawCsv, response.sourceUrl)

            // Apply site default credentials unless user explicitly customized them
            val currentCreds = _uiState.value.credentials
            val updatedCreds = if (currentCreds.source == CredentialSource.USER_CUSTOM) {
                currentCreds
            } else {
                response.credentials.also { cache.saveCredentials(it) }
            }

            // Step 2: Initial sort by number of active VPN sessions and line quality
            val sortedServers = ServerSorter.sortInitialBySessionsAndQuality(response.servers)
            _uiState.update { state ->
                state.copy(
                    stage = PipelineStage.SORTED_INITIAL,
                    stageMessage = "Retrieved ${sortedServers.size} servers, sorted by active sessions & line quality.",
                    sourceUrl = response.sourceUrl,
                    totalServersRetrieved = sortedServers.size,
                    allServers = sortedServers,
                    benchmarkResults = emptyMap(),
                    credentials = updatedCreds,
                    sortOption = if (state.userSelectedSort) state.sortOption else SortOption.SESSIONS_AND_QUALITY
                )
            }

            runBenchmarkPipeline(sortedServers, benchmarkTopN)
        }
    }

    fun rerunBenchmarkOnly(benchmarkTopN: Int = 30) {
        val servers = _uiState.value.allServers
        if (servers.isEmpty()) {
            refreshAndBenchmark(benchmarkTopN)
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

    private suspend fun runBenchmarkPipeline(servers: List<VpnServer>, topN: Int) {
        _uiState.update {
            it.copy(
                stage = PipelineStage.MEASURING_BASELINE,
                stageMessage = "Measuring your current internet connection quality..."
            )
        }

        val networkType = benchmarkEngine.detectNetworkType(getApplication())
        val baseline = benchmarkEngine.measureBaselineQuality(networkType)

        _uiState.update {
            it.copy(
                baselineMetrics = baseline
            )
        }

        if (!baseline.isUsable) {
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
            val nextSort = if (state.userSelectedSort) state.sortOption else SortOption.BENCHMARK_SCORE
            state.copy(
                stage = PipelineStage.READY,
                sortOption = nextSort,
                stageMessage = "Ready · ${state.reachableCount}/${state.benchmarkedCount} tested servers reachable"
            )
        }
    }

    fun setSortOption(option: SortOption) {
        _uiState.update { it.copy(sortOption = option, userSelectedSort = true) }
    }

    fun setProtocolFilter(filter: ProtocolFilter) {
        _uiState.update { it.copy(protocolFilter = filter) }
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

    fun setPreferDirectIp(prefer: Boolean) {
        _uiState.update { it.copy(preferDirectIp = prefer) }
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

    fun updateCredentials(username: String, password: String) {
        val creds = VpnCredentials(
            username = username.trim().ifBlank { VpnCredentials.DEFAULT_USERNAME },
            password = password.trim().ifBlank { VpnCredentials.DEFAULT_PASSWORD },
            source = CredentialSource.USER_CUSTOM,
            siteNotice = "Custom credentials saved (VPN Gate default is 'vpn' / 'vpn')."
        )
        cache.saveCredentials(creds)
        _uiState.update { it.copy(credentials = creds, showCredentialsDialog = false) }
    }

    fun resetCredentialsToSiteDefault() {
        viewModelScope.launch {
            val fetched = apiClient.fetchSiteDefaultCredentials()
            cache.saveCredentials(fetched)
            _uiState.update { it.copy(credentials = fetched, showCredentialsDialog = false) }
        }
    }
}
