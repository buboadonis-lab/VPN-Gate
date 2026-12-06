package com.vpngate.android.data

import com.vpngate.android.model.VpnProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OvpnConfigDecoderTest {

    @Test
    fun `decodes ovpn config and prepares direct IP and auth-user-pass`() {
        val base64 = "ZGV2IHR1bgpwcm90byB1ZHAKcmVtb3RlIHB1YmxpYy12cG4tMTAyLm9wZW5ndy5uZXQgMTE5NQpjaXBoZXIgQUVTLTEyOC1DQkMKYXV0aCBTSEExCmNsaWVudAojYXV0aC11c2VyLXBhc3MKPGNhPgotLS0tLUJFR0lOIENFUlRJRklDQVRFLS0tLS0KTUlJRmF6Q0NBMU9nQXdJQkFnSVJBSUlRejdEU1FPTlpSR1BndTJPQ2l3QXdEUVlKS29aSWh2Y05BUUVMQlFBdwotLS0tLUVORCBDRVJUSUZJQ0FURS0tLS0tCjwvY2E+Cg=="
        val info = OvpnConfigDecoder.decodeAndParse(base64, fallbackHost = "45.12.88.19")

        assertNotNull(info)
        info!!
        assertEquals(VpnProtocol.UDP, info.protocol)
        assertEquals("public-vpn-102.opengw.net", info.remoteHost)
        assertEquals(1195, info.remotePort)
        assertEquals("AES-128-CBC", info.cipher)
        assertEquals("SHA1", info.authAlgorithm)
        assertFalse(info.hasAuthUserPassDirective)

        val prepared = OvpnConfigDecoder.prepareConfigForConnection(
            ovpnConfig = info,
            serverIp = "45.12.88.19",
            preferDirectIp = true
        )
        assertTrue(prepared.contains("remote 45.12.88.19 1195"))
        assertTrue(prepared.contains("\nauth-user-pass\n"))
        assertFalse(prepared.contains("\n#auth-user-pass\n"))
    }

    @Test
    fun `injects custom DNS, SNI header, and supports original auth preservation for Auth Failed recovery`() {
        val raw = """
            client
            dev tun
            proto tcp-client
            remote example.opengw.net 443
            auth-nocache
            #auth-user-pass
            <ca>
            CERT
            </ca>
        """.trimIndent()
        val info = OvpnConfigDecoder.parseOvpnText(raw, fallbackHost = "203.0.113.5")!!

        val prepared = OvpnConfigDecoder.prepareConfigForConnection(
            ovpnConfig = info,
            serverIp = "203.0.113.5",
            preferDirectIp = true,
            customDnsServers = listOf("1.1.1.1", "8.8.8.8"),
            sniHostname = "www.cloudflare.com",
            authMode = OvpnAuthMode.PRESERVE_ORIGINAL
        )

        assertTrue(prepared.contains("remote 203.0.113.5 443"))
        assertTrue(prepared.contains("pull-filter ignore \"dhcp-option DNS\""))
        assertTrue(prepared.contains("dhcp-option DNS 1.1.1.1"))
        assertTrue(prepared.contains("dhcp-option DNS 8.8.8.8"))
        assertTrue(prepared.contains("http-proxy-option CUSTOM-HEADER Host www.cloudflare.com"))
        assertTrue(prepared.contains("#auth-nocache"))
        assertTrue(prepared.contains("#auth-user-pass"))
    }

    @Test
    fun `comments out explicit-exit-notify when switching udp config to tcp`() {
        val raw = """
            client
            dev tun
            proto udp
            remote 198.51.100.2 1195
            explicit-exit-notify 1
            <ca>
            CERT
            </ca>
        """.trimIndent()
        val info = OvpnConfigDecoder.parseOvpnText(raw, fallbackHost = "198.51.100.2")!!

        val prepared = OvpnConfigDecoder.prepareConfigForConnection(
            ovpnConfig = info,
            serverIp = "198.51.100.2",
            preferDirectIp = true,
            targetProtocol = VpnProtocol.TCP,
            targetPort = 443
        )

        assertTrue(prepared.contains("proto tcp-client"))
        assertTrue(prepared.contains("remote 198.51.100.2 443"))
        assertTrue(prepared.contains("# explicit-exit-notify 1"))
    }
}
