using System.Windows;
using System.Windows.Controls;
using VPNGate.Windows.Models;
using VPNGate.Windows.Vpn;

namespace VPNGate.Windows.Dialogs;

public partial class ServerDetailWindow : Window
{
    private readonly VpnServer _server;
    private readonly Action<VpnProtocol> _onSelectProtocol;
    private readonly Action _onEdit;
    private readonly Action? _onDelete;
    private readonly Action _onTestServer;
    private readonly Action _onConnect;
    private bool _initializing = true;

    public ServerDetailWindow(
        VpnServer server,
        ServerBenchmarkResult benchmark,
        BaselineConnectionMetrics? baseline,
        VpnCredentials credentials,
        bool isActiveOrConnecting,
        Action<VpnProtocol> onSelectProtocol,
        Action onEdit,
        Action? onDelete,
        Action onTestServer,
        Action onConnect)
    {
        InitializeComponent();
        SourceInitialized += (_, _) => ClampToWorkArea();
        _server = server;
        _onSelectProtocol = onSelectProtocol;
        _onEdit = onEdit;
        _onDelete = onDelete;
        _onTestServer = onTestServer;
        _onConnect = onConnect;

        if (isActiveOrConnecting) ConnectBtn.Visibility = Visibility.Collapsed;

        TitleText.Text = $"{server.CountryLong} ({server.CountryShort})";
        SubtitleText.Text = $"{server.HostName} · {server.Ip}:{server.PrimaryPort} ({server.SelectedProtocol.FullLabel()})";

        ProtocolCombo.ItemsSource = server.EffectiveProtocols.Select(e => e.Protocol).ToList();
        ProtocolCombo.SelectedItem = server.SelectedProtocol;
        _initializing = false;

        MetadataText.Text =
            $"Active Sessions: {server.NumVpnSessions}\n" +
            $"Reported Speed: {FormatUtils.FormatMbps(server.SpeedMbps)}\n" +
            $"Gate Ping: {(server.PingMs is int p ? $"{p} ms" : "--")}\n" +
            $"Line Quality Score: {(int)server.LineQualityScore}/100\n" +
            $"Uptime: {FormatUtils.FormatUptime(server.UptimeMs)}\n" +
            $"Logging Policy: {server.LogType}\n" +
            $"Operator: {server.Operator}\n" +
            $"Credentials: {server.CustomUsername ?? credentials.Username} / {server.CustomPassword ?? credentials.Password}";

        BenchmarkText.Text = benchmark.Reachable
            ? $"Baseline: {baseline?.LatencyMs ?? 0} ms · {(baseline is not null ? FormatUtils.FormatMbps(baseline.DownloadMbps) : "--")}\n" +
              $"Server Probe ({benchmark.ProbeEndpoint}): {benchmark.MeasuredPingMs} ms · Est. {FormatUtils.FormatMbps(benchmark.EstimatedSpeedMbps)} ({benchmark.SpeedRetentionPercent}% retention) · Score {(int)benchmark.BenchmarkScore}/100"
            : $"Benchmark status: {benchmark.RecommendationLabel} ({benchmark.ProbeEndpoint})";

        RawOvpnBox.Text = string.IsNullOrWhiteSpace(server.OvpnConfig.RawConfig)
            ? "(No embedded .ovpn profile — uses native protocol or fetches on demand)"
            : server.OvpnConfig.RawConfig;

        if (onDelete is not null) DeleteBtn.Visibility = Visibility.Visible;
    }

    private void ProtocolCombo_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (_initializing) return;
        if (ProtocolCombo.SelectedItem is VpnProtocol proto)
        {
            _onSelectProtocol(proto);
        }
    }

    private void Edit_Click(object sender, RoutedEventArgs e)
    {
        Close();
        _onEdit();
    }

    private void Delete_Click(object sender, RoutedEventArgs e)
    {
        _onDelete?.Invoke();
        Close();
    }

    private void Test_Click(object sender, RoutedEventArgs e) => _onTestServer();

    private void Connect_Click(object sender, RoutedEventArgs e)
    {
        Close();
        _onConnect();
    }

    private void ClampToWorkArea()
    {
        var work = SystemParameters.WorkArea;
        if (work.Height > 0 && Height > work.Height - 24) Height = Math.Max(MinHeight, work.Height - 24);
        if (work.Width > 0 && Width > work.Width - 24) Width = Math.Max(MinWidth, work.Width - 24);
        if (Top < work.Top) Top = work.Top + 8;
        if (Left < work.Left) Left = work.Left + 8;
    }
}
