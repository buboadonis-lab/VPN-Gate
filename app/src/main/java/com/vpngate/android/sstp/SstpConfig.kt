/*
 * Adapted from Open-SSTP-Client (MIT License)
 * Copyright (c) kittoku
 */
package com.vpngate.android.sstp

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal const val AUTH_PROTOCOl_PAP = "PAP"
internal const val AUTH_PROTOCOL_MSCHAPv2 = "MSCHAPv2"
internal const val AUTH_PROTOCOL_EAP_MSCHAPv2 = "EAP-MSCHAPv2"

data class SstpProfileConfig(
    val hostname: String,
    val port: Int = 443,
    val username: String = "vpn",
    val password: String = "vpn",
    val serverDisplayName: String = hostname,
    val protocolLabel: String = "MS-SSTP",
    val verifyCertificate: Boolean = false,
    val useCustomSni: Boolean = false,
    val customSni: String = "",
    val useCustomDns: Boolean = false,
    val primaryDns: String = "",
    val secondaryDns: String = "",
    val mtu: Int = DEFAULT_MTU,
    val mru: Int = DEFAULT_MRU,
    val authTimeoutSeconds: Int = 6,
    val enableIpv4: Boolean = true,
    val enableIpv6: Boolean = false
)

enum class SstpEngineState {
    IDLE,
    CONNECTING,
    CONNECTED,
    DISCONNECTING,
    DISCONNECTED,
    ERROR
}

data class SstpRuntimeSnapshot(
    val state: SstpEngineState = SstpEngineState.IDLE,
    val detail: String = "Disconnected",
    val errorMessage: String? = null,
    val isAuthFailure: Boolean = false,
    val assignedIpv4: String? = null,
    val txBytes: Long = 0L,
    val rxBytes: Long = 0L,
    val txSpeedBps: Long = 0L,
    val rxSpeedBps: Long = 0L
)

object SstpRuntimeBus {
    @Volatile
    var pendingConfig: SstpProfileConfig? = null

    val isServiceRunning = AtomicBoolean(false)

    private val _snapshot = MutableStateFlow(SstpRuntimeSnapshot())
    val snapshot: StateFlow<SstpRuntimeSnapshot> = _snapshot.asStateFlow()

    private val txCounter = AtomicLong(0L)
    private val rxCounter = AtomicLong(0L)
    private var lastSampleTimeMs = 0L
    private var lastSampleTx = 0L
    private var lastSampleRx = 0L

    fun resetForConnect(detail: String) {
        txCounter.set(0L)
        rxCounter.set(0L)
        lastSampleTimeMs = System.currentTimeMillis()
        lastSampleTx = 0L
        lastSampleRx = 0L
        _snapshot.value = SstpRuntimeSnapshot(
            state = SstpEngineState.CONNECTING,
            detail = detail
        )
    }

    fun updateState(
        state: SstpEngineState,
        detail: String,
        errorMessage: String? = null,
        isAuthFailure: Boolean = false,
        assignedIpv4: String? = _snapshot.value.assignedIpv4
    ) {
        _snapshot.value = _snapshot.value.copy(
            state = state,
            detail = detail,
            errorMessage = errorMessage,
            isAuthFailure = isAuthFailure,
            assignedIpv4 = if (state == SstpEngineState.DISCONNECTED || state == SstpEngineState.ERROR) null else assignedIpv4
        )
    }

    fun addTxBytes(bytes: Int) {
        if (bytes > 0) txCounter.addAndGet(bytes.toLong())
    }

    fun addRxBytes(bytes: Int) {
        if (bytes > 0) rxCounter.addAndGet(bytes.toLong())
    }

    fun publishTrafficTick() {
        val now = System.currentTimeMillis()
        val tx = txCounter.get()
        val rx = rxCounter.get()
        val dtMs = (now - lastSampleTimeMs).coerceAtLeast(200L)
        val txSpeed = ((tx - lastSampleTx).coerceAtLeast(0L) * 1000L) / dtMs
        val rxSpeed = ((rx - lastSampleRx).coerceAtLeast(0L) * 1000L) / dtMs
        lastSampleTimeMs = now
        lastSampleTx = tx
        lastSampleRx = rx
        _snapshot.value = _snapshot.value.copy(
            txBytes = tx,
            rxBytes = rx,
            txSpeedBps = txSpeed,
            rxSpeedBps = rxSpeed
        )
    }
}
