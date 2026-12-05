using System.Text.Json.Serialization;

namespace VPNGate.Windows.Models;

public enum VpnProtocol
{
    TCP,
    UDP,
    MS_SSTP,
    SSL_VPN,
    L2TP_IPSEC,
    IKEV2_IPSEC,
    UNKNOWN
}

public static class VpnProtocolExtensions
{
    public static string ShortLabel(this VpnProtocol p) => p switch
    {
        VpnProtocol.TCP => "OVPN-TCP",
        VpnProtocol.UDP => "OVPN-UDP",
        VpnProtocol.MS_SSTP => "MS-SSTP",
        VpnProtocol.SSL_VPN => "SSL-VPN",
        VpnProtocol.L2TP_IPSEC => "L2TP/IPsec",
        VpnProtocol.IKEV2_IPSEC => "IKEv2",
        _ => "Unknown"
    };

    public static string FullLabel(this VpnProtocol p) => p switch
    {
        VpnProtocol.TCP => "OpenVPN TCP",
        VpnProtocol.UDP => "OpenVPN UDP",
        VpnProtocol.MS_SSTP => "MS-SSTP (TLS 443)",
        VpnProtocol.SSL_VPN => "SSL-VPN (SoftEther)",
        VpnProtocol.L2TP_IPSEC => "L2TP / IPsec",
        VpnProtocol.IKEV2_IPSEC => "IKEv2 / IPsec",
        _ => "Unknown"
    };

    public static bool IsOpenVpn(this VpnProtocol p) => p is VpnProtocol.TCP or VpnProtocol.UDP;

    public static bool IsWindowsRas(this VpnProtocol p) =>
        p is VpnProtocol.MS_SSTP or VpnProtocol.SSL_VPN or VpnProtocol.L2TP_IPSEC or VpnProtocol.IKEV2_IPSEC;

    public static int DefaultPort(this VpnProtocol p) => p switch
    {
        VpnProtocol.UDP => 1195,
        VpnProtocol.L2TP_IPSEC => 1701,
        VpnProtocol.IKEV2_IPSEC => 500,
        _ => 443
    };
}

public sealed record ProtocolEndpoint(
    VpnProtocol Protocol,
    int Port,
    string Hostname = "",
    string ExtraNote = "");

public sealed record OvpnConfigInfo(
    string RawConfig,
    VpnProtocol Protocol,
    string RemoteHost,
    int RemotePort,
    string? Cipher = null,
    string? AuthAlgorithm = null,
    bool HasAuthUserPassDirective = true);

public sealed record VpnServer
{
    public string HostName { get; init; } = "";
    public string Ip { get; init; } = "";
    public long Score { get; init; }
    public int? PingMs { get; init; }
    public long SpeedBps { get; init; }
    public string CountryLong { get; init; } = "Unknown";
    public string CountryShort { get; init; } = "UN";
    public int NumVpnSessions { get; init; }
    public long UptimeMs { get; init; }
    public long TotalUsers { get; init; }
    public long TotalTrafficBytes { get; init; }
    public string LogType { get; init; } = "Unknown";
    public string Operator { get; init; } = "";
    public string Message { get; init; } = "";
    public OvpnConfigInfo OvpnConfig { get; init; } = new("", VpnProtocol.TCP, "", 443);
    public double LineQualityScore { get; init; }
    public double SessionsAndQualityScore { get; init; }
    public List<ProtocolEndpoint> SupportedProtocols { get; init; } = new();
    public VpnProtocol SelectedProtocol { get; init; } = VpnProtocol.TCP;
    public string? OpenVpnDownloadPageUrl { get; init; }
    public string? SstpHostname { get; init; }
    public int? SstpPort { get; init; }
    public int? SslVpnPort { get; init; }
    public bool L2tpSupported { get; init; }
    public bool IsManual { get; init; }
    public bool IsEdited { get; init; }
    public string? CustomUsername { get; init; }
    public string? CustomPassword { get; init; }
    public string? IpsecPsk { get; init; }
    public string? CustomDnsOverride { get; init; }
    public string? CustomSniOverride { get; init; }
    public string? StableId { get; init; }

    [JsonIgnore]
    public string Id => StableId ?? $"{HostName}|{Ip}:{OvpnConfig.RemotePort}:{OvpnConfig.Protocol}";

    [JsonIgnore]
    public List<ProtocolEndpoint> EffectiveProtocols =>
        SupportedProtocols.Count > 0
            ? SupportedProtocols
            : new List<ProtocolEndpoint> { new(OvpnConfig.Protocol, OvpnConfig.RemotePort, OvpnConfig.RemoteHost) };

    public ProtocolEndpoint EndpointFor(VpnProtocol protocol)
    {
        var found = EffectiveProtocols.FirstOrDefault(e => e.Protocol == protocol);
        if (found is not null) return found;
        return protocol switch
        {
            VpnProtocol.MS_SSTP => new(VpnProtocol.MS_SSTP, SstpPort ?? SslVpnPort ?? 443, SstpHostname ?? Ip),
            VpnProtocol.SSL_VPN => new(VpnProtocol.SSL_VPN, SslVpnPort ?? SstpPort ?? 443, SstpHostname ?? Ip),
            VpnProtocol.L2TP_IPSEC => new(VpnProtocol.L2TP_IPSEC, 1701, Ip),
            VpnProtocol.IKEV2_IPSEC => new(VpnProtocol.IKEV2_IPSEC, 500, string.IsNullOrWhiteSpace(HostName) ? Ip : HostName),
            _ => new(protocol, OvpnConfig.RemotePort, string.IsNullOrWhiteSpace(OvpnConfig.RemoteHost) ? Ip : OvpnConfig.RemoteHost)
        };
    }

