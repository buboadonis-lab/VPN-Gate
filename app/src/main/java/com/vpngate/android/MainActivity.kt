package com.vpngate.android

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.vpngate.android.ui.VpnGateApp
import com.vpngate.android.ui.VpnGateViewModel
import com.vpngate.android.ui.theme.VPNGateTheme
import com.vpngate.android.vpn.VpnControlReceiver
import com.vpngate.android.vpn.VpnManager
import com.vpngate.android.vpn.VpnNotificationActionDispatcher
import com.vpngate.android.vpn.VpnStatus
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private val viewModel: VpnGateViewModel by viewModels()
    private lateinit var vpnManager: VpnManager

    private val vpnConsentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        vpnManager.onVpnPermissionResult(result.resultCode == Activity.RESULT_OK)
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        val ui = viewModel.uiState.value
        vpnManager.setNotificationContext(
            fallbackServer = ui.lastConnectedServer ?: ui.allServers.firstOrNull(),
            publicIpInfo = ui.publicIpInfo,
            fallbackProtocol = ui.lastConnectedProtocol,
            wasActive = ui.lastConnectionWasActive
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        vpnManager = VpnManager(
            activity = this,
            apiClient = viewModel.apiClient,
            vpnPermissionLauncher = vpnConsentLauncher
        )
        requestNotificationPermissionIfNeeded()

        wireNotificationControls()
        observeVpnAndUiState()

        val initialUi = viewModel.uiState.value
        vpnManager.syncConnectionStatus(
            fallbackServer = initialUi.lastConnectedServer,
            fallbackProtocol = initialUi.lastConnectedProtocol,
            wasActive = initialUi.lastConnectionWasActive
        )

        handleDisconnectIntent(intent)

        setContent {
            VPNGateTheme {
                VpnGateApp(
                    viewModel = viewModel,
                    vpnStateFlow = vpnManager.state,
                    onConnectServer = { server, protocol ->
                        val state = viewModel.uiState.value
                        vpnManager.connect(
                            server = server,
                            credentials = state.credentials,
                            networkSettings = state.networkSettings,
                            protocol = protocol
                        )
                    },
                    onDisconnectVpn = {
                        viewModel.onVpnDisconnectedByUser()
                        vpnManager.disconnect()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDisconnectIntent(intent)
    }

    private fun handleDisconnectIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(VpnControlReceiver.EXTRA_DISCONNECT_FROM_NOTIFICATION, false) == true) {
            intent.removeExtra(VpnControlReceiver.EXTRA_DISCONNECT_FROM_NOTIFICATION)
            viewModel.onVpnDisconnectedByUser()
            if (::vpnManager.isInitialized) {
                vpnManager.disconnect()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::vpnManager.isInitialized) {
            val ui = viewModel.uiState.value
            vpnManager.syncConnectionStatus(
                fallbackServer = ui.lastConnectedServer,
                fallbackProtocol = ui.lastConnectedProtocol,
                wasActive = ui.lastConnectionWasActive
            )
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun wireNotificationControls() {
        VpnNotificationActionDispatcher.onConnectRequested = {
            runOnUiThread {
                val uiState = viewModel.uiState.value
                val target = vpnManager.state.value.activeServer
                    ?: uiState.lastConnectedServer
                    ?: uiState.allServers.firstOrNull()
                if (target != null) {
                    val proto = uiState.lastConnectedProtocol ?: target.selectedProtocol
                    vpnManager.connect(
                        server = target,
                        credentials = uiState.credentials,
                        networkSettings = uiState.networkSettings,
                        protocol = proto
                    )
                }
            }
        }
        VpnNotificationActionDispatcher.onDisconnectRequested = {
            runOnUiThread {
                viewModel.onVpnDisconnectedByUser()
                vpnManager.disconnect()
            }
        }
    }

    private fun observeVpnAndUiState() {
        var lastRecordedConnectKey: String? = null
        lifecycleScope.launch {
            vpnManager.state.collect { snapshot ->
                if (snapshot.status == VpnStatus.CONNECTED && snapshot.activeServer != null) {
                    val proto = snapshot.activeProtocol ?: snapshot.activeServer.selectedProtocol
                    val key = "${snapshot.activeServer.id}|${proto.name}"
                    if (lastRecordedConnectKey != key) {
                        lastRecordedConnectKey = key
                        viewModel.onVpnConnected(snapshot.activeServer, proto)
                    }
                } else if (snapshot.status == VpnStatus.DISCONNECTED || snapshot.status == VpnStatus.CONNECTING) {
                    lastRecordedConnectKey = null
                }
            }
        }

        lifecycleScope.launch {
            viewModel.uiState.collect { ui ->
                vpnManager.setNotificationContext(
                    fallbackServer = ui.lastConnectedServer ?: ui.allServers.firstOrNull(),
                    publicIpInfo = ui.publicIpInfo,
                    fallbackProtocol = ui.lastConnectedProtocol,
                    wasActive = ui.lastConnectionWasActive
                )
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        VpnNotificationActionDispatcher.onConnectRequested = null
        VpnNotificationActionDispatcher.onDisconnectRequested = null
        if (::vpnManager.isInitialized) {
            vpnManager.release()
        }
    }
}
