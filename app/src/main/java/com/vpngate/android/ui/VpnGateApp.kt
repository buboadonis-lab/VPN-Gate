package com.vpngate.android.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vpngate.android.model.SortOption
import com.vpngate.android.model.VpnProtocol
import com.vpngate.android.model.VpnServer
import com.vpngate.android.ui.components.ActiveConnectionCard
import com.vpngate.android.ui.components.BaselineQualityCard
import com.vpngate.android.ui.components.ConfigEditorDialog
import com.vpngate.android.ui.components.CredentialsDialog
import com.vpngate.android.ui.components.NetworkSettingsDialog
import com.vpngate.android.ui.components.PipelineStatusBanner
import com.vpngate.android.ui.components.PublicIpCard
import com.vpngate.android.ui.components.RecentHistoryCard
import com.vpngate.android.ui.components.ServerCard
import com.vpngate.android.ui.components.ServerDetailSheet
import com.vpngate.android.vpn.VpnConnectionSnapshot
import com.vpngate.android.vpn.VpnStatus
import kotlinx.coroutines.flow.StateFlow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VpnGateApp(
    viewModel: VpnGateViewModel,
    vpnStateFlow: StateFlow<VpnConnectionSnapshot>,
    onConnectServer: (VpnServer, VpnProtocol) -> Unit,
    onDisconnectVpn: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val vpnState by vpnStateFlow.collectAsStateWithLifecycle()

    var showSortMenu by remember { mutableStateOf(false) }
    var showCountryMenu by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text("VPN Gate", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "Multi-Protocol Client",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.openCreateConfigDialog() }) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add manual configuration"
                        )
                    }
                    IconButton(onClick = { viewModel.openNetworkSettingsDialog() }) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "DNS & SNI settings"
                        )
                    }
                    IconButton(onClick = { viewModel.openCredentialsDialog() }) {
                        Icon(
                            imageVector = Icons.Rounded.VpnKey,
                            contentDescription = "VPN Credentials"
                        )
                    }
                    IconButton(onClick = { viewModel.fetchFromVpnGateManually(runBenchmarkAfter = false) }) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = "Fetch VPN Gate configurations"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { viewModel.openCreateConfigDialog() },
                containerColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Add manual configuration"
                )
            }
        }
    ) { innerPadding ->
        val displayed = uiState.displayedServers

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "manual_fetch_controls") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { viewModel.fetchFromVpnGateManually(runBenchmarkAfter = false) },
                                enabled = uiState.stage != PipelineStage.FETCHING_SERVERS,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudDownload,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Fetch VPN Gate")
                            }
                            OutlinedButton(
                                onClick = { viewModel.runManualBenchmark() },
                                enabled = uiState.allServers.isNotEmpty() &&
                                    uiState.stage != PipelineStage.BENCHMARKING_SERVERS &&
                                    uiState.stage != PipelineStage.MEASURING_BASELINE,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Speed,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Benchmark")
                            }
                        }
                    }
                }
            }

            item(key = "pipeline_banner") {
                PipelineStatusBanner(
                    stage = uiState.stage,
                    stageMessage = uiState.stageMessage,
                    sourceUrl = uiState.sourceUrl,
                    completedCount = uiState.benchmarkCompletedCount,
                    targetCount = uiState.benchmarkTargetCount,
                    errorBanner = uiState.errorBanner,
                    onRetry = { viewModel.fetchFromVpnGateManually(runBenchmarkAfter = false) }
                )
            }

            item(key = "active_connection") {
                ActiveConnectionCard(
                    vpnState = vpnState,
                    fallbackServer = uiState.lastConnectedServer,
                    fallbackProtocol = uiState.lastConnectedProtocol,
                    credentials = uiState.credentials,
                    networkSettings = uiState.networkSettings,
                    tunnelComparison = uiState.tunnelComparison,
                    isTestingTunnel = uiState.isTestingTunnel,
                    onManualConnectLast = onConnectServer,
                    onDisconnect = onDisconnectVpn,
                    onTestTunnel = { name -> viewModel.testActiveTunnel(name) },
                    onEditCredentials = { viewModel.openCredentialsDialog() },
                    onOpenNetworkSettings = { viewModel.openNetworkSettingsDialog() }
                )
            }

            item(key = "public_ip_card") {
                PublicIpCard(
                    publicIpInfo = uiState.publicIpInfo,
                    vpnStatus = vpnState.status,
                    onRefreshIp = { viewModel.lookupPublicIpAndGeo() }
                )
            }

            item(key = "recent_history_card") {
                RecentHistoryCard(
                    history = uiState.recentHistory,
                    activeServerId = vpnState.activeServer?.id,
                    isConnected = vpnState.status == VpnStatus.CONNECTED,
                    onConnectHistory = onConnectServer,
                    onEditHistoryServer = { server -> viewModel.openEditConfigDialog(server) }
                )
            }

            item(key = "baseline_card") {
                BaselineQualityCard(
                    baseline = uiState.baselineMetrics,
                    isBusy = uiState.stage == PipelineStage.MEASURING_BASELINE ||
                        uiState.stage == PipelineStage.BENCHMARKING_SERVERS,
                    onRerunBenchmark = { viewModel.runManualBenchmark() }
                )
            }

            item(key = "search_and_filters") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = { viewModel.setSearchQuery(it) },
                        placeholder = { Text("Search country, hostname, IP, or operator...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (uiState.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box {
                            FilterChip(
                                selected = true,
                                onClick = { showSortMenu = true },
                                label = { Text("Sort: ${uiState.sortOption.label}") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.FilterList,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                            DropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false }
                            ) {
                                SortOption.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(option.label, fontWeight = FontWeight.Medium)
                                                Text(
                                                    option.description,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        onClick = {
                                            viewModel.setSortOption(option)
                                            showSortMenu = false
                                        }
                                    )
                                }
                            }
                        }

                        Box {
                            FilterChip(
                                selected = uiState.selectedCountry != null,
                                onClick = { showCountryMenu = true },
                                label = {
                                    Text(uiState.selectedCountry ?: "All Countries (${uiState.availableCountries.size})")
                                }
                            )
                            DropdownMenu(
                                expanded = showCountryMenu,
                                onDismissRequest = { showCountryMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("All Countries") },
                                    onClick = {
                                        viewModel.setSelectedCountry(null)
                                        showCountryMenu = false
                                    }
                                )
                                uiState.availableCountries.forEach { country ->
                                    DropdownMenuItem(
                                        text = { Text(country) },
                                        onClick = {
                                            viewModel.setSelectedCountry(country)
                                            showCountryMenu = false
                                        }
                                    )
                                }
                            }
                        }

                        FilterChip(
                            selected = uiState.reachableOnly,
                            onClick = { viewModel.toggleReachableOnly() },
                            label = { Text("Reachable (${uiState.reachableCount})") }
                        )

                        ProtocolFilter.entries.forEach { filter ->
                            FilterChip(
                                selected = uiState.protocolFilter == filter,
                                onClick = { viewModel.setProtocolFilter(filter) },
                                label = { Text(filter.label) }
                            )
                        }
                    }

                    Text(
                        text = "Showing ${displayed.size} of ${uiState.totalServersRetrieved} configurations · Sorted by ${uiState.sortOption.label}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (displayed.isEmpty()) {
                item(key = "empty_state") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = if (uiState.allServers.isEmpty()) {
                                    "No saved configurations yet"
                                } else {
                                    "No configurations match your filters"
                                },
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (uiState.allServers.isEmpty()) {
                                    "Tap \"Fetch VPN Gate\" to retrieve live multi-protocol configs, or tap + to manually add a server."
                                } else {
                                    "Clear search or switch protocol/country filters."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (uiState.allServers.isEmpty()) {
                                    Button(onClick = { viewModel.fetchFromVpnGateManually(runBenchmarkAfter = false) }) {
                                        Text("Fetch VPN Gate")
                                    }
                                    OutlinedButton(onClick = { viewModel.openCreateConfigDialog() }) {
                                        Text("Add Manual")
                                    }
                                } else {
                                    OutlinedButton(onClick = {
                                        viewModel.setSearchQuery("")
                                        viewModel.setSelectedCountry(null)
                                        viewModel.setProtocolFilter(ProtocolFilter.ALL)
                                        if (uiState.reachableOnly) viewModel.toggleReachableOnly()
                                    }) {
                                        Text("Reset Filters")
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = displayed,
                    key = { _, item -> item.server.id }
                ) { index, item ->
                    val isActive = vpnState.activeServer?.id == item.server.id
                    ServerCard(
                        rank = index + 1,
                        item = item,
                        baseline = uiState.baselineMetrics,
                        isActiveServer = isActive,
                        isConnected = vpnState.status == VpnStatus.CONNECTED,
                        onProtocolSelect = { proto -> viewModel.updateServerProtocol(item.server.id, proto) },
                        onEditClick = { viewModel.openEditConfigDialog(item.server) },
                        onConnectClick = {
                            onConnectServer(item.server, item.server.selectedProtocol)
                        },
                        onDetailsClick = { viewModel.openServerDetails(item) }
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(72.dp))
            }
        }
    }

    uiState.selectedServerForDetails?.let { detail ->
        ServerDetailSheet(
            item = detail,
            baseline = uiState.baselineMetrics,
            credentials = uiState.credentials,
            onDismiss = { viewModel.dismissServerDetails() },
            onSelectProtocol = { proto -> viewModel.updateServerProtocol(detail.server.id, proto) },
            onEditConfig = {
                viewModel.dismissServerDetails()
                viewModel.openEditConfigDialog(detail.server)
            },
            onDeleteConfig = if (detail.server.isManual) {
                { viewModel.deleteServer(detail.server.id) }
            } else null,
            onBenchmarkSingle = { viewModel.benchmarkSingleServer(detail.server) },
            onConnect = {
                val target = detail.server
                viewModel.dismissServerDetails()
                onConnectServer(target, target.selectedProtocol)
            }
        )
    }

    if (uiState.showCredentialsDialog) {
        CredentialsDialog(
            credentials = uiState.credentials,
            onDismiss = { viewModel.dismissCredentialsDialog() },
            onSave = { u, p -> viewModel.updateCredentials(u, p) },
            onResetToSiteDefault = { viewModel.resetCredentialsToSiteDefault() }
        )
    }

    if (uiState.showNetworkSettingsDialog) {
        NetworkSettingsDialog(
            current = uiState.networkSettings,
            onDismiss = { viewModel.dismissNetworkSettingsDialog() },
            onSave = { settings -> viewModel.updateNetworkSettings(settings) }
        )
    }

    if (uiState.showEditorDialog) {
        ConfigEditorDialog(
            existingServer = uiState.editorTargetServer,
            onDismiss = { viewModel.dismissEditorDialog() },
            onSave = { server, isNew -> viewModel.saveManualOrEditedServer(server, isNew) }
        )
    }
}
