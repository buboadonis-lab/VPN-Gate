package com.vpngate.android.vpn

import ai.bongotech.bongovpn.BongoVpn
import android.content.Intent
import android.net.Ikev2VpnProfile
import android.net.VpnManager as AndroidOsVpnManager
import android.net.VpnService
import android.os.Build
import android.provider.Settings
import androidx.activity.result.ActivityResultLauncher
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.vpngate.android.MainActivity
import com.vpngate.android.R
import com.vpngate.android.data.OvpnAuthMode
import com.vpngate.android.data.OvpnConfigDecoder
import com.vpngate.android.data.VpnGateApiClient
import com.vpngate.android.model.NetworkSettings
import com.vpngate.android.model.PublicIpInfo
import com.vpngate.android.model.VpnCredentials
import com.vpngate.android.model.VpnProtocol
import com.vpngate.android.model.VpnServer
import com.vpngate.android.sstp.SstpEngineState
import com.vpngate.android.sstp.SstpProfileConfig
import com.vpngate.android.sstp.SstpRuntimeBus
import com.vpngate.android.sstp.service.ACTION_SSTP_CONNECT
import com.vpngate.android.sstp.service.ACTION_SSTP_DISCONNECT
import com.vpngate.android.sstp.service.SstpVpnService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class VpnManager(
    private val activity: AppCompatActivity,
    private val apiClient: VpnGateApiClient,
    private val vpnPermissionLauncher: ActivityResultLauncher<Intent>
) {
    private val bongoVpn = BongoVpn(activity)
    private val notificationManager = VpnNotificationManager(activity)

    private val _state = MutableStateFlow(VpnConnectionSnapshot())
    val state: StateFlow<VpnConnectionSnapshot> = _state.asStateFlow()

    private var lastCredentials: VpnCredentials = VpnCredentials.siteDefault()
    private var lastNetworkSettings: NetworkSettings = NetworkSettings()
    private var lastPublicIpInfo: PublicIpInfo? = null
    private var fallbackNotificationServer: VpnServer? = null

    @Volatile
    private var manualDisconnectRequested: Boolean = false

    @Volatile
    private var shouldAutoReconnect: Boolean = false

    private var currentAuthAttemptIndex: Int = 0
    private var reconnectAttempt: Int = 0
    private var reconnectJob: Job? = null
    private var connectJob: Job? = null
    private var pendingSstpStartAfterPermission: SstpProfileConfig? = null

    init {
        setupBongoListener()
        observeSstpBus()
    }

    private fun setupBongoListener() {
        bongoVpn.setVpnListener(object : BongoVpn.VpnListener {
            override fun onVpnConnected() {
                val activeProto = _state.value.activeProtocol ?: VpnProtocol.TCP
                if (!activeProto.isOpenVpn) return
                reconnectAttempt = 0
                currentAuthAttemptIndex = 0
                _state.update { current ->
                    current.copy(
                        status = VpnStatus.CONNECTED,
                        statusDetail = "${activeProto.label} tunnel established",
                        errorMessage = null,
                        reconnectAttempt = 0,
                        autoReconnectArmed = shouldAutoReconnect
                    )
                }
                refreshNotification()
            }

            override fun onVpnStopped() {
                val activeProto = _state.value.activeProtocol ?: VpnProtocol.TCP
                if (!activeProto.isOpenVpn) return

                if (!manualDisconnectRequested && shouldAutoReconnect && _state.value.activeServer != null) {
                    scheduleAutoReconnect("Connection dropped unexpectedly")
                } else {
                    _state.update { current ->
                        current.copy(
                            status = VpnStatus.DISCONNECTED,
                            statusDetail = "Disconnected",
                            reconnectAttempt = 0,
                            autoReconnectArmed = false,
                            traffic = VpnTrafficStats()
                        )
                    }
                    refreshNotification()
                }
            }

            override fun onStatusUpdate(status: String) {
                val activeProto = _state.value.activeProtocol ?: VpnProtocol.TCP
                if (!activeProto.isOpenVpn) return
                _state.update { current ->
                    val nextStatus = when {
                        current.status == VpnStatus.DISCONNECTING -> VpnStatus.DISCONNECTING
                        current.status == VpnStatus.RECONNECTING -> VpnStatus.RECONNECTING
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
                val activeProto = _state.value.activeProtocol ?: VpnProtocol.TCP
                if (!activeProto.isOpenVpn) return
                handleProtocolError(errorMessage)
            }

            override fun onSpeedUpdate(
                downloadBytes: Long,
                uploadBytes: Long,
                downloadSpeed: Long,
                uploadSpeed: Long
            ) {
                val activeProto = _state.value.activeProtocol ?: VpnProtocol.TCP
                if (!activeProto.isOpenVpn) return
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

    private fun observeSstpBus() {
        activity.lifecycleScope.launch {
            SstpRuntimeBus.snapshot.collect { sstp ->
                val activeProto = _state.value.activeProtocol ?: return@collect
                if (!activeProto.isSstpEngine) return@collect

                when (sstp.state) {
                    SstpEngineState.IDLE -> Unit
                    SstpEngineState.CONNECTING -> {
                        _state.update {
                            it.copy(
                                status = VpnStatus.CONNECTING,
                                statusDetail = sstp.detail,
                                errorMessage = null
                            )
                        }
                    }
                    SstpEngineState.CONNECTED -> {
                        reconnectAttempt = 0
                        currentAuthAttemptIndex = 0
                        _state.update {
                            it.copy(
                                status = VpnStatus.CONNECTED,
                                statusDetail = sstp.detail,
                                errorMessage = null,
                                reconnectAttempt = 0,
                                autoReconnectArmed = shouldAutoReconnect,
                                traffic = VpnTrafficStats(
                                    downloadBytes = sstp.rxBytes,
                                    uploadBytes = sstp.txBytes,
                                    downloadSpeedBps = sstp.rxSpeedBps,
                                    uploadSpeedBps = sstp.txSpeedBps
                                )
                            )
                        }
                        refreshNotification()
                    }
                    SstpEngineState.DISCONNECTING -> {
                        _state.update {
                            it.copy(status = VpnStatus.DISCONNECTING, statusDetail = sstp.detail)
                        }
                    }
                    SstpEngineState.DISCONNECTED -> {
                        if (!manualDisconnectRequested && shouldAutoReconnect && _state.value.activeServer != null) {
                            scheduleAutoReconnect("MS-SSTP tunnel disconnected unexpectedly")
                        } else {
                            _state.update {
                                it.copy(
                                    status = VpnStatus.DISCONNECTED,
                                    statusDetail = "Disconnected",
                                    reconnectAttempt = 0,
                                    autoReconnectArmed = false,
                                    traffic = VpnTrafficStats()
                                )
                            }
                            refreshNotification()
                        }
                    }
                    SstpEngineState.ERROR -> {
                        val msg = sstp.errorMessage ?: sstp.detail
                        if (!manualDisconnectRequested && shouldAutoReconnect && _state.value.activeServer != null) {
                            if (sstp.isAuthFailure && currentAuthAttemptIndex == 0) {
                                currentAuthAttemptIndex = 1
                                retryWithSiteDefaultCredentials(msg)
                            } else {
                                scheduleAutoReconnect(msg)
                            }
                        } else {
                            _state.update {
                                it.copy(
                                    status = VpnStatus.ERROR,
                                    statusDetail = "Connection failed",
                                    errorMessage = msg,
                                    traffic = VpnTrafficStats()
                                )
                            }
                            refreshNotification()
                        }
                    }
                }
            }
        }
    }

    fun requestNotificationPermissionIfNeeded() {
        runCatching {
            if (!bongoVpn.hasNotificationPermission()) {
                bongoVpn.requestNotificationPermission()
            }
        }
    }

    fun setNotificationContext(
        fallbackServer: VpnServer?,
        publicIpInfo: PublicIpInfo?
    ) {
        fallbackNotificationServer = fallbackServer
        lastPublicIpInfo = publicIpInfo
        refreshNotification()
    }

    fun onVpnPermissionResult(granted: Boolean) {
        val pendingSstp = pendingSstpStartAfterPermission
        pendingSstpStartAfterPermission = null
        if (pendingSstp != null) {
            if (granted) {
                launchSstpService(pendingSstp)
            } else {
                shouldAutoReconnect = false
                _state.update {
                    it.copy(
                        status = VpnStatus.ERROR,
                        statusDetail = "VPN permission denied",
                        errorMessage = "Android VPN permission was denied.",
                        autoReconnectArmed = false
                    )
                }
                refreshNotification()
            }
        }
    }

    fun connect(
        server: VpnServer,
        credentials: VpnCredentials,
        networkSettings: NetworkSettings,
        protocol: VpnProtocol = server.selectedProtocol
    ) {
        reconnectJob?.cancel()
        connectJob?.cancel()
        manualDisconnectRequested = false
        shouldAutoReconnect = true
        reconnectAttempt = 0
        currentAuthAttemptIndex = 0
        lastCredentials = credentials
        lastNetworkSettings = networkSettings
        fallbackNotificationServer = server

        stopAllEnginesQuietly()

        connectJob = activity.lifecycleScope.launch {
            performConnect(
                server = server,
                protocol = protocol,
                credentials = credentials,
                networkSettings = networkSettings,
                authMode = OvpnAuthMode.FORCE_AUTH_USER_PASS
            )
        }
    }

    private suspend fun performConnect(
        server: VpnServer,
        protocol: VpnProtocol,
        credentials: VpnCredentials,
        networkSettings: NetworkSettings,
        authMode: OvpnAuthMode
    ) {
        val effectiveUser = (server.customUsername?.takeIf { it.isNotBlank() } ?: credentials.username).trim().ifBlank { "vpn" }
        val effectivePass = (server.customPassword?.takeIf { it.isNotBlank() } ?: credentials.password).trim().ifBlank { "vpn" }
        val effectiveDns = resolveDnsList(server, networkSettings)
        val effectiveSni = resolveSni(server, networkSettings)

        _state.update {
            it.copy(
                status = if (reconnectAttempt > 0) VpnStatus.RECONNECTING else VpnStatus.CONNECTING,
                activeServer = server,
                activeProtocol = protocol,
                statusDetail = "Connecting ${server.countryLong} via ${protocol.label}...",
                errorMessage = null,
                reconnectAttempt = reconnectAttempt,
                autoReconnectArmed = shouldAutoReconnect,
                traffic = VpnTrafficStats()
            )
        }
        refreshNotification()

        when {
            protocol.isOpenVpn -> {
                var ovpnInfo = server.ovpnConfig
                // If crawled from HTML without inline .ovpn or switching TCP/UDP, fetch on demand when available
                if ((ovpnInfo.rawConfig.isBlank() || (ovpnInfo.protocol != protocol && server.openVpnDownloadPageUrl != null)) &&
                    server.openVpnDownloadPageUrl != null
                ) {
                    _state.update { it.copy(statusDetail = "Fetching ${protocol.label} profile from VPN Gate...") }
                    val fetched = apiClient.fetchOvpnConfigOnDemand(server, protocol, networkSettings.preferDirectIp)
                    if (fetched.isSuccess) {
                        ovpnInfo = fetched.getOrThrow()
                    }
                }
                if (ovpnInfo.rawConfig.isBlank()) {
                    val ep = server.endpointFor(protocol)
                    ovpnInfo = OvpnConfigDecoder.buildManualOvpnConfig(
                        host = ep.hostname.ifBlank { server.ip },
                        port = ep.port,
                        protocol = protocol
                    )
                }

                val ep = server.endpointFor(protocol)
                val preparedConfig = OvpnConfigDecoder.prepareConfigForConnection(
                    ovpnConfig = ovpnInfo,
                    serverIp = server.ip.ifBlank { ep.hostname },
                    preferDirectIp = networkSettings.preferDirectIp,
                    customDnsServers = effectiveDns,
                    sniHostname = effectiveSni,
                    authMode = authMode,
                    targetProtocol = protocol,
                    targetPort = ep.port
                )

                runCatching {
                    bongoVpn.attachFromString(preparedConfig, effectiveUser, effectivePass)
                    bongoVpn.showNotification()
                        .title("VPN Gate · ${server.countryLong}")
                        .connectedText("${protocol.label} · ${server.hostName} (${server.ip})")
                        .smallIcon(R.drawable.ic_vpn_shield)
                        .showSpeed(true)
                        .targetActivity(MainActivity::class.java)

                    if (bongoVpn.hasVpnPermission()) {
                        bongoVpn.startVpn()
                    } else {
                        _state.update { it.copy(statusDetail = "Waiting for Android VPN permission...") }
                        bongoVpn.requestVpnPermission()
                    }
                }.onFailure { throwable ->
                    handleProtocolError(throwable.message ?: "Failed to initialize OpenVPN")
                }
            }

            protocol.isSstpEngine -> {
                val ep = server.endpointFor(protocol)
                val targetHost = ep.hostname.ifBlank { server.sstpHostname ?: server.ip.ifBlank { server.hostName } }
                val sstpConfig = SstpProfileConfig(
                    hostname = targetHost,
                    port = ep.port,
                    username = effectiveUser,
                    password = effectivePass,
                    serverDisplayName = "${server.countryLong} · ${server.hostName}",
                    protocolLabel = protocol.label,
                    verifyCertificate = false,
                    useCustomSni = !effectiveSni.isNullOrBlank(),
                    customSni = effectiveSni.orEmpty(),
                    useCustomDns = effectiveDns.isNotEmpty(),
                    primaryDns = effectiveDns.getOrElse(0) { "" },
                    secondaryDns = effectiveDns.getOrElse(1) { "" }
                )

                val prepareIntent = VpnService.prepare(activity)
                if (prepareIntent != null) {
                    pendingSstpStartAfterPermission = sstpConfig
                    _state.update { it.copy(statusDetail = "Waiting for Android VPN permission...") }
                    vpnPermissionLauncher.launch(prepareIntent)
                } else {
                    launchSstpService(sstpConfig)
                }
            }

            protocol == VpnProtocol.IKEV2_IPSEC -> {
                connectIkev2(server, effectiveUser, effectivePass)
            }

            protocol == VpnProtocol.L2TP_IPSEC -> {
                // Android 12+ removed OS built-in L2TP/IPsec. If server supports MS-SSTP or OpenVPN, guide or fallback cleanly.
                if (server.sstpHostname != null || server.sslVpnPort != null) {
                    _state.update {
                        it.copy(
                            statusDetail = "Android 12+ removed native L2TP/IPsec; bridging via MS-SSTP/TLS on ${server.hostName}..."
                        )
                    }
                    performConnect(
                        server = server,
                        protocol = VpnProtocol.MS_SSTP,
                        credentials = credentials,
                        networkSettings = networkSettings,
                        authMode = authMode
                    )
                } else {
                    shouldAutoReconnect = false
                    val psk = server.ipsecPsk?.takeIf { it.isNotBlank() } ?: "vpn"
                    _state.update {
                        it.copy(
                            status = VpnStatus.ERROR,
                            statusDetail = "L2TP/IPsec requires OS VPN Settings",
                            errorMessage = "Android 12+ removed built-in L2TP/IPsec APIs. Configure in System VPN Settings (Server: ${server.ip}, PSK: $psk, User: $effectiveUser, Pass: $effectivePass) or select MS-SSTP / OpenVPN.",
                            autoReconnectArmed = false
                        )
                    }
                    runCatching {
                        activity.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
                    }
                    refreshNotification()
                }
            }
        }
    }

    private fun connectIkev2(server: VpnServer, username: String, password: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            shouldAutoReconnect = false
            _state.update {
                it.copy(
                    status = VpnStatus.ERROR,
                    statusDetail = "IKEv2/IPsec requires Android 11+",
                    errorMessage = "Built-in IKEv2/IPsec API requires Android 11 (API 30) or higher. Use MS-SSTP or OpenVPN on this device.",
                    autoReconnectArmed = false
                )
            }
            refreshNotification()
            return
        }

        val ep = server.endpointFor(VpnProtocol.IKEV2_IPSEC)
        val serverAddr = ep.hostname.ifBlank { server.ip.ifBlank { server.hostName } }
        val psk = (server.ipsecPsk?.takeIf { it.isNotBlank() } ?: password).toByteArray(Charsets.UTF_8)

        runCatching {
            val vpnManager = activity.getSystemService(AndroidOsVpnManager::class.java)
            val profile = Ikev2VpnProfile.Builder(serverAddr, username)
                .setAuthPsk(psk)
                .build()
            val consentIntent = vpnManager.provisionVpnProfile(profile)
            if (consentIntent != null) {
                vpnPermissionLauncher.launch(consentIntent)
            }
            vpnManager.startProvisionedVpnProfile()
            _state.update {
                it.copy(
                    status = VpnStatus.CONNECTED,
                    statusDetail = "IKEv2/IPsec profile started",
                    errorMessage = null,
                    reconnectAttempt = 0
                )
            }
            refreshNotification()
        }.onFailure { err ->
            handleProtocolError(err.message ?: "IKEv2/IPsec error")
        }
    }

    private fun launchSstpService(config: SstpProfileConfig) {
        SstpRuntimeBus.pendingConfig = config
        val intent = Intent(activity, SstpVpnService::class.java).setAction(ACTION_SSTP_CONNECT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activity.startForegroundService(intent)
        } else {
            activity.startService(intent)
        }
    }

    private fun handleProtocolError(errorMessage: String) {
        val isAuthFailure = isAuthFailedMessage(errorMessage)
        val server = _state.value.activeServer
        val protocol = _state.value.activeProtocol ?: VpnProtocol.TCP

        if (isAuthFailure && server != null && !manualDisconnectRequested) {
            when (currentAuthAttemptIndex) {
                0 -> {
                    // Retry #1 for Auth Failed: force site default "vpn"/"vpn" & original auth directive toggle
                    currentAuthAttemptIndex = 1
                    connectJob?.cancel()
                    connectJob = activity.lifecycleScope.launch {
                        _state.update {
                            it.copy(
                                status = VpnStatus.CONNECTING,
                                statusDetail = "Auth Failed — retrying with alternate auth mode & site defaults (vpn/vpn)..."
                            )
                        }
                        delay(800L)
                        performConnect(
                            server = server,
                            protocol = protocol,
                            credentials = VpnCredentials.siteDefault(),
                            networkSettings = lastNetworkSettings,
                            authMode = OvpnAuthMode.PRESERVE_ORIGINAL
                        )
                    }
                    return
                }
                1 -> {
                    // Retry #2 for Auth Failed: if OpenVPN server also supports MS-SSTP, try MS-SSTP or standard auth-user-pass with vpn/vpn
                    currentAuthAttemptIndex = 2
                    if (protocol.isOpenVpn && server.sstpHostname != null) {
                        connectJob?.cancel()
                        connectJob = activity.lifecycleScope.launch {
                            _state.update {
                                it.copy(
                                    status = VpnStatus.CONNECTING,
                                    statusDetail = "OpenVPN Auth Failed — falling back to MS-SSTP on ${server.hostName}..."
                                )
                            }
                            delay(800L)
                            performConnect(
                                server = server,
                                protocol = VpnProtocol.MS_SSTP,
                                credentials = VpnCredentials.siteDefault(),
                                networkSettings = lastNetworkSettings,
                                authMode = OvpnAuthMode.FORCE_AUTH_USER_PASS
                            )
                        }
                        return
                    }
                }
            }
        }

        if (!manualDisconnectRequested && shouldAutoReconnect && server != null) {
            scheduleAutoReconnect(errorMessage)
        } else {
            _state.update { current ->
                current.copy(
                    status = VpnStatus.ERROR,
                    statusDetail = if (isAuthFailure) "Auth Failed" else "Connection failed",
                    errorMessage = if (isAuthFailure) {
                        "Auth Failed: server rejected credentials or disabled OpenVPN password auth. Try another node or switch protocol (MS-SSTP / TCP / UDP)."
                    } else {
                        errorMessage
                    },
                    traffic = VpnTrafficStats()
                )
            }
            refreshNotification()
        }
    }

    private fun retryWithSiteDefaultCredentials(reason: String) {
        val server = _state.value.activeServer ?: return
        val protocol = _state.value.activeProtocol ?: return
        connectJob?.cancel()
        connectJob = activity.lifecycleScope.launch {
            _state.update {
                it.copy(
                    status = VpnStatus.CONNECTING,
                    statusDetail = "Auth Failed ($reason) — retrying with default credentials (vpn/vpn)..."
                )
            }
            delay(800L)
            performConnect(
                server = server,
                protocol = protocol,
                credentials = VpnCredentials.siteDefault(),
                networkSettings = lastNetworkSettings,
                authMode = OvpnAuthMode.FORCE_AUTH_USER_PASS
            )
        }
    }

    private fun scheduleAutoReconnect(reason: String) {
        val server = _state.value.activeServer ?: return
        val protocol = _state.value.activeProtocol ?: server.selectedProtocol
        reconnectJob?.cancel()
        reconnectAttempt += 1
        val delaySeconds = (reconnectAttempt * 2).coerceIn(2, 10)

        _state.update {
            it.copy(
                status = VpnStatus.RECONNECTING,
                statusDetail = "$reason — auto-reconnecting in ${delaySeconds}s (attempt #$reconnectAttempt)...",
                errorMessage = reason,
                reconnectAttempt = reconnectAttempt,
                autoReconnectArmed = true,
                traffic = VpnTrafficStats()
            )
        }
        refreshNotification()

        reconnectJob = activity.lifecycleScope.launch {
            delay(delaySeconds * 1000L)
            if (manualDisconnectRequested || !shouldAutoReconnect) return@launch
            currentAuthAttemptIndex = 0
            performConnect(
                server = server,
                protocol = protocol,
                credentials = lastCredentials,
                networkSettings = lastNetworkSettings,
                authMode = OvpnAuthMode.FORCE_AUTH_USER_PASS
            )
        }
    }

    fun disconnect() {
        // Only manual disconnect stops auto-reconnect
        manualDisconnectRequested = true
        shouldAutoReconnect = false
        reconnectAttempt = 0
        reconnectJob?.cancel()
        connectJob?.cancel()

        _state.update {
            it.copy(
                status = VpnStatus.DISCONNECTING,
                statusDetail = "Disconnecting...",
                reconnectAttempt = 0,
                autoReconnectArmed = false
            )
        }
        refreshNotification()

        stopAllEnginesQuietly()

        _state.update {
            it.copy(
                status = VpnStatus.DISCONNECTED,
                statusDetail = "Disconnected",
                errorMessage = null,
                reconnectAttempt = 0,
                autoReconnectArmed = false,
                traffic = VpnTrafficStats()
            )
        }
        refreshNotification()
    }

    private fun stopAllEnginesQuietly() {
        runCatching {
            if (bongoVpn.isConnected()) {
                bongoVpn.stopVpn()
            } else {
                bongoVpn.stopVpn()
            }
        }
        runCatching {
            activity.startService(
                Intent(activity, SstpVpnService::class.java).setAction(ACTION_SSTP_DISCONNECT)
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val vm = activity.getSystemService(AndroidOsVpnManager::class.java)
                vm.stopProvisionedVpnProfile()
            }
        }
    }

    private fun resolveDnsList(server: VpnServer, settings: NetworkSettings): List<String> {
        val perConfig = server.customDnsOverride?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        return if (perConfig.isNotEmpty()) perConfig else settings.effectiveDnsList
    }

    private fun resolveSni(server: VpnServer, settings: NetworkSettings): String? {
        val perConfig = server.customSniOverride?.trim()?.takeIf { it.isNotEmpty() }
        if (perConfig != null) return perConfig
        return if (settings.useSniSpoofing && settings.sniHostname.isNotBlank()) {
            settings.sniHostname.trim()
        } else {
            null
        }
    }

    private fun isAuthFailedMessage(msg: String): Boolean {
        val lower = msg.lowercase()
        return lower.contains("auth failed") ||
            lower.contains("auth_failed") ||
            lower.contains("authentication failed") ||
            lower.contains("err_authentication_failed")
    }

    private fun refreshNotification() {
        notificationManager.updateNotification(
            snapshot = _state.value,
            fallbackServer = fallbackNotificationServer,
            publicIpInfo = lastPublicIpInfo
        )
    }

    fun release() {
        reconnectJob?.cancel()
        connectJob?.cancel()
        runCatching { bongoVpn.release() }
    }
}
