using System.Net.Http;
using System.Text.Json;
using VPNGate.Windows.Models;

namespace VPNGate.Windows.Data;

public static class PublicIpLookupClient
{
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(10) };

    static PublicIpLookupClient()
    {
        Http.DefaultRequestHeaders.UserAgent.ParseAdd("VPNGate-Windows-Client/2.0");
    }

    public static async Task<PublicIpInfo> FetchPublicIpAndGeoAsync(CancellationToken ct = default)
    {
        // 1. ipwho.is
        try
        {
            var json = await Http.GetStringAsync("https://ipwho.is/", ct);
            using var doc = JsonDocument.Parse(json);
            var root = doc.RootElement;
            if (root.TryGetProperty("success", out var succ) && succ.GetBoolean())
            {
                var ip = root.GetProperty("ip").GetString() ?? "";
                if (!string.IsNullOrWhiteSpace(ip))
                {
                    var isp = root.TryGetProperty("connection", out var conn) && conn.TryGetProperty("isp", out var ispEl)
                        ? ispEl.GetString() ?? ""
                        : "";
                    return new PublicIpInfo(
                        IpAddress: ip,
                        Country: root.TryGetProperty("country", out var c) ? c.GetString() ?? "" : "",
                        CountryCode: root.TryGetProperty("country_code", out var cc) ? cc.GetString() ?? "" : "",
                        Region: root.TryGetProperty("region", out var r) ? r.GetString() ?? "" : "",
                        City: root.TryGetProperty("city", out var ci) ? ci.GetString() ?? "" : "",
                        Isp: isp,
                        Provider: "ipwho.is",
                        FetchedAtEpochMs: DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
                }
            }
        }
        catch { }

        // 2. ipapi.co
        try
        {
            var json = await Http.GetStringAsync("https://ipapi.co/json/", ct);
            using var doc = JsonDocument.Parse(json);
            var root = doc.RootElement;
            if (root.TryGetProperty("ip", out var ipEl))
            {
                var ip = ipEl.GetString() ?? "";
                if (!string.IsNullOrWhiteSpace(ip))
                {
                    return new PublicIpInfo(
                        IpAddress: ip,
                        Country: root.TryGetProperty("country_name", out var c) ? c.GetString() ?? "" : "",
                        CountryCode: root.TryGetProperty("country_code", out var cc) ? cc.GetString() ?? "" : "",
                        Region: root.TryGetProperty("region", out var r) ? r.GetString() ?? "" : "",
                        City: root.TryGetProperty("city", out var ci) ? ci.GetString() ?? "" : "",
                        Isp: root.TryGetProperty("org", out var org) ? org.GetString() ?? "" : "",
                        Provider: "ipapi.co",
                        FetchedAtEpochMs: DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
                }
            }
        }
        catch { }

        // 3. api.ipify.org
        var ipText = (await Http.GetStringAsync("https://api.ipify.org?format=text", ct)).Trim();
        return new PublicIpInfo(
            IpAddress: ipText,
            Provider: "ipify.org",
            FetchedAtEpochMs: DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
    }
}
