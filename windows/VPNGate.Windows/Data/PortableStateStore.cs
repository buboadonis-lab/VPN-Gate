using System.IO;
using System.Text.Json;
using VPNGate.Windows.Models;

namespace VPNGate.Windows.Data;

public sealed class PersistedWindowsState
{
    public List<VpnServer> Servers { get; set; } = new();
    public long FetchedAtEpochMs { get; set; }
    public string SourceUrl { get; set; } = "";
    public string? LastConnectedServerId { get; set; }
    public VpnProtocol? LastConnectedProtocol { get; set; }
    public List<ConnectionHistoryEntry> RecentHistory { get; set; } = new();
    public PublicIpInfo? PublicIpInfo { get; set; }
    public BaselineConnectionMetrics? BaselineMetrics { get; set; }
    public Dictionary<string, ServerBenchmarkResult> Benchmarks { get; set; } = new();
    public VpnCredentials Credentials { get; set; } = VpnCredentials.SiteDefault();
    public NetworkSettings NetworkSettings { get; set; } = new();
    public SortOption SortOption { get; set; } = SortOption.SESSIONS_AND_QUALITY;
}

public sealed class PortableStateStore
{
    private static readonly JsonSerializerOptions JsonOpts = new()
    {
        WriteIndented = true
    };

    private readonly string _stateFilePath;

    public PortableStateStore(string? customPath = null)
    {
        if (!string.IsNullOrWhiteSpace(customPath))
        {
            _stateFilePath = customPath;
            return;
        }

        // Portable-first: store state right next to VPNGate.exe if writable, else %LocalAppData%\VPNGate
        var exeDir = AppContext.BaseDirectory;
        var portablePath = Path.Combine(exeDir, "vpngate-state.json");
        if (CanWriteToDirectory(exeDir))
        {
            _stateFilePath = portablePath;
        }
        else
        {
            var appData = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "VPNGate");
            Directory.CreateDirectory(appData);
            _stateFilePath = Path.Combine(appData, "vpngate-state.json");
        }
    }

    public PersistedWindowsState Load()
    {
        try
        {
            if (!File.Exists(_stateFilePath)) return new PersistedWindowsState();
            var json = File.ReadAllText(_stateFilePath);
            return JsonSerializer.Deserialize<PersistedWindowsState>(json, JsonOpts) ?? new PersistedWindowsState();
        }
        catch
        {
            return new PersistedWindowsState();
        }
    }

    public void Save(PersistedWindowsState state)
    {
        try
        {
            var dir = Path.GetDirectoryName(_stateFilePath);
            if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
            var json = JsonSerializer.Serialize(state, JsonOpts);
            File.WriteAllText(_stateFilePath, json);
        }
        catch
        {
            // Ignore write error
        }
    }

    private static bool CanWriteToDirectory(string dir)
    {
        try
        {
            var testFile = Path.Combine(dir, $".write_test_{Guid.NewGuid():N}");
            File.WriteAllText(testFile, "");
            File.Delete(testFile);
            return true;
        }
        catch
        {
            return false;
        }
    }
}
