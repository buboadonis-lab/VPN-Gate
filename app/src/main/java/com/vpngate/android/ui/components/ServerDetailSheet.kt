package com.vpngate.android.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vpngate.android.model.BaselineConnectionMetrics
import com.vpngate.android.model.BenchmarkedVpnServer
import com.vpngate.android.model.VpnCredentials
import com.vpngate.android.model.VpnProtocol

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ServerDetailSheet(
    item: BenchmarkedVpnServer,
    baseline: BaselineConnectionMetrics?,
    credentials: VpnCredentials,
    isActiveOrConnecting: Boolean = false,
    onDismiss: () -> Unit,
    onSelectProtocol: (VpnProtocol) -> Unit,
    onEditConfig: () -> Unit,
    onDeleteConfig: (() -> Unit)?,
    onBenchmarkSingle: () -> Unit,
    onConnect: () -> Unit
) {
    val server = item.server
    val bench = item.benchmark
    var showRawConfig by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "${server.countryFlagEmoji} ${server.countryLong} (${server.countryShort})",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "${server.hostName} · ${server.ip}:${server.primaryPort} (${server.selectedProtocol.label})",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(12.dp))
            Text("Select Connection Protocol", style = MaterialTheme.typography.labelLarge)
            Spacer(modifier = Modifier.height(4.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                server.effectiveProtocols
                    .filter { it.protocol.isSupportedOnAndroidDevice() }
                    .forEach { ep ->
                        FilterChip(
                            selected = ep.protocol == server.selectedProtocol,
                            onClick = { onSelectProtocol(ep.protocol) },
                            label = { Text("${ep.protocol.label} (${ep.port})") }
                        )
                    }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(12.dp))

            DetailRow("Active VPN Sessions", "${server.numVpnSessions}")
            DetailRow("VPN Gate Score", FormatUtils.formatCompactCount(server.score))
            DetailRow("Reported Speed", FormatUtils.formatMbps(server.speedMbps))
            DetailRow("Reported Ping", server.pingMs?.let { "$it ms" } ?: "Unreported")
            DetailRow("Line Quality Score", "${server.lineQualityScore.toInt()} / 100")
            DetailRow("Uptime", FormatUtils.formatUptime(server.uptimeMs))
            DetailRow("Cumulative Users", FormatUtils.formatCompactCount(server.totalUsers))
            DetailRow("Cumulative Traffic", FormatUtils.formatBytes(server.totalTrafficBytes))
            DetailRow("Logging Policy", server.logType)
            if (server.operator.isNotBlank()) {
                DetailRow("Operator", server.operator)
            }
            if (server.sstpHostname != null) {
                DetailRow("MS-SSTP Host", "${server.sstpHostname}:${server.sstpPort ?: 443}")
            }
            if (server.l2tpSupported) {
                DetailRow(
                    "L2TP/IPsec",
                    if (VpnProtocol.L2TP_IPSEC.isSupportedOnAndroidDevice()) {
                        "PSK: ${server.ipsecPsk ?: "vpn"}"
                    } else {
                        "Unavailable on Android 12+ (use OpenVPN or MS-SSTP)"
                    }
                )
            }
            DetailRow(
                "Auth Credentials",
                "${server.customUsername ?: credentials.username} / ${server.customPassword ?: credentials.password}"
            )
            if (!server.customDnsOverride.isNullOrBlank()) {
                DetailRow("Config DNS Override", server.customDnsOverride)
            }
            if (!server.customSniOverride.isNullOrBlank()) {
                DetailRow("Config SNI Override", server.customSniOverride)
            }

            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Benchmark vs Your Connection",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Baseline: ${baseline?.latencyMs ?: "--"} ms · ${baseline?.let { FormatUtils.formatMbps(it.downloadMbps) } ?: "--"}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = if (bench.reachable) {
                            "Server Probe (${bench.probeEndpoint}): ${bench.measuredPingMs} ms (jitter ${bench.measuredJitterMs} ms, loss ${bench.packetLossPercent}%)\nEst. Effective Speed: ${FormatUtils.formatMbps(bench.estimatedSpeedMbps)} (${bench.speedRetentionPercent}% of baseline) · Score ${bench.benchmarkScore.toInt()}/100 (${bench.recommendationLabel})"
                        } else {
                            "Status: ${bench.recommendationLabel} (${bench.probeEndpoint})"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (server.ovpnConfig.rawConfig.isNotBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { showRawConfig = !showRawConfig },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(if (showRawConfig) "Hide .ovpn Config" else "Inspect .ovpn Config")
                }

                if (showRawConfig) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = server.ovpnConfig.rawConfig.take(1800),
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onEditConfig,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Edit Config")
                }
                if (onDeleteConfig != null) {
                    OutlinedButton(
                        onClick = onDeleteConfig,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onBenchmarkSingle,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Test Server")
                }
                if (!isActiveOrConnecting) {
                    Button(
                        onClick = onConnect,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Connect ${server.selectedProtocol.shortLabel}", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.45f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(0.55f)
        )
    }
}
