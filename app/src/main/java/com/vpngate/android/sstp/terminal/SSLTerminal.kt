/*
 * Adapted from Open-SSTP-Client (MIT License)
 * Copyright (c) kittoku
 */
package com.vpngate.android.sstp.terminal

import android.annotation.SuppressLint
import com.vpngate.android.sstp.ControlMessage
import com.vpngate.android.sstp.Result
import com.vpngate.android.sstp.SharedBridge
import com.vpngate.android.sstp.Where
import com.vpngate.android.sstp.extension.capacityAfterLimit
import com.vpngate.android.sstp.extension.slide
import com.vpngate.android.sstp.extension.toIntAsUByte
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

private const val HTTP_DELIMITER = "\r\n"
private const val HTTP_SUFFIX = "\r\n\r\n"
internal const val SSL_REQUEST_INTERVAL = 12_000L

internal class SSLTerminal(private val bridge: SharedBridge) {
    private val mutex = Mutex()

    private var socket: Socket? = null
    private lateinit var socketInputStream: InputStream
    private lateinit var socketOutputStream: OutputStream
    private lateinit var inboundBuffer: ByteBuffer
    private lateinit var outboundBuffer: ByteBuffer

    private lateinit var engine: SSLEngine
    private var jobInitialize: Job? = null

    private val sslHostname = bridge.config.hostname
    private val sslPort = bridge.config.port