    [JsonIgnore]
    public int PrimaryPort => EndpointFor(SelectedProtocol).Port;

    [JsonIgnore]
    public double SpeedMbps => SpeedBps / 1_000_000.0;
}

public sealed record VpnCredentials(
    string Username = "vpn",
    string Password = "vpn",
    string Source = "SITE_DEFAULT",
    string SiteNotice = "VPN Gate default public credentials: vpn / vpn")
{
    public static VpnCredentials SiteDefault() => new();
}

public sealed record NetworkSettings(
    bool UseCustomDns = false,
    string PrimaryDns = "1.1.1.1",
    string SecondaryDns = "8.8.8.8",
    bool UseSniSpoofing = false,
    string SniHostname = "www.cloudflare.com",
    bool PreferDirectIp = true,
    VpnProtocol? DefaultProtocol = null)
{
    [JsonIgnore]
    public List<string> EffectiveDnsList =>
        !UseCustomDns
            ? new List<string>()
            : new[] { PrimaryDns, SecondaryDns }
                .Select(d => d.Trim())
                .Where(d => !string.IsNullOrEmpty(d))
                .ToList();
}

public enum ConnectionQualityGrade
{
    EXCELLENT,
    GOOD,
    FAIR,
    POOR,
    OFFLINE
}

public sealed record BaselineConnectionMetrics(
    int LatencyMs,
    int JitterMs,
    double DownloadMbps,
    double PacketSuccessRate,
    string NetworkType,
    ConnectionQualityGrade QualityGrade,
    long MeasuredAtEpochMs,
    string ProbeTarget)
{
    [JsonIgnore]
    public bool IsUsable => QualityGrade != ConnectionQualityGrade.OFFLINE && LatencyMs > 0;
}

public enum BenchmarkStatus
{
    UNTESTED,
    TESTING,
    PASS,
    SLOW,
    UNREACHABLE
}

public sealed record ServerBenchmarkResult(
    string ServerId,
    BenchmarkStatus Status,
    bool Reachable,
    int? MeasuredPingMs,
    int? MeasuredJitterMs,
    int PacketLossPercent,
    int? LatencyOverheadMs,
    double EstimatedSpeedMbps,
    int SpeedRetentionPercent,
    double BenchmarkScore,
    string RecommendationLabel,
    string ProbeEndpoint)
{
    public static ServerBenchmarkResult Untested(VpnServer server) => new(
        server.Id,
        BenchmarkStatus.UNTESTED,
        false,
        null,
        null,
        0,
        null,
        0,
        0,
        server.SessionsAndQualityScore,
        "Untested",
        $"{server.Ip}:{server.PrimaryPort}");
}

public sealed record TunnelBenchmarkComparison(
    string ServerName,
    int BaselineLatencyMs,
    int TunnelLatencyMs,
    double BaselineDownloadMbps,
    double TunnelDownloadMbps,
    int RetentionPercent);

public sealed record PublicIpInfo(
    string IpAddress = "",
    string Country = "",
    string CountryCode = "",
    string Region = "",
    string City = "",
    string Isp = "",
    string Provider = "",
    long FetchedAtEpochMs = 0,
    bool IsLoading = false,
    string? ErrorMessage = null)
{
    [JsonIgnore]
    public bool HasData => !string.IsNullOrWhiteSpace(IpAddress);

    [JsonIgnore]
    public string LocationSummary => string.Join(", ",
        new[] { City, Region, Country }.Where(s => !string.IsNullOrWhiteSpace(s)));
}

public sealed record ConnectionHistoryEntry(
    VpnServer Server,
    VpnProtocol ConnectedProtocol,
    long ConnectedAtEpochMs,
    string? PublicIpAtConnect = null,
    string? GeoSummary = null)
{
    public const int MaxHistoryItems = 5;
}

public enum SortOption
{
    SESSIONS_AND_QUALITY,
    BENCHMARK_SCORE,
    LOWEST_PING,
    HIGHEST_SPEED,
    MOST_SESSIONS,
    VPNGATE_SCORE
}

public enum VpnStatus
{
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    DISCONNECTING,
    ERROR
}

public sealed record VpnTrafficStats(
    long DownloadBytes = 0,
    long UploadBytes = 0,
    long DownloadSpeedBps = 0,
    long UploadSpeedBps = 0);

public sealed record VpnConnectionSnapshot(
    VpnStatus Status = VpnStatus.DISCONNECTED,
    VpnServer? ActiveServer = null,
    VpnProtocol? ActiveProtocol = null,
    string StatusDetail = "Disconnected",
    string? ErrorMessage = null,
    VpnTrafficStats Traffic = null!)
{
    public VpnTrafficStats EffectiveTraffic => Traffic ?? new VpnTrafficStats();
}

public sealed record BenchmarkedVpnServer(VpnServer Server, ServerBenchmarkResult Benchmark);
