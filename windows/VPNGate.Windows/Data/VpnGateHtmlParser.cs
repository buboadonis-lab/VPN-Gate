using System.Net;
using System.Text.RegularExpressions;
using VPNGate.Windows.Benchmark;
using VPNGate.Windows.Models;

namespace VPNGate.Windows.Data;

public sealed record HtmlParsedServerInfo(
    string Ip,
    string HostName,
    string CountryLong,
    int Sessions,
    long SpeedBps,
    int? PingMs,
    List<ProtocolEndpoint> Endpoints,
    string? OpenVpnPageUrl,
    string? SstpHost,
    int? SstpPort,
    int? SslVpnPort,
    bool L2tpSupported);

public static class VpnGateHtmlParser
{
    private static readonly Regex CellRegex = new(@"<td[^>]*>(.*?)</td>", RegexOptions.IgnoreCase | RegexOptions.Singleline | RegexOptions.Compiled);
    private static readonly Regex TagRegex = new(@"<[^>]+>", RegexOptions.Singleline | RegexOptions.Compiled);
    private static readonly Regex IpRegex = new(@"\b(\d{1,3}(?:\.\d{1,3}){3})\b", RegexOptions.Compiled);
    private static readonly Regex HostRegex = new(@"([a-zA-Z0-9._-]+\.opengw\.net(?::\d+)?)", RegexOptions.IgnoreCase | RegexOptions.Compiled);
    private static readonly Regex SstpHostLineRegex = new(@"([a-zA-Z0-9._-]+\.[a-zA-Z]{2,}(?::\d+)?)", RegexOptions.IgnoreCase | RegexOptions.Compiled);
    private static readonly Regex SslPortRegex = new(@"SSL-VPN[^0-9]{0,20}(?:TCP)?[:\s]*([0-9]{2,5})", RegexOptions.IgnoreCase | RegexOptions.Compiled);
    private static readonly Regex OvpnLinkRegex = new("href=[\"']([^\"']*do_openvpn\\.aspx[^\"']*)[\"']", RegexOptions.IgnoreCase | RegexOptions.Compiled);
    private static readonly Regex OvpnDownloadRegex = new("href=[\"']([^\"']*openvpn_download\\.aspx[^\"']*)[\"']", RegexOptions.IgnoreCase | RegexOptions.Compiled);
    private static readonly Regex TcpPortRegex = new(@"TCP[:\s]*(\d{2,5})", RegexOptions.IgnoreCase | RegexOptions.Compiled);
    private static readonly Regex UdpPortRegex = new(@"UDP[:\s]*(\d{2,5})", RegexOptions.IgnoreCase | RegexOptions.Compiled);
    private static readonly Regex SessionsRegex = new(@"(\d[\d,]*)\s*sessions", RegexOptions.IgnoreCase | RegexOptions.Compiled);
    private static readonly Regex SpeedRegex = new(@"([\d.]+)\s*Mbps", RegexOptions.IgnoreCase | RegexOptions.Compiled);
    private static readonly Regex PingRegex = new(@"(\d+)\s*ms", RegexOptions.IgnoreCase | RegexOptions.Compiled);
    private static readonly Regex TrTagRegex = new(@"<tr\b|<\/tr>", RegexOptions.IgnoreCase | RegexOptions.Compiled);
    private static readonly Regex TableTagRegex = new(@"<table\b|<\/table>", RegexOptions.IgnoreCase | RegexOptions.Compiled);

    public static List<string> ExtractLeafTableRows(string html)
    {
        var leafRows = new List<string>();
        var openStack = new Stack<int>();
        foreach (Match match in TrTagRegex.Matches(html))
        {
            if (match.Value.StartsWith("</", StringComparison.OrdinalIgnoreCase))
            {
                if (openStack.Count > 0)
                {
                    var start = openStack.Pop();
                    var inner = html.Substring(start, match.Index - start);
                    if (!inner.Contains("<tr", StringComparison.OrdinalIgnoreCase) &&
                        !TableTagRegex.IsMatch(inner))
                    {
                        leafRows.Add(inner);
                    }
                }
            }
            else
            {
                openStack.Push(match.Index + match.Length);
            }
        }
        return leafRows;
    }

