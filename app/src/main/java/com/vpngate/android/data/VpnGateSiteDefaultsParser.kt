package com.vpngate.android.data

import com.vpngate.android.model.CredentialSource
import com.vpngate.android.model.VpnCredentials

object VpnGateSiteDefaultsParser {

    private val credentialsRegex = Regex(
        """Username:\s*(?:<[^>]*>)*\s*['"]?([A-Za-z0-9_.-]+)['"]?\s*(?:<[^>]*>)*\s*,\s*Password:\s*(?:<[^>]*>)*\s*['"]?([A-Za-z0-9_.-]+)['"]?""",
        RegexOption.IGNORE_CASE
    )

    private val openVpnSpecifyRegex = Regex(
        """Specify\s+(?:<[^>]*>)*\s*['"]([A-Za-z0-9_.-]+)['"]\s*(?:<[^>]*>)*\s*\(3-letters\)""",
        RegexOption.IGNORE_CASE
    )

    private val mirrorUrlRegex = Regex(
        """https?://[A-Za-z0-9.-]+(?::\d+)?/en/""",
        RegexOption.IGNORE_CASE
    )

    fun parseDefaultCredentials(html: String): VpnCredentials {
        val plainText = html.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ")

        val match = credentialsRegex.find(html) ?: credentialsRegex.find(plainText)
        if (match != null) {
            val user = match.groupValues[1].trim()
            val pass = match.groupValues[2].trim()
            if (user.isNotBlank() && pass.isNotBlank()) {
                return VpnCredentials(
                    username = user,
                    password = pass,
                    source = CredentialSource.SITE_PARSED,
                    siteNotice = "Extracted from vpngate.net: Username '$user', Password '$pass'."
                )
            }
        }

        val ovpnMatch = openVpnSpecifyRegex.find(plainText)
        if (ovpnMatch != null) {
            val token = ovpnMatch.groupValues[1].trim()
            if (token.isNotBlank()) {
                return VpnCredentials(
                    username = token,
                    password = token,
                    source = CredentialSource.SITE_PARSED,
                    siteNotice = "Extracted from VPN Gate OpenVPN guide: '$token' / '$token'."
                )
            }
        }

        return VpnCredentials.siteDefault()
    }

    fun parseMirrorApiUrls(sitesHtml: String): List<String> {
        return mirrorUrlRegex.findAll(sitesHtml)
            .map { it.value.removeSuffix("en/") + "api/iphone/" }
            .filter { !it.contains("www.vpngate.net", ignoreCase = true) }
            .distinct()
            .toList()
    }
}
