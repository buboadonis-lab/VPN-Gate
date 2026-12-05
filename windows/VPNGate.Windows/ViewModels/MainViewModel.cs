using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Runtime.CompilerServices;
using System.Windows;
using System.Windows.Media;
using VPNGate.Windows.Benchmark;
using VPNGate.Windows.Data;
using VPNGate.Windows.Models;
using VPNGate.Windows.Vpn;
using Brush = System.Windows.Media.Brush;
using Color = System.Windows.Media.Color;

namespace VPNGate.Windows.ViewModels;

public sealed class ProtocolChipVm
{
    public VpnProtocol Protocol { get; init; }
    public int Port { get; init; }
    public string Label => $"{Protocol.ShortLabel()} :{Port}";
    public bool IsSelected { get; init; }
}

public sealed class FilterChipVm
{
    public string Label { get; init; } = "";
    public bool IsSelected { get; init; }
}

public sealed class ServerCardVm
{
    public int Rank { get; init; }
    public VpnServer Server { get; init; } = new();
    public ServerBenchmarkResult Benchmark { get; init; } = null!;
    public bool IsActive { get; init; }
    public bool IsConnected { get; init; }
    public bool IsConnectingOrActive { get; init; }

    public string TitleLine => $"{Server.CountryLong} ({Server.CountryShort})";
    public string SubtitleLine => $"{Server.HostName} · {Server.Ip}:{Server.PrimaryPort}";
    public string SessionsText => $"{Server.NumVpnSessions} sessions";
    public string LineSpeedText => FormatUtils.FormatMbps(Server.SpeedMbps);
    public string GatePingText => Server.PingMs is int p ? $"{p} ms" : "--";
    public string QualityText => $"{(int)Server.SessionsAndQualityScore}/100";
    public string UptimeText => $"Uptime {FormatUtils.FormatUptime(Server.UptimeMs)} · {Server.LogType}";
    public string ConnectButtonText => $"Connect {Server.SelectedProtocol.ShortLabel()}";

    public bool HideCardConnect => IsActive && (IsConnected || IsConnectingOrActive);
    public Visibility ConnectButtonVisibility => HideCardConnect ? Visibility.Collapsed : Visibility.Visible;
    public Visibility ActiveBadgeVisibility => HideCardConnect ? Visibility.Visible : Visibility.Collapsed;
    public string ActiveBadgeText => IsConnected ? "Connected · Manage above" : "Connecting · Manage above";
    public Brush ActiveBadgeBg => ThemePalette.StatusBadgeBg(IsConnected ? ThemePalette.SuccessColor : ThemePalette.WarningColor);
    public Brush ActiveBadgeFg => IsConnected ? ThemePalette.SuccessBrush : ThemePalette.WarningBrush;

    public string? CustomBadge => Server.IsManual ? "Manual" : Server.IsEdited ? "Edited" : null;
    public Visibility CustomBadgeVisibility => CustomBadge is null ? Visibility.Collapsed : Visibility.Visible;
    public Brush CustomBadgeBg => ThemePalette.StatusBadgeBg(ThemePalette.WarningColor);

    public string? ScoreBadge => Benchmark.Status == BenchmarkStatus.UNTESTED
        ? null
        : Benchmark.Reachable ? $"{(int)Benchmark.BenchmarkScore}/100" : "Unreachable";
    public Visibility ScoreBadgeVisibility => ScoreBadge is null ? Visibility.Collapsed : Visibility.Visible;

    public Brush ScoreBadgeBg => Benchmark.Status switch
    {
        BenchmarkStatus.PASS => ThemePalette.StatusBadgeBg(Benchmark.BenchmarkScore >= 75 ? ThemePalette.SuccessColor : ThemePalette.PrimaryColor),
        BenchmarkStatus.SLOW => ThemePalette.StatusBadgeBg(ThemePalette.WarningColor),
        BenchmarkStatus.UNREACHABLE => ThemePalette.StatusBadgeBg(ThemePalette.DangerColor),
        _ => ThemePalette.StatusBadgeBg(ThemePalette.PrimaryColor)
    };

    public Brush ScoreBadgeFg => Benchmark.Status switch
    {
        BenchmarkStatus.PASS => Benchmark.BenchmarkScore >= 75 ? ThemePalette.SuccessBrush : ThemePalette.PrimaryBrush,
        BenchmarkStatus.SLOW => ThemePalette.WarningBrush,
        BenchmarkStatus.UNREACHABLE => ThemePalette.DangerBrush,
        _ => ThemePalette.PrimaryBrush
    };

