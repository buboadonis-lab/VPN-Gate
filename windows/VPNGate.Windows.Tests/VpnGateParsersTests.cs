using System.Text;
using VPNGate.Windows.Data;
using VPNGate.Windows.Models;
using Xunit;

namespace VPNGate.Windows.Tests;

public class VpnGateParsersTests
{
    [Fact]
    public void ParsesNestedTableHtmlAndMergesMultiProtocol()
    {
        var rawOvpn = "client\ndev tun\nproto tcp\nremote 203.0.113.10 443\nauth-user-pass\n";
        var b64 = Convert.ToBase64String(Encoding.UTF8.GetBytes(rawOvpn));
        var csv = $"*vpn_servers\n#HostName,IP,Score,Ping,Speed,CountryLong,CountryShort,NumVpnSessions,Uptime,TotalUsers,TotalTraffic,LogType,Operator,Message,OpenVPN_ConfigData_Base64\n" +
                  $"public-vpn-10,203.0.113.10,500000,25,100000000,Japan,JP,45,36000000,1000,10000000,2weeks,TestOp,,{b64}\n";

        var csvRes = VpnGateCsvParser.Parse(csv);
        Assert.Single(csvRes.Servers);

        var html = """
            <html><body><table><tr><td>
              <table id="vg_hosts_table_id">
                <tr>
                  <td><b>Japan</b></td>
                  <td><b>203.0.113.10</b><br>public-vpn-10.opengw.net</td>
                  <td>45 sessions</td>
                  <td>100.0 Mbps<br>Ping: 25 ms</td>
                  <td>SSL-VPN<br>TCP: 443</td>
                  <td>L2TP/IPsec</td>
                  <td><a href="do_openvpn.aspx?fqdn=public-vpn-10.opengw.net&ip=203.0.113.10">OpenVPN</a><br>TCP: 443<br>UDP: 1195</td>
                  <td>public-vpn-10.opengw.net:443<br>MS-SSTP</td>
                </tr>
              </table>
            </td></tr></table></body></html>
            """;

        var htmlServers = VpnGateHtmlParser.ParseDirectoryHtml(html);
        Assert.Single(htmlServers);

        var merged = VpnGateHtmlParser.MergeCsvAndHtml(csvRes.Servers, htmlServers, VpnProtocol.MS_SSTP);
        Assert.Single(merged);
        var server = merged[0];
        Assert.Equal(VpnProtocol.MS_SSTP, server.SelectedProtocol);
        var protos = server.EffectiveProtocols.Select(e => e.Protocol).ToHashSet();
        Assert.Contains(VpnProtocol.TCP, protos);
        Assert.Contains(VpnProtocol.UDP, protos);
        Assert.Contains(VpnProtocol.MS_SSTP, protos);
        Assert.Contains(VpnProtocol.SSL_VPN, protos);
        Assert.Contains(VpnProtocol.L2TP_IPSEC, protos);
    }

    [Fact]
    public void PortableStateStoreRoundTripsDefaultProtocol()
    {
        var tempFile = Path.Combine(Path.GetTempPath(), $"vpngate_test_{Guid.NewGuid():N}.json");
        try
        {
            var store = new PortableStateStore(tempFile);
            store.Save(new PersistedWindowsState
            {
                NetworkSettings = new NetworkSettings(DefaultProtocol: VpnProtocol.MS_SSTP, UseCustomDns: true, PrimaryDns: "9.9.9.9")
            });

            var loaded = store.Load();
            Assert.Equal(VpnProtocol.MS_SSTP, loaded.NetworkSettings.DefaultProtocol);
            Assert.True(loaded.NetworkSettings.UseCustomDns);
            Assert.Equal("9.9.9.9", loaded.NetworkSettings.PrimaryDns);
        }
        finally
        {
            if (File.Exists(tempFile)) File.Delete(tempFile);
        }
    }

    [Fact]
    public void DoesNotInventSstpWhenSstpCellIsEmpty()
    {
        var html = """
            <html><body><table id="vg_hosts_table_id">
              <tr>
                <td><b>Japan</b></td>
                <td><b>203.0.113.10</b><br>public-vpn-10.opengw.net</td>
                <td>45 sessions</td>
                <td>100.0 Mbps<br>Ping: 25 ms</td>
                <td>SSL-VPN<br>TCP: 1698</td>
                <td></td>
                <td><a href="do_openvpn.aspx?fqdn=public-vpn-10.opengw.net&ip=203.0.113.10">OpenVPN</a><br>TCP: 443</td>
                <td></td>
              </tr>
            </table></body></html>
            """;

        var servers = VpnGateHtmlParser.ParseDirectoryHtml(html);
        Assert.Single(servers);
        var protos = servers[0].Endpoints.Select(e => e.Protocol).ToHashSet();
        Assert.Contains(VpnProtocol.SSL_VPN, protos);
        Assert.Contains(VpnProtocol.TCP, protos);
        Assert.DoesNotContain(VpnProtocol.MS_SSTP, protos);
        Assert.DoesNotContain(VpnProtocol.L2TP_IPSEC, protos);
    }

    [Fact]
    public void NormalizesWindowsBackslashesAndStripsExplicitExitNotifyForTcp()
    {
        var info = OvpnConfigDecoder.ParseOvpnText("client\ndev tun\nproto udp\nremote 1.2.3.4 1195\nexplicit-exit-notify 1\n#auth-user-pass\n")!;
        var prepared = OvpnConfigDecoder.PrepareConfigForConnection(
            info,
            "1.2.3.4",
            true,
            new List<string>(),
            null,
            @"C:\Users\Test\AppData\Local\Temp\VPNGate-Portable\auth.txt",
            VpnProtocol.TCP,
            443);

        Assert.Contains("proto tcp-client", prepared);
        Assert.Contains("# explicit-exit-notify 1", prepared);
        Assert.Contains("auth-user-pass \"C:/Users/Test/AppData/Local/Temp/VPNGate-Portable/auth.txt\"", prepared);
    }
}
