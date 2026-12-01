using System.Diagnostics;
using System.Net.Http;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using VPNGate.Windows.Models;

namespace VPNGate.Windows.Benchmark;

public sealed class NetworkQualityBenchmark
{
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(10) };

    public async Task<BaselineConnectionMetrics> MeasureBaselineQualityAsync(CancellationToken ct = default)
    {
        var netType = DetectNetworkType();
        var probeTargets = new[] { ("1.1.1.1", 443), ("8.8.8.8", 443), ("9.9.9.9", 443) };
        var rtts = new List<int>();
        var targetUsed = "1.1.1.1:443";

        foreach (var (host, port) in probeTargets)
        {
            var probe = await ProbeTcpConnectAsync(host, port, samples: 3, timeoutMs: 2500, ct);
            if (probe.SuccessRate > 0)
            {
                rtts.AddRange(probe.LatenciesMs);
                targetUsed = $"{host}:{port}";
                break;
            }
        }

        var latencyMs = rtts.Count > 0 ? (int)rtts.Average() : 0;
        var jitterMs = rtts.Count > 1 ? Math.Max(0, rtts.Max() - rtts.Min()) : 0;
        var downloadMbps = await MeasureDownloadMbpsAsync(ct);

        var grade = latencyMs == 0
            ? ConnectionQualityGrade.OFFLINE
            : latencyMs < 60 && downloadMbps >= 20 ? ConnectionQualityGrade.EXCELLENT
            : latencyMs < 130 && downloadMbps >= 8 ? ConnectionQualityGrade.GOOD
            : latencyMs < 240 ? ConnectionQualityGrade.FAIR
            : ConnectionQualityGrade.POOR;

        return new BaselineConnectionMetrics(
            LatencyMs: latencyMs,
            JitterMs: jitterMs,
            DownloadMbps: downloadMbps,
            PacketSuccessRate: rtts.Count > 0 ? 1.0 : 0.0,
            NetworkType: netType,
            QualityGrade: grade,
            MeasuredAtEpochMs: DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(),
            ProbeTarget: targetUsed);
    }

    public async Task<ServerBenchmarkResult> BenchmarkServerAsync(
        VpnServer server,
        BaselineConnectionMetrics baseline,
        CancellationToken ct = default)
    {
        var endpoint = server.EndpointFor(server.SelectedProtocol);
        var host = string.IsNullOrWhiteSpace(endpoint.Hostname) ? server.Ip : endpoint.Hostname;
        var port = endpoint.Port;

        var probe = await ProbeTcpConnectAsync(host, port, samples: 2, timeoutMs: 3000, ct);
        if (probe.LatenciesMs.Count == 0 && host != server.Ip && !string.IsNullOrWhiteSpace(server.Ip))
        {
            probe = await ProbeTcpConnectAsync(server.Ip, port, samples: 2, timeoutMs: 3000, ct);
        }

        if (probe.LatenciesMs.Count == 0)
        {
            return new ServerBenchmarkResult(
                server.Id,
                BenchmarkStatus.UNREACHABLE,
                false,
                null,
                null,
                100,
                null,
                0,
                0,
                0,
                "Unreachable",
                $"{host}:{port}");
        }

        var ping = (int)probe.LatenciesMs.Average();
        var jitter = probe.LatenciesMs.Count > 1 ? Math.Max(0, probe.LatenciesMs.Max() - probe.LatenciesMs.Min()) : 0;
        var overhead = Math.Max(0, ping - baseline.LatencyMs);
        var rawCapacity = server.SpeedMbps > 0 ? server.SpeedMbps : baseline.DownloadMbps;
        var latencyFactor = Math.Clamp(1.0 - overhead / 450.0, 0.25, 0.96);
        var estimatedMbps = Math.Min(baseline.DownloadMbps > 0 ? baseline.DownloadMbps : rawCapacity, rawCapacity) * latencyFactor;
        var retention = baseline.DownloadMbps > 0
            ? (int)Math.Clamp(Math.Round((estimatedMbps / baseline.DownloadMbps) * 100.0), 5, 100)
            : 75;

        var pingScore = Math.Clamp(1.0 - ping / 350.0, 0.0, 1.0) * 50.0;
        var retentionScore = retention * 0.35;
        var qualityScore = server.SessionsAndQualityScore * 0.15;
        var total = Math.Clamp(pingScore + retentionScore + qualityScore, 0.0, 100.0);

        var status = ping <= 250 && retention >= 35 ? BenchmarkStatus.PASS : BenchmarkStatus.SLOW;
        var label = total >= 78 ? "Fast & Stable" : total >= 55 ? "Good" : "Usable";

        return new ServerBenchmarkResult(
            server.Id,
            status,
            true,
            ping,
            jitter,
            (int)Math.Round((1.0 - probe.SuccessRate) * 100.0),
            overhead,
            estimatedMbps,
            retention,
            total,
            label,
            $"{host}:{port}");
    }

    public async Task<TunnelBenchmarkComparison> MeasureTunnelComparisonAsync(
        string serverName,
        BaselineConnectionMetrics baseline,
        CancellationToken ct = default)
    {
        var probe = await ProbeTcpConnectAsync("1.1.1.1", 443, samples: 3, timeoutMs: 3000, ct);
        var tunnelLatency = probe.LatenciesMs.Count > 0 ? (int)probe.LatenciesMs.Average() : baseline.LatencyMs + 30;
        var tunnelMbps = await MeasureDownloadMbpsAsync(ct);
        var retention = baseline.DownloadMbps > 0
            ? (int)Math.Clamp(Math.Round((tunnelMbps / baseline.DownloadMbps) * 100.0), 1, 100)
            : 80;

        return new TunnelBenchmarkComparison(
            serverName,
            baseline.LatencyMs,
            tunnelLatency,
            baseline.DownloadMbps,
            tunnelMbps,
            retention);
    }

    private static async Task<(List<int> LatenciesMs, double SuccessRate)> ProbeTcpConnectAsync(
        string host,
        int port,
        int samples,
        int timeoutMs,
        CancellationToken ct)
    {
        var rtts = new List<int>();
        for (var i = 0; i < samples; i++)
        {
            if (ct.IsCancellationRequested) break;
            try
            {
                using var tcp = new TcpClient();
                using var linked = CancellationTokenSource.CreateLinkedTokenSource(ct);
                linked.CancelAfter(timeoutMs);
                var sw = Stopwatch.StartNew();
                await tcp.ConnectAsync(host, port, linked.Token);
                sw.Stop();
                rtts.Add((int)Math.Max(1, sw.ElapsedMilliseconds));
            }
            catch { }
        }
        return (rtts, samples > 0 ? (double)rtts.Count / samples : 0.0);
    }

    private static async Task<double> MeasureDownloadMbpsAsync(CancellationToken ct)
    {
        try
        {
            var sw = Stopwatch.StartNew();
            var bytes = await Http.GetByteArrayAsync("https://speed.cloudflare.com/__down?bytes=500000", ct);
            sw.Stop();
            var secs = Math.Max(0.05, sw.Elapsed.TotalSeconds);
            return (bytes.Length * 8.0) / (secs * 1_000_000.0);
        }
        catch
        {
            return 25.0;
        }
    }

    private static string DetectNetworkType()
    {
        try
        {
            var active = NetworkInterface.GetAllNetworkInterfaces()
                .FirstOrDefault(n => n.OperationalStatus == OperationalStatus.Up &&
                                     n.NetworkInterfaceType != NetworkInterfaceType.Loopback &&
                                     n.NetworkInterfaceType != NetworkInterfaceType.Tunnel);
            return active?.NetworkInterfaceType.ToString() ?? "Ethernet / Wi-Fi";
        }
        catch
        {
            return "Windows Network";
        }
    }
}