    public string BenchmarkSummary => Benchmark.Status == BenchmarkStatus.UNTESTED
        ? ""
        : Benchmark.Reachable && Benchmark.MeasuredPingMs is int mp
            ? $"Tested: {mp} ms (+{Benchmark.LatencyOverheadMs ?? 0}ms vs yours) · Est. {FormatUtils.FormatMbps(Benchmark.EstimatedSpeedMbps)} ({Benchmark.SpeedRetentionPercent}%)"
            : $"Probe timeout on {Benchmark.ProbeEndpoint}";
    public Visibility BenchmarkSummaryVisibility =>
        Benchmark.Status == BenchmarkStatus.UNTESTED ? Visibility.Collapsed : Visibility.Visible;

    public List<ProtocolChipVm> ProtocolChips => Server.EffectiveProtocols
        .Select(ep => new ProtocolChipVm
        {
            Protocol = ep.Protocol,
            Port = ep.Port,
            IsSelected = ep.Protocol == Server.SelectedProtocol
        })
        .ToList();
}

public sealed class RecentEntryVm
{
    public ConnectionHistoryEntry Entry { get; init; } = null!;
    public bool HideConnect { get; init; }
    public Visibility ConnectVisibility => HideConnect ? Visibility.Collapsed : Visibility.Visible;
    public string Title => $"{Entry.Server.HostName} · {Entry.ConnectedProtocol.ShortLabel()}";
    public string Subtitle
    {
        get
        {
            var s = Entry.Server.Ip;
            if (!string.IsNullOrWhiteSpace(Entry.PublicIpAtConnect))
                s += $" · Exit {Entry.PublicIpAtConnect}";
            if (!string.IsNullOrWhiteSpace(Entry.GeoSummary))
                s += $" ({Entry.GeoSummary})";
            return s;
        }
    }
}

public sealed class MainViewModel : INotifyPropertyChanged, IDisposable
{
    private readonly VpnGateApiClient _apiClient = new();
    private readonly NetworkQualityBenchmark _benchmark = new();
    private readonly PortableStateStore _store = new();
    private readonly WindowsVpnManager _vpnManager;
    private readonly WindowsTrayNotificationService _tray;

    private List<VpnServer> _allServers = new();
    private Dictionary<string, ServerBenchmarkResult> _benchmarks = new();
    private List<ConnectionHistoryEntry> _recentHistory = new();
    private BaselineConnectionMetrics? _baseline;
    private TunnelBenchmarkComparison? _tunnelComparison;
    private VpnCredentials _credentials = VpnCredentials.SiteDefault();
    private NetworkSettings _networkSettings = new();
    private PublicIpInfo? _publicIpInfo;
    private VpnConnectionSnapshot _vpnState = new();
    private SortOption _sortOption = SortOption.SESSIONS_AND_QUALITY;
    private string _protocolFilter = "All";
    private string _selectedCountry = "All Countries";
    private string _searchQuery = "";
    private bool _reachableOnly;
    private bool _recentExpanded;
    private bool _isBusy;
    private bool _isTestingTunnel;
    private string _statusMessage = "Tap \"Update List\" to download servers, or + to add manually.";
    private string? _errorBanner;
    private string _sourceUrl = "";
    private long _fetchedAtMs;
    private string? _lastConnectedServerId;
    private VpnProtocol? _lastConnectedProtocol;

    public ObservableCollection<ServerCardVm> DisplayedServers { get; } = new();
    public ObservableCollection<RecentEntryVm> RecentItems { get; } = new();
    public ObservableCollection<string> CountryChoices { get; } = new() { "All Countries" };
    public ObservableCollection<FilterChipVm> ProtocolChipsBar { get; } = new();

    private static readonly string[] ProtocolFilterNames =
    {
        "All", "OpenVPN TCP", "OpenVPN UDP", "MS-SSTP", "SSL-VPN", "L2TP/IPsec", "IKEv2", "Manual"
    };

    public List<SortOption> SortChoices { get; } = Enum.GetValues<SortOption>().ToList();

    public event PropertyChangedEventHandler? PropertyChanged;

