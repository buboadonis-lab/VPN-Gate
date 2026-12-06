package com.vpngate.android.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.vpngate.android.benchmark.ServerSorter
import com.vpngate.android.data.OvpnConfigDecoder
import com.vpngate.android.model.OvpnConfigInfo
import com.vpngate.android.model.ProtocolEndpoint
import com.vpngate.android.model.VpnProtocol
import com.vpngate.android.model.VpnServer
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConfigEditorDialog(
    existingServer: VpnServer?,
    defaultProtocol: VpnProtocol? = null,
    onDismiss: () -> Unit,
    onSave: (server: VpnServer, isNew: Boolean) -> Unit
) {
    val isNew = existingServer == null
    val context = LocalContext.current

    var hostName by remember { mutableStateOf(existingServer?.hostName ?: "") }
    var ip by remember { mutableStateOf(existingServer?.ip ?: "") }
    var countryName by remember { mutableStateOf(existingServer?.countryLong ?: "Custom") }
    var countryCode by remember { mutableStateOf(existingServer?.countryShort ?: "UN") }
    var protocol by remember {
        mutableStateOf(
            existingServer?.selectedProtocol?.takeIf { it != VpnProtocol.UNKNOWN && it.isSupportedOnAndroidDevice() }
                ?: defaultProtocol?.takeIf { it != VpnProtocol.UNKNOWN && it.isSupportedOnAndroidDevice() }
                ?: VpnProtocol.TCP
        )
    }
    var portText by remember {
        mutableStateOf((existingServer?.primaryPort ?: defaultPortFor(protocol)).toString())
    }
    var username by remember { mutableStateOf(existingServer?.customUsername ?: "vpn") }
    var password by remember { mutableStateOf(existingServer?.customPassword ?: "vpn") }
    var ipsecPsk by remember { mutableStateOf(existingServer?.ipsecPsk ?: "vpn") }
    var customDns by remember { mutableStateOf(existingServer?.customDnsOverride ?: "") }
    var customSni by remember { mutableStateOf(existingServer?.customSniOverride ?: "") }
    var rawOvpn by remember { mutableStateOf(existingServer?.ovpnConfig?.rawConfig ?: "") }
    var validationError by remember { mutableStateOf<String?>(null) }

    val ovpnPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let { text ->
                rawOvpn = text
                val parsed = OvpnConfigDecoder.parseOvpnText(text, fallbackHost = ip.ifBlank { hostName })
                if (parsed != null) {
                    if (hostName.isBlank()) hostName = parsed.remoteHost
                    if (ip.isBlank()) ip = parsed.remoteHost
                    portText = parsed.remotePort.toString()
                    if (parsed.protocol == VpnProtocol.UDP || parsed.protocol == VpnProtocol.TCP) {
                        protocol = parsed.protocol
                    }
                }
            }
        }
    }

    val supportedChoices = listOf(
        VpnProtocol.TCP,
        VpnProtocol.UDP,
        VpnProtocol.MS_SSTP,
        VpnProtocol.SSL_VPN,
        VpnProtocol.L2TP_IPSEC,
        VpnProtocol.IKEV2_IPSEC
    ).filter { it.isSupportedOnAndroidDevice() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (isNew) "Add VPN Configuration" else "Edit Configuration")
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Protocol", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    supportedChoices.forEach { choice ->
                        FilterChip(
                            selected = protocol == choice,
                            onClick = {
                                protocol = choice
                                if (isNew) {
                                    portText = defaultPortFor(choice).toString()
                                }
                            },
                            label = { Text(choice.shortLabel) }
                        )
                    }
                }

                if (protocol.isOpenVpn) {
                    OutlinedButton(
                        onClick = { ovpnPickerLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Import .ovpn File")
                    }
                }

                OutlinedTextField(
                    value = hostName,
                    onValueChange = { hostName = it },
                    label = { Text("Name / Hostname") },
                    placeholder = { Text("e.g. public-vpn-100.opengw.net") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = ip,
                    onValueChange = { ip = it },
                    label = { Text("Server IP / Remote Address") },
                    placeholder = { Text("e.g. 203.0.113.10") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Port") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = countryName,
                    onValueChange = { countryName = it },
                    label = { Text("Region / Country Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Username (VPN Gate default: vpn)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password (VPN Gate default: vpn)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (protocol == VpnProtocol.L2TP_IPSEC || protocol == VpnProtocol.IKEV2_IPSEC) {
                    OutlinedTextField(
                        value = ipsecPsk,
                        onValueChange = { ipsecPsk = it },
                        label = { Text("IPsec Pre-Shared Key (PSK)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = customDns,
                    onValueChange = { customDns = it },
                    label = { Text("Config DNS Override (optional, comma-separated)") },
                    placeholder = { Text("e.g. 1.1.1.1, 8.8.8.8") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = customSni,
                    onValueChange = { customSni = it },
                    label = { Text("Config SNI Spoof Override (optional)") },
                    placeholder = { Text("e.g. www.cloudflare.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (protocol.isOpenVpn) {
                    OutlinedTextField(
                        value = rawOvpn,
                        onValueChange = { rawOvpn = it },
                        label = { Text("Raw .ovpn Config (editable)") },
                        textStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 220.dp)
                    )
                }

                if (!validationError.isNullOrBlank()) {
                    Text(
                        text = validationError!!,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val cleanHost = hostName.trim().ifBlank { ip.trim() }
                    val cleanIp = ip.trim().ifBlank { cleanHost }
                    val port = portText.toIntOrNull()?.takeIf { it in 1..65535 } ?: defaultPortFor(protocol)

                    if (cleanIp.isBlank()) {
                        validationError = "Enter a Server IP or Hostname."
                        return@TextButton
                    }

                    val parsedOvpn = if (protocol.isOpenVpn && rawOvpn.isNotBlank()) {
                        OvpnConfigDecoder.parseOvpnText(rawOvpn, cleanIp)?.copy(
                            protocol = protocol,
                            remoteHost = cleanIp,
                            remotePort = port
                        ) ?: OvpnConfigDecoder.buildManualOvpnConfig(cleanIp, port, protocol)
                    } else if (protocol.isOpenVpn) {
                        OvpnConfigDecoder.buildManualOvpnConfig(cleanIp, port, protocol)
                    } else {
                        existingServer?.ovpnConfig ?: OvpnConfigInfo(
                            rawConfig = rawOvpn,
                            protocol = protocol,
                            remoteHost = cleanIp,
                            remotePort = port,
                            cipher = null,
                            authAlgorithm = null,
                            hasAuthUserPassDirective = true
                        )
                    }

                    val existingEndpoints = existingServer?.supportedProtocols.orEmpty()
                        .filterNot { it.protocol == protocol }
                    val updatedEndpoints = listOf(ProtocolEndpoint(protocol, port, cleanHost)) + existingEndpoints

                    val base = existingServer ?: VpnServer(
                        hostName = cleanHost,
                        ip = cleanIp,
                        score = 1_000_000L,
                        pingMs = null,
                        speedBps = 100_000_000L,
                        countryLong = countryName.trim().ifBlank { "Custom" },
                        countryShort = countryCode.trim().take(2).ifBlank { "UN" },
                        numVpnSessions = 0,
                        uptimeMs = 0L,
                        totalUsers = 0L,
                        totalTrafficBytes = 0L,
                        logType = "Custom",
                        operator = "Manual",
                        message = "",
                        ovpnConfig = parsedOvpn,
                        stableId = "manual|${UUID.randomUUID()}"
                    )

                    val saved = base.copy(
                        hostName = cleanHost,
                        ip = cleanIp,
                        countryLong = countryName.trim().ifBlank { base.countryLong },
                        countryShort = countryCode.trim().take(2).ifBlank { base.countryShort },
                        ovpnConfig = parsedOvpn,
                        supportedProtocols = updatedEndpoints,
                        selectedProtocol = protocol,
                        sstpHostname = if (protocol == VpnProtocol.MS_SSTP || protocol == VpnProtocol.SSL_VPN) cleanHost else base.sstpHostname,
                        sstpPort = if (protocol == VpnProtocol.MS_SSTP) port else base.sstpPort,
                        sslVpnPort = if (protocol == VpnProtocol.SSL_VPN) port else base.sslVpnPort,
                        l2tpSupported = protocol == VpnProtocol.L2TP_IPSEC || base.l2tpSupported,
                        isManual = base.isManual || isNew,
                        isEdited = !isNew,
                        customUsername = username.trim().takeIf { it.isNotEmpty() },
                        customPassword = password.trim().takeIf { it.isNotEmpty() },
                        ipsecPsk = ipsecPsk.trim().takeIf { it.isNotEmpty() },
                        customDnsOverride = customDns.trim().takeIf { it.isNotEmpty() },
                        customSniOverride = customSni.trim().takeIf { it.isNotEmpty() }
                    )

                    val scored = saved.copy(
                        lineQualityScore = ServerSorter.computeLineQualityScore(saved),
                        sessionsAndQualityScore = ServerSorter.computeSessionsAndQualityScore(saved)
                    )
                    onSave(scored, isNew)
                }
            ) {
                Text(if (isNew) "Add Config" else "Save Changes")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun defaultPortFor(protocol: VpnProtocol): Int = when (protocol) {
    VpnProtocol.TCP, VpnProtocol.MS_SSTP, VpnProtocol.SSL_VPN -> 443
    VpnProtocol.UDP -> 1195
    VpnProtocol.L2TP_IPSEC -> 1701
    VpnProtocol.IKEV2_IPSEC -> 500
    VpnProtocol.UNKNOWN -> 443
}
