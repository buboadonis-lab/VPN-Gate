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
        assertFalse(prepared.contains("#auth-user-pass"))
    }
}