    public MainViewModel(WindowsTrayNotificationService tray)
    {
        _tray = tray;
        _vpnManager = new WindowsVpnManager(_apiClient);
        _vpnManager.StateChanged += OnVpnStateChanged;
        _tray.DisconnectRequested += () => _ = DisconnectAsync();
        LoadSavedState();
    }

    public NetworkSettings NetworkSettings => _networkSettings;
    public VpnCredentials Credentials => _credentials;
    public BaselineConnectionMetrics? BaselineMetrics => _baseline;
    public VpnConnectionSnapshot VpnState => _vpnState;

    public bool IsBusy
    {
        get => _isBusy;
        private set { _isBusy = value; OnPropertyChanged(); OnPropertyChanged(nameof(BusyBannerVisibility)); }
    }

    public string StatusMessage
    {
        get => _statusMessage;
        private set { _statusMessage = value; OnPropertyChanged(); }
    }

    public string? ErrorBanner
    {
        get => _errorBanner;
        private set { _errorBanner = value; OnPropertyChanged(); OnPropertyChanged(nameof(BusyBannerVisibility)); }
    }

    public Visibility BusyBannerVisibility =>
        IsBusy || !string.IsNullOrWhiteSpace(ErrorBanner) ? Visibility.Visible : Visibility.Collapsed;

    public string SearchQuery
    {
        get => _searchQuery;
        set
        {
            _searchQuery = value;
            OnPropertyChanged();
            OnPropertyChanged(nameof(SearchPlaceholderVisibility));
            RefreshDisplayedServers();
        }
    }

    public Visibility SearchPlaceholderVisibility =>
        string.IsNullOrEmpty(_searchQuery) ? Visibility.Visible : Visibility.Collapsed;

    public string SelectedCountry
    {
        get => _selectedCountry;
        set { _selectedCountry = value; OnPropertyChanged(); RefreshDisplayedServers(); }
    }

    public string ProtocolFilter
    {
        get => _protocolFilter;
        set
        {
            _protocolFilter = value;
            VpnProtocol? targetProto = value switch
            {
                "OpenVPN TCP" => VpnProtocol.TCP,
                "OpenVPN UDP" => VpnProtocol.UDP,
                "MS-SSTP" => VpnProtocol.MS_SSTP,
                "SSL-VPN" => VpnProtocol.SSL_VPN,
                "L2TP/IPsec" => VpnProtocol.L2TP_IPSEC,
                "IKEv2" => VpnProtocol.IKEV2_IPSEC,
                _ => null
            };
            if (targetProto is not null)
            {
                _allServers = _allServers.Select(s =>
                    s.EffectiveProtocols.Any(e => e.Protocol == targetProto.Value)
                        ? s with { SelectedProtocol = targetProto.Value }
                        : s).ToList();
            }
            OnPropertyChanged();
            RebuildProtocolChipsBar();
            RefreshDisplayedServers();
        }
    }

    public bool ReachableOnly
    {
        get => _reachableOnly;
        set { _reachableOnly = value; OnPropertyChanged(); RefreshDisplayedServers(); }
    }

    public bool RecentExpanded
    {
        get => _recentExpanded;
        set
        {
            _recentExpanded = value;
            OnPropertyChanged();
            OnPropertyChanged(nameof(RecentListVisibility));
            OnPropertyChanged(nameof(RecentChevronText));
        }
    }

    public Visibility RecentListVisibility => _recentExpanded ? Visibility.Visible : Visibility.Collapsed;
    public string RecentChevronText => _recentExpanded ? "▴" : "▾";
    public string RecentHeaderText => $"Recent Connected ({_recentHistory.Count}/5)";

    public SortOption SelectedSort
    {
        get => _sortOption;
        set { _sortOption = value; OnPropertyChanged(); SaveAll(); RefreshDisplayedServers(); }
    }

    public string BaselineButtonSubtitle =>
        _baseline is null ? "Measure ping & speed" : $"Baseline {FormatUtils.FormatMbps(_baseline.DownloadMbps)}";

    public string HeroTitle
    {
        get
        {
            var srv = _vpnState.ActiveServer ?? LastConnectedServer;
            return srv is null ? "Not Connected" : $"{srv.CountryLong} · {srv.HostName}";
        }
    }

