package com.vpngate.android.model

data class NetworkSettings(
    val useCustomDns: Boolean = false,
    val primaryDns: String = "1.1.1.1",
    val secondaryDns: String = "8.8.8.8",
    val useSniSpoofing: Boolean = false,
    val sniHostname: String = "www.cloudflare.com",
    val preferDirectIp: Boolean = true,
    val defaultProtocol: VpnProtocol? = null
) {
    val effectiveDnsList: List<String>
        get() = if (!useCustomDns) emptyList() else listOf(primaryDns, secondaryDns)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
}
