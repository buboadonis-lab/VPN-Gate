package com.vpngate.android.data

import com.vpngate.android.model.OvpnConfigInfo
import com.vpngate.android.model.VpnProtocol
import java.io.ByteArrayOutputStream

enum class OvpnAuthMode {
    FORCE_AUTH_USER_PASS,
    PRESERVE_ORIGINAL
}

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
        preferDirectIp: Boolean = true,
        customDnsServers: List<String> = emptyList(),
        sniHostname: String? = null,
        authMode: OvpnAuthMode = OvpnAuthMode.FORCE_AUTH_USER_PASS,
        targetProtocol: VpnProtocol? = null,
        targetPort: Int? = null
    ): String {
        val lines = ovpnConfig.rawConfig.replace("\r\n", "\n").replace("\r", "\n").split("\n").toMutableList()
        var hasUncommentedAuthUserPass = false
        var hasDataCiphers = false
        var hasDataCiphersFallback = false
        val validDns = customDnsServers.map { it.trim() }.filter { it.isNotEmpty() }

        for (i in lines.indices) {
            val trimmed = lines[i].trim()
            val lower = trimmed.lowercase()
            if (lower.startsWith("data-ciphers-fallback ")) {
                hasDataCiphersFallback = true
            } else if (lower.startsWith("data-ciphers ")) {
                hasDataCiphers = true
            }
            if (trimmed == "#auth-user-pass" && authMode == OvpnAuthMode.FORCE_AUTH_USER_PASS) {
                lines[i] = "auth-user-pass"
                hasUncommentedAuthUserPass = true
            } else if (lower.startsWith("auth-user-pass")) {
                if (authMode == OvpnAuthMode.PRESERVE_ORIGINAL && !ovpnConfig.hasAuthUserPassDirective) {
                    lines[i] = "#auth-user-pass"
                } else {
                    lines[i] = "auth-user-pass"
                    hasUncommentedAuthUserPass = true
                }
            } else if (lower == "auth-nocache") {
                // Remove auth-nocache so automatic reconnects don't wipe cached credentials and fail auth
                lines[i] = "#auth-nocache"
            } else if (targetProtocol != null && lower.startsWith("proto ")) {
                lines[i] = when (targetProtocol) {
                    VpnProtocol.TCP, VpnProtocol.SSL_VPN -> "proto tcp-client"
                    VpnProtocol.UDP -> "proto udp"
                    else -> lines[i]
                }
            } else if ((targetProtocol == VpnProtocol.TCP || targetProtocol == VpnProtocol.SSL_VPN) &&
                lower.startsWith("explicit-exit-notify")
            ) {
                lines[i] = "# $trimmed"
            } else if (lower.startsWith("remote ")) {
                val parts = trimmed.split(Regex("\\s+"))
                val hostPart = if (preferDirectIp && serverIp.isNotBlank()) serverIp else parts.getOrNull(1) ?: serverIp
                val portPart = targetPort?.toString() ?: parts.getOrNull(2) ?: ovpnConfig.remotePort.toString()
                if (hostPart.isNotBlank()) {
                    lines[i] = "remote $hostPart $portPart"
                }
            } else if (validDns.isNotEmpty() && lower.startsWith("dhcp-option dns")) {
                lines[i] = "# $trimmed"
            }
        }

        val insertionLines = mutableListOf<String>()
        if (!hasDataCiphers) {
            insertionLines.add("data-ciphers AES-256-GCM:AES-128-GCM:CHACHA20-POLY1305:AES-128-CBC")
        }
        if (!hasDataCiphersFallback) {
            insertionLines.add("data-ciphers-fallback AES-128-CBC")
        }
        if (authMode == OvpnAuthMode.FORCE_AUTH_USER_PASS && !hasUncommentedAuthUserPass) {
            insertionLines.add("auth-user-pass")
        }
        if (validDns.isNotEmpty()) {
            insertionLines.add("pull-filter ignore \"dhcp-option DNS\"")
            validDns.forEach { dns ->
                insertionLines.add("dhcp-option DNS $dns")
            }
        }
        val cleanSni = sniHostname?.trim().orEmpty()
        if (cleanSni.isNotEmpty()) {
            insertionLines.add("http-proxy-option CUSTOM-HEADER Host $cleanSni")
        }

        if (insertionLines.isNotEmpty()) {
            val caIdx = lines.indexOfFirst { it.trim().startsWith("<ca>") }
            if (caIdx >= 0) {
                lines.addAll(caIdx, insertionLines)
            } else {
                lines.addAll(insertionLines)
            }
        }

        return lines.joinToString("\n")
    }

    fun buildManualOvpnConfig(
        host: String,
        port: Int,
        protocol: VpnProtocol,
        cipher: String = "AES-128-CBC",
        auth: String = "SHA1",
        caCertPem: String = ""
    ): OvpnConfigInfo {
        val protoLine = if (protocol == VpnProtocol.UDP) "proto udp" else "proto tcp-client"
        val sb = StringBuilder()
        sb.appendLine("client")
        sb.appendLine("dev tun")
        sb.appendLine(protoLine)
        sb.appendLine("remote $host $port")
        sb.appendLine("resolv-retry infinite")
        sb.appendLine("nobind")
        sb.appendLine("persist-key")
        sb.appendLine("persist-tun")
        sb.appendLine("cipher $cipher")
        sb.appendLine("data-ciphers AES-256-GCM:AES-128-GCM:AES-128-CBC")
        sb.appendLine("auth $auth")
        sb.appendLine("verb 3")
        sb.appendLine("auth-user-pass")
        if (caCertPem.isNotBlank()) {
            sb.appendLine("<ca>")
            sb.appendLine(caCertPem.trim())
            sb.appendLine("</ca>")
        }
        val raw = sb.toString()
        return OvpnConfigInfo(
            rawConfig = raw,
            protocol = if (protocol == VpnProtocol.UDP) VpnProtocol.UDP else VpnProtocol.TCP,
            remoteHost = host,
            remotePort = port,
            cipher = cipher,
            authAlgorithm = auth,
            hasAuthUserPassDirective = true
        )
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