    public string HeroSubtitle
    {
        get
        {
            var srv = _vpnState.ActiveServer ?? LastConnectedServer;
            var proto = _vpnState.ActiveProtocol ?? _lastConnectedProtocol ?? srv?.SelectedProtocol;
            var prefix = srv is not null && proto is not null ? $"{proto.Value.ShortLabel()} · " : "";
            return $"{prefix}{_vpnState.ErrorMessage ?? _vpnState.StatusDetail}";
        }
    }

    public string HeroStatusBadge => _vpnState.Status.ToString();

    public Brush HeroStatusFg => _vpnState.Status switch
    {
        VpnStatus.CONNECTED => ThemePalette.SuccessBrush,
        VpnStatus.CONNECTING or VpnStatus.RECONNECTING or VpnStatus.DISCONNECTING => ThemePalette.WarningBrush,
        VpnStatus.ERROR => ThemePalette.DangerBrush,
        _ => ThemePalette.MutedBrush
    };

    public Brush HeroStatusBg => _vpnState.Status switch
    {
        VpnStatus.CONNECTED => ThemePalette.StatusBadgeBg(ThemePalette.SuccessColor),
        VpnStatus.CONNECTING or VpnStatus.RECONNECTING or VpnStatus.DISCONNECTING => ThemePalette.StatusBadgeBg(ThemePalette.WarningColor),
        VpnStatus.ERROR => ThemePalette.StatusBadgeBg(ThemePalette.DangerColor),
        _ => ThemePalette.StatusBadgeBg(ThemePalette.MutedColor)
    };

    public Brush HeroSubtitleFg => _vpnState.Status == VpnStatus.ERROR
        ? ThemePalette.DangerBrush
        : ThemePalette.MutedBrush;

    public bool IsConnectedOrActive => _vpnState.Status is VpnStatus.CONNECTED or VpnStatus.CONNECTING or VpnStatus.RECONNECTING or VpnStatus.DISCONNECTING;
    public Visibility ActiveControlsVisibility => IsConnectedOrActive ? Visibility.Visible : Visibility.Collapsed;
    public Visibility ConnectLastVisibility => !IsConnectedOrActive && LastConnectedServer is not null ? Visibility.Visible : Visibility.Collapsed;
    public Visibility TestTunnelVisibility => _vpnState.Status == VpnStatus.CONNECTED ? Visibility.Visible : Visibility.Collapsed;
    public Visibility RecentSectionVisibility => _recentHistory.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
    public Visibility EmptyStateVisibility => DisplayedServers.Count == 0 ? Visibility.Visible : Visibility.Collapsed;

    public string DisconnectButtonText => _vpnState.Status switch
    {
        VpnStatus.CONNECTING => "Cancel",
        VpnStatus.RECONNECTING => "Stop Retry",
        _ => "Disconnect"
    };

    public string ConnectLastButtonText
    {
        get
        {
            var srv = LastConnectedServer;
            var proto = _lastConnectedProtocol ?? srv?.SelectedProtocol ?? VpnProtocol.MS_SSTP;
            return srv is null ? "Connect" : $"Connect {srv.HostName} ({proto.ShortLabel()})";
        }
    }

    public string DownloadSpeedText => FormatUtils.FormatBytesPerSec(_vpnState.EffectiveTraffic.DownloadSpeedBps);
    public string UploadSpeedText => FormatUtils.FormatBytesPerSec(_vpnState.EffectiveTraffic.UploadSpeedBps);
    public string TotalTrafficText =>
        $"{FormatUtils.FormatBytes(_vpnState.EffectiveTraffic.DownloadBytes)} / {FormatUtils.FormatBytes(_vpnState.EffectiveTraffic.UploadBytes)}";

    public string TunnelComparisonText => _tunnelComparison is null
        ? ""
        : $"Tunnel: {_tunnelComparison.TunnelLatencyMs} ms · {FormatUtils.FormatMbps(_tunnelComparison.TunnelDownloadMbps)} ({_tunnelComparison.RetentionPercent}% of baseline)";

    public Visibility TunnelComparisonVisibility =>
        _tunnelComparison is null ? Visibility.Collapsed : Visibility.Visible;

