package com.vpngate.android.model

data class PublicIpInfo(
    val ipAddress: String = "",
    val country: String = "",
    val countryCode: String = "",
    val region: String = "",
    val city: String = "",
    val isp: String = "",
    val provider: String = "",
    val fetchedAtEpochMs: Long = 0L,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
) {
    val hasData: Boolean
        get() = ipAddress.isNotBlank()

    val locationSummary: String
        get() = listOf(city, region, country)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(", ")

    val flagEmoji: String
        get() {
            val code = countryCode.trim().uppercase()
            if (code.length != 2 || !code[0].isLetter() || !code[1].isLetter()) return "\uD83C\uDF10"
            val first = Character.toChars(0x1F1E6 + (code[0] - 'A'))
            val second = Character.toChars(0x1F1E6 + (code[1] - 'A'))
            return String(first) + String(second)
        }
}
