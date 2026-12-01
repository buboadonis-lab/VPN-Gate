package com.vpngate.android.data

import com.vpngate.android.model.VpnProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnGateCsvParserTest {

    @Test
    fun `parses sample csv feed with quoted fields and skips malformed rows`() {
        val csv = javaClass.classLoader!!.getResource("vpngate_sample.csv")!!.readText()
        assertTrue(VpnGateCsvParser.isValidVpnGateCsv(csv))

        val result = VpnGateCsvParser.parse(csv)
        assertEquals(3, result.servers.size)
        assertEquals(1, result.skippedRows)

        val first = result.servers[0]
        assertEquals("public-vpn-118", first.hostName)
        assertEquals("219.100.37.87", first.ip)
        assertEquals(2886534L, first.score)
        assertEquals(11, first.pingMs)
        assertEquals(95, first.numVpnSessions)
        assertEquals("Japan", first.countryLong)
        assertEquals("JP", first.countryShort)
        assertEquals("Daiyuu Nobori, Japan", first.operator)
        assertEquals("Academic Use Only", first.message)
        assertEquals(VpnProtocol.TCP, first.ovpnConfig.protocol)
        assertEquals(443, first.ovpnConfig.remotePort)
        assertTrue(first.lineQualityScore > 0.0)
        assertTrue(first.sessionsAndQualityScore > 0.0)

        val second = result.servers[1]
        assertEquals(VpnProtocol.UDP, second.ovpnConfig.protocol)
        assertEquals("public-vpn-102.opengw.net", second.ovpnConfig.remoteHost)
        assertEquals(1195, second.ovpnConfig.remotePort)

        val third = result.servers[2]
        assertNull(third.pingMs)
    }

    @Test
    fun `rejects html error page as invalid csv`() {
        val html = "<html><body><h1>503 Service Unavailable</h1></body></html>"
        assertFalse(VpnGateCsvParser.isValidVpnGateCsv(html))
        val parsed = VpnGateCsvParser.parse(html)
        assertNotNull(parsed)
        assertEquals(0, parsed.servers.size)
    }
}