    public string PublicIpLine
    {
        get
        {
            if (_publicIpInfo is null) return "Public IP & exit location checked automatically on connect";
            if (_publicIpInfo.IsLoading) return "Checking public IP & location...";
            if (!string.IsNullOrWhiteSpace(_publicIpInfo.ErrorMessage)) return _publicIpInfo.ErrorMessage!;
            if (_publicIpInfo.HasData)
                return $"{_publicIpInfo.IpAddress} · {_publicIpInfo.LocationSummary} {(!string.IsNullOrWhiteSpace(_publicIpInfo.Isp) ? $"({_publicIpInfo.Isp})" : "")}";
            return "Public IP & exit location checked automatically on connect";
        }
    }

    public Brush PublicIpFg => _vpnState.Status == VpnStatus.CONNECTED
        ? ThemePalette.SuccessBrush
        : ThemePalette.PrimaryBrush;

    public void RefreshThemeBrushes()
    {
        NotifyHeroProperties();
        RefreshDisplayedServers();
    }

    public string ServerCountSummary =>
        $"{DisplayedServers.Count} of {_allServers.Count} servers · {StatusMessage}";

    private VpnServer? LastConnectedServer =>
        _allServers.FirstOrDefault(s => s.Id == _lastConnectedServerId) ?? _recentHistory.FirstOrDefault()?.Server;

    private void LoadSavedState()
    {
        var saved = _store.Load();
        _networkSettings = saved.NetworkSettings;
        _credentials = saved.Credentials;
        _baseline = saved.BaselineMetrics;
        _benchmarks = saved.Benchmarks;
        _recentHistory = saved.RecentHistory.Take(ConnectionHistoryEntry.MaxHistoryItems).ToList();
        _publicIpInfo = saved.PublicIpInfo;
        _sortOption = saved.SortOption;
        _lastConnectedServerId = saved.LastConnectedServerId;
        _lastConnectedProtocol = saved.LastConnectedProtocol;
        _sourceUrl = saved.SourceUrl;
        _fetchedAtMs = saved.FetchedAtEpochMs;
        _allServers = ServerSorter.SortInitial(saved.Servers)
            .Select(s => ApplyPreferredProtocol(s, _networkSettings.DefaultProtocol))
            .ToList();

        if (_allServers.Count > 0)
            StatusMessage = $"Saved {_allServers.Count} configurations";

        RebuildProtocolChipsBar();
        RebuildCountries();
        RebuildRecent();
        RefreshDisplayedServers();
        NotifyHeroProperties();
    }

    private void RebuildProtocolChipsBar()
    {
        ProtocolChipsBar.Clear();
        foreach (var name in ProtocolFilterNames)
        {
            ProtocolChipsBar.Add(new FilterChipVm
            {
                Label = name,
                IsSelected = name == _protocolFilter
            });
        }
    }

    public async Task FetchServersManuallyAsync()
    {
        IsBusy = true;
        ErrorBanner = null;
        _tunnelComparison = null;
        StatusMessage = "Downloading VPN Gate directory & multi-protocol configs...";

        try
        {
            var res = await _apiClient.FetchServersAndDefaultsAsync(_networkSettings.DefaultProtocol);
            var custom = _allServers.Where(s => s.IsManual || s.IsEdited).ToList();
            var customIds = custom.Select(s => s.Id).ToHashSet();
            var merged = custom.Concat(res.Servers.Where(s => !customIds.Contains(s.Id))).ToList();
            _allServers = ServerSorter.SortInitial(merged);
            _benchmarks = new Dictionary<string, ServerBenchmarkResult>();
            _sourceUrl = res.SourceUrl;
            _fetchedAtMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
            StatusMessage = $"Retrieved {_allServers.Count} servers ({res.HtmlEnhancedCount} multi-protocol nodes)";
            SaveAll();
            RebuildCountries();
            RefreshDisplayedServers();
        }
        catch (Exception ex)
        {
            ErrorBanner = ex.Message;
            StatusMessage = "Update List failed";
        }
        finally
        {
            IsBusy = false;
        }
    }

