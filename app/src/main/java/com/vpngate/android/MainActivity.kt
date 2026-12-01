package com.vpngate.android

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.vpngate.android.ui.VpnGateApp
import com.vpngate.android.ui.VpnGateViewModel
import com.vpngate.android.ui.theme.VPNGateTheme
import com.vpngate.android.vpn.VpnManager

class MainActivity : AppCompatActivity() {

    private val viewModel: VpnGateViewModel by viewModels()
    private lateinit var vpnManager: VpnManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        vpnManager = VpnManager(this)
        vpnManager.requestNotificationPermissionIfNeeded()

        setContent {
            VPNGateTheme {
                VpnGateApp(
                    viewModel = viewModel,
                    vpnStateFlow = vpnManager.state,
                    onConnectServer = { server ->
                        val state = viewModel.uiState.value
                        vpnManager.connect(
                            server = server,
                            credentials = state.credentials,
                            preferDirectIp = state.preferDirectIp
                        )
                    },
                    onDisconnectVpn = {
                        vpnManager.disconnect()
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::vpnManager.isInitialized) {
            vpnManager.release()
        }
    }
}
