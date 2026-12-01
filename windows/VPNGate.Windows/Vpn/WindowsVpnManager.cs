using System.Diagnostics;
using System.IO;
using System.Net.NetworkInformation;
using VPNGate.Windows.Data;
using VPNGate.Windows.Models;

namespace VPNGate.Windows.Vpn;

public sealed class WindowsVpnManager : IDisposable
{
    private const string RasEntryName = "VPNGate-Tunnel";

    private readonly VpnGateApiClient _apiClient;
    private readonly string _workDir;
    private readonly string _pbkPath;
    private readonly CancellationTokenSource _monitorCts = new();

    private Process? _openVpnProcess;
    private VpnConnectionSnapshot _snapshot = new();
    private long _baselineRxBytes;
    private long _baselineTxBytes;
    private long _lastRxBytes;
    private long _lastTxBytes;
    private DateTime _lastTickUtc = DateTime.UtcNow;
    private string? _trackedAdapterId;
    private bool _manualDisconnectRequested;

    public event Action<VpnConnectionSnapshot>? StateChanged;

    public VpnConnectionSnapshot CurrentState => _snapshot;

    public WindowsVpnManager(VpnGateApiClient apiClient)
    {
        _apiClient = apiClient;
        _workDir = Path.Combine(Path.GetTempPath(), "VPNGate-Portable");
        Directory.CreateDirectory(_workDir);
        _pbkPath = Path.Combine(_workDir, "vpngate.pbk");
        _ = MonitorLoopAsync(_monitorCts.Token);
    }

    public async Task ConnectAsync(
        VpnServer server,
        VpnCredentials credentials,
        NetworkSettings settings,
        VpnProtocol protocol)
    {
        _manualDisconnectRequested = false;
        await DisconnectInternalAsync(markDisconnected: false);

        var user = (!string.IsNullOrWhiteSpace(server.CustomUsername) ? server.CustomUsername : credentials.Username)?.Trim();
        var pass = (!string.IsNullOrWhiteSpace(server.CustomPassword) ? server.CustomPassword : credentials.Password)?.Trim();
        user = string.IsNullOrEmpty(user) ? "vpn" : user;
        pass = string.IsNullOrEmpty(pass) ? "vpn" : pass;

        var dnsList = ResolveDns(server, settings);
        var sni = ResolveSni(server, settings);

        UpdateSnapshot(new VpnConnectionSnapshot(
            Status: VpnStatus.CONNECTING,
            ActiveServer: server,
            ActiveProtocol: protocol,
            StatusDetail: $"Connecting {server.CountryLong} via {protocol.FullLabel()}...",
            Traffic: new VpnTrafficStats()));

        try
        {
            if (protocol.IsOpenVpn())
            {
                await ConnectOpenVpnAsync(server, protocol, user, pass, settings.PreferDirectIp, dnsList, sni);
            }
            else
            {
                await ConnectWindowsRasAsync(server, protocol, user, pass, dnsList);
            }
        }
        catch (Exception ex)
        {
            UpdateSnapshot(_snapshot with
            {
                Status = VpnStatus.ERROR,
                StatusDetail = "Connection failed",
                ErrorMessage = ex.Message,
                Traffic = new VpnTrafficStats()
            });
        }
    }

