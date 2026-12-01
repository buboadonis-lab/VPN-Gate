package com.vpngate.android.vpn

import ai.bongotech.bongovpn.BongoVpn
import androidx.appcompat.app.AppCompatActivity
import com.vpngate.android.MainActivity
import com.vpngate.android.R
import com.vpngate.android.data.OvpnConfigDecoder
import com.vpngate.android.model.VpnCredentials
import com.vpngate.android.model.VpnServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class VpnManager(private val activity: AppCompatActivity) {

    private val bongoVpn = BongoVpn(activity)

    private val _state = MutableStateFlow(VpnConnectionSnapshot())
    val state: StateFlow<VpnConnectionSnapshot> = _state.asStateFlow()

    init {
        bongoVpn.setVpnListener(object : BongoVpn.VpnListener {
            override fun onVpnConnected() {
                _state.update { current ->
                    current.copy(
                        status = VpnStatus.CONNECTED,
                        statusDetail = "Tunnel established",
                        errorMessage = null
                    )
                }
            }

            override fun onVpnStopped() {
                _state.update { current ->
                    current.copy(
                        status = VpnStatus.DISCONNECTED,
                        statusDetail = "Disconnected",
                        traffic = VpnTrafficStats()
                    )
                }
            }

            override fun onStatusUpdate(status: String) {
                _state.update { current ->
                    val nextStatus = when {
                        current.status == VpnStatus.DISCONNECTING -> VpnStatus.DISCONNECTING
                        bongoVpn.isConnected() -> VpnStatus.CONNECTED
                        else -> current.status
                    }
                    current.copy(
                        status = nextStatus,
                        statusDetail = status.ifBlank { current.statusDetail }
                    )
                }
            }

            override fun onError(errorMessage: String) {
                _state.update { current ->
                    current.copy(
                        status = VpnStatus.ERROR,
                        statusDetail = "Connection failed",
                        errorMessage = errorMessage
                    )
                }
            }

            override fun onSpeedUpdate(
                downloadBytes: Long,
                uploadBytes: Long,
                downloadSpeed: Long,
                uploadSpeed: Long
            ) {
                _state.update { current ->
                    current.copy(
                        traffic = VpnTrafficStats(
                            downloadBytes = downloadBytes,
                            uploadBytes = uploadBytes,
                            downloadSpeedBps = downloadSpeed,
                            uploadSpeedBps = uploadSpeed
                        )
                    )
                }
            }
        })
    }

    fun requestNotificationPermissionIfNeeded() {
        runCatching {
            if (!bongoVpn.hasNotificationPermission()) {
                bongoVpn.requestNotificationPermission()
            }
        }
    }

    fun connect(
        server: VpnServer,
        credentials: VpnCredentials,
        preferDirectIp: Boolean = true
    ) {
        if (bongoVpn.isConnected()) {
            bongoVpn.stopVpn()
        }

        val preparedConfig = OvpnConfigDecoder.prepareConfigForConnection(
            ovpnConfig = server.ovpnConfig,
            serverIp = server.ip,
            preferDirectIp = preferDirectIp
        )

        _state.value = VpnConnectionSnapshot(
            status = VpnStatus.CONNECTING,
            activeServer = server,
            statusDetail = "Preparing ${server.countryLong} (${server.ovpnConfig.protocol.label})...",
            errorMessage = null,
            traffic = VpnTrafficStats()
        )

        runCatching {
            bongoVpn.attachFromString(
                preparedConfig,
                credentials.username,
                credentials.password
            )

            bongoVpn.showNotification()
                .title("VPN Gate · ${server.countryLong}")
                .connectedText("Connected to ${server.hostName} (${server.ip})")
                .smallIcon(R.drawable.ic_vpn_shield)
                .showSpeed(true)
                .targetActivity(MainActivity::class.java)

            if (bongoVpn.hasVpnPermission()) {
                bongoVpn.startVpn()
            } else {
                _state.update {
                    it.copy(statusDetail = "Waiting for Android VPN permission...")
                }
                bongoVpn.requestVpnPermission()
            }
        }.onFailure { throwable ->
            _state.update {
                it.copy(
                    status = VpnStatus.ERROR,
                    statusDetail = "Failed to start VPN",
                    errorMessage = throwable.message ?: "Unknown OpenVPN initialization error"
                )
            }
        }
    }

    fun disconnect() {
        _state.update {
            it.copy(
                status = VpnStatus.DISCONNECTING,
                statusDetail = "Disconnecting..."
            )
        }
        runCatching { bongoVpn.stopVpn() }.onFailure {
            _state.update {
                it.copy(
                    status = VpnStatus.DISCONNECTED,
                    statusDetail = "Disconnected",
                    traffic = VpnTrafficStats()
                )
            }
        }
    }

    fun release() {
        runCatching { bongoVpn.release() }
    }
}
