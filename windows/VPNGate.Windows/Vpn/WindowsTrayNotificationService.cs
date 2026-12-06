using System.Drawing;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Forms;
using System.Windows.Media;
using VPNGate.Windows.Models;
using Brushes = System.Windows.Media.Brushes;
using Color = System.Windows.Media.Color;
using FontFamily = System.Windows.Media.FontFamily;
using Orientation = System.Windows.Controls.Orientation;

namespace VPNGate.Windows.Vpn;

public sealed class WindowsTrayNotificationService : IDisposable
{
    private readonly NotifyIcon _trayIcon;
    private readonly ToolStripMenuItem _statusMenuItem;
    private readonly ToolStripMenuItem _disconnectMenuItem;
    private ConnectedToastWindow? _toastWindow;
    private VpnStatus _lastStatus = VpnStatus.DISCONNECTED;

    public event Action? DisconnectRequested;
    public event Action? ShowWindowRequested;
    public event Action? ExitRequested;

    public WindowsTrayNotificationService()
    {
        _statusMenuItem = new ToolStripMenuItem("VPN Disconnected") { Enabled = false };
        _disconnectMenuItem = new ToolStripMenuItem("Disconnect") { Visible = false };
        _disconnectMenuItem.Click += (_, _) => DisconnectRequested?.Invoke();

        var openItem = new ToolStripMenuItem("Open VPN Gate");
        openItem.Click += (_, _) => ShowWindowRequested?.Invoke();

        var exitItem = new ToolStripMenuItem("Exit");
        exitItem.Click += (_, _) => ExitRequested?.Invoke();

        var menu = new ContextMenuStrip();
        menu.Items.Add(_statusMenuItem);
        menu.Items.Add(_disconnectMenuItem);
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add(openItem);
        menu.Items.Add(exitItem);

        _trayIcon = new NotifyIcon
        {
            Icon = LoadAppOrShieldIcon(false),
            Text = "VPN Gate",
            Visible = true,
            ContextMenuStrip = menu
        };
        _trayIcon.DoubleClick += (_, _) => ShowWindowRequested?.Invoke();
    }

    public void Update(VpnConnectionSnapshot snapshot, PublicIpInfo? publicIpInfo)
    {
        var isConnected = snapshot.Status == VpnStatus.CONNECTED && snapshot.ActiveServer is not null;

        if (!isConnected)
        {
            if (_lastStatus == VpnStatus.CONNECTED)
            {
                _trayIcon.Icon = LoadAppOrShieldIcon(false);
            }
            _lastStatus = snapshot.Status;
            _trayIcon.Text = "VPN Gate (Disconnected)";
            _statusMenuItem.Text = "VPN Disconnected";
            _disconnectMenuItem.Visible = false;
            HideToast();
            return;
        }

        var server = snapshot.ActiveServer!;
        var detectedLocation = (!string.IsNullOrWhiteSpace(publicIpInfo?.Country)
                ? publicIpInfo!.Country
                : server.CountryLong)
            .Trim()
            .ToUpperInvariant();
        var actualIp = !string.IsNullOrWhiteSpace(publicIpInfo?.IpAddress)
            ? publicIpInfo!.IpAddress
            : (string.IsNullOrWhiteSpace(server.Ip) ? server.HostName : server.Ip);

        var traffic = snapshot.EffectiveTraffic;
        var rxData = FormatUtils.FormatBytes(traffic.DownloadBytes);
        var txData = FormatUtils.FormatBytes(traffic.UploadBytes);
        var rxSpeed = FormatUtils.FormatBytesPerSec(traffic.DownloadSpeedBps);
        var txSpeed = FormatUtils.FormatBytesPerSec(traffic.UploadSpeedBps);

        var title = $"VPN Connected - {detectedLocation}";
        var usageLine = $"↓ {rxData} ({rxSpeed})  ·  ↑ {txData} ({txSpeed})";
        var ipLine = $"IP: {actualIp}";

        if (_lastStatus != VpnStatus.CONNECTED)
        {
            _trayIcon.Icon = LoadAppOrShieldIcon(true);
            ShowOrUpdateToast(title, ipLine, usageLine);
        }
        else
        {
            UpdateToastContentIfVisible(title, ipLine, usageLine);
        }

        _lastStatus = VpnStatus.CONNECTED;
        var tooltip = $"{title}\n{ipLine} | ↓ {rxData} ↑ {txData}";
        _trayIcon.Text = tooltip.Length > 63 ? tooltip[..63] : tooltip;
        _statusMenuItem.Text = $"{title} ({actualIp})";
        _disconnectMenuItem.Visible = true;
    }

    private void ShowOrUpdateToast(string title, string ipLine, string usageLine)
    {
        System.Windows.Application.Current?.Dispatcher.Invoke(() =>
        {
            if (_toastWindow is null)
            {
                _toastWindow = new ConnectedToastWindow(() => DisconnectRequested?.Invoke());
                _toastWindow.Closed += (_, _) => _toastWindow = null;
            }
            _toastWindow.SetInfo(title, ipLine, usageLine);
            if (!_toastWindow.IsVisible)
            {
                _toastWindow.PositionBottomRight();
                _toastWindow.Show();
            }
        });
    }

    private void UpdateToastContentIfVisible(string title, string ipLine, string usageLine)
    {
        System.Windows.Application.Current?.Dispatcher.Invoke(() =>
        {
            if (_toastWindow is not null && _toastWindow.IsVisible)
            {
                _toastWindow.SetInfo(title, ipLine, usageLine);
            }
        });
    }

