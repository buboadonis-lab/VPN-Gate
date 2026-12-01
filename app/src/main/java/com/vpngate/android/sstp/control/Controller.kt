/*
 * Adapted from Open-SSTP-Client (MIT License)
 * Copyright (c) kittoku
 */
package com.vpngate.android.sstp.control

import com.vpngate.android.sstp.AUTH_PROTOCOL_EAP_MSCHAPv2
import com.vpngate.android.sstp.AUTH_PROTOCOL_MSCHAPv2
import com.vpngate.android.sstp.AUTH_PROTOCOl_PAP
import com.vpngate.android.sstp.ControlMessage
import com.vpngate.android.sstp.Result
import com.vpngate.android.sstp.SharedBridge
import com.vpngate.android.sstp.SstpEngineState
import com.vpngate.android.sstp.SstpRuntimeBus
import com.vpngate.android.sstp.Where
import com.vpngate.android.sstp.client.SSTP_REQUEST_TIMEOUT
import com.vpngate.android.sstp.client.SstpClient
import com.vpngate.android.sstp.client.ppp.IpcpClient
import com.vpngate.android.sstp.client.ppp.Ipv6cpClient
import com.vpngate.android.sstp.client.ppp.LCPClient
import com.vpngate.android.sstp.client.ppp.PPPClient
import com.vpngate.android.sstp.client.ppp.PPP_NEGOTIATION_TIMEOUT
import com.vpngate.android.sstp.client.ppp.auth.ChapClient
import com.vpngate.android.sstp.client.ppp.auth.ChapMSCHAPV2Client
import com.vpngate.android.sstp.client.ppp.auth.EAPClient
import com.vpngate.android.sstp.client.ppp.auth.EAPMSAuthClient
import com.vpngate.android.sstp.client.ppp.auth.PAPClient
import com.vpngate.android.sstp.debug.assertAlways
import com.vpngate.android.sstp.io.OutgoingManager
import com.vpngate.android.sstp.io.incoming.IncomingManager
import com.vpngate.android.sstp.terminal.SSL_REQUEST_INTERVAL
import com.vpngate.android.sstp.unit.sstp.SSTP_MESSAGE_TYPE_CALL_ABORT
import com.vpngate.android.sstp.unit.sstp.SSTP_MESSAGE_TYPE_CALL_DISCONNECT
import com.vpngate.android.sstp.unit.sstp.SSTP_MESSAGE_TYPE_CALL_DISCONNECT_ACK
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress

internal class Controller(internal val bridge: SharedBridge) {
    private var sstpClient: SstpClient? = null
    private var pppClient: PPPClient? = null
    private var incomingManager: IncomingManager? = null
    private var outgoingManager: OutgoingManager? = null

    private var lcpClient: LCPClient? = null
    private var papClient: PAPClient? = null
    private var chapClient: ChapClient? = null
    private var eapClient: EAPClient? = null
    private var ipcpClient: IpcpClient? = null
    private var ipv6cpClient: Ipv6cpClient? = null

    private var jobMain: Job? = null
    private var jobTraffic: Job? = null
    private val mutex = Mutex()

    private fun attachHandler() {
        bridge.handler = CoroutineExceptionHandler { _, throwable ->
            val msg = throwable.message ?: throwable.javaClass.simpleName
            killWithError(msg, isAuthFailure = false)
        }
    }

