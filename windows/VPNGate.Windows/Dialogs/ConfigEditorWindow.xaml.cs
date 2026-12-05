using System.IO;
using System.Windows;
using System.Windows.Controls;
using VPNGate.Windows.Benchmark;
using VPNGate.Windows.Data;
using VPNGate.Windows.Models;
using OpenFileDialog = Microsoft.Win32.OpenFileDialog;

namespace VPNGate.Windows.Dialogs;

public partial class ConfigEditorWindow : Window
{
    private readonly VpnServer? _existing;
    private readonly VpnProtocol[] _protocols =
    {
        VpnProtocol.MS_SSTP,
        VpnProtocol.TCP,
        VpnProtocol.UDP,
        VpnProtocol.SSL_VPN,
        VpnProtocol.L2TP_IPSEC,
        VpnProtocol.IKEV2_IPSEC
    };

    public VpnServer? ResultServer { get; private set; }
    public bool IsNew => _existing is null;

    public ConfigEditorWindow(VpnServer? existing, VpnProtocol? defaultProtocol)
    {
        InitializeComponent();
        SourceInitialized += (_, _) => ClampToWorkArea();
        _existing = existing;

        HeaderTitle.Text = existing is null ? "Add VPN Configuration" : "Edit Configuration";
        ProtocolBox.ItemsSource = _protocols;

        var initialProto = existing?.SelectedProtocol is { } p && p != VpnProtocol.UNKNOWN
            ? p
            : defaultProtocol is { } dp && dp != VpnProtocol.UNKNOWN ? dp : VpnProtocol.MS_SSTP;
        ProtocolBox.SelectedItem = initialProto;

        HostBox.Text = existing?.HostName ?? "";
        IpBox.Text = existing?.Ip ?? "";
        PortBox.Text = (existing?.PrimaryPort ?? initialProto.DefaultPort()).ToString();
        CountryBox.Text = existing?.CountryLong ?? "Custom";
        UsernameBox.Text = existing?.CustomUsername ?? "vpn";
        PasswordBox.Text = existing?.CustomPassword ?? "vpn";
        PskBox.Text = existing?.IpsecPsk ?? "vpn";
        DnsBox.Text = existing?.CustomDnsOverride ?? "";
        SniBox.Text = existing?.CustomSniOverride ?? "";
        RawOvpnBox.Text = existing?.OvpnConfig.RawConfig ?? "";
    }

    private void ProtocolBox_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (IsNew && ProtocolBox.SelectedItem is VpnProtocol p)
        {
            PortBox.Text = p.DefaultPort().ToString();
        }
    }

    private void ImportOvpn_Click(object sender, RoutedEventArgs e)
    {
        var dlg = new OpenFileDialog { Filter = "OpenVPN Config (*.ovpn)|*.ovpn|All files (*.*)|*.*" };
        if (dlg.ShowDialog() == true)
        {
            var text = File.ReadAllText(dlg.FileName);
            RawOvpnBox.Text = text;
            var parsed = OvpnConfigDecoder.ParseOvpnText(text, IpBox.Text);
            if (parsed is not null)
            {
                if (string.IsNullOrWhiteSpace(HostBox.Text)) HostBox.Text = parsed.RemoteHost;
                if (string.IsNullOrWhiteSpace(IpBox.Text)) IpBox.Text = parsed.RemoteHost;
                PortBox.Text = parsed.RemotePort.ToString();
                if (parsed.Protocol.IsOpenVpn()) ProtocolBox.SelectedItem = parsed.Protocol;
            }
        }
    }

    private void Save_Click(object sender, RoutedEventArgs e)
    {
        var host = string.IsNullOrWhiteSpace(HostBox.Text) ? IpBox.Text.Trim() : HostBox.Text.Trim();
        var ip = string.IsNullOrWhiteSpace(IpBox.Text) ? host : IpBox.Text.Trim();
        if (string.IsNullOrWhiteSpace(ip))
        {
            ErrorText.Text = "Enter a Server IP or Hostname.";
            return;
        }

        var proto = ProtocolBox.SelectedItem is VpnProtocol sel ? sel : VpnProtocol.MS_SSTP;
        var port = int.TryParse(PortBox.Text, out var parsedPort) && parsedPort is >= 1 and <= 65535
            ? parsedPort
            : proto.DefaultPort();

        OvpnConfigInfo ovpn;
        if (proto.IsOpenVpn() && !string.IsNullOrWhiteSpace(RawOvpnBox.Text))
        {
            ovpn = OvpnConfigDecoder.ParseOvpnText(RawOvpnBox.Text, ip) ?? OvpnConfigDecoder.BuildManualOvpnConfig(ip, port, proto);
            ovpn = ovpn with { Protocol = proto, RemoteHost = ip, RemotePort = port };
        }
        else if (proto.IsOpenVpn())
        {
            ovpn = OvpnConfigDecoder.BuildManualOvpnConfig(ip, port, proto);
        }
        else
        {
            ovpn = _existing?.OvpnConfig ?? new OvpnConfigInfo(RawOvpnBox.Text, proto, ip, port);
        }

        var existingEps = _existing?.SupportedProtocols.Where(ep => ep.Protocol != proto).ToList() ?? new List<ProtocolEndpoint>();
        var updatedEps = new List<ProtocolEndpoint> { new(proto, port, host) };
        updatedEps.AddRange(existingEps);

        var baseServer = _existing ?? new VpnServer
        {
            HostName = host,
            Ip = ip,
            Score = 1_000_000,
            SpeedBps = 100_000_000,
            CountryLong = string.IsNullOrWhiteSpace(CountryBox.Text) ? "Custom" : CountryBox.Text.Trim(),
            CountryShort = "UN",
            LogType = "Custom",
            Operator = "Manual",
            OvpnConfig = ovpn,
            StableId = $"manual|{Guid.NewGuid():N}"
        };

        var saved = baseServer with
        {
            HostName = host,
            Ip = ip,
            CountryLong = string.IsNullOrWhiteSpace(CountryBox.Text) ? baseServer.CountryLong : CountryBox.Text.Trim(),
            OvpnConfig = ovpn,
            SupportedProtocols = updatedEps,
            SelectedProtocol = proto,
            SstpHostname = proto is VpnProtocol.MS_SSTP or VpnProtocol.SSL_VPN ? host : baseServer.SstpHostname,
            SstpPort = proto == VpnProtocol.MS_SSTP ? port : baseServer.SstpPort,
            SslVpnPort = proto == VpnProtocol.SSL_VPN ? port : baseServer.SslVpnPort,
            L2tpSupported = proto == VpnProtocol.L2TP_IPSEC || baseServer.L2tpSupported,
            IsManual = baseServer.IsManual || IsNew,
            IsEdited = !IsNew,
            CustomUsername = string.IsNullOrWhiteSpace(UsernameBox.Text) ? null : UsernameBox.Text.Trim(),
            CustomPassword = string.IsNullOrWhiteSpace(PasswordBox.Text) ? null : PasswordBox.Text.Trim(),
            IpsecPsk = string.IsNullOrWhiteSpace(PskBox.Text) ? null : PskBox.Text.Trim(),
            CustomDnsOverride = string.IsNullOrWhiteSpace(DnsBox.Text) ? null : DnsBox.Text.Trim(),
            CustomSniOverride = string.IsNullOrWhiteSpace(SniBox.Text) ? null : SniBox.Text.Trim()
        };

        ResultServer = saved with
        {
            LineQualityScore = ServerSorter.ComputeLineQualityScore(saved),
            SessionsAndQualityScore = ServerSorter.ComputeSessionsAndQualityScore(saved)
        };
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