    private void HideToast()
    {
        System.Windows.Application.Current?.Dispatcher.Invoke(() =>
        {
            if (_toastWindow is not null)
            {
                _toastWindow.Close();
                _toastWindow = null;
            }
        });
    }

    private static Icon LoadAppOrShieldIcon(bool connected)
    {
        if (!connected)
        {
            try
            {
                var uri = new Uri("pack://application:,,,/Assets/app.ico");
                var streamInfo = System.Windows.Application.GetResourceStream(uri);
                if (streamInfo?.Stream is not null)
                {
                    using var ms = new MemoryStream();
                    streamInfo.Stream.CopyTo(ms);
                    ms.Position = 0;
                    return new Icon(ms, new System.Drawing.Size(32, 32));
                }
            }
            catch { }
        }

        using var bmp = new Bitmap(32, 32);
        using var g = Graphics.FromImage(bmp);
        g.Clear(System.Drawing.Color.Transparent);
        var color = connected
            ? System.Drawing.Color.FromArgb(46, 107, 94)    // M3 Mineral Sage
            : System.Drawing.Color.FromArgb(41, 82, 204);   // M3 Cobalt
        using var brush = new SolidBrush(color);
        var pts = new[]
        {
            new System.Drawing.Point(16, 2),
            new System.Drawing.Point(29, 7),
            new System.Drawing.Point(27, 20),
            new System.Drawing.Point(16, 30),
            new System.Drawing.Point(5, 20),
            new System.Drawing.Point(3, 7)
        };
        g.FillPolygon(brush, pts);
        return Icon.FromHandle(bmp.GetHicon());
    }

    public void Dispose()
    {
        HideToast();
        _trayIcon.Visible = false;
        _trayIcon.Dispose();
    }

    private sealed class ConnectedToastWindow : Window
    {
        private readonly TextBlock _titleBlock;
        private readonly TextBlock _ipBlock;
        private readonly TextBlock _usageBlock;

        public ConnectedToastWindow(Action onDisconnect)
        {
            Width = 340;
            SizeToContent = SizeToContent.Height;
            WindowStyle = WindowStyle.None;
            AllowsTransparency = true;
            Background = Brushes.Transparent;
            Topmost = true;
            ShowInTaskbar = false;
            ResizeMode = ResizeMode.NoResize;

            _titleBlock = new TextBlock
            {
                FontSize = 14,
                FontWeight = FontWeights.Bold,
                Foreground = ThemePalette.SuccessBrush,
                TextTrimming = TextTrimming.CharacterEllipsis
            };
            _ipBlock = new TextBlock
            {
                FontSize = 12,
                FontFamily = new FontFamily("Consolas"),
                Foreground = ThemePalette.TextBrush,
                Margin = new Thickness(0, 4, 0, 0)
            };
            _usageBlock = new TextBlock
            {
                FontSize = 12,
                Foreground = ThemePalette.MutedBrush,
                Margin = new Thickness(0, 2, 0, 0)
            };

            var disconnectBtn = new System.Windows.Controls.Button
            {
                Content = "Disconnect",
                Background = new SolidColorBrush(Color.FromRgb(0xBA, 0x1A, 0x1A)),
                Foreground = Brushes.White,
                BorderThickness = new Thickness(0),
                Padding = new Thickness(12, 6, 12, 6),
                FontWeight = FontWeights.SemiBold,
                Cursor = System.Windows.Input.Cursors.Hand
            };
            disconnectBtn.Click += (_, _) => onDisconnect();

            var hideBtn = new System.Windows.Controls.Button
            {
                Content = "Dismiss",
                Background = new SolidColorBrush(ThemePalette.SurfaceAltColor),
                Foreground = ThemePalette.TextBrush,
                BorderBrush = new SolidColorBrush(ThemePalette.BorderColor),
                BorderThickness = new Thickness(1),
                Padding = new Thickness(10, 6, 10, 6),
                Margin = new Thickness(8, 0, 0, 0),
                Cursor = System.Windows.Input.Cursors.Hand
            };
            hideBtn.Click += (_, _) => Hide();

            var btnRow = new StackPanel
            {
                Orientation = Orientation.Horizontal,
                Margin = new Thickness(0, 10, 0, 0)
            };
            btnRow.Children.Add(disconnectBtn);
            btnRow.Children.Add(hideBtn);

            var stack = new StackPanel();
            stack.Children.Add(_titleBlock);
            stack.Children.Add(_ipBlock);
            stack.Children.Add(_usageBlock);
            stack.Children.Add(btnRow);

            Content = new Border
            {
                Background = new SolidColorBrush(ThemePalette.SurfaceColor),
                BorderBrush = ThemePalette.SuccessBrush,
                BorderThickness = new Thickness(1.2),
                CornerRadius = new CornerRadius(12),
                Padding = new Thickness(14),
                Margin = new Thickness(8),
                Child = stack
            };
        }

        public void SetInfo(string title, string ipLine, string usageLine)
        {
            _titleBlock.Text = title;
            _ipBlock.Text = ipLine;
            _usageBlock.Text = usageLine;
        }

        public void PositionBottomRight()
        {
            var area = SystemParameters.WorkArea;
            Left = area.Right - Width - 8;
            Top = Math.Max(area.Top + 8, area.Bottom - 165);
        }
    }
}
