package com.vpngate.android.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vpngate.android.model.TunnelBenchmarkComparison
import com.vpngate.android.model.VpnCredentials
import com.vpngate.android.ui.theme.Amber400
import com.vpngate.android.ui.theme.Emerald400
import com.vpngate.android.ui.theme.Rose400
import com.vpngate.android.vpn.VpnConnectionSnapshot
import com.vpngate.android.vpn.VpnStatus

@Composable
fun ActiveConnectionCard(
    vpnState: VpnConnectionSnapshot,
    credentials: VpnCredentials,
    tunnelComparison: TunnelBenchmarkComparison?,
    isTestingTunnel: Boolean,
    onDisconnect: () -> Unit,
    onTestTunnel: (String) -> Unit,
    onEditCredentials: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeServer = vpnState.activeServer
    val statusColor = when (vpnState.status) {
        VpnStatus.CONNECTED -> Emerald400
        VpnStatus.CONNECTING, VpnStatus.DISCONNECTING -> Amber400
        VpnStatus.ERROR -> Rose400
        VpnStatus.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = statusColor
                    )
                    Column {
                        Text(
                            text = when {
                                activeServer != null -> "${activeServer.countryFlagEmoji} ${activeServer.countryLong} · ${activeServer.hostName}"
                                else -> "VPN Tunnel Idle"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1
                        )
                        Text(
                            text = vpnState.errorMessage ?: vpnState.statusDetail,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (vpnState.status == VpnStatus.ERROR) Rose400 else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = statusColor.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = vpnState.status.name,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Site Credentials Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VpnKey,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Credentials: ${credentials.username} / ${credentials.password}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = onEditCredentials,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Edit Auth", style = MaterialTheme.typography.labelMedium)
                }
            }

            if (vpnState.status == VpnStatus.CONNECTED || vpnState.status == VpnStatus.CONNECTING) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TrafficStat("Download", FormatUtils.formatBytesPerSec(vpnState.traffic.downloadSpeedBps))
                    TrafficStat("Upload", FormatUtils.formatBytesPerSec(vpnState.traffic.uploadSpeedBps))
                    TrafficStat(
                        "Session",
                        "${FormatUtils.formatBytes(vpnState.traffic.downloadBytes)} ↓ / ${FormatUtils.formatBytes(vpnState.traffic.uploadBytes)} ↑"
                    )
                }

                if (tunnelComparison != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "Live Tunnel vs Baseline Benchmark",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Ping: ${tunnelComparison.baselineLatencyMs} ms → ${tunnelComparison.tunnelLatencyMs} ms   ·   Speed: ${FormatUtils.formatMbps(tunnelComparison.baselineDownloadMbps)} → ${FormatUtils.formatMbps(tunnelComparison.tunnelDownloadMbps)} (${tunnelComparison.retentionPercent}%)",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (vpnState.status == VpnStatus.CONNECTED && activeServer != null) {
                        OutlinedButton(
                            onClick = { onTestTunnel(activeServer.hostName) },
                            enabled = !isTestingTunnel,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            if (isTestingTunnel) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Testing...")
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Speed,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Test Tunnel")
                            }
                        }
                    }

                    Button(
                        onClick = onDisconnect,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            if (vpnState.status == VpnStatus.CONNECTING) "Cancel" else "Disconnect"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrafficStat(label: String, value: String) {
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
