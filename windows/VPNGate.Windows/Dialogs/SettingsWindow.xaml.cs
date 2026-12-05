using System.Windows;
using VPNGate.Windows.Models;
using VPNGate.Windows.Vpn;

namespace VPNGate.Windows.Dialogs;

public partial class SettingsWindow : Window
{
    private sealed record ProtocolChoice(VpnProtocol? Value, string Label)
    {
        public override string ToString() => Label;
    }

    private readonly Func<Task> _runBenchmark;
    private readonly List<ProtocolChoice> _choices = new()
    {
        new(null, "Auto (Server Best)"),
        new(VpnProtocol.MS_SSTP, "MS-SSTP (Native Windows)"),
        new(VpnProtocol.TCP, "OpenVPN TCP"),
        new(VpnProtocol.UDP, "OpenVPN UDP"),
        new(VpnProtocol.SSL_VPN, "SSL-VPN (TLS 443)"),
        new(VpnProtocol.L2TP_IPSEC, "L2TP / IPsec (Native Windows)"),
        new(VpnProtocol.IKEV2_IPSEC, "IKEv2 / IPsec (Native Windows)")
    };

    public VpnCredentials ResultCredentials { get; private set; }
    public NetworkSettings ResultSettings { get; private set; }

    public SettingsWindow(
        VpnCredentials creds,
        NetworkSettings settings,
        BaselineConnectionMetrics? baseline,
        Func<Task> runBenchmark)
    {
        InitializeComponent();
        SourceInitialized += (_, _) => ClampToWorkArea();
        ResultCredentials = creds;
        ResultSettings = settings;
        _runBenchmark = runBenchmark;

        DefaultProtocolBox.ItemsSource = _choices;
        DefaultProtocolBox.SelectedItem = _choices.FirstOrDefault(c => c.Value == settings.DefaultProtocol) ?? _choices[0];

        UsernameBox.Text = creds.Username;
        PasswordBox.Text = creds.Password;
        UseCustomDnsCheck.IsChecked = settings.UseCustomDns;
        PrimaryDnsBox.Text = settings.PrimaryDns;
        SecondaryDnsBox.Text = settings.SecondaryDns;
        UseSniCheck.IsChecked = settings.UseSniSpoofing;
        SniBox.Text = settings.SniHostname;
        PreferDirectIpCheck.IsChecked = settings.PreferDirectIp;

        BaselineInfoText.Text = baseline is null
            ? "Not tested yet. Tap Test Speeds to measure baseline ping, jitter, and download speed."
            : $"Ping: {baseline.LatencyMs} ms · Jitter: {baseline.JitterMs} ms · Download: {FormatUtils.FormatMbps(baseline.DownloadMbps)} · Grade: {baseline.QualityGrade} ({baseline.NetworkType})";
    }

    private async void RunBaseline_Click(object sender, RoutedEventArgs e)
    {
        BaselineInfoText.Text = "Running speed test & server benchmark...";
        await _runBenchmark();
        BaselineInfoText.Text = "Benchmark complete. Check main list for updated scores.";
    }

    private void Save_Click(object sender, RoutedEventArgs e)
    {
        var selectedChoice = DefaultProtocolBox.SelectedItem as ProtocolChoice;
        var user = string.IsNullOrWhiteSpace(UsernameBox.Text) ? "vpn" : UsernameBox.Text.Trim();
        var pass = string.IsNullOrWhiteSpace(PasswordBox.Text) ? "vpn" : PasswordBox.Text.Trim();

        ResultCredentials = new VpnCredentials(user, pass, user == "vpn" && pass == "vpn" ? "SITE_DEFAULT" : "USER_CUSTOM");
        ResultSettings = new NetworkSettings(
            UseCustomDns: UseCustomDnsCheck.IsChecked == true,
            PrimaryDns: string.IsNullOrWhiteSpace(PrimaryDnsBox.Text) ? "1.1.1.1" : PrimaryDnsBox.Text.Trim(),
            SecondaryDns: SecondaryDnsBox.Text.Trim(),
            UseSniSpoofing: UseSniCheck.IsChecked == true,
            SniHostname: SniBox.Text.Trim(),
            PreferDirectIp: PreferDirectIpCheck.IsChecked == true,
            DefaultProtocol: selectedChoice?.Value);

        DialogResult = true;
    }

    private void Cancel_Click(object sender, RoutedEventArgs e) => DialogResult = false;

    private void ClampToWorkArea()
    {
        var work = SystemParameters.WorkArea;
        if (work.Height > 0 && Height > work.Height - 24) Height = Math.Max(MinHeight, work.Height - 24);
        if (work.Width > 0 && Width > work.Width - 24) Width = Math.Max(MinWidth, work.Width - 24);
        if (Top < work.Top) Top = work.Top + 8;
        if (Left < work.Left) Left = work.Left + 8;
    }
}
