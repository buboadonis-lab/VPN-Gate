using System.Windows;
using System.Windows.Input;
using System.Windows.Media;
using VPNGate.Windows.Dialogs;
using VPNGate.Windows.Models;
using VPNGate.Windows.ViewModels;
using Button = System.Windows.Controls.Button;
using FrameworkElement = System.Windows.FrameworkElement;

namespace VPNGate.Windows;

public partial class MainWindow : Window
{
    private readonly MainViewModel _vm;

    public MainWindow(MainViewModel vm)
    {
        InitializeComponent();
        _vm = vm;
        DataContext = _vm;
        SourceInitialized += (_, _) => ClampToWorkArea();
        Loaded += (_, _) => ClampToWorkArea();
    }

    public void ClampToWorkArea()
    {
        var work = SystemParameters.WorkArea;
        if (work.Width <= 0 || work.Height <= 0) return;

        var maxW = Math.Max(MinWidth, work.Width - 24);
        var maxH = Math.Max(MinHeight, work.Height - 24);

        if (Width > maxW) Width = maxW;
        if (Height > maxH) Height = maxH;

        Left = work.Left + Math.Max(0, (work.Width - Width) / 2);
        Top = work.Top + Math.Max(0, (work.Height - Height) / 2);
    }

    private void ToggleTheme_Click(object sender, RoutedEventArgs e)
    {
        ThemePalette.Apply(!ThemePalette.IsDark);
        _vm.RefreshThemeBrushes();
    }

    private async void UpdateList_Click(object sender, RoutedEventArgs e) =>
        await _vm.FetchServersManuallyAsync();

    private async void TestSpeeds_Click(object sender, RoutedEventArgs e) =>
        await _vm.RunBenchmarkAsync();

    private async void TestTunnel_Click(object sender, RoutedEventArgs e) =>
        await _vm.TestActiveTunnelAsync();

    private async void Disconnect_Click(object sender, RoutedEventArgs e) =>
        await _vm.DisconnectAsync();

    private async void ConnectLast_Click(object sender, RoutedEventArgs e) =>
        await _vm.ConnectLastAsync();

    private async void RefreshIp_Click(object sender, RoutedEventArgs e) =>
        await _vm.RefreshPublicIpAsync();

    private void ToggleRecent_Click(object sender, MouseButtonEventArgs e) =>
        _vm.RecentExpanded = !_vm.RecentExpanded;

    private void ProtocolFilterChip_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button { Tag: string filterName })
            _vm.ProtocolFilter = filterName;
    }

    private async void ConnectRecent_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button { Tag: ConnectionHistoryEntry entry })
            await _vm.ConnectAsync(entry.Server, entry.ConnectedProtocol);
    }

    private async void ConnectServer_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button { Tag: VpnServer server })
            await _vm.ConnectAsync(server, server.SelectedProtocol);
    }

    private void EditServer_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button { Tag: VpnServer server })
            OpenConfigEditor(server);
    }

    private void AddConfig_Click(object sender, RoutedEventArgs e) =>
        OpenConfigEditor(null);

    private void Settings_Click(object sender, RoutedEventArgs e)
    {
        var dlg = new SettingsWindow(_vm.Credentials, _vm.NetworkSettings, _vm.BaselineMetrics, async () =>
        {
            await _vm.RunBenchmarkAsync();
        })
        {
            Owner = this
        };
        if (dlg.ShowDialog() == true)
        {
            _vm.UpdateSettings(dlg.ResultCredentials, dlg.ResultSettings);
        }
    }

    private void ProtocolChip_Click(object sender, RoutedEventArgs e)
    {
        if (sender is not Button { Tag: ProtocolChipVm chip } btn) return;
        DependencyObject? current = btn;
        while (current is not null)
        {
            if (current is FrameworkElement { DataContext: ServerCardVm card })
            {
                _vm.SelectServerProtocol(card.Server, chip.Protocol);
                break;
            }
            current = VisualTreeHelper.GetParent(current);
        }
    }

    private void ServerCard_Click(object sender, MouseButtonEventArgs e)
    {
        if (e.OriginalSource is DependencyObject dep && IsInsideButton(dep)) return;
        if (sender is FrameworkElement { Tag: ServerCardVm card })
        {
            var isDetailActive = card.HideCardConnect;
            var dlg = new ServerDetailWindow(
                card.Server,
                card.Benchmark,
                _vm.BaselineMetrics,
                _vm.Credentials,
                isActiveOrConnecting: isDetailActive,
                onSelectProtocol: proto => _vm.SelectServerProtocol(card.Server, proto),
                onEdit: () => OpenConfigEditor(card.Server),
                onDelete: card.Server.IsManual ? () => _vm.DeleteServer(card.Server.Id) : null,
                onTestServer: () => _ = _vm.BenchmarkSingleAsync(card.Server),
                onConnect: () => _ = _vm.ConnectAsync(card.Server, card.Server.SelectedProtocol))
            {
                Owner = this
            };
            dlg.ShowDialog();
        }
    }

    private void OpenConfigEditor(VpnServer? existing)
    {
        var dlg = new ConfigEditorWindow(existing, _vm.NetworkSettings.DefaultProtocol)
        {
            Owner = this
        };
        if (dlg.ShowDialog() == true && dlg.ResultServer is not null)
        {
            _vm.SaveServerConfig(dlg.ResultServer, dlg.IsNew);
        }
    }

    private static bool IsInsideButton(DependencyObject obj)
    {
        DependencyObject? cur = obj;
        while (cur is not null)
        {
            if (cur is Button) return true;
            cur = VisualTreeHelper.GetParent(cur);
        }
        return false;
    }
}
