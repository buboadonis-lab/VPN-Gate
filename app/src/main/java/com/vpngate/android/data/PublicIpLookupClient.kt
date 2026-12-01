package com.vpngate.android.data

import com.vpngate.android.model.PublicIpInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

object PublicIpLookupClient {

    private const val TIMEOUT_MS = 8_000
    private const val USER_AGENT = "VPNGate-Android-Client/2.0"

    suspend fun fetchPublicIpAndGeo(): Result<PublicIpInfo> = withContext(Dispatchers.IO) {
        val providers = listOf(
            "ipwho.is" to "https://ipwho.is/",
            "ipapi.co" to "https://ipapi.co/json/",
            "ip-api.com" to "http://ip-api.com/json/"
        )

        val errors = mutableListOf<String>()
        for ((name, url) in providers) {
            val attempt = runCatching {
                val jsonText = downloadJson(url)
                parseProviderResponse(name, jsonText)
            }
            if (attempt.isSuccess) {
                return@withContext attempt
            }
            errors.add("$name: ${attempt.exceptionOrNull()?.message}")
        }

        Result.failure(IllegalStateException("Public IP lookup failed (${errors.joinToString("; ")})"))
    }

    internal fun parseProviderResponse(provider: String, jsonText: String): PublicIpInfo {
        val obj = JSONObject(jsonText)
        val now = System.currentTimeMillis()
        return when (provider) {
            "ipwho.is" -> {
                if (obj.has("success") && !obj.optBoolean("success", true)) {
                    error(obj.optString("message", "Lookup rejected"))
                }
                val ip = obj.optString("ip").trim()
                if (ip.isBlank()) error("Missing ip")
                val conn = obj.optJSONObject("connection")
                val isp = conn?.optString("isp")?.takeIf { it.isNotBlank() }
                    ?: conn?.optString("org").orEmpty()
                PublicIpInfo(
                    ipAddress = ip,
                    country = obj.optString("country"),
                    countryCode = obj.optString("country_code"),
                    region = obj.optString("region"),
                    city = obj.optString("city"),
                    isp = isp,
                    provider = provider,
                    fetchedAtEpochMs = now
                )
            }
            "ipapi.co" -> {
                if (obj.optBoolean("error", false)) {
                    error(obj.optString("reason", "Lookup error"))
                }
                val ip = obj.optString("ip").trim()
                if (ip.isBlank()) error("Missing ip")
                PublicIpInfo(
                    ipAddress = ip,
                    country = obj.optString("country_name"),
                    countryCode = obj.optString("country_code"),
                    region = obj.optString("region"),
                    city = obj.optString("city"),
                    isp = obj.optString("org"),
                    provider = provider,
                    fetchedAtEpochMs = now
                )
            }
            else -> { // ip-api.com
                if (obj.optString("status") == "fail") {
                    error(obj.optString("message", "Lookup fail"))
                }
                val ip = obj.optString("query").trim()
                if (ip.isBlank()) error("Missing query ip")
                PublicIpInfo(
                    ipAddress = ip,
                    country = obj.optString("country"),
                    countryCode = obj.optString("countryCode"),
                    region = obj.optString("regionName"),
                    city = obj.optString("city"),
                    isp = obj.optString("isp").ifBlank { obj.optString("org") },
                    provider = provider,
                    fetchedAtEpochMs = now
                )
            }
        }
    }

    private fun downloadJson(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code")
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