    internal fun launchJobMain() {
        attachHandler()

        jobMain = bridge.service.scope.launch(bridge.handler) {
            SstpRuntimeBus.updateState(
                SstpEngineState.CONNECTING,
                "Establishing TLS${if (bridge.config.useCustomSni) " (SNI: ${bridge.config.customSni})" else ""} to ${bridge.config.hostname}:${bridge.config.port}..."
            )
            bridge.attachSSLTerminal()
            bridge.attachIPTerminal()

            bridge.sslTerminal!!.initialize()
            if (!expectProceeded(Where.SSL, SSL_REQUEST_INTERVAL)) return@launch

            IncomingManager(bridge).also {
                it.launchJobMain()
                incomingManager = it
            }

            SstpRuntimeBus.updateState(SstpEngineState.CONNECTING, "Negotiating MS-SSTP tunnel...")
            SstpClient(bridge).also {
                sstpClient = it
                incomingManager!!.registerMailbox(it)
                it.launchJobRequest()

                if (!expectProceeded(Where.SSTP_REQUEST, SSTP_REQUEST_TIMEOUT)) return@launch
                sstpClient!!.launchJobControl()
            }

            PPPClient(bridge).also {
                pppClient = it
                incomingManager!!.registerMailbox(it)
                it.launchJobControl()
            }

            LCPClient(bridge).also {
                incomingManager!!.registerMailbox(it)
                it.launchJobNegotiation()
                if (!expectProceeded(Where.LCP, PPP_NEGOTIATION_TIMEOUT)) return@launch
                incomingManager!!.unregisterMailbox(it)
            }

            SstpRuntimeBus.updateState(SstpEngineState.CONNECTING, "Authenticating (${bridge.currentAuth})...")
            val authTimeout = bridge.config.authTimeoutSeconds * 1000L
            when (bridge.currentAuth) {
                AUTH_PROTOCOl_PAP -> PAPClient(bridge).also {
                    incomingManager!!.registerMailbox(it)
                    it.launchJobAuth()
                    if (!expectProceeded(Where.PAP, authTimeout)) return@launch
                    incomingManager!!.unregisterMailbox(it)
                }

                AUTH_PROTOCOL_MSCHAPv2 -> ChapMSCHAPV2Client(bridge).also {
                    chapClient = it
                    incomingManager!!.registerMailbox(it)
                    it.launchJobAuth()
                    if (!expectProceeded(Where.CHAP, authTimeout)) return@launch
                }

                AUTH_PROTOCOL_EAP_MSCHAPv2 -> EAPMSAuthClient(bridge).also {
                    eapClient = it
                    incomingManager!!.registerMailbox(it)
                    it.launchJobAuth()
                    if (!expectProceeded(Where.EAP, authTimeout)) return@launch
                }

                else -> {
                    killWithError("Unsupported PPP auth protocol: ${bridge.currentAuth}", isAuthFailure = false)
                    return@launch
                }
            }

            sstpClient!!.sendCallConnected()

            if (bridge.PPP_IPv4_ENABLED) {
                IpcpClient(bridge).also {
                    incomingManager!!.registerMailbox(it)
                    it.launchJobNegotiation()
                    if (!expectProceeded(Where.IPCP, PPP_NEGOTIATION_TIMEOUT)) return@launch
                    incomingManager!!.unregisterMailbox(it)
                }
            }

            if (bridge.PPP_IPv6_ENABLED) {
                Ipv6cpClient(bridge).also {
                    incomingManager!!.registerMailbox(it)
                    it.launchJobNegotiation()
                    if (!expectProceeded(Where.IPV6CP, PPP_NEGOTIATION_TIMEOUT)) return@launch
                    incomingManager!!.unregisterMailbox(it)
                }
            }

            bridge.ipTerminal!!.initialize()
            if (!expectProceeded(Where.IP, null)) return@launch

            OutgoingManager(bridge).also {
                it.launchJobMain()
                outgoingManager = it
            }

            val assignedIp = runCatching { InetAddress.getByAddress(bridge.currentIPv4).hostAddress }.getOrNull()
            SstpRuntimeBus.updateState(
                state = SstpEngineState.CONNECTED,
                detail = "${bridge.config.protocolLabel} connected (${assignedIp ?: "VPN IP"})",
                errorMessage = null,
                isAuthFailure = false,
                assignedIpv4 = assignedIp
            )

            jobTraffic = bridge.service.scope.launch {
                while (isActive) {
                    delay(1000L)
                    SstpRuntimeBus.publishTrafficTick()
                }
            }

            expectProceeded(Where.SSTP_CONTROL, null)
        }
    }

    private suspend fun expectProceeded(where: Where, timeout: Long?): Boolean {
        val received = if (timeout != null) {
            withTimeoutOrNull(timeout) {
                bridge.controlMailbox.receive()
            } ?: ControlMessage(where, Result.ERR_TIMEOUT)
        } else {
            bridge.controlMailbox.receive()
        }

        if (received.result == Result.PROCEEDED) {
            assertAlways(received.from == where)
            return true
        }

        val lastPacketType = if (received.result == Result.ERR_DISCONNECT_REQUESTED) {
            SSTP_MESSAGE_TYPE_CALL_DISCONNECT_ACK
        } else {
            SSTP_MESSAGE_TYPE_CALL_ABORT
        }

        val isAuthFail = received.result == Result.ERR_AUTHENTICATION_FAILED ||
            received.from in setOf(Where.PAP, Where.CHAP, Where.EAP, Where.MSCHAPV2) &&
            received.result != Result.ERR_TIMEOUT

        val msg = buildString {
            append("${received.from.name}: ${received.result.name}")
            if (!received.supplement.isNullOrBlank()) {
                append(" (${received.supplement})")
            }
        }

        kill(cleanup = {
            runCatching { sstpClient?.sendLastPacket(lastPacketType) }
        }) {
            SstpRuntimeBus.updateState(
                state = SstpEngineState.ERROR,
                detail = if (isAuthFail) "Auth Failed" else "Tunnel dropped",
                errorMessage = if (isAuthFail) "Auth Failed ($msg)" else msg,
                isAuthFailure = isAuthFail
            )
            bridge.service.close()
        }

        return false
    }

    internal fun disconnect() {
        SstpRuntimeBus.updateState(SstpEngineState.DISCONNECTING, "Disconnecting...")
        kill(cleanup = {
            runCatching { sstpClient?.sendLastPacket(SSTP_MESSAGE_TYPE_CALL_DISCONNECT) }
        }) {
            SstpRuntimeBus.updateState(SstpEngineState.DISCONNECTED, "Disconnected")
            bridge.service.close()
        }
    }

    private fun killWithError(message: String, isAuthFailure: Boolean) {
        kill(cleanup = null) {
            SstpRuntimeBus.updateState(
                state = SstpEngineState.ERROR,
                detail = "Tunnel error",
                errorMessage = message,
                isAuthFailure = isAuthFailure
            )
            bridge.service.close()
        }
    }

    internal fun kill(cleanup: (suspend () -> Unit)?, onDone: (() -> Unit)? = null) {
        if (!mutex.tryLock()) return

        bridge.service.scope.launch {
            jobTraffic?.cancel()
            jobMain?.cancel()
            cancelClients()
            cleanup?.invoke()
            closeTerminals()
            onDone?.invoke()
        }
    }

    private fun cancelClients() {
        lcpClient?.cancel()
        papClient?.cancel()
        chapClient?.cancel()
        eapClient?.cancel()
        ipcpClient?.cancel()
        ipv6cpClient?.cancel()
        sstpClient?.cancel()
        pppClient?.cancel()
        incomingManager?.cancel()
        outgoingManager?.cancel()
    }

    private fun closeTerminals() {
        bridge.sslTerminal?.close()
        bridge.ipTerminal?.close()
    }
}
