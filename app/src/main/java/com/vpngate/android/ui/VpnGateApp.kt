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
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vpngate.android.model.SortOption
import com.vpngate.android.model.VpnProtocol
import com.vpngate.android.model.VpnServer
import com.vpngate.android.ui.components.ActiveConnectionCard
import com.vpngate.android.ui.components.ConfigEditorDialog
import com.vpngate.android.ui.components.CredentialsDialog
import com.vpngate.android.ui.components.FormatUtils
import com.vpngate.android.ui.components.NetworkSettingsDialog
import com.vpngate.android.ui.components.PipelineStatusBanner
import com.vpngate.android.ui.components.RecentHistoryCard
import com.vpngate.android.ui.components.ServerCard
import com.vpngate.android.ui.components.ServerDetailSheet
import com.vpngate.android.ui.components.SettingsSheet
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
    var showSettingsSheet by remember { mutableStateOf(false) }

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
                        Text("VPN Gate", style = MaterialTheme.typography.titleLarge)
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.openCreateConfigDialog() }) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add manual configuration"
                        )
                    }
                    IconButton(onClick = { showSettingsSheet = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings & Diagnostics"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        val displayed = uiState.displayedServers
        val isPipelineBusy = uiState.stage == PipelineStage.FETCHING_SERVERS ||
            uiState.stage == PipelineStage.MEASURING_BASELINE ||
            uiState.stage == PipelineStage.BENCHMARKING_SERVERS

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Clean 2-action strip clearly separating Update List (Fetch) vs Test Speeds (Benchmark)
            item(key = "manual_actions") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { viewModel.fetchFromVpnGateManually(runBenchmarkAfter = false) },
                        enabled = uiState.stage != PipelineStage.FETCHING_SERVERS,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text("Update List", style = MaterialTheme.typography.labelLarge)
                            Text(
                                "Download servers",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { viewModel.runManualBenchmark() },
                        enabled = uiState.allServers.isNotEmpty() && !isPipelineBusy,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text("Test Speeds", style = MaterialTheme.typography.labelLarge)
                            Text(
                                text = uiState.baselineMetrics?.let {
                                    "Baseline ${FormatUtils.formatMbps(it.downloadMbps)}"
                                } ?: "Measure ping & speed",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Show full banner only while running or on error; otherwise keep it invisible/compact
            if (isPipelineBusy || uiState.stage == PipelineStage.ERROR || !uiState.errorBanner.isNullOrBlank()) {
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
            }

            // 2. Unified VPN Status + Public IP Card
            item(key = "active_connection") {
                ActiveConnectionCard(
                    vpnState = vpnState,
                    fallbackServer = uiState.lastConnectedServer,
                    fallbackProtocol = uiState.lastConnectedProtocol,
                    publicIpInfo = uiState.publicIpInfo,
                    tunnelComparison = uiState.tunnelComparison,
                    isTestingTunnel = uiState.isTestingTunnel,
                    onManualConnectLast = onConnectServer,
                    onDisconnect = onDisconnectVpn,
                    onTestTunnel = { name -> viewModel.testActiveTunnel(name) },
                    onRefreshIp = { viewModel.lookupPublicIpAndGeo() }
                )
            }

            // 3. Compact collapsible Recent Connected (Last 5) — only shown when there is history
            val isConnectionInProgress = vpnState.status == VpnStatus.CONNECTING ||
                vpnState.status == VpnStatus.RECONNECTING ||
                vpnState.status == VpnStatus.DISCONNECTING
            if (uiState.recentHistory.isNotEmpty()) {
                item(key = "recent_history_card") {
                    RecentHistoryCard(
                        history = uiState.recentHistory,
                        activeServerId = vpnState.activeServer?.id,
                        isConnected = vpnState.status == VpnStatus.CONNECTED,
                        isConnectionInProgress = isConnectionInProgress,
                        onConnectHistory = onConnectServer,
                        onEditHistoryServer = { server -> viewModel.openEditConfigDialog(server) }
                    )
                }
            }

            // 4. Search & Filters
            item(key = "search_and_filters") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = { viewModel.setSearchQuery(it) },
                        placeholder = { Text("Search country, host, or IP...") },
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

                        ProtocolFilter.entries
                            .filter { filter ->
                                filter != ProtocolFilter.L2TP_IPSEC ||
                                    VpnProtocol.L2TP_IPSEC.isSupportedOnAndroidDevice()
                            }
                            .forEach { filter ->
                                FilterChip(
                                    selected = uiState.protocolFilter == filter,
                                    onClick = { viewModel.setProtocolFilter(filter) },
                                    label = { Text(filter.label) }
                                )
                            }
                    }

                    Text(
                        text = "${displayed.size} of ${uiState.totalServersRetrieved} servers · ${uiState.stageMessage}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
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
                                    "No servers loaded yet"
                                } else {
                                    "No servers match your filters"
                                },
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (uiState.allServers.isEmpty()) {
                                    "Tap \"Update List\" to download multi-protocol VPN Gate servers, or tap + to add a config manually."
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
                                        Text("Update List")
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
                        isConnectionInProgress = isConnectionInProgress,
                        reconnectAttempt = vpnState.reconnectAttempt,
                        onProtocolSelect = { proto -> viewModel.updateServerProtocol(item.server.id, proto) },
                        onEditClick = { viewModel.openEditConfigDialog(item.server) },
                        onConnectClick = {
                            onConnectServer(item.server, item.server.selectedProtocol)
                        },
                        onDisconnectClick = onDisconnectVpn,
                        onDetailsClick = { viewModel.openServerDetails(item) }
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (showSettingsSheet) {
        SettingsSheet(
            credentials = uiState.credentials,
            networkSettings = uiState.networkSettings,
            baseline = uiState.baselineMetrics,
            isBusy = uiState.stage == PipelineStage.MEASURING_BASELINE ||
                uiState.stage == PipelineStage.BENCHMARKING_SERVERS,
            onDismiss = { showSettingsSheet = false },
            onSelectDefaultProtocol = { proto -> viewModel.setDefaultProtocol(proto) },
            onOpenCredentials = { viewModel.openCredentialsDialog() },
            onOpenNetworkSettings = { viewModel.openNetworkSettingsDialog() },
            onRunSpeedTest = { viewModel.runManualBenchmark() }
        )
    }

    uiState.selectedServerForDetails?.let { detail ->
        val isDetailActive = vpnState.activeServer?.id == detail.server.id &&
            (vpnState.status == VpnStatus.CONNECTED ||
                vpnState.status == VpnStatus.CONNECTING ||
                vpnState.status == VpnStatus.RECONNECTING ||
                vpnState.status == VpnStatus.DISCONNECTING)
        ServerDetailSheet(
            item = detail,
            baseline = uiState.baselineMetrics,
            credentials = uiState.credentials,
            isActiveOrConnecting = isDetailActive,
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
            defaultProtocol = uiState.networkSettings.defaultProtocol,
            onDismiss = { viewModel.dismissEditorDialog() },
            onSave = { server, isNew -> viewModel.saveManualOrEditedServer(server, isNew) }
        )
    }
}
