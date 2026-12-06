package com.vpngate.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vpngate.android.model.BaselineConnectionMetrics
import com.vpngate.android.model.BenchmarkStatus
import com.vpngate.android.model.BenchmarkedVpnServer
import com.vpngate.android.model.VpnProtocol
import com.vpngate.android.ui.theme.SemanticColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ServerCard(
    rank: Int,
    item: BenchmarkedVpnServer,
    baseline: BaselineConnectionMetrics?,
    isActiveServer: Boolean,
    isConnected: Boolean,
    isConnectionInProgress: Boolean,
    reconnectAttempt: Int = 0,
    onProtocolSelect: (VpnProtocol) -> Unit,
    onEditClick: () -> Unit,
    onConnectClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    onDetailsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val server = item.server
    val bench = item.benchmark
    val statusSuccess = SemanticColors.success
    val statusWarning = SemanticColors.warning
    val statusDanger = SemanticColors.danger

    val badgeColor = when (bench.status) {
        BenchmarkStatus.PASS -> if (bench.benchmarkScore >= 75.0) statusSuccess else MaterialTheme.colorScheme.primary
        BenchmarkStatus.SLOW -> statusWarning
        BenchmarkStatus.UNREACHABLE -> statusDanger
        BenchmarkStatus.UNTESTED, BenchmarkStatus.TESTING -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onDetailsClick),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (isActiveServer) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        colors = CardDefaults.cardColors(
            containerColor = if (isActiveServer) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = "#$rank",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = server.countryFlagEmoji,
                        style = MaterialTheme.typography.titleLarge
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = server.countryLong,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${server.hostName} · ${server.ip}:${server.primaryPort}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (server.isManual || server.isEdited) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = if (server.isManual) "Manual" else "Edited",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                    }

                    if (bench.status != BenchmarkStatus.UNTESTED) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = badgeColor.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = if (bench.reachable) {
                                    "${bench.benchmarkScore.toInt()}/100"
                                } else {
                                    "Unreachable"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = badgeColor,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onEditClick,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit configuration",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Multi-protocol endpoints supported on this Android version (tappable to select active protocol)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                server.effectiveProtocols
                    .filter { it.protocol.isSupportedOnAndroidDevice() }
                    .forEach { ep ->
                        val selected = ep.protocol == server.selectedProtocol
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            modifier = Modifier.clickable { onProtocolSelect(ep.protocol) }
                        ) {
                            Text(
                                text = "${ep.protocol.shortLabel} :${ep.port}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MetricCell("Active Sessions", "${server.numVpnSessions} sessions")
                MetricCell("Line Speed", FormatUtils.formatMbps(server.speedMbps))
                MetricCell("Gate Ping", server.pingMs?.let { "$it ms" } ?: "--")
                MetricCell("Quality", "${server.sessionsAndQualityScore.toInt()}/100")
            }

            if (bench.status != BenchmarkStatus.UNTESTED) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (bench.reachable && bench.measuredPingMs != null) {
                            val deltaStr = bench.latencyOverheadMs?.let { delta ->
                                if (delta >= 0) "+${delta}ms" else "${delta}ms"
                            } ?: ""
                            Text(
                                text = "Tested: ${bench.measuredPingMs} ms ($deltaStr vs yours) · Est. ${FormatUtils.formatMbps(bench.estimatedSpeedMbps)} (${bench.speedRetentionPercent}%)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            Text(
                                text = "Probe timeout on ${bench.probeEndpoint} (vs your ${baseline?.latencyMs ?: "--"} ms baseline)",
                                style = MaterialTheme.typography.labelMedium,
                                color = statusDanger,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Uptime ${FormatUtils.formatUptime(server.uptimeMs)} · ${server.logType}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))

                // Retry count is remembered and shown while an auto-reconnect is in flight
                if (reconnectAttempt > 0) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = statusWarning.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = "retry #$reconnectAttempt",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = statusWarning,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                }

                // Every card carries an action handle: Connect when idle, Disconnect / Cancel while
                // this server is the active connection.
                val isActiveConnected = isActiveServer && isConnected
                val isActiveConnecting = isActiveServer && isConnectionInProgress
                if (isActiveConnected || isActiveConnecting) {
                    Button(
                        onClick = onDisconnectClick,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isActiveConnected) statusSuccess else statusWarning,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text(if (isActiveConnected) "Disconnect" else "Cancel")
                    }
                } else {
                    Button(
                        onClick = onConnectClick,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Connect ${server.selectedProtocol.shortLabel}")
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricCell(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}
