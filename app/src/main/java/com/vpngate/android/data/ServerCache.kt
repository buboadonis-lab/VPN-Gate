package com.vpngate.android.data

import android.content.Context
import com.vpngate.android.model.CredentialSource
import com.vpngate.android.model.VpnCredentials
import java.io.File

class ServerCache(context: Context) {

    private val prefs = context.getSharedPreferences("vpngate_prefs", Context.MODE_PRIVATE)
    private val csvCacheFile = File(context.filesDir, "vpngate_servers_cache.csv")

    fun saveFeed(rawCsv: String, sourceUrl: String) {
        runCatching {
            csvCacheFile.writeText(rawCsv, Charsets.UTF_8)
            prefs.edit()
                .putLong(KEY_FETCHED_AT, System.currentTimeMillis())
                .putString(KEY_SOURCE_URL, sourceUrl)
                .apply()
        }
    }

    fun loadCachedFeed(): CachedFeed? {
        if (!csvCacheFile.exists()) return null
        val text = runCatching { csvCacheFile.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        if (!VpnGateCsvParser.isValidVpnGateCsv(text)) return null
        val parsed = VpnGateCsvParser.parse(text)
        if (parsed.servers.isEmpty()) return null
        return CachedFeed(
            servers = parsed.servers,
            fetchedAtEpochMs = prefs.getLong(KEY_FETCHED_AT, 0L),
            sourceUrl = prefs.getString(KEY_SOURCE_URL, "cache") ?: "cache"
        )
    }

    fun saveCredentials(credentials: VpnCredentials) {
        prefs.edit()
            .putString(KEY_USERNAME, credentials.username)
            .putString(KEY_PASSWORD, credentials.password)
            .putString(KEY_CRED_SOURCE, credentials.source.name)
            .putString(KEY_CRED_NOTICE, credentials.siteNotice)
            .apply()
    }

    fun loadCredentials(): VpnCredentials {
        val username = prefs.getString(KEY_USERNAME, null)
        val password = prefs.getString(KEY_PASSWORD, null)
        if (username.isNullOrBlank() || password.isNullOrBlank()) {
            return VpnCredentials.siteDefault()
        }
        val source = runCatching {
            CredentialSource.valueOf(prefs.getString(KEY_CRED_SOURCE, CredentialSource.SITE_DEFAULT.name)!!)
        }.getOrDefault(CredentialSource.SITE_DEFAULT)
        val notice = prefs.getString(KEY_CRED_NOTICE, VpnCredentials.DEFAULT_SITE_NOTICE)
            ?: VpnCredentials.DEFAULT_SITE_NOTICE
        return VpnCredentials(
            username = username,
            password = password,
            source = source,
            siteNotice = notice
        )
    }

    data class CachedFeed(
        val servers: List<com.vpngate.android.model.VpnServer>,
        val fetchedAtEpochMs: Long,
        val sourceUrl: String
    )

    companion object {
        private const val KEY_FETCHED_AT = "feed_fetched_at"
        private const val KEY_SOURCE_URL = "feed_source_url"
        private const val KEY_USERNAME = "vpn_username"
        private const val KEY_PASSWORD = "vpn_password"
        private const val KEY_CRED_SOURCE = "vpn_cred_source"
        private const val KEY_CRED_NOTICE = "vpn_cred_notice"
    }
}
