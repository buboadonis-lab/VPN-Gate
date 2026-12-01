package com.vpngate.android.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vpngate.android.model.NetworkSettings

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NetworkSettingsDialog(
    current: NetworkSettings,
    onDismiss: () -> Unit,
    onSave: (NetworkSettings) -> Unit
) {
    var useCustomDns by remember { mutableStateOf(current.useCustomDns) }
    var primaryDns by remember { mutableStateOf(current.primaryDns) }
    var secondaryDns by remember { mutableStateOf(current.secondaryDns) }
    var useSniSpoofing by remember { mutableStateOf(current.useSniSpoofing) }
    var sniHostname by remember { mutableStateOf(current.sniHostname) }
    var preferDirectIp by remember { mutableStateOf(current.preferDirectIp) }

    val dnsPresets = listOf(
        Triple("Cloudflare", "1.1.1.1", "1.0.0.1"),
        Triple("Google", "8.8.8.8", "8.8.4.4"),
        Triple("Quad9", "9.9.9.9", "149.112.112.112"),
        Triple("AdGuard", "94.140.14.14", "94.140.15.15")
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("DNS & SNI Spoofing Settings") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Custom DNS Servers", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Overrides pushed VPN DNS in OpenVPN & MS-SSTP",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = useCustomDns, onCheckedChange = { useCustomDns = it })
                }

                if (useCustomDns) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        dnsPresets.forEach { (label, p1, p2) ->
                            FilterChip(
                                selected = primaryDns.trim() == p1,
                                onClick = {
                                    primaryDns = p1
                                    secondaryDns = p2
                                },
                                label = { Text(label) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = primaryDns,
                        onValueChange = { primaryDns = it },
                        label = { Text("Primary DNS") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = secondaryDns,
                        onValueChange = { secondaryDns = it },
                        label = { Text("Secondary DNS (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("SNI Spoofing", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Spoofs TLS ClientHello SNI in MS-SSTP/SSL-VPN and Host header in OpenVPN",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = useSniSpoofing, onCheckedChange = { useSniSpoofing = it })
                }

                if (useSniSpoofing) {
                    OutlinedTextField(
                        value = sniHostname,
                        onValueChange = { sniHostname = it },
                        label = { Text("Spoofed SNI Hostname") },
                        placeholder = { Text("e.g. www.cloudflare.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Prefer Direct IP", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Bypasses .opengw.net DNS blocking if DDNS fails",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = preferDirectIp, onCheckedChange = { preferDirectIp = it })
                }
                Spacer(modifier = Modifier.height(2.dp))
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        NetworkSettings(
                            useCustomDns = useCustomDns,
                            primaryDns = primaryDns.trim().ifBlank { "1.1.1.1" },
                            secondaryDns = secondaryDns.trim(),
                            useSniSpoofing = useSniSpoofing,
                            sniHostname = sniHostname.trim(),
                            preferDirectIp = preferDirectIp
                        )
                    )
                },
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