    public static List<HtmlParsedServerInfo> ParseDirectoryHtml(string html, string baseUrl = "https://www.vpngate.net/en/")
    {
        var parsed = new List<HtmlParsedServerInfo>();
        foreach (var rowHtml in ExtractLeafTableRows(html))
        {
            var cells = CellRegex.Matches(rowHtml).Select(m => m.Groups[1].Value).ToList();
            if (cells.Count < 6) continue;

            var plainCells = cells.Select(StripTags).ToList();
            var fullText = string.Join(" ", plainCells);

            var ipMatch = IpRegex.Match(plainCells.ElementAtOrDefault(1) ?? fullText);
            if (!ipMatch.Success) continue;
            var ip = ipMatch.Groups[1].Value;

            var hostMatch = HostRegex.Match(fullText);
            var hostName = hostMatch.Success ? hostMatch.Groups[1].Value.Split(':')[0] : ip;
            var countryLong = (plainCells.ElementAtOrDefault(0) ?? "Unknown").Split('(')[0].Trim();
            if (string.IsNullOrEmpty(countryLong)) countryLong = "Unknown";

            var sessions = 0;
            var sm = SessionsRegex.Match(fullText);
            if (sm.Success) int.TryParse(sm.Groups[1].Value.Replace(",", ""), out sessions);

            long speedBps = 0;
            var spm = SpeedRegex.Match(fullText);
            if (spm.Success && double.TryParse(spm.Groups[1].Value, System.Globalization.NumberStyles.Float, System.Globalization.CultureInfo.InvariantCulture, out var mbps))
                speedBps = (long)(mbps * 1_000_000.0);

            int? pingMs = null;
            var pm = PingRegex.Match(fullText);
            if (pm.Success && int.TryParse(pm.Groups[1].Value, out var p)) pingMs = p;

            var endpoints = new List<ProtocolEndpoint>();

            // SSL-VPN
            var sslCell = cells.FirstOrDefault(c => c.Contains("SSL-VPN", StringComparison.OrdinalIgnoreCase));
            int? sslPort = null;
            if (sslCell is not null)
            {
                var m = SslPortRegex.Match(StripTags(sslCell));
                sslPort = m.Success && int.TryParse(m.Groups[1].Value, out var sp) ? sp : 443;
                endpoints.Add(new ProtocolEndpoint(VpnProtocol.SSL_VPN, sslPort.Value, hostName, "SoftEther SSL-VPN"));
            }

            // L2TP/IPsec
            var l2tpSupported = cells.Any(c => c.Contains("L2TP", StringComparison.OrdinalIgnoreCase));
            if (l2tpSupported)
                endpoints.Add(new ProtocolEndpoint(VpnProtocol.L2TP_IPSEC, 1701, ip, "PSK: vpn"));

            // OpenVPN TCP / UDP
            string? ovpnUrl = null;
            var ovpnCell = cells.FirstOrDefault(c => c.Contains("OpenVPN", StringComparison.OrdinalIgnoreCase) || c.Contains("do_openvpn.aspx", StringComparison.OrdinalIgnoreCase));
            if (ovpnCell is not null)
            {
                var link = OvpnLinkRegex.Match(ovpnCell);
                if (link.Success)
                    ovpnUrl = ResolveUrl(baseUrl, WebUtility.HtmlDecode(link.Groups[1].Value));
                var ovpnPlain = StripTags(ovpnCell);
                var tcpM = TcpPortRegex.Match(ovpnPlain);
                if (tcpM.Success && int.TryParse(tcpM.Groups[1].Value, out var tp))
                    endpoints.Add(new ProtocolEndpoint(VpnProtocol.TCP, tp, ip));
                var udpM = UdpPortRegex.Match(ovpnPlain);
                if (udpM.Success && int.TryParse(udpM.Groups[1].Value, out var up))
                    endpoints.Add(new ProtocolEndpoint(VpnProtocol.UDP, up, ip));
                if (!tcpM.Success && !udpM.Success)
                    endpoints.Add(new ProtocolEndpoint(VpnProtocol.TCP, 443, ip));
            }

            // MS-SSTP: match ONLY the actual SSTP cell (never the DDNS cell)
            var sstpCell = cells.FirstOrDefault(c =>
                c.Contains("SSTP", StringComparison.OrdinalIgnoreCase) ||
                c.Contains("howto_sstp.aspx", StringComparison.OrdinalIgnoreCase));
            string? sstpHost = null;
            int? sstpPort = null;
            if (sstpCell is not null)
            {
                var sstpPlain = StripTags(sstpCell);
                var hm = HostRegex.Match(sstpPlain);
                if (!hm.Success)
                {
                    hm = SstpHostLineRegex.Match(sstpPlain);
                }
                if (hm.Success)
                {
                    var parts = hm.Groups[1].Value.Split(':');
                    sstpHost = parts[0];
                    sstpPort = parts.Length > 1 && int.TryParse(parts[1], out var p2) ? p2 : 443;
                }
                else
                {
                    sstpHost = hostName;
                    sstpPort = 443;
                }
                endpoints.Add(new ProtocolEndpoint(VpnProtocol.MS_SSTP, sstpPort.Value, sstpHost, "TLS/SSTP"));
            }

            if (endpoints.Count > 0)
            {
                parsed.Add(new HtmlParsedServerInfo(
                    Ip: ip,
                    HostName: hostName,
                    CountryLong: countryLong,
                    Sessions: sessions,
                    SpeedBps: speedBps,
                    PingMs: pingMs,
                    Endpoints: endpoints.GroupBy(e => e.Protocol).Select(g => g.First()).ToList(),
                    OpenVpnPageUrl: ovpnUrl,
                    SstpHost: sstpHost,
                    SstpPort: sstpPort,
                    SslVpnPort: sslPort,
                    L2tpSupported: l2tpSupported));
            }
        }
        return parsed;
    }

