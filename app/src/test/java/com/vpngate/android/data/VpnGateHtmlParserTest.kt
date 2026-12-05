package com.vpngate.android.data

import com.vpngate.android.model.OvpnConfigInfo
import com.vpngate.android.model.VpnProtocol
import com.vpngate.android.model.VpnServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnGateHtmlParserTest {

    @Test
    fun `parses multi-protocol server row inside nested outer layout tables`() {
        val sampleHtml = """
            <html><body>
            <table id="outerLayout">
              <tr><td>
                <table id="headerBar"><tr><td>Header</td></tr></table>
                <table id="vg_hosts_table_id">
                  <tr><th>Country</th><th>DDNS</th><th>Sessions</th><th>Quality</th><th>SSL</th><th>L2TP</th><th>OpenVPN</th><th>SSTP</th><th>Op</th><th>Score</th></tr>
                  <tr>
                    <td><img src="../images/flags/JP.png"><br>Japan</td>
                    <td><b>public-vpn-150.opengw.net</b><br>219.100.37.108<br>(public-vpn.example.jp)</td>
                    <td><b>86 sessions</b><br>38 days<br>Total 15,789,420 users</td>
                    <td><b>278.64 Mbps</b><br>Ping: <b>18 ms</b><br><b>730,894.97 GB</b><br>Logging policy:<br>2 Weeks</td>
                    <td><a href="howto_softether.aspx">SSL-VPN</a><br>TCP: 443<br>UDP: Supported</td>
                    <td><a href="howto_l2tp.aspx">L2TP/IPsec</a></td>
                    <td><a href="do_openvpn.aspx?fqdn=public-vpn-150.opengw.net&amp;ip=219.100.37.108&amp;tcp=443&amp;udp=1195&amp;sid=123&amp;hid=456">OpenVPN</a><br>TCP: 443<br>UDP: 1195</td>
                    <td><a href="howto_sstp.aspx">MS-SSTP</a><br>SSTP Hostname :<br><b>public-vpn-150.opengw.net</b></td>
                    <td>By Daiyuu Nobori</td>
                    <td><b>2,840,096</b></td>
                  </tr>
                </table>
              </td></tr>
            </table>
            </body></html>
        """.trimIndent()

        val parsed = VpnGateHtmlParser.parseDirectoryHtml(sampleHtml)
        assertEquals(1, parsed.size)
        val server = parsed.first()
        assertEquals("public-vpn-150.opengw.net", server.hostName)
        assertEquals("219.100.37.108", server.ip)
        assertEquals("JP", server.countryShort)
        assertEquals("Japan", server.countryLong)
        assertEquals(86, server.numVpnSessions)
        assertEquals(18, server.pingMs)
        assertEquals(443, server.sslVpnTcpPort)
        assertTrue(server.sslVpnUdpSupported)
        assertTrue(server.l2tpSupported)
        assertEquals(443, server.openVpnTcpPort)
        assertEquals(1195, server.openVpnUdpPort)
        assertTrue(server.sstpSupported)
        assertEquals("public-vpn-150.opengw.net", server.sstpHostname)
        assertEquals(2_840_096L, server.score)

        val csvStub = VpnServer(
            hostName = "public-vpn-150.opengw.net",
            ip = "219.100.37.108",
            score = 2_840_096L,
            pingMs = 18,
            speedBps = 278_640_000L,
            countryLong = "Japan",
            countryShort = "JP",
            numVpnSessions = 86,
            uptimeMs = 1_000_000L,
            totalUsers = 15_789_420L,
            totalTrafficBytes = 10_000_000L,
            logType = "2 Weeks",
            operator = "Daiyuu Nobori",
            message = "",
            ovpnConfig = OvpnConfigInfo(
                rawConfig = "remote 219.100.37.108 1195",
                protocol = VpnProtocol.UDP,
                remoteHost = "219.100.37.108",
                remotePort = 1195,
                cipher = "AES-128-CBC",
                authAlgorithm = "SHA1",
                hasAuthUserPassDirective = true
            )
        )

        val merged = VpnGateHtmlParser.mergeCsvAndHtml(listOf(csvStub), parsed)
        assertEquals(1, merged.size)
        val protocols = merged.first().effectiveProtocols.map { it.protocol }.toSet()
        assertTrue(VpnProtocol.UDP in protocols)
        assertTrue(VpnProtocol.TCP in protocols)
        assertTrue(VpnProtocol.MS_SSTP in protocols)
        assertTrue(VpnProtocol.SSL_VPN in protocols)
        assertTrue(VpnProtocol.L2TP_IPSEC in protocols)
    }
}
