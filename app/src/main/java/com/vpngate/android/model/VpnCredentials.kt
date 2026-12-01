package com.vpngate.android.model

enum class CredentialSource {
    SITE_PARSED,
    SITE_DEFAULT,
    USER_CUSTOM
}

data class VpnCredentials(
    val username: String = DEFAULT_USERNAME,
    val password: String = DEFAULT_PASSWORD,
    val source: CredentialSource = CredentialSource.SITE_DEFAULT,
    val siteNotice: String = DEFAULT_SITE_NOTICE
) {
    companion object {
        const val DEFAULT_USERNAME = "vpn"
        const val DEFAULT_PASSWORD = "vpn"
        const val DEFAULT_SITE_NOTICE =
            "VPN Gate website specifies Username: 'vpn', Password: 'vpn' for all public servers."

        fun siteDefault(notice: String = DEFAULT_SITE_NOTICE) = VpnCredentials(
            username = DEFAULT_USERNAME,
            password = DEFAULT_PASSWORD,
            source = CredentialSource.SITE_DEFAULT,
            siteNotice = notice
        )
    }
}