    internal fun initialize() {
        jobInitialize = bridge.service.scope.launch(bridge.handler) {
            if (!establishSSL()) return@launch
            if (!establishHttp()) return@launch
            bridge.controlMailbox.send(ControlMessage(Where.SSL, Result.PROCEEDED))
        }
    }

    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private fun buildPermissiveSslContext(): SSLContext {
        val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        })
        return SSLContext.getInstance("TLS").apply {
            init(null, trustAll, SecureRandom())
        }
    }

    private suspend fun establishSSL(): Boolean {
        val sslContext = if (bridge.config.verifyCertificate) {
            SSLContext.getDefault()
        } else {
            buildPermissiveSslContext()
        }

        val sniTarget = if (bridge.config.useCustomSni && bridge.config.customSni.isNotBlank()) {
            bridge.config.customSni.trim()
        } else {
            sslHostname
        }

        engine = sslContext.createSSLEngine(sniTarget, sslPort)
        engine.useClientMode = true

        if (bridge.config.useCustomSni && bridge.config.customSni.isNotBlank()) {
            engine.sslParameters = engine.sslParameters.also {
                it.serverNames = listOf(SNIHostName(bridge.config.customSni.trim()))
            }
        }

        val tcpSocket = Socket()
        tcpSocket.connect(InetSocketAddress(sslHostname, sslPort), 10_000)
        bridge.service.protect(tcpSocket)
        socket = tcpSocket
        socketInputStream = tcpSocket.getInputStream()
        socketOutputStream = tcpSocket.getOutputStream()

        inboundBuffer = ByteBuffer.allocate(engine.session.packetBufferSize).also { it.limit(0) }
        outboundBuffer = ByteBuffer.allocate(engine.session.packetBufferSize)

        try {
            startSSLHandshake()
        } catch (e: CertificateException) {
            val cause = e.cause
            if (cause is CertPathValidatorException) {
                bridge.controlMailbox.send(
                    ControlMessage(Where.CERT_PATH, Result.ERR_VERIFICATION_FAILED, cause.message)
                )
                return false
            } else {
                throw e
            }
        }

        if (bridge.config.verifyCertificate) {
            val verifier = HttpsURLConnection.getDefaultHostnameVerifier()
            if (!verifier.verify(sslHostname, engine.session)) {
                bridge.controlMailbox.send(ControlMessage(Where.SSL, Result.ERR_VERIFICATION_FAILED))
                return false
            }
        }

        return true
    }

    private suspend fun startSSLHandshake() {
        val tempBuffer = ByteBuffer.allocate(0)
        engine.beginHandshake()

        while (true) {
            yield()
            when (engine.handshakeStatus) {
                SSLEngineResult.HandshakeStatus.NEED_WRAP -> {
                    val result = send(tempBuffer)
                    if (result.handshakeStatus == SSLEngineResult.HandshakeStatus.FINISHED) break
                }

                SSLEngineResult.HandshakeStatus.NEED_UNWRAP -> {
                    val result = receive(tempBuffer)
                    if (result.handshakeStatus == SSLEngineResult.HandshakeStatus.FINISHED) break
                }

                SSLEngineResult.HandshakeStatus.NEED_TASK -> {
                    var task = engine.delegatedTask
                    while (task != null) {
                        task.run()
                        task = engine.delegatedTask
                    }
                }

                SSLEngineResult.HandshakeStatus.FINISHED,
                SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING -> break
            }
        }
    }

    private suspend fun establishHttp(): Boolean {
        val buffer = ByteBuffer.allocate(getApplicationBufferSize())

        val request = arrayOf(
            "SSTP_DUPLEX_POST /sra_{BA195980-CD49-458b-9E23-C84EE0ADCD75}/ HTTP/1.1",
            "Content-Length: 18446744073709551615",
            "Host: $sslHostname",
            "SSTPCORRELATIONID: {${bridge.guid}}"
        ).joinToString(separator = HTTP_DELIMITER, postfix = HTTP_SUFFIX).toByteArray(Charsets.US_ASCII)

        buffer.put(request)
        buffer.flip()
        send(buffer)

        buffer.position(0)
        buffer.limit(0)

        var response = ""
        outer@ while (true) {
            receive(buffer)
            for (i in 0 until buffer.remaining()) {
                response += buffer.get().toIntAsUByte().toChar()
                if (response.endsWith(HTTP_SUFFIX)) {
                    break@outer
                }
            }
        }

        if (!response.split(HTTP_DELIMITER)[0].contains("200")) {
            bridge.controlMailbox.send(
                ControlMessage(Where.SSL, Result.ERR_UNEXPECTED_MESSAGE, response.lines().firstOrNull())
            )
            return false
        }

        socket?.soTimeout = 1_000
        socket?.let { bridge.service.protect(it) }
        return true
    }

    internal fun getServerCertificate(): ByteArray = engine.session.peerCertificates[0].encoded

    internal fun getApplicationBufferSize(): Int = engine.session.applicationBufferSize

    internal fun receive(buffer: ByteBuffer): SSLEngineResult {
        var startPayload: Int
        var result: SSLEngineResult

        while (true) {
            startPayload = buffer.position()
            buffer.position(buffer.limit())
            buffer.limit(buffer.capacity())

            result = engine.unwrap(inboundBuffer, buffer)

            when (result.status) {
                SSLEngineResult.Status.OK -> break

                SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                    buffer.limit(buffer.position())
                    buffer.position(startPayload)
                    buffer.slide()
                }

                SSLEngineResult.Status.BUFFER_UNDERFLOW -> {
                    buffer.limit(buffer.position())
                    buffer.position(startPayload)
                    inboundBuffer.slide()

                    try {
                        val readSize = socketInputStream.read(
                            inboundBuffer.array(),
                            inboundBuffer.limit(),
                            inboundBuffer.capacityAfterLimit
                        )
                        if (readSize < 0) {
                            throw EOFException("Remote SSTP server closed TLS stream")
                        }
                        inboundBuffer.limit(inboundBuffer.limit() + readSize)
                    } catch (_: SocketTimeoutException) {
                    }
                }

                SSLEngineResult.Status.CLOSED -> {
                    throw EOFException("SSTP TLS engine closed")
                }
            }
        }

        buffer.limit(buffer.position())
        buffer.position(startPayload)
        return result
    }

    internal suspend fun send(buffer: ByteBuffer): SSLEngineResult {
        mutex.withLock {
            var result: SSLEngineResult
            while (true) {
                outboundBuffer.clear()
                result = engine.wrap(buffer, outboundBuffer)
                if (result.status != SSLEngineResult.Status.OK) {
                    throw IllegalStateException("SSL wrap status: ${result.status}")
                }
                socketOutputStream.write(outboundBuffer.array(), 0, outboundBuffer.position())
                if (!buffer.hasRemaining()) {
                    socketOutputStream.flush()
                    break
                }
            }
            return result
        }
    }

    internal fun close() {
        jobInitialize?.cancel()
        runCatching { socket?.close() }
    }
}