    private async Task ConnectOpenVpnAsync(
        VpnServer server,
        VpnProtocol protocol,
        string user,
        string pass,
        bool preferDirectIp,
        List<string> dnsList,
        string? sni)
    {
        var openVpnExe = FindOpenVpnExecutable();
        if (openVpnExe is null)
        {
            throw new InvalidOperationException(
                "openvpn.exe was not found. Install OpenVPN (or place openvpn.exe in .\\openvpn\\), or select MS-SSTP / L2TP / IKEv2 which work natively on Windows.");
        }

        var ovpnInfo = server.OvpnConfig;
        if ((string.IsNullOrWhiteSpace(ovpnInfo.RawConfig) || ovpnInfo.Protocol != protocol) &&
            !string.IsNullOrWhiteSpace(server.OpenVpnDownloadPageUrl))
        {
            UpdateSnapshot(_snapshot with { StatusDetail = $"Fetching {protocol.ShortLabel()} profile..." });
            try
            {
                ovpnInfo = await _apiClient.FetchOvpnConfigOnDemandAsync(server, protocol, preferDirectIp);
            }
            catch { }
        }

        var ep = server.EndpointFor(protocol);
        if (string.IsNullOrWhiteSpace(ovpnInfo.RawConfig))
        {
            ovpnInfo = OvpnConfigDecoder.BuildManualOvpnConfig(
                string.IsNullOrWhiteSpace(ep.Hostname) ? server.Ip : ep.Hostname,
                ep.Port,
                protocol);
        }

        var authPath = Path.Combine(_workDir, "auth.txt");
        await File.WriteAllTextAsync(authPath, $"{user}\n{pass}\n");

        var prepared = OvpnConfigDecoder.PrepareConfigForConnection(
            ovpnInfo,
            string.IsNullOrWhiteSpace(server.Ip) ? ep.Hostname : server.Ip,
            preferDirectIp,
            dnsList,
            sni,
            authPath,
            protocol,
            ep.Port);

        var ovpnPath = Path.Combine(_workDir, "active.ovpn");
        await File.WriteAllTextAsync(ovpnPath, prepared);

        CaptureAdapterBaseline();

        var psi = new ProcessStartInfo
        {
            FileName = openVpnExe,
            Arguments = $"--config \"{ovpnPath}\"",
            UseShellExecute = false,
            CreateNoWindow = true,
            RedirectStandardOutput = true,
            RedirectStandardError = true
        };

        var proc = new Process { StartInfo = psi, EnableRaisingEvents = true };
        proc.OutputDataReceived += (_, e) =>
        {
            if (string.IsNullOrWhiteSpace(e.Data)) return;
            var line = e.Data;
            if (line.Contains("Initialization Sequence Completed", StringComparison.OrdinalIgnoreCase))
            {
                UpdateSnapshot(_snapshot with
                {
                    Status = VpnStatus.CONNECTED,
                    StatusDetail = $"{protocol.FullLabel()} tunnel established",
                    ErrorMessage = null
                });
            }
            else if (line.Contains("AUTH_FAILED", StringComparison.OrdinalIgnoreCase))
            {
                UpdateSnapshot(_snapshot with
                {
                    Status = VpnStatus.ERROR,
                    StatusDetail = "Auth Failed",
                    ErrorMessage = "Server rejected credentials (AUTH_FAILED)."
                });
            }
        };
        proc.Exited += (_, _) =>
        {
            if (!_manualDisconnectRequested && _snapshot.Status == VpnStatus.CONNECTED)
            {
                UpdateSnapshot(_snapshot with
                {
                    Status = VpnStatus.DISCONNECTED,
                    StatusDetail = "OpenVPN disconnected",
                    Traffic = new VpnTrafficStats()
                });
            }
        };

        _openVpnProcess = proc;
        proc.Start();
        proc.BeginOutputReadLine();
        proc.BeginErrorReadLine();
    }

    private async Task ConnectWindowsRasAsync(
        VpnServer server,
        VpnProtocol protocol,
        string user,
        string pass,
        List<string> dnsList)
    {
        var ep = server.EndpointFor(protocol);
        var host = string.IsNullOrWhiteSpace(ep.Hostname)
            ? (server.SstpHostname ?? (string.IsNullOrWhiteSpace(server.Ip) ? server.HostName : server.Ip))
            : ep.Hostname;

        var targetAddress = protocol is VpnProtocol.MS_SSTP or VpnProtocol.SSL_VPN && ep.Port != 443
            ? $"{host}:{ep.Port}"
            : host;

        // VpnStrategy: 5 = SSTP only, 4 = L2TP only, 7 = IKEv2 only
        var strategy = protocol switch
        {
            VpnProtocol.L2TP_IPSEC => 4,
            VpnProtocol.IKEV2_IPSEC => 7,
            _ => 5
        };

        var primaryDns = dnsList.ElementAtOrDefault(0) ?? "0.0.0.0";
        var secondaryDns = dnsList.ElementAtOrDefault(1) ?? "0.0.0.0";
        var customDnsFlag = dnsList.Count > 0 ? 1 : 0;

        var pbkContent = $"""
            [{RasEntryName}]
            Encoding=1
            Type=2
            AutoLogon=0
            UseRasCredentials=1
            DialParamsUID=1
            Guid=11223344556677889900AABBCCDDEEFF
            VpnStrategy={strategy}
            DataEncryption=256
            RequiresPap=1
            RequiresChap=1
            RequiresMSChap2=1
            IpPrioritizeRemote=1
            IpDnsAddress={primaryDns}
            IpDns2Address={secondaryDns}
            IpNameAssign={(customDnsFlag == 1 ? 2 : 1)}
            NetbiosFlags=0
            MEDIA=rastapi
            Port=VPN2-0
            Device=WAN Miniport (SSTP)
            DEVICE=vpn
            PhoneNumber={targetAddress}
            """;

        await File.WriteAllTextAsync(_pbkPath, pbkContent);

        if (protocol == VpnProtocol.L2TP_IPSEC)
        {
            var psk = string.IsNullOrWhiteSpace(server.IpsecPsk) ? "vpn" : server.IpsecPsk!;
            // Configure L2TP PSK cleanly if needed via PowerShell Add-VpnConnection fallback
            await RunProcessCaptureAsync("powershell.exe",
                $"-NoProfile -NonInteractive -Command \"try {{ Remove-VpnConnection -Name '{RasEntryName}' -Force -ErrorAction SilentlyContinue; Add-VpnConnection -Name '{RasEntryName}' -ServerAddress '{host}' -TunnelType L2tp -L2tpPsk '{psk}' -AuthenticationMethod Pap,Chap,MSChapv2 -RememberCredential:$false -Force }} catch {{}}\"");

            var l2tpRes = await RunProcessCaptureAsync("rasdial.exe", $"\"{RasEntryName}\" \"{user}\" \"{pass}\"");
            if (l2tpRes.ExitCode == 0)
            {
                CaptureAdapterBaseline();
                UpdateSnapshot(_snapshot with
                {
                    Status = VpnStatus.CONNECTED,
                    StatusDetail = $"{protocol.FullLabel()} tunnel established",
                    ErrorMessage = null
                });
                return;
            }
            throw new InvalidOperationException(string.IsNullOrWhiteSpace(l2tpRes.Output)
                ? "Windows L2TP/IPsec connection failed."
                : l2tpRes.Output.Trim());
        }

        CaptureAdapterBaseline();
        var res = await RunProcessCaptureAsync("rasdial.exe",
            $"\"{RasEntryName}\" \"{user}\" \"{pass}\" /PHONEBOOK:\"{_pbkPath}\"");

        if (res.ExitCode == 0)
        {
            UpdateSnapshot(_snapshot with
            {
                Status = VpnStatus.CONNECTED,
                StatusDetail = $"{protocol.FullLabel()} tunnel established",
                ErrorMessage = null
            });
        }
        else
        {
            var detail = string.IsNullOrWhiteSpace(res.Output) ? $"rasdial exited with code {res.ExitCode}" : res.Output.Trim();
            throw new InvalidOperationException(detail);
        }
    }

