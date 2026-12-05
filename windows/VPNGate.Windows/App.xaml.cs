using System.Windows;
using VPNGate.Windows.ViewModels;
using VPNGate.Windows.Vpn;

namespace VPNGate.Windows;

public partial class App : System.Windows.Application
{
    private WindowsTrayNotificationService? _tray;
    private MainViewModel? _vm;

    protected override void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);
        ThemePalette.Apply(ThemePalette.DetectWindowsDarkMode());

        _tray = new WindowsTrayNotificationService();
        _vm = new MainViewModel(_tray);

        var window = new MainWindow(_vm);
        MainWindow = window;

        _tray.ShowWindowRequested += () => Dispatcher.Invoke(() =>
        {
            window.Show();
            window.WindowState = WindowState.Normal;
            window.ClampToWorkArea();
            window.Activate();
        });
        _tray.ExitRequested += () => Dispatcher.Invoke(() =>
        {
            _vm?.DisconnectAsync().GetAwaiter().GetResult();
            Shutdown();
        });

        window.Show();
    }

    protected override void OnExit(ExitEventArgs e)
    {
        _vm?.Dispose();
        _tray?.Dispose();
        base.OnExit(e);
    }
}