    public async Task RunBenchmarkAsync()
    {
        if (_allServers.Count == 0)
        {
            ErrorBanner = "Tap Update List or add a manual server first.";
            return;
        }

        IsBusy = true;
        ErrorBanner = null;
        StatusMessage = "Measuring baseline internet quality...";

        try
        {
            _baseline = await _benchmark.MeasureBaselineQualityAsync();
            OnPropertyChanged(nameof(BaselineButtonSubtitle));

            var targets = _allServers.Take(30).ToList();
            var completed = 0;
            using var sem = new SemaphoreSlim(6);
            var tasks = targets.Select(async server =>
            {
                await sem.WaitAsync();
                try
                {
                    var result = await _benchmark.BenchmarkServerAsync(server, _baseline);
                    lock (_benchmarks)
                    {
                        _benchmarks[server.Id] = result;
                        completed++;
                    }
                    System.Windows.Application.Current?.Dispatcher.Invoke(() =>
                    {
                        StatusMessage = $"Tested {completed}/{targets.Count} servers...";
                    });
                }
                finally
                {
                    sem.Release();
                }
            });

            await Task.WhenAll(tasks);
            _sortOption = SortOption.BENCHMARK_SCORE;
            OnPropertyChanged(nameof(SelectedSort));
            var reachable = _benchmarks.Values.Count(b => b.Reachable);
            StatusMessage = $"Ready · {reachable}/{targets.Count} tested servers reachable";
            SaveAll();
            RefreshDisplayedServers();
        }
        catch (Exception ex)
        {
            ErrorBanner = ex.Message;
        }
        finally
        {
            IsBusy = false;
        }
    }

    public async Task BenchmarkSingleAsync(VpnServer server)
    {
        _baseline ??= await _benchmark.MeasureBaselineQualityAsync();
        OnPropertyChanged(nameof(BaselineButtonSubtitle));
        var res = await _benchmark.BenchmarkServerAsync(server, _baseline);
        _benchmarks[server.Id] = res;
        SaveAll();
        RefreshDisplayedServers();
    }

    public async Task ConnectAsync(VpnServer server, VpnProtocol? protocol = null)
    {
        var proto = protocol ?? server.SelectedProtocol;
        _tunnelComparison = null;
        OnPropertyChanged(nameof(TunnelComparisonVisibility));
        await _vpnManager.ConnectAsync(server, _credentials, _networkSettings, proto);
    }

    public Task ConnectLastAsync()
    {
        var srv = LastConnectedServer;
        if (srv is null) return Task.CompletedTask;
        return ConnectAsync(srv, _lastConnectedProtocol ?? srv.SelectedProtocol);
    }

    public Task DisconnectAsync() => _vpnManager.DisconnectAsync();

    public async Task RefreshPublicIpAsync()
    {
        _publicIpInfo = (_publicIpInfo ?? new PublicIpInfo()) with { IsLoading = true, ErrorMessage = null };
        OnPropertyChanged(nameof(PublicIpLine));
        try
        {
            _publicIpInfo = await PublicIpLookupClient.FetchPublicIpAndGeoAsync();
            if (_recentHistory.Count > 0 && _vpnState.Status == VpnStatus.CONNECTED)
            {
                _recentHistory[0] = _recentHistory[0] with
                {
                    PublicIpAtConnect = _publicIpInfo.IpAddress,
                    GeoSummary = _publicIpInfo.LocationSummary
                };
                RebuildRecent();
            }
            SaveAll();
        }
        catch (Exception ex)
        {
            _publicIpInfo = (_publicIpInfo ?? new PublicIpInfo()) with { IsLoading = false, ErrorMessage = ex.Message };
        }
        OnPropertyChanged(nameof(PublicIpLine));
        _tray.Update(_vpnState, _publicIpInfo);
    }

    public async Task TestActiveTunnelAsync()
    {
        if (_isTestingTunnel || _vpnState.ActiveServer is null) return;
        _isTestingTunnel = true;
        try
        {
            _baseline ??= await _benchmark.MeasureBaselineQualityAsync();
            _tunnelComparison = await _benchmark.MeasureTunnelComparisonAsync(_vpnState.ActiveServer.HostName, _baseline);
            OnPropertyChanged(nameof(TunnelComparisonText));
            OnPropertyChanged(nameof(TunnelComparisonVisibility));
        }
        finally
        {
            _isTestingTunnel = false;
        }
    }

    public void SelectServerProtocol(VpnServer server, VpnProtocol protocol)
    {
        _allServers = _allServers.Select(s => s.Id == server.Id ? s with { SelectedProtocol = protocol } : s).ToList();
        SaveAll();
        RefreshDisplayedServers();
    }

