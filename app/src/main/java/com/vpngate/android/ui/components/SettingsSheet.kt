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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vpngate.android.model.BaselineConnectionMetrics
import com.vpngate.android.model.NetworkSettings
import com.vpngate.android.model.VpnCredentials
import com.vpngate.android.model.VpnProtocol

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(
    credentials: VpnCredentials,
    networkSettings: NetworkSettings,
    baseline: BaselineConnectionMetrics?,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSelectDefaultProtocol: (VpnProtocol?) -> Unit,
    onOpenCredentials: () -> Unit,
    onOpenNetworkSettings: () -> Unit,
    onRunSpeedTest: () -> Unit
) {
    val protocolChoices: List<Pair<VpnProtocol?, String>> = listOf(
        null to "Auto (Best)",
        VpnProtocol.TCP to VpnProtocol.TCP.shortLabel,
        VpnProtocol.UDP to VpnProtocol.UDP.shortLabel,
        VpnProtocol.MS_SSTP to VpnProtocol.MS_SSTP.shortLabel,
        VpnProtocol.SSL_VPN to VpnProtocol.SSL_VPN.shortLabel,
        VpnProtocol.L2TP_IPSEC to VpnProtocol.L2TP_IPSEC.shortLabel,
        VpnProtocol.IKEV2_IPSEC to VpnProtocol.IKEV2_IPSEC.shortLabel
    ).filter { (proto, _) -> proto == null || proto.isSupportedOnAndroidDevice() }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Settings & Diagnostics",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            // 1. Default Protocol Preference
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Default Protocol",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Applied automatically to compatible servers and new manual configs",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        protocolChoices.forEach { (proto, label) ->
                            FilterChip(
                                selected = networkSettings.defaultProtocol == proto,
                                onClick = { onSelectDefaultProtocol(proto) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            // 2. Auth Credentials
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "VPN Credentials",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${credentials.username} / ${credentials.password} (VPN Gate default: vpn / vpn)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onOpenCredentials()
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Edit")
                    }
                }
            }

            // 3. DNS, SNI & Direct IP
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "DNS, SNI & Routing",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = buildString {
                                append(if (networkSettings.useCustomDns) "DNS ${networkSettings.primaryDns}" else "Default DNS")
                                append(if (networkSettings.useSniSpoofing && networkSettings.sniHostname.isNotBlank()) " · SNI ${networkSettings.sniHostname}" else "")
                                append(if (networkSettings.preferDirectIp) " · Direct IP" else " · DDNS Hostname")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onOpenNetworkSettings()
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Configure")
                    }
                }
            }

            HorizontalDivider()

            // 4. Baseline Internet Quality
            BaselineQualityCard(
                baseline = baseline,
                isBusy = isBusy,
                onRerunBenchmark = onRunSpeedTest
            )

            // 5. Protocol Guide
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Supported Protocols",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "• OVPN-TCP / OVPN-UDP: OpenVPN tunnels\n" +
                            "• MS-SSTP: Microsoft Secure Socket Tunneling Protocol (TLS port 443, separate from OpenVPN)\n" +
                            "• SSL-VPN: SoftEther SSL-VPN over HTTPS/TLS\n" +
                            "• IKEv2 / L2TP: IPsec protocols (Android 12+ removed L2TP/IPsec support; use OpenVPN or MS-SSTP)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Done")
            }
        }
    }
}
