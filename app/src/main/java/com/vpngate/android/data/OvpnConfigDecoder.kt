package com.vpngate.android.data

import com.vpngate.android.model.OvpnConfigInfo
import com.vpngate.android.model.VpnProtocol
import java.io.ByteArrayOutputStream

object OvpnConfigDecoder {

    fun decodeBase64(base64Input: String): String {
        val bytes = decodeBase64Bytes(base64Input)
        return String(bytes, Charsets.UTF_8)
    }

    fun decodeAndParse(base64Input: String, fallbackHost: String): OvpnConfigInfo? {
        val cleaned = base64Input.trim()
        if (cleaned.isEmpty()) return null
        val raw = runCatching { decodeBase64(cleaned) }.getOrNull() ?: return null
        if (raw.isBlank()) return null
        return parseOvpnText(raw, fallbackHost)
    }

    fun parseOvpnText(rawConfig: String, fallbackHost: String): OvpnConfigInfo? {
        val lines = rawConfig.lineSequence().map { it.trim() }.toList()
        var protocol = VpnProtocol.UNKNOWN
        var remoteHost = fallbackHost
        var remotePort = 443
        var cipher: String? = null
        var authAlgorithm: String? = null
        var hasAuthUserPass = false
        var hasRemote = false

        for (line in lines) {
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
            val tokens = line.split(Regex("\\s+"))
            when (tokens[0].lowercase()) {
                "proto" -> {
                    val protoArg = tokens.getOrNull(1)?.lowercase().orEmpty()
                    protocol = when {
                        protoArg.startsWith("tcp") -> VpnProtocol.TCP
                        protoArg.startsWith("udp") -> VpnProtocol.UDP
                        else -> VpnProtocol.UNKNOWN
                    }
                }
                "remote" -> {
                    if (tokens.size >= 2) {
                        remoteHost = tokens[1]
                        remotePort = tokens.getOrNull(2)?.toIntOrNull() ?: 1194
                        hasRemote = true
                    }
                }
                "data-ciphers", "cipher" -> {
                    if (cipher == null && tokens.size >= 2) {
                        cipher = tokens[1]
                    }
                }
                "auth" -> {
                    if (tokens.size >= 2) {
                        authAlgorithm = tokens[1]
                    }
                }
                "auth-user-pass" -> {
                    hasAuthUserPass = true
                }
            }
        }

        if (!hasRemote && remoteHost.isBlank()) return null

        return OvpnConfigInfo(
            rawConfig = rawConfig,
            protocol = protocol,
            remoteHost = remoteHost,
            remotePort = remotePort,
            cipher = cipher,
            authAlgorithm = authAlgorithm,
            hasAuthUserPassDirective = hasAuthUserPass
        )
    }

    fun prepareConfigForConnection(
        ovpnConfig: OvpnConfigInfo,
        serverIp: String,
        preferDirectIp: Boolean = true
    ): String {
        val lines = ovpnConfig.rawConfig.replace("\r\n", "\n").split("\n").toMutableList()
        var hasUncommentedAuthUserPass = false

        for (i in lines.indices) {
            val trimmed = lines[i].trim()
            if (trimmed == "#auth-user-pass") {
                lines[i] = "auth-user-pass"
                hasUncommentedAuthUserPass = true
            } else if (trimmed.startsWith("auth-user-pass")) {
                hasUncommentedAuthUserPass = true
            } else if (preferDirectIp && trimmed.startsWith("remote ") && serverIp.isNotBlank()) {
                val parts = trimmed.split(Regex("\\s+"))
                if (parts.size >= 3 && parts[1] != serverIp) {
                    lines[i] = "remote $serverIp ${parts[2]}"
                }
            }
        }

        if (!hasUncommentedAuthUserPass) {
            val caIdx = lines.indexOfFirst { it.trim().startsWith("<ca>") }
            if (caIdx >= 0) {
                lines.add(caIdx, "auth-user-pass")
            } else {
                lines.add("auth-user-pass")
            }
        }

        return lines.joinToString("\n")
    }

    internal fun decodeBase64Bytes(input: String): ByteArray {
        val out = ByteArrayOutputStream()
        var buffer = 0
        var bitsCollected = 0

        for (ch in input) {
            if (ch.isWhitespace() || ch == '=') continue
            val value = when (ch) {
                in 'A'..'Z' -> ch.code - 'A'.code
                in 'a'..'z' -> ch.code - 'a'.code + 26
                in '0'..'9' -> ch.code - '0'.code + 52
                '+', '-' -> 62
                '/', '_' -> 63
                else -> throw IllegalArgumentException("Invalid Base64 character: $ch")
            }
            buffer = (buffer shl 6) or value
            bitsCollected += 6
            if (bitsCollected >= 8) {
                bitsCollected -= 8
                out.write((buffer shr bitsCollected) and 0xFF)
            }
        }
        return out.toByteArray()
    }
}
