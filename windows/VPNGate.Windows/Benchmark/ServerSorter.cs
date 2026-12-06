using VPNGate.Windows.Models;

namespace VPNGate.Windows.Benchmark;

public static class ServerSorter
{
    public static double ComputeLineQualityScore(VpnServer server)
    {
        var speedComponent = Math.Min(1.0, Math.Log10(Math.Max(1.0, server.SpeedMbps) + 1.0) / 2.2) * 55.0;
        var pingComponent = server.PingMs is int p && p > 0
            ? Math.Max(0.0, 1.0 - Math.Min(p, 350) / 350.0) * 30.0
            : 12.0;
        var uptimeComponent = Math.Min(1.0, Math.Log10(Math.Max(1.0, server.UptimeMs / 3_600_000.0) + 1.0) / 2.5) * 15.0;
        return Math.Clamp(speedComponent + pingComponent + uptimeComponent, 0.0, 100.0);
    }

    public static double ComputeSessionsAndQualityScore(VpnServer server)
    {
        var line = server.LineQualityScore > 0 ? server.LineQualityScore : ComputeLineQualityScore(server);
        var sessionBonus = Math.Min(1.0, Math.Log10(Math.Max(1, server.NumVpnSessions) + 1.0) / 2.3) * 35.0;
        return Math.Clamp(line * 0.65 + sessionBonus, 0.0, 100.0);
    }

    public static List<VpnServer> SortInitial(IEnumerable<VpnServer> servers) =>
        servers.OrderByDescending(s => s.IsManual || s.IsEdited)
            .ThenByDescending(s => s.SessionsAndQualityScore)
            .ThenByDescending(s => s.NumVpnSessions)
            .ThenByDescending(s => s.SpeedBps)
            .ToList();

    public static List<BenchmarkedVpnServer> SortBenchmarked(IEnumerable<BenchmarkedVpnServer> items, SortOption option)
    {
        return option switch
        {
            SortOption.BENCHMARK_SCORE => items
                .OrderByDescending(i => i.Server.IsManual || i.Server.IsEdited)
                .ThenByDescending(i => i.Benchmark.Reachable)
                .ThenByDescending(i => i.Benchmark.BenchmarkScore)
                .ThenByDescending(i => i.Server.SessionsAndQualityScore)
                .ToList(),
            SortOption.LOWEST_PING => items
                .OrderByDescending(i => i.Benchmark.Reachable)
                .ThenBy(i => i.Benchmark.MeasuredPingMs ?? i.Server.PingMs ?? int.MaxValue)
                .ToList(),
            SortOption.HIGHEST_SPEED => items
                .OrderByDescending(i => i.Benchmark.Reachable)
                .ThenByDescending(i => i.Benchmark.EstimatedSpeedMbps > 0 ? i.Benchmark.EstimatedSpeedMbps : i.Server.SpeedMbps)
                .ToList(),
            SortOption.MOST_SESSIONS => items
                .OrderByDescending(i => i.Server.NumVpnSessions)
                .ThenByDescending(i => i.Server.LineQualityScore)
                .ToList(),
            SortOption.VPNGATE_SCORE => items
                .OrderByDescending(i => i.Server.Score)
                .ToList(),
            _ => items
                .OrderByDescending(i => i.Server.IsManual || i.Server.IsEdited)
                .ThenByDescending(i => i.Server.SessionsAndQualityScore)
                .ThenByDescending(i => i.Server.NumVpnSessions)
                .ToList()
        };
    }
}
