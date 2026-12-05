using System.Globalization;
using VPNGate.Windows.Benchmark;
using VPNGate.Windows.Models;

namespace VPNGate.Windows.Data;

public sealed record CsvParseResult(List<VpnServer> Servers, int SkippedRows);

public static class VpnGateCsvParser
{
    public static bool IsValidVpnGateCsv(string text)
    {
        if (string.IsNullOrWhiteSpace(text)) return false;
        return text.Contains("*vpn_servers", StringComparison.OrdinalIgnoreCase)
               || text.Contains("OpenVPN_ConfigData_Base64", StringComparison.OrdinalIgnoreCase);
    }

    public static CsvParseResult Parse(string csvText)
    {
        var servers = new List<VpnServer>();
        var skipped = 0;

        foreach (var rawLine in csvText.Split(new[] { "\r\n", "\n" }, StringSplitOptions.None))
        {
            var line = rawLine.Trim();
            if (string.IsNullOrEmpty(line) || line.StartsWith('*') || line.StartsWith('#'))
                continue;

            var cols = line.Split(',', 15);
            if (cols.Length < 15)
            {
                skipped++;
                continue;
            }

            var hostName = cols[0].Trim();
            var ip = cols[1].Trim();
            var base64Ovpn = cols[14].Trim();

            if (string.IsNullOrEmpty(ip) || string.IsNullOrEmpty(base64Ovpn))
            {
                skipped++;
                continue;
            }

            var ovpn = OvpnConfigDecoder.DecodeBase64(base64Ovpn, fallbackHost: ip);
            if (ovpn is null)
            {
                skipped++;
                continue;
            }

            long.TryParse(cols[2].Trim(), NumberStyles.Integer, CultureInfo.InvariantCulture, out var score);
            int? ping = int.TryParse(cols[3].Trim(), NumberStyles.Integer, CultureInfo.InvariantCulture, out var p) && p > 0 ? p : null;
            long.TryParse(cols[4].Trim(), NumberStyles.Integer, CultureInfo.InvariantCulture, out var speedBps);
            var countryLong = string.IsNullOrWhiteSpace(cols[5]) ? "Unknown" : cols[5].Trim();
            var countryShort = string.IsNullOrWhiteSpace(cols[6]) ? "UN" : cols[6].Trim().ToUpperInvariant();
            int.TryParse(cols[7].Trim(), NumberStyles.Integer, CultureInfo.InvariantCulture, out var sessions);
            long.TryParse(cols[8].Trim(), NumberStyles.Integer, CultureInfo.InvariantCulture, out var uptimeMs);
            long.TryParse(cols[9].Trim(), NumberStyles.Integer, CultureInfo.InvariantCulture, out var totalUsers);
            long.TryParse(cols[10].Trim(), NumberStyles.Integer, CultureInfo.InvariantCulture, out var totalTraffic);
            var logType = string.IsNullOrWhiteSpace(cols[11]) ? "Unknown" : cols[11].Trim();
            var operatorName = cols[12].Trim();
            var message = cols[13].Trim();

            var draft = new VpnServer
            {
                HostName = string.IsNullOrWhiteSpace(hostName) ? ip : hostName,
                Ip = ip,
                Score = score,
                PingMs = ping,
                SpeedBps = speedBps,
                CountryLong = countryLong,
                CountryShort = countryShort,
                NumVpnSessions = sessions,
                UptimeMs = uptimeMs,
                TotalUsers = totalUsers,
                TotalTrafficBytes = totalTraffic,
                LogType = logType,
                Operator = operatorName,
                Message = message,
                OvpnConfig = ovpn,
                SupportedProtocols = new List<ProtocolEndpoint>
                {
                    new(ovpn.Protocol, ovpn.RemotePort, ovpn.RemoteHost)
                },
                SelectedProtocol = ovpn.Protocol
            };

            servers.Add(draft with
            {
                LineQualityScore = ServerSorter.ComputeLineQualityScore(draft),
                SessionsAndQualityScore = ServerSorter.ComputeSessionsAndQualityScore(draft)
            });
        }

        return new CsvParseResult(servers, skipped);
    }
}
