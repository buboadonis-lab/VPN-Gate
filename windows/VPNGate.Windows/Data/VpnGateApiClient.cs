using System.Net.Http;
using System.Text.RegularExpressions;
using VPNGate.Windows.Models;

namespace VPNGate.Windows.Data;

public sealed record VpnGateFetchResponse(
    List<VpnServer> Servers,
    int SkippedRows,
    string SourceUrl,
    VpnCredentials Credentials,
    int HtmlEnhancedCount);

public sealed class VpnGateApiClient
{
    private const string PrimaryApiHttps = "https://www.vpngate.net/api/iphone/";
    private const string PrimaryApiHttp = "http://www.vpngate.net/api/iphone/";
    private const string SiteHomeUrl = "https://www.vpngate.net/en/";
    private const string MirrorsPageUrl = "https://www.vpngate.net/en/sites.aspx";

    private static readonly HttpClient Http = new(new HttpClientHandler
    {
        AllowAutoRedirect = true
    })
    {
        Timeout = TimeSpan.FromSeconds(20)
    };

    static VpnGateApiClient()
    {
        Http.DefaultRequestHeaders.UserAgent.ParseAdd("VPNGate-Windows-Client/2.0");
    }

    public async Task<VpnGateFetchResponse> FetchServersAndDefaultsAsync(VpnProtocol? defaultProtocol = null, CancellationToken ct = default)
    {
        string? siteHtml = null;
        try { siteHtml = await Http.GetStringAsync(SiteHomeUrl, ct); } catch { }

        var htmlServers = !string.IsNullOrWhiteSpace(siteHtml)
            ? VpnGateHtmlParser.ParseDirectoryHtml(siteHtml, SiteHomeUrl)
            : new List<HtmlParsedServerInfo>();

        var errors = new List<string>();
        foreach (var url in new[] { PrimaryApiHttps, PrimaryApiHttp })
        {
            try
            {
                return await TryFetchCsvAsync(url, htmlServers, defaultProtocol, ct);
            }
            catch (Exception ex)
            {
                errors.Add($"{url}: {ex.Message}");
            }
        }

        // Fallback to mirrors
        var mirrors = await FetchMirrorUrlsAsync(ct);
        foreach (var mirror in mirrors.Take(5))
        {
            try
            {
                return await TryFetchCsvAsync(mirror, htmlServers, defaultProtocol, ct);
            }
            catch (Exception ex)
            {
                errors.Add($"{mirror}: {ex.Message}");
            }
        }

        if (htmlServers.Count > 0)
        {
            var merged = VpnGateHtmlParser.MergeCsvAndHtml(new List<VpnServer>(), htmlServers, defaultProtocol);
            if (merged.Count > 0)
                return new VpnGateFetchResponse(merged, 0, SiteHomeUrl, VpnCredentials.SiteDefault(), htmlServers.Count);
        }

        throw new InvalidOperationException($"Unable to retrieve VPN Gate feed ({string.Join("; ", errors)})");
    }

    private async Task<VpnGateFetchResponse> TryFetchCsvAsync(
        string url,
        List<HtmlParsedServerInfo> htmlServers,
        VpnProtocol? defaultProtocol,
        CancellationToken ct)
    {
        var body = await Http.GetStringAsync(url, ct);
        if (!VpnGateCsvParser.IsValidVpnGateCsv(body))
            throw new InvalidOperationException("Not a valid VPN Gate CSV feed");
        var parsed = VpnGateCsvParser.Parse(body);
        if (parsed.Servers.Count == 0)
            throw new InvalidOperationException("CSV returned 0 servers");
        var merged = VpnGateHtmlParser.MergeCsvAndHtml(parsed.Servers, htmlServers, defaultProtocol);
        return new VpnGateFetchResponse(merged, parsed.SkippedRows, url, VpnCredentials.SiteDefault(), htmlServers.Count);
    }

    private async Task<List<string>> FetchMirrorUrlsAsync(CancellationToken ct)
    {
        try
        {
            var html = await Http.GetStringAsync(MirrorsPageUrl, ct);
            return Regex.Matches(html, "href=[\"'](https?://[^\"']+)[\"']", RegexOptions.IgnoreCase)
                .Select(m => m.Groups[1].Value.TrimEnd('/') + "/api/iphone/")
                .Where(u => !u.Contains("vpngate.net/api"))
                .Distinct()
                .ToList();
        }
        catch
        {
            return new List<string>();
        }
    }

    public async Task<OvpnConfigInfo> FetchOvpnConfigOnDemandAsync(
        VpnServer server,
        VpnProtocol targetProtocol,
        bool preferDirectIp,
        CancellationToken ct = default)
    {
        if (string.IsNullOrWhiteSpace(server.OpenVpnDownloadPageUrl))
            throw new InvalidOperationException("No OpenVPN download URL available.");

        var pageHtml = await Http.GetStringAsync(server.OpenVpnDownloadPageUrl, ct);
        var urls = VpnGateHtmlParser.ExtractOvpnDownloadUrls(pageHtml, server.OpenVpnDownloadPageUrl);
        if (urls.Count == 0) throw new InvalidOperationException("No .ovpn download links found.");

        var wantProto = targetProtocol == VpnProtocol.UDP ? "udp=1" : "tcp=1";
        var wantHost = preferDirectIp && !string.IsNullOrWhiteSpace(server.Ip) ? server.Ip : server.HostName;

        var preferred = urls.FirstOrDefault(u =>
                            u.Contains(wantProto, StringComparison.OrdinalIgnoreCase) &&
                            u.Contains(wantHost, StringComparison.OrdinalIgnoreCase))
                        ?? urls.FirstOrDefault(u => u.Contains(wantProto, StringComparison.OrdinalIgnoreCase))
                        ?? urls.First();

        var rawOvpn = await Http.GetStringAsync(preferred, ct);
        return OvpnConfigDecoder.ParseOvpnText(rawOvpn, server.Ip)
               ?? throw new InvalidOperationException("Failed to parse downloaded .ovpn file.");
    }
}