    public Task DisconnectAsync()
    {
        _manualDisconnectRequested = true;
        return DisconnectInternalAsync(markDisconnected: true);
    }

    private async Task DisconnectInternalAsync(bool markDisconnected)
    {
        try
        {
            if (_openVpnProcess is { HasExited: false })
            {
                _openVpnProcess.Kill(entireProcessTree: true);
                _openVpnProcess.Dispose();
                _openVpnProcess = null;
            }
        }
        catch { }

        await RunProcessCaptureAsync("rasdial.exe", $"\"{RasEntryName}\" /DISCONNECT");
        _trackedAdapterId = null;

        if (markDisconnected)
        {
            UpdateSnapshot(_snapshot with
            {
                Status = VpnStatus.DISCONNECTED,
                StatusDetail = "Disconnected",
                ErrorMessage = null,
                Traffic = new VpnTrafficStats()
            });
        }
    }

    private async Task MonitorLoopAsync(CancellationToken ct)
    {
        while (!ct.IsCancellationRequested)
        {
            try
            {
                await Task.Delay(1000, ct);

                // Reconcile RAS status & live tunnel RX/TX counters
                if (_snapshot.Status == VpnStatus.CONNECTED)
                {
                    var isRas = _snapshot.ActiveProtocol?.IsWindowsRas() == true;
                    if (isRas)
                    {
                        var rasCheck = await RunProcessCaptureAsync("rasdial.exe", "");
                        var stillUp = rasCheck.Output.Contains(RasEntryName, StringComparison.OrdinalIgnoreCase);
                        if (!stillUp)
                        {
                            UpdateSnapshot(_snapshot with
                            {
                                Status = VpnStatus.DISCONNECTED,
                                StatusDetail = "Disconnected",
                                Traffic = new VpnTrafficStats()
                            });
                            continue;
                        }
                    }

                    UpdateLiveTraffic();
                }
            }
            catch (OperationCanceledException)
            {
                break;
            }
            catch { }
        }
    }

    private void CaptureAdapterBaseline()
    {
        var nic = FindVpnInterface();
        if (nic is not null)
        {
            var stats = nic.GetIPStatistics();
            _trackedAdapterId = nic.Id;
            _baselineRxBytes = stats.BytesReceived;
            _baselineTxBytes = stats.BytesSent;
            _lastRxBytes = 0;
            _lastTxBytes = 0;
            _lastTickUtc = DateTime.UtcNow;
        }
        else
        {
            _trackedAdapterId = null;
            _baselineRxBytes = 0;
            _baselineTxBytes = 0;
            _lastRxBytes = 0;
            _lastTxBytes = 0;
        }
    }

