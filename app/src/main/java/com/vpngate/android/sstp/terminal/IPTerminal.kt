/*
 * Adapted from Open-SSTP-Client (MIT License)
 * Copyright (c) kittoku
 */
package com.vpngate.android.sstp.terminal

import android.os.ParcelFileDescriptor
import com.vpngate.android.sstp.ControlMessage
import com.vpngate.android.sstp.Result
import com.vpngate.android.sstp.SharedBridge
import com.vpngate.android.sstp.Where
import com.vpngate.android.sstp.extension.toHexByteArray
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.nio.ByteBuffer

internal class IPTerminal(private val bridge: SharedBridge) {
    private var fd: ParcelFileDescriptor? = null
    private var inputStream: FileInputStream? = null
    private var outputStream: FileOutputStream? = null

    internal suspend fun initialize() {
        if (bridge.PPP_IPv4_ENABLED) {
            if (bridge.currentIPv4.contentEquals(ByteArray(4))) {
                bridge.controlMailbox.send(ControlMessage(Where.IPv4, Result.ERR_INVALID_ADDRESS))
                return
            }

            InetAddress.getByAddress(bridge.currentIPv4).also {
                bridge.builder.addAddress(it, 32)
            }

            var addedCustomDns = false
            if (bridge.config.useCustomDns) {
                listOf(bridge.config.primaryDns, bridge.config.secondaryDns)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .forEach { dnsIp ->
                        runCatching {
                            bridge.builder.addDnsServer(dnsIp)
                            addedCustomDns = true
                        }
                    }
            }

            if (!addedCustomDns && !bridge.currentProposedDNS.contentEquals(ByteArray(4))) {
                InetAddress.getByAddress(bridge.currentProposedDNS).also {
                    bridge.builder.addDnsServer(it)
                }
            } else if (!addedCustomDns) {
                bridge.builder.addDnsServer("1.1.1.1")
                bridge.builder.addDnsServer("8.8.8.8")
            }

            bridge.builder.addRoute("0.0.0.0", 0)
        }

        if (bridge.PPP_IPv6_ENABLED) {
            if (bridge.currentIPv6.contentEquals(ByteArray(8))) {
                bridge.controlMailbox.send(ControlMessage(Where.IPv6, Result.ERR_INVALID_ADDRESS))
                return
            }

            ByteArray(16).also {
                "FE80".toHexByteArray().copyInto(it)
                ByteArray(6).copyInto(it, destinationOffset = 2)
                bridge.currentIPv6.copyInto(it, destinationOffset = 8)
                bridge.builder.addAddress(InetAddress.getByAddress(it), 64)
            }
            bridge.builder.addRoute("::", 0)
        }

        bridge.builder.setSession(bridge.config.serverDisplayName)
        bridge.builder.setMtu(bridge.PPP_MTU)
        bridge.builder.setBlocking(true)

        fd = bridge.builder.establish() ?: run {
            bridge.controlMailbox.send(ControlMessage(Where.IP, Result.ERR_ABORT_REQUESTED, "VpnService.Builder.establish() returned null"))
            return
        }
        inputStream = FileInputStream(fd!!.fileDescriptor)
        outputStream = FileOutputStream(fd!!.fileDescriptor)

        bridge.controlMailbox.send(ControlMessage(Where.IP, Result.PROCEEDED))
    }

    internal fun writePacket(start: Int, size: Int, buffer: ByteBuffer) {
        outputStream?.write(buffer.array(), start, size)
    }

    internal fun readPacket(buffer: ByteBuffer) {
        buffer.clear()
        val read = inputStream?.read(buffer.array(), 0, bridge.PPP_MTU) ?: -1
        if (read > 0) {
            buffer.position(read)
        }
        buffer.flip()
    }

    internal fun close() {
        runCatching { fd?.close() }
    }
}
