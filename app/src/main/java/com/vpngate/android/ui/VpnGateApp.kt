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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VpnKey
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vpngate.android.model.SortOption
import com.vpngate.android.model.VpnServer
import com.vpngate.android.ui.components.ActiveConnectionCard
import com.vpngate.android.ui.components.BaselineQualityCard
import com.vpngate.android.ui.components.CredentialsDialog
import com.vpngate.android.ui.components.PipelineStatusBanner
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
    onConnectServer: (VpnServer) -> Unit,
    onDisconnectVpn: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val vpnState by vpnStateFlow.collectAsState()
    var showCountryMenu by remember { mutableStateOf(false) }

    val isBusy = uiState.stage == PipelineStage.FETCHING_SERVERS ||
        uiState.stage == PipelineStage.MEASURING_BASELINE ||
        uiState.stage == PipelineStage.BENCHMARKING_SERVERS

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "VPN Gate Client",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = uiState.sourceUrl?.let {
                                "Sorted & benchmarked · ${uiState.displayedServers.size} shown"
                            } ?: "Public VPN Relay Client",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.openCredentialsDialog() }) {
                        Icon(
                            imageVector = Icons.Rounded.VpnKey,
                            contentDescription = "Default VPN Credentials"
                        )
                    }
                    IconButton(
                        onClick = { viewModel.refreshAndBenchmark() },
                        enabled = !isBusy
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh servers and benchmark"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "pipeline_banner") {
                PipelineStatusBanner(
                    stage = uiState.stage,
                    message = uiState.stageMessage,
                    completedCount = uiState.benchmarkCompletedCount,
                    targetCount = uiState.benchmarkTargetCount,
                    totalServers = uiState.totalServersRetrieved
                )
            }

            if (uiState.errorBanner != null) {
                item(key = "error_banner") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = uiState.errorBanner.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { viewModel.refreshAndBenchmark() }) {
                                Text("Retry")
                            }
                        }
                    }
                }
            }

            item(key = "active_vpn_card") {
                ActiveConnectionCard(
                    vpnState = vpnState,
                    credentials = uiState.credentials,
                    tunnelComparison = uiState.tunnelComparison,
                    isTestingTunnel = uiState.isTestingTunnel,
                    onDisconnect = onDisconnectVpn,
                    onTestTunnel = { name -> viewModel.testActiveTunnel(name) },
                    onEditCredentials = { viewModel.openCredentialsDialog() }
                )
            }

            item(key = "baseline_card") {
                BaselineQualityCard(
                    baseline = uiState.baselineMetrics,
                    isBusy = isBusy,
                    onRerunBenchmark = { viewModel.rerunBenchmarkOnly() }
                )
            }

            item(key = "search_and_filters") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = { viewModel.setSearchQuery(it) },
                        placeholder = { Text("Search country, hostname, IP, operator...") },
                        leadingIcon = {
                            Icon(imageVector = Icons.Rounded.Search, contentDescription = null)
                        },
                        trailingIcon = {
                            if (uiState.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                    Icon(imageVector = Icons.Rounded.Clear, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Sort Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FilterList,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SortOption.entries.forEach { option ->
                            FilterChip(
                                selected = uiState.sortOption == option,
                                onClick = { viewModel.setSortOption(option) },
                                label = { Text(option.label) }
                            )
                        }
                    }

                    // Protocol, Reachability & Country Filters
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProtocolFilter.entries.forEach { filter ->
                            FilterChip(
                                selected = uiState.protocolFilter == filter,
                                onClick = { viewModel.setProtocolFilter(filter) },
                                label = { Text(filter.label) }
                            )
                        }

                        FilterChip(
                            selected = uiState.reachableOnly,
                            onClick = { viewModel.toggleReachableOnly() },
                            label = { Text("Reachable Only") }
                        )

                        Box {
                            FilterChip(
                                selected = uiState.selectedCountry != null,
                                onClick = { showCountryMenu = true },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Public,
                                        contentDescription = null
                                    )
                                },
                                label = {
                                    Text(uiState.selectedCountry ?: "All Countries")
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
                    }
                }
            }

            if (uiState.displayedServers.isEmpty() && !isBusy) {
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
                                text = "No matching VPN servers",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Adjust your search or filters, or refresh the VPN Gate list.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            itemsIndexed(
                items = uiState.displayedServers,
                key = { _, item -> item.server.id }
            ) { index, item ->
                val isActive = vpnState.activeServer?.id == item.server.id
                val isConnected = vpnState.status == VpnStatus.CONNECTED
                ServerCard(
                    rank = index + 1,
                    item = item,
                    baseline = uiState.baselineMetrics,
                    isActiveServer = isActive,
                    isConnected = isConnected,
                    onConnectClick = { onConnectServer(item.server) },
                    onDetailsClick = { viewModel.openServerDetails(item) }
                )
            }

            if (uiState.allServers.isNotEmpty() &&
                uiState.benchmarkedCount < uiState.allServers.size &&
                !isBusy
            ) {
                item(key = "benchmark_more") {
                    OutlinedButton(
                        onClick = { viewModel.benchmarkRemainingServers() },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(imageVector = Icons.Rounded.Speed, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            "Test Remaining ${uiState.allServers.size - uiState.benchmarkedCount} Servers"
                        )
                    }
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    uiState.selectedServerForDetails?.let { detailItem ->
        ServerDetailSheet(
            item = detailItem,
            baseline = uiState.baselineMetrics,
            credentials = uiState.credentials,
            onDismiss = { viewModel.dismissServerDetails() },
            onBenchmarkSingle = { viewModel.benchmarkSingleServer(detailItem.server) },
            onConnect = {
                viewModel.dismissServerDetails()
                onConnectServer(detailItem.server)
            }
        )
    }

    if (uiState.showCredentialsDialog) {
        CredentialsDialog(
            credentials = uiState.credentials,
            onDismiss = { viewModel.dismissCredentialsDialog() },
            onSave = { user, pass -> viewModel.updateCredentials(user, pass) },
            onResetToSiteDefault = { viewModel.resetCredentialsToSiteDefault() }
        )
    }
}