    public void SaveServerConfig(VpnServer server, bool isNew)
    {
        var list = isNew
            ? new[] { server }.Concat(_allServers.Where(s => s.Id != server.Id)).ToList()
            : _allServers.Select(s => s.Id == server.Id ? server : s).ToList();
        _allServers = ServerSorter.SortInitial(list);
        _recentHistory = _recentHistory.Select(e => e.Server.Id == server.Id ? e with { Server = server } : e).ToList();
        SaveAll();
        RebuildCountries();
        RebuildRecent();
        RefreshDisplayedServers();
    }

    public void DeleteServer(string serverId)
    {
        _allServers = _allServers.Where(s => s.Id != serverId).ToList();
        SaveAll();
        RebuildCountries();
        RefreshDisplayedServers();
    }

    public void UpdateSettings(VpnCredentials creds, NetworkSettings settings)
    {
        _credentials = creds;
        _networkSettings = settings;
        _allServers = _allServers.Select(s => ApplyPreferredProtocol(s, settings.DefaultProtocol)).ToList();
        SaveAll();
        RefreshDisplayedServers();
    }

    private void OnVpnStateChanged(VpnConnectionSnapshot snapshot)
    {
        System.Windows.Application.Current?.Dispatcher.Invoke(() =>
        {
            var prev = _vpnState.Status;
            _vpnState = snapshot;

            if (snapshot.Status == VpnStatus.CONNECTED && prev != VpnStatus.CONNECTED && snapshot.ActiveServer is not null)
            {
                var proto = snapshot.ActiveProtocol ?? snapshot.ActiveServer.SelectedProtocol;
                _lastConnectedServerId = snapshot.ActiveServer.Id;
                _lastConnectedProtocol = proto;
                var entry = new ConnectionHistoryEntry(
                    snapshot.ActiveServer with { SelectedProtocol = proto },
                    proto,
                    DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
                _recentHistory = new[] { entry }
                    .Concat(_recentHistory.Where(e => !(e.Server.Id == entry.Server.Id && e.ConnectedProtocol == proto)))
                    .Take(ConnectionHistoryEntry.MaxHistoryItems)
                    .ToList();
                SaveAll();
                _ = RefreshPublicIpAsync();
            }

            _tray.Update(snapshot, _publicIpInfo);
            NotifyHeroProperties();
            RebuildRecent();
            RefreshDisplayedServers();
        });
    }

    private void NotifyHeroProperties()
    {
        OnPropertyChanged(nameof(HeroTitle));
        OnPropertyChanged(nameof(HeroSubtitle));
        OnPropertyChanged(nameof(HeroStatusBadge));
        OnPropertyChanged(nameof(HeroStatusBg));
        OnPropertyChanged(nameof(HeroStatusFg));
        OnPropertyChanged(nameof(HeroSubtitleFg));
        OnPropertyChanged(nameof(PublicIpFg));
        OnPropertyChanged(nameof(IsConnectedOrActive));
        OnPropertyChanged(nameof(ActiveControlsVisibility));
        OnPropertyChanged(nameof(ConnectLastVisibility));
        OnPropertyChanged(nameof(TestTunnelVisibility));
        OnPropertyChanged(nameof(DisconnectButtonText));
        OnPropertyChanged(nameof(ConnectLastButtonText));
        OnPropertyChanged(nameof(DownloadSpeedText));
        OnPropertyChanged(nameof(UploadSpeedText));
        OnPropertyChanged(nameof(TotalTrafficText));
    }

    private void RefreshDisplayedServers()
    {
        var q = _searchQuery.Trim();
        var paired = _allServers.Select(s => new BenchmarkedVpnServer(
            s,
            _benchmarks.TryGetValue(s.Id, out var b) ? b : ServerBenchmarkResult.Untested(s)));

        var filtered = paired.Where(item =>
        {
            var s = item.Server;
            var protos = s.EffectiveProtocols.Select(e => e.Protocol).ToList();
            var matchProto = _protocolFilter switch
            {
                "OpenVPN TCP" => protos.Contains(VpnProtocol.TCP) || s.SelectedProtocol == VpnProtocol.TCP,
                "OpenVPN UDP" => protos.Contains(VpnProtocol.UDP) || s.SelectedProtocol == VpnProtocol.UDP,
                "MS-SSTP" => protos.Contains(VpnProtocol.MS_SSTP) || s.SelectedProtocol == VpnProtocol.MS_SSTP,
                "SSL-VPN" => protos.Contains(VpnProtocol.SSL_VPN) || s.SelectedProtocol == VpnProtocol.SSL_VPN,
                "L2TP/IPsec" => protos.Contains(VpnProtocol.L2TP_IPSEC) || s.L2tpSupported || s.SelectedProtocol == VpnProtocol.L2TP_IPSEC,
                "IKEv2" => protos.Contains(VpnProtocol.IKEV2_IPSEC) || s.SelectedProtocol == VpnProtocol.IKEV2_IPSEC,
                "Manual" => s.IsManual || s.IsEdited,
                _ => true
            };
            var matchReach = !_reachableOnly || item.Benchmark.Reachable;
            var matchCountry = _selectedCountry == "All Countries" ||
                               s.CountryLong.Equals(_selectedCountry, StringComparison.OrdinalIgnoreCase);
            var matchQuery = string.IsNullOrEmpty(q) ||
                             s.CountryLong.Contains(q, StringComparison.OrdinalIgnoreCase) ||
                             s.CountryShort.Contains(q, StringComparison.OrdinalIgnoreCase) ||
                             s.HostName.Contains(q, StringComparison.OrdinalIgnoreCase) ||
                             s.Ip.Contains(q, StringComparison.OrdinalIgnoreCase) ||
                             s.Operator.Contains(q, StringComparison.OrdinalIgnoreCase);
            return matchProto && matchReach && matchCountry && matchQuery;
        });

        var sorted = ServerSorter.SortBenchmarked(filtered, _sortOption);
        var activeId = _vpnState.ActiveServer?.Id;
        var isInProgressOrConnected = IsConnectedOrActive;

        DisplayedServers.Clear();
        for (var i = 0; i < sorted.Count; i++)
        {
            var item = sorted[i];
            DisplayedServers.Add(new ServerCardVm
            {
                Rank = i + 1,
                Server = item.Server,
                Benchmark = item.Benchmark,
                IsActive = activeId == item.Server.Id,
                IsConnected = _vpnState.Status == VpnStatus.CONNECTED,
                IsConnectingOrActive = isInProgressOrConnected
            });
        }
        OnPropertyChanged(nameof(ServerCountSummary));
        OnPropertyChanged(nameof(EmptyStateVisibility));
    }

    private void RebuildCountries()
    {
        var countries = _allServers.Select(s => s.CountryLong).Distinct().OrderBy(c => c).ToList();
        CountryChoices.Clear();
        CountryChoices.Add("All Countries");
        foreach (var c in countries) CountryChoices.Add(c);
        if (!CountryChoices.Contains(_selectedCountry)) SelectedCountry = "All Countries";
    }

    private void RebuildRecent()
    {
        var activeId = _vpnState.ActiveServer?.Id;
        var busyOrConnected = IsConnectedOrActive;
        RecentItems.Clear();
        foreach (var entry in _recentHistory)
        {
            RecentItems.Add(new RecentEntryVm
            {
                Entry = entry,
                HideConnect = activeId == entry.Server.Id && busyOrConnected
            });
        }
        OnPropertyChanged(nameof(RecentSectionVisibility));
        OnPropertyChanged(nameof(RecentHeaderText));
    }

    private static VpnServer ApplyPreferredProtocol(VpnServer server, VpnProtocol? preferred)
    {
        if (preferred is null || preferred == VpnProtocol.UNKNOWN) return server;
        return server.EffectiveProtocols.Any(e => e.Protocol == preferred)
            ? server with { SelectedProtocol = preferred.Value }
            : server;
    }

    private void SaveAll()
    {
        _store.Save(new PersistedWindowsState
        {
            Servers = _allServers,
            FetchedAtEpochMs = _fetchedAtMs,
            SourceUrl = _sourceUrl,
            LastConnectedServerId = _lastConnectedServerId,
            LastConnectedProtocol = _lastConnectedProtocol,
            RecentHistory = _recentHistory,
            PublicIpInfo = _publicIpInfo,
            BaselineMetrics = _baseline,
            Benchmarks = _benchmarks,
            Credentials = _credentials,
            NetworkSettings = _networkSettings,
            SortOption = _sortOption
        });
    }

    private void OnPropertyChanged([CallerMemberName] string? name = null) =>
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(name));

    public void Dispose() => _vpnManager.Dispose();
}
