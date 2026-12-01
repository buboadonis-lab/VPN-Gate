package com.vpngate.android.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    credentials: VpnCredentials,
    networkSettings: NetworkSettings,
    baseline: BaselineConnectionMetrics?,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onOpenCredentials: () -> Unit,
    onOpenNetworkSettings: () -> Unit,
    onRunSpeedTest: () -> Unit
) {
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

            // 1. Auth Credentials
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

            // 2. DNS, SNI & Direct IP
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

            // 3. Baseline Internet Quality
            BaselineQualityCard(
                baseline = baseline,
                isBusy = isBusy,
                onRerunBenchmark = onRunSpeedTest
            )

            // 4. Protocol Guide (explains OpenVPN vs MS-SSTP / SSL-VPN / L2TP / IKEv2)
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
                            "• L2TP/IPsec & IKEv2: IPsec protocols (Android 12+ routes L2TP nodes via MS-SSTP or System VPN)",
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