    public static List<VpnServer> MergeCsvAndHtml(
        List<VpnServer> csvServers,
        List<HtmlParsedServerInfo> htmlServers,
        VpnProtocol? defaultProtocol = null)
    {
        var byIp = htmlServers.GroupBy(h => h.Ip).ToDictionary(g => g.Key, g => g.First());
        var byHost = htmlServers.Where(h => !string.IsNullOrWhiteSpace(h.HostName))
            .GroupBy(h => h.HostName.ToLowerInvariant())
            .ToDictionary(g => g.Key, g => g.First());

        var result = new List<VpnServer>();
        var matchedIps = new HashSet<string>();

        foreach (var csv in csvServers)
        {
            byIp.TryGetValue(csv.Ip, out var html);
            if (html is null) byHost.TryGetValue(csv.HostName.ToLowerInvariant(), out html);

            if (html is not null)
            {
                matchedIps.Add(html.Ip);
                var merged = new List<ProtocolEndpoint> { new(csv.OvpnConfig.Protocol, csv.OvpnConfig.RemotePort, csv.Ip) };
                foreach (var ep in html.Endpoints)
                {
                    if (merged.All(m => m.Protocol != ep.Protocol))
                        merged.Add(ep);
                }

                var selected = defaultProtocol is not null && merged.Any(m => m.Protocol == defaultProtocol)
                    ? defaultProtocol.Value
                    : csv.SelectedProtocol;

                result.Add(csv with
                {
                    SupportedProtocols = merged,
                    SelectedProtocol = selected,
                    OpenVpnDownloadPageUrl = html.OpenVpnPageUrl,
                    SstpHostname = html.SstpHost,
                    SstpPort = html.SstpPort,
                    SslVpnPort = html.SslVpnPort,
                    L2tpSupported = html.L2tpSupported
                });
            }
            else
            {
                result.Add(csv);
            }
        }

        foreach (var html in htmlServers.Where(h => !matchedIps.Contains(h.Ip)).Take(80))
        {
            var primary = html.Endpoints.FirstOrDefault(e => defaultProtocol is not null && e.Protocol == defaultProtocol)
                          ?? html.Endpoints.FirstOrDefault()
                          ?? new ProtocolEndpoint(VpnProtocol.MS_SSTP, 443, html.HostName);

            var draft = new VpnServer
            {
                HostName = html.HostName,
                Ip = html.Ip,
                Score = Math.Max(10_000L, html.Sessions * 1000L + html.SpeedBps / 1000L),
                PingMs = html.PingMs,
                SpeedBps = html.SpeedBps,
                CountryLong = html.CountryLong,
                CountryShort = "UN",
                NumVpnSessions = html.Sessions,
                LogType = "2 weeks",
                Operator = "VPN Gate Relay",
                OvpnConfig = new OvpnConfigInfo("", primary.Protocol, html.Ip, primary.Port),
                SupportedProtocols = html.Endpoints,
                SelectedProtocol = primary.Protocol,
                OpenVpnDownloadPageUrl = html.OpenVpnPageUrl,
                SstpHostname = html.SstpHost,
                SstpPort = html.SstpPort,
                SslVpnPort = html.SslVpnPort,
                L2tpSupported = html.L2tpSupported
            };
            result.Add(draft with
            {
                LineQualityScore = ServerSorter.ComputeLineQualityScore(draft),
                SessionsAndQualityScore = ServerSorter.ComputeSessionsAndQualityScore(draft)
            });
        }

        return result;
    }

    public static List<string> ExtractOvpnDownloadUrls(string pageHtml, string pageUrl)
    {
        return OvpnDownloadRegex.Matches(pageHtml)
            .Select(m => ResolveUrl(pageUrl, WebUtility.HtmlDecode(m.Groups[1].Value)))
            .Distinct()
            .ToList();
    }

    private static string StripTags(string html)
    {
        var noTags = TagRegex.Replace(html, " ");
        return Regex.Replace(WebUtility.HtmlDecode(noTags), @"\s+", " ").Trim();
    }

    private static string ResolveUrl(string baseUrl, string relative)
    {
        if (relative.StartsWith("http://", StringComparison.OrdinalIgnoreCase) ||
            relative.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
            return relative;
        return Uri.TryCreate(new Uri(baseUrl), relative, out var abs) ? abs.ToString() : relative;
    }
}
