package com.vpngate.android.data

import com.vpngate.android.model.CredentialSource
import com.vpngate.android.model.VpnCredentials
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnGateSiteDefaultsParserTest {

    @Test
    fun `extracts default username and password from vpngate homepage html`() {
        val html = """
            <p>You may connect to any of these VPN servers with:
            Username: 'vpn', Password: 'vpn'.</p>
        """.trimIndent()

        val creds = VpnGateSiteDefaultsParser.parseDefaultCredentials(html)
        assertEquals("vpn", creds.username)
        assertEquals("vpn", creds.password)
        assertEquals(CredentialSource.SITE_PARSED, creds.source)
    }

    @Test
    fun `falls back to default vpn credentials when html lacks pattern`() {
        val creds = VpnGateSiteDefaultsParser.parseDefaultCredentials("<html><body>Hello</body></html>")
        assertEquals(VpnCredentials.DEFAULT_USERNAME, creds.username)
        assertEquals(VpnCredentials.DEFAULT_PASSWORD, creds.password)
        assertEquals(CredentialSource.SITE_DEFAULT, creds.source)
    }

    @Test
    fun `extracts mirror api urls from sites page`() {
        val sitesHtml = """
            <a href="http://150.40.105.3:24869/en/">Mirror 1</a>
            <a href="https://www.vpngate.net/en/">Primary</a>
            <a href="http://60.104.87.31:55119/en/">Mirror 2</a>
        """.trimIndent()

        val mirrors = VpnGateSiteDefaultsParser.parseMirrorApiUrls(sitesHtml)
        assertEquals(2, mirrors.size)
        assertTrue(mirrors.contains("http://150.40.105.3:24869/api/iphone/"))
        assertTrue(mirrors.contains("http://60.104.87.31:55119/api/iphone/"))
    }
}