    private void UpdateLiveTraffic()
    {
        var nic = FindVpnInterface();
        if (nic is null) return;

        var stats = nic.GetIPStatistics();
        if (_trackedAdapterId != nic.Id)
        {
            _trackedAdapterId = nic.Id;
            _baselineRxBytes = stats.BytesReceived;
            _baselineTxBytes = stats.BytesSent;
            _lastRxBytes = 0;
            _lastTxBytes = 0;
            _lastTickUtc = DateTime.UtcNow;
            return;
        }

        var rxTotal = Math.Max(0, stats.BytesReceived - _baselineRxBytes);
        var txTotal = Math.Max(0, stats.BytesSent - _baselineTxBytes);
        var now = DateTime.UtcNow;
        var dt = Math.Max(0.2, (now - _lastTickUtc).TotalSeconds);
        var rxSpeed = (long)Math.Max(0, (rxTotal - _lastRxBytes) / dt);
        var txSpeed = (long)Math.Max(0, (txTotal - _lastTxBytes) / dt);

        _lastRxBytes = rxTotal;
        _lastTxBytes = txTotal;
        _lastTickUtc = now;

        UpdateSnapshot(_snapshot with
        {
            Traffic = new VpnTrafficStats(rxTotal, txTotal, rxSpeed, txSpeed)
        });
    }

    private static NetworkInterface? FindVpnInterface()
    {
        return NetworkInterface.GetAllNetworkInterfaces()
            .FirstOrDefault(n => n.OperationalStatus == OperationalStatus.Up &&
                                 (n.Name.Contains(RasEntryName, StringComparison.OrdinalIgnoreCase) ||
                                  n.Description.Contains("TAP-Windows", StringComparison.OrdinalIgnoreCase) ||
                                  n.Description.Contains("Wintun", StringComparison.OrdinalIgnoreCase) ||
                                  n.Description.Contains("OpenVPN", StringComparison.OrdinalIgnoreCase) ||
                                  n.NetworkInterfaceType == NetworkInterfaceType.Ppp));
    }

    private static string? FindOpenVpnExecutable()
    {
        var local = Path.Combine(AppContext.BaseDirectory, "openvpn", "openvpn.exe");
        if (File.Exists(local)) return local;
        var pf = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles), "OpenVPN", "bin", "openvpn.exe");
        if (File.Exists(pf)) return pf;
        var pf86 = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFilesX86), "OpenVPN", "bin", "openvpn.exe");
        if (File.Exists(pf86)) return pf86;

        var pathDirs = (Environment.GetEnvironmentVariable("PATH") ?? "").Split(Path.PathSeparator);
        return pathDirs.Select(d => Path.Combine(d.Trim(), "openvpn.exe")).FirstOrDefault(File.Exists);
    }

    private static async Task<(int ExitCode, string Output)> RunProcessCaptureAsync(string exe, string args)
    {
        try
        {
            using var proc = new Process
            {
                StartInfo = new ProcessStartInfo
                {
                    FileName = exe,
                    Arguments = args,
                    UseShellExecute = false,
                    CreateNoWindow = true,
                    RedirectStandardOutput = true,
                    RedirectStandardError = true
                }
            };
            proc.Start();
            var stdout = await proc.StandardOutput.ReadToEndAsync();
            var stderr = await proc.StandardError.ReadToEndAsync();
            await proc.WaitForExitAsync();
            return (proc.ExitCode, $"{stdout}\n{stderr}".Trim());
        }
        catch (Exception ex)
        {
            return (-1, ex.Message);
        }
    }

    private static List<string> ResolveDns(VpnServer server, NetworkSettings settings)
    {
        if (!string.IsNullOrWhiteSpace(server.CustomDnsOverride))
        {
            var per = server.CustomDnsOverride.Split(',')
                .Select(d => d.Trim())
                .Where(d => !string.IsNullOrEmpty(d))
                .ToList();
            if (per.Count > 0) return per;
        }
        return settings.EffectiveDnsList;
    }

    private static string? ResolveSni(VpnServer server, NetworkSettings settings)
    {
        if (!string.IsNullOrWhiteSpace(server.CustomSniOverride))
            return server.CustomSniOverride.Trim();
        return settings.UseSniSpoofing && !string.IsNullOrWhiteSpace(settings.SniHostname)
            ? settings.SniHostname.Trim()
            : null;
    }

    private void UpdateSnapshot(VpnConnectionSnapshot next)
    {
        _snapshot = next;
        StateChanged?.Invoke(next);
    }

    public void Dispose()
    {
        _monitorCts.Cancel();
        try { _openVpnProcess?.Kill(true); } catch { }
        _openVpnProcess?.Dispose();
    }
}
