package com.vpngate.android.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vpngate.android.model.PublicIpInfo
import com.vpngate.android.model.TunnelBenchmarkComparison
import com.vpngate.android.model.VpnProtocol
import com.vpngate.android.model.VpnServer
import com.vpngate.android.ui.theme.SemanticColors
import com.vpngate.android.vpn.VpnConnectionSnapshot
import com.vpngate.android.vpn.VpnStatus

@Composable
fun ActiveConnectionCard(
    vpnState: VpnConnectionSnapshot,
    fallbackServer: VpnServer?,
    fallbackProtocol: VpnProtocol?,
    publicIpInfo: PublicIpInfo?,
    tunnelComparison: TunnelBenchmarkComparison?,
    isTestingTunnel: Boolean,
    onManualConnectLast: (VpnServer, VpnProtocol) -> Unit,
    onDisconnect: () -> Unit,
    onTestTunnel: (String) -> Unit,
    onRefreshIp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeServer = vpnState.activeServer ?: fallbackServer
    val activeProto = vpnState.activeProtocol ?: fallbackProtocol ?: activeServer?.selectedProtocol
    val statusSuccess = SemanticColors.success
    val statusWarning = SemanticColors.warning
    val statusDanger = SemanticColors.danger
    val statusColor = when (vpnState.status) {
        VpnStatus.CONNECTED -> statusSuccess
        VpnStatus.CONNECTING, VpnStatus.RECONNECTING, VpnStatus.DISCONNECTING -> statusWarning
        VpnStatus.ERROR -> statusDanger
        VpnStatus.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val isActiveOrRetrying = vpnState.status == VpnStatus.CONNECTED ||
        vpnState.status == VpnStatus.CONNECTING ||
        vpnState.status == VpnStatus.RECONNECTING ||
        vpnState.status == VpnStatus.DISCONNECTING

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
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
                        tint = statusColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = if (activeServer != null) {
                                "${activeServer.countryFlagEmoji} ${activeServer.countryLong} · ${activeServer.hostName}"
                            } else {
                                "Not Connected"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                if (activeProto != null && activeServer != null) {
                                    append("${activeProto.shortLabel} · ")
                                }
                                append(vpnState.errorMessage ?: vpnState.statusDetail)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (vpnState.status == VpnStatus.ERROR) statusDanger else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusColor.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = if (vpnState.status == VpnStatus.RECONNECTING) {
                            "RETRY #${vpnState.reconnectAttempt}"
                        } else {
                            vpnState.status.name
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (isActiveOrRetrying) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TrafficStat("Download", FormatUtils.formatBytesPerSec(vpnState.traffic.downloadSpeedBps))
                    TrafficStat("Upload", FormatUtils.formatBytesPerSec(vpnState.traffic.uploadSpeedBps))
                    TrafficStat(
                        "Total",
                        "${FormatUtils.formatBytes(vpnState.traffic.downloadBytes)} / ${FormatUtils.formatBytes(vpnState.traffic.uploadBytes)}"
                    )
                }

                if (tunnelComparison != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Tunnel: ${tunnelComparison.tunnelLatencyMs} ms · ${FormatUtils.formatMbps(tunnelComparison.tunnelDownloadMbps)} (${tunnelComparison.retentionPercent}% of baseline)",
                        style = MaterialTheme.typography.labelMedium,
                        color = statusSuccess
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (vpnState.status == VpnStatus.CONNECTED && activeServer != null) {
                        OutlinedButton(
                            onClick = { onTestTunnel(activeServer.hostName) },
                            enabled = !isTestingTunnel,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            if (isTestingTunnel) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Testing...")
                            } else {
                                Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Test Tunnel")
                            }
                        }
                    }

                    Button(
                        onClick = onDisconnect,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            when (vpnState.status) {
                                VpnStatus.RECONNECTING -> "Stop Retry"
                                VpnStatus.CONNECTING -> "Cancel"
                                else -> "Disconnect"
                            }
                        )
                    }
                }
            } else if (activeServer != null && activeProto != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = { onManualConnectLast(activeServer, activeProto) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Connect ${activeServer.hostName} (${activeProto.shortLabel})")
                }
            }

            // Integrated compact Public IP & Location strip
            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = if (vpnState.status == VpnStatus.CONNECTED) statusSuccess else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    when {
                        publicIpInfo?.isLoading == true -> {
                            Text(
                                text = "Checking public IP & location...",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        publicIpInfo != null && publicIpInfo.hasData -> {
                            Column {
                                Text(
                                    text = "${publicIpInfo.ipAddress} · ${publicIpInfo.flagEmoji} ${publicIpInfo.locationSummary.ifBlank { publicIpInfo.country }}",
                                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                                    color = if (vpnState.status == VpnStatus.CONNECTED) statusSuccess else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (publicIpInfo.isp.isNotBlank()) {
                                    Text(
                                        text = publicIpInfo.isp,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        !publicIpInfo?.errorMessage.isNullOrBlank() -> {
                            Text(
                                text = publicIpInfo?.errorMessage ?: "Public IP check failed",
                                style = MaterialTheme.typography.labelMedium,
                                color = statusDanger,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        else -> {
                            Text(
                                text = "Public IP & exit location checked automatically on connect",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (publicIpInfo?.isLoading == true) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = onRefreshIp, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh Public IP",
                            modifier = Modifier.size(18.dp)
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
