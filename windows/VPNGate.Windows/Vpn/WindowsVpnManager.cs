using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Net.NetworkInformation;
using System.Reflection;
using System.Security.Principal;
using System.Text;
using VPNGate.Windows.Data;
using VPNGate.Windows.Models;

namespace VPNGate.Windows.Vpn;

public sealed class WindowsVpnManager : IDisposable
{
    private const string RasEntryName = "VPNGate-Tunnel";

    private readonly VpnGateApiClient _apiClient;
    private readonly string _workDir;
    private readonly string _pbkPath;
    private readonly string _ovpnLogPath;
    private readonly CancellationTokenSource _monitorCts = new();

    private Process? _openVpnProcess;
    private long _ovpnLogReadOffset;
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
        _ovpnLogPath = Path.Combine(_workDir, "openvpn.log");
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
            // SSL-VPN (SoftEther) is an OpenVPN-over-TLS tunnel, NOT Windows SSTP — dial it via the
            // OpenVPN TCP client. MS-SSTP / L2TP/IPsec / IKEv2 use the Windows RAS stack.
            if (protocol.IsOpenVpn() || protocol == VpnProtocol.SSL_VPN)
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
                "openvpn.exe was not found. Extract the full VPNGate-windows-portable.zip (which includes .\\openvpn\\openvpn.exe and wintun.dll) or install OpenVPN for Windows, or select MS-SSTP / SSL-VPN.");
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

        if (File.Exists(_ovpnLogPath))
        {
            try { File.Delete(_ovpnLogPath); } catch { }
        }
        _ovpnLogReadOffset = 0;

        CaptureAdapterBaseline();

        var ovpnDir = Path.GetDirectoryName(openVpnExe) ?? _workDir;
        var hasWintun = File.Exists(Path.Combine(ovpnDir, "wintun.dll"));
        var driverArg = hasWintun ? " --windows-driver wintun" : "";

        // OpenVPN on Windows needs elevation (Wintun / route table) unless already Administrator
        var isAdmin = IsProcessElevated();
        var psi = new ProcessStartInfo
        {
            FileName = openVpnExe,
            Arguments = $"--config \"{ovpnPath}\" --log \"{_ovpnLogPath}\"{driverArg}",
            WorkingDirectory = ovpnDir,
            UseShellExecute = !isAdmin,
            Verb = isAdmin ? "" : "runas",
            WindowStyle = ProcessWindowStyle.Hidden,
            CreateNoWindow = isAdmin
        };

        var proc = new Process { StartInfo = psi, EnableRaisingEvents = true };
        proc.Exited += (_, _) =>
        {
            _ = Task.Run(async () =>
            {
                await Task.Delay(250);
                if (!_manualDisconnectRequested && _snapshot.Status == VpnStatus.CONNECTED)
                {
                    UpdateSnapshot(_snapshot with
                    {
                        Status = VpnStatus.DISCONNECTED,
                        StatusDetail = "OpenVPN disconnected",
                        Traffic = new VpnTrafficStats()
                    });
                }
                else if (!_manualDisconnectRequested && _snapshot.Status == VpnStatus.CONNECTING)
                {
                    var logTail = ReadOpenVpnLogTail();
                    UpdateSnapshot(_snapshot with
                    {
                        Status = VpnStatus.ERROR,
                        StatusDetail = "OpenVPN exited before connecting",
                        ErrorMessage = FormatOpenVpnExitError(logTail, hasWintun),
                        Traffic = new VpnTrafficStats()
                    });
                }
            });
        };

        _openVpnProcess = proc;
        try
        {
            proc.Start();
        }
        catch (Win32Exception wex) when (wex.NativeErrorCode == 1223)
        {
            throw new InvalidOperationException(
                "UAC elevation was canceled. OpenVPN requires Administrator permission to create the Wintun/TUN adapter and configure routes.");
        }
    }

    private async Task ConnectWindowsRasAsync(
        VpnServer server,
        VpnProtocol protocol,
        string user,
        string pass,
        List<string> dnsList)
    {
        var ep = server.EndpointFor(protocol);
        string baseHost;
        int? customSstpPort = null;

        if (protocol == VpnProtocol.L2TP_IPSEC)
        {
            // L2TP/IPsec works directly against the IPv4 address (avoid blocked .opengw.net DNS)
            baseHost = !string.IsNullOrWhiteSpace(server.Ip)
                ? server.Ip.Split(':')[0].Trim()
                : ep.Hostname.Split(':')[0].Trim();
        }
        else if (protocol == VpnProtocol.SSL_VPN)
        {
            // SoftEther SSL-VPN port (e.g. 995/1698) is NOT Windows SSTP; dial SSTP host on standard 443
            var preferredHost = !string.IsNullOrWhiteSpace(server.SstpHostname)
                ? server.SstpHostname!
                : !string.IsNullOrWhiteSpace(server.HostName)
                    ? server.HostName
                    : (!string.IsNullOrWhiteSpace(ep.Hostname) ? ep.Hostname : server.Ip);
            baseHost = preferredHost.Split(':')[0].Trim();
        }
        else if (protocol == VpnProtocol.MS_SSTP)
        {
            // Windows SChannel validates TLS CN against *.opengw.net / SstpHostname
            var preferredHost = !string.IsNullOrWhiteSpace(server.SstpHostname)
                ? server.SstpHostname!
                : !string.IsNullOrWhiteSpace(ep.Hostname)
                    ? ep.Hostname
                    : (!string.IsNullOrWhiteSpace(server.HostName) ? server.HostName : server.Ip);
            baseHost = preferredHost.Split(':')[0].Trim();
            if (ep.Port > 0 && ep.Port != 443)
            {
                customSstpPort = ep.Port;
            }
        }
        else
        {
            var preferredHost = !string.IsNullOrWhiteSpace(ep.Hostname)
                ? ep.Hostname
                : (!string.IsNullOrWhiteSpace(server.Ip) ? server.Ip : server.HostName);
            baseHost = preferredHost.Split(':')[0].Trim();
        }

        // Attempt 1: standard Windows VpnConnection (with MSChapv2,Pap; or custom port .pbk when SSTP uses non-443 port)
        var (exitCode, output) = await DialRasAttemptAsync(
            host: customSstpPort is int p && p != 443 ? $"{baseHost}:{p}" : baseHost,
            protocol: protocol,
            user: user,
            pass: pass,
            pskRaw: server.IpsecPsk,
            dnsList: dnsList,
            authMethods: "MSChapv2,Pap",
            encryptionLevel: "Optional",
            preferPbkDirectly: customSstpPort is not null);

        // Attempt 2: If MS-SSTP or SSL-VPN hit Error 619 (port closed / auth mismatch), retry cleanly on port 443 with Pap + Required encryption
        if (exitCode != 0 &&
            protocol is VpnProtocol.MS_SSTP or VpnProtocol.SSL_VPN &&
            (exitCode == 619 || output.Contains("619", StringComparison.OrdinalIgnoreCase)))
        {
            UpdateSnapshot(_snapshot with
            {
                StatusDetail = $"Retrying {protocol.ShortLabel()} on port 443 with alternate PPP negotiation..."
            });
            (exitCode, output) = await DialRasAttemptAsync(
                host: baseHost,
                protocol: protocol,
                user: user,
                pass: pass,
                pskRaw: server.IpsecPsk,
                dnsList: dnsList,
                authMethods: "Pap,MSChapv2",
                encryptionLevel: "Required",
                preferPbkDirectly: false);
        }

        if (exitCode == 0)
        {
            UpdateSnapshot(_snapshot with
            {
                Status = VpnStatus.CONNECTED,
                StatusDetail = $"{protocol.FullLabel()} tunnel established",
                ErrorMessage = null
            });
            return;
        }

        var friendly = FormatRasDialError(exitCode, output, protocol);
        throw new InvalidOperationException(friendly);
    }

    private async Task<(int ExitCode, string Output)> DialRasAttemptAsync(
        string host,
        VpnProtocol protocol,
        string user,
        string pass,
        string? pskRaw,
        List<string> dnsList,
        string authMethods,
        string encryptionLevel,
        bool preferPbkDirectly)
    {
        var psk = string.IsNullOrWhiteSpace(pskRaw) ? "vpn" : pskRaw.Replace("'", "''");
        var escapedHost = host.Replace("'", "''");

        var useTempPbkFallback = preferPbkDirectly;
        if (!useTempPbkFallback)
        {
            var psScript = new StringBuilder();
            psScript.AppendLine("$ErrorActionPreference = 'Stop'");
            psScript.AppendLine($"Remove-VpnConnection -Name '{RasEntryName}' -Force -ErrorAction SilentlyContinue");
            psScript.AppendLine($"Remove-VpnConnection -Name '{RasEntryName}' -AllUserConnection -Force -ErrorAction SilentlyContinue");
            if (protocol == VpnProtocol.L2TP_IPSEC)
            {
                psScript.AppendLine(
                    $"Add-VpnConnection -Name '{RasEntryName}' -ServerAddress '{escapedHost}' -TunnelType L2tp -L2tpPsk '{psk}' -AuthenticationMethod {authMethods} -EncryptionLevel {encryptionLevel} -RememberCredential:$false -Force");
            }
            else if (protocol == VpnProtocol.IKEV2_IPSEC)
            {
                psScript.AppendLine(
                    $"Add-VpnConnection -Name '{RasEntryName}' -ServerAddress '{escapedHost}' -TunnelType Ikev2 -AuthenticationMethod EAP -EncryptionLevel Required -RememberCredential:$false -Force");
            }
            else
            {
                psScript.AppendLine(
                    $"Add-VpnConnection -Name '{RasEntryName}' -ServerAddress '{escapedHost}' -TunnelType Sstp -AuthenticationMethod {authMethods} -EncryptionLevel {encryptionLevel} -RememberCredential:$false -Force");
            }
            psScript.AppendLine($"$null = Get-VpnConnection -Name '{RasEntryName}'");

            var encodedCmd = Convert.ToBase64String(Encoding.Unicode.GetBytes(psScript.ToString()));
            var psRes = await RunProcessCaptureAsync("powershell.exe",
                $"-NoProfile -NonInteractive -ExecutionPolicy Bypass -EncodedCommand {encodedCmd}");
            useTempPbkFallback = psRes.ExitCode != 0;
        }

        if (useTempPbkFallback)
        {
            await WriteCleanPbkAsync(host, protocol, dnsList, encryptionLevel);
        }

        CaptureAdapterBaseline();
        var dialArgs = useTempPbkFallback
            ? $"\"{RasEntryName}\" \"{user}\" \"{pass}\" /PHONEBOOK:\"{_pbkPath}\""
            : $"\"{RasEntryName}\" \"{user}\" \"{pass}\"";

        var res = await RunProcessCaptureAsync("rasdial.exe", dialArgs);

        // If Windows still threw Error 623 (phone book entry missing), synthesize clean .pbk and dial with /PHONEBOOK
        if (res.ExitCode == 623 || res.Output.Contains("623", StringComparison.OrdinalIgnoreCase))
        {
            await WriteCleanPbkAsync(host, protocol, dnsList, encryptionLevel);
            res = await RunProcessCaptureAsync("rasdial.exe", $"\"{RasEntryName}\" \"{user}\" \"{pass}\" /PHONEBOOK:\"{_pbkPath}\"");
        }

        return res;
    }

    private async Task WriteCleanPbkAsync(string host, VpnProtocol protocol, List<string> dnsList, string encryptionLevel = "Optional")
    {
        var strategy = protocol switch
        {
            VpnProtocol.L2TP_IPSEC => 4,
            VpnProtocol.IKEV2_IPSEC => 7,
            _ => 5
        };
        var dataEnc = encryptionLevel.Equals("Required", StringComparison.OrdinalIgnoreCase) ? 256 : 8;
        var primaryDns = dnsList.ElementAtOrDefault(0) ?? "0.0.0.0";
        var secondaryDns = dnsList.ElementAtOrDefault(1) ?? "0.0.0.0";
        var pbkContent = $"""
            [{RasEntryName}]
            Encoding=1
            Type=2
            AutoLogon=0
            UseRasCredentials=1
            VpnStrategy={strategy}
            DataEncryption={dataEnc}
            RequiresPap=1
            RequiresChap=0
            RequiresMSChap2=1
            IpPrioritizeRemote=1
            IpDnsAddress={primaryDns}
            IpDns2Address={secondaryDns}
            IpNameAssign={(dnsList.Count > 0 ? 2 : 1)}
            MEDIA=rastapi
            DEVICE=vpn
            PhoneNumber={host}
            """;
        await File.WriteAllTextAsync(_pbkPath, pbkContent);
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
                await Task.Delay(800, ct);

                if (_snapshot.ActiveProtocol?.IsOpenVpn() == true &&
                    _snapshot.Status is VpnStatus.CONNECTING or VpnStatus.CONNECTED)
                {
                    PollOpenVpnLog();
                }

                if (_snapshot.Status == VpnStatus.CONNECTED)
                {
                    if (_snapshot.ActiveProtocol?.IsWindowsRas() == true)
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

    private void PollOpenVpnLog()
    {
        try
        {
            if (!File.Exists(_ovpnLogPath)) return;
            using var fs = new FileStream(_ovpnLogPath, FileMode.Open, FileAccess.Read, FileShare.ReadWrite);
            if (fs.Length <= _ovpnLogReadOffset) return;
            fs.Seek(_ovpnLogReadOffset, SeekOrigin.Begin);
            using var sr = new StreamReader(fs);
            var chunk = sr.ReadToEnd();
            _ovpnLogReadOffset = fs.Position;

            foreach (var line in chunk.Split('\n'))
            {
                if (line.Contains("Initialization Sequence Completed", StringComparison.OrdinalIgnoreCase))
                {
                    var proto = _snapshot.ActiveProtocol ?? VpnProtocol.TCP;
                    UpdateSnapshot(_snapshot with
                    {
                        Status = VpnStatus.CONNECTED,
                        StatusDetail = $"{proto.FullLabel()} tunnel established",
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
                else if (line.Contains("TLS Error", StringComparison.OrdinalIgnoreCase) ||
                         line.Contains("TLS key negotiation failed", StringComparison.OrdinalIgnoreCase))
                {
                    if (_snapshot.Status == VpnStatus.CONNECTING)
                    {
                        UpdateSnapshot(_snapshot with
                        {
                            StatusDetail = "TLS handshake timed out — retrying or select another node..."
                        });
                    }
                }
                else if (line.Contains("Connection refused", StringComparison.OrdinalIgnoreCase) ||
                         line.Contains("10061", StringComparison.OrdinalIgnoreCase))
                {
                    if (_snapshot.Status == VpnStatus.CONNECTING)
                    {
                        UpdateSnapshot(_snapshot with
                        {
                            StatusDetail = "Remote OpenVPN port refused connection — retrying..."
                        });
                    }
                }
                else if (_snapshot.Status == VpnStatus.CONNECTING &&
                         (line.Contains("TLS: Initial packet", StringComparison.OrdinalIgnoreCase) ||
                          line.Contains("PUSH: Received control message", StringComparison.OrdinalIgnoreCase) ||
                          line.Contains("Wintun", StringComparison.OrdinalIgnoreCase)))
                {
                    UpdateSnapshot(_snapshot with
                    {
                        StatusDetail = line.Trim().Length > 90 ? line.Trim()[..90] + "..." : line.Trim()
                    });
                }
            }
        }
        catch { }
    }

    private string ReadOpenVpnLogTail()
    {
        try
        {
            if (!File.Exists(_ovpnLogPath)) return "";
            using var fs = new FileStream(_ovpnLogPath, FileMode.Open, FileAccess.Read, FileShare.ReadWrite);
            using var sr = new StreamReader(fs);
            var lines = sr.ReadToEnd().Split('\n', StringSplitOptions.RemoveEmptyEntries);
            return string.Join(" | ", lines.TakeLast(5).Select(l => l.Trim()));
        }
        catch
        {
            return "";
        }
    }

    private static string FormatOpenVpnExitError(string logTail, bool hasWintun)
    {
        if (string.IsNullOrWhiteSpace(logTail))
        {
            return hasWintun
                ? "OpenVPN exited before creating the tunnel (ensure Administrator UAC prompt was accepted)."
                : "OpenVPN exited before connecting — wintun.dll / TAP-Windows6 adapter driver is missing.";
        }
        if (logTail.Contains("TAP-Windows", StringComparison.OrdinalIgnoreCase) ||
            logTail.Contains("Wintun", StringComparison.OrdinalIgnoreCase))
        {
            return $"OpenVPN virtual adapter error: {logTail}";
        }
        if (logTail.Contains("Connection refused", StringComparison.OrdinalIgnoreCase) ||
            logTail.Contains("10061", StringComparison.OrdinalIgnoreCase))
        {
            return "Remote OpenVPN server refused the network connection. Try another node or MS-SSTP.";
        }
        return logTail;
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

    private string? FindOpenVpnExecutable()
    {
        var local = Path.Combine(AppContext.BaseDirectory, "openvpn", "openvpn.exe");
        if (File.Exists(local)) return local;

        // Extract bundled OpenVPN + Wintun from standalone single-file exe if present
        var bundledDir = Path.Combine(_workDir, "openvpn");
        var bundledExe = Path.Combine(bundledDir, "openvpn.exe");
        if (File.Exists(bundledExe) && File.Exists(Path.Combine(bundledDir, "wintun.dll")))
        {
            return bundledExe;
        }
        try
        {
            using var stream = Assembly.GetExecutingAssembly()
                .GetManifestResourceStream("VPNGate.Windows.Assets.openvpn-bundle.zip");
            if (stream is not null)
            {
                Directory.CreateDirectory(bundledDir);
                using var archive = new ZipArchive(stream, ZipArchiveMode.Read);
                archive.ExtractToDirectory(bundledDir, overwriteFiles: true);
                if (File.Exists(bundledExe)) return bundledExe;
            }
        }
        catch { }

        var pf = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles), "OpenVPN", "bin", "openvpn.exe");
        if (File.Exists(pf)) return pf;
        var pf86 = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFilesX86), "OpenVPN", "bin", "openvpn.exe");
        if (File.Exists(pf86)) return pf86;

        var pathDirs = (Environment.GetEnvironmentVariable("PATH") ?? "").Split(Path.PathSeparator);
        return pathDirs.Select(d => Path.Combine(d.Trim(), "openvpn.exe")).FirstOrDefault(File.Exists);
    }

    private static bool IsProcessElevated()
    {
        try
        {
            using var id = WindowsIdentity.GetCurrent();
            return new WindowsPrincipal(id).IsInRole(WindowsBuiltInRole.Administrator);
        }
        catch
        {
            return false;
        }
    }

    private static string FormatRasDialError(int exitCode, string rawOutput, VpnProtocol protocol)
    {
        var clean = rawOutput.Replace("\r", " ").Replace("\n", " ").Trim();
        if (clean.Contains("0x800B0109", StringComparison.OrdinalIgnoreCase) ||
            clean.Contains("0x800B010F", StringComparison.OrdinalIgnoreCase) ||
            clean.Contains("certificate", StringComparison.OrdinalIgnoreCase))
        {
            return $"Windows rejected this {protocol.ShortLabel()} node's self-signed TLS certificate ({clean}). Try SSL-VPN, OpenVPN TCP/UDP, or another MS-SSTP node.";
        }
        if (clean.Contains("refused", StringComparison.OrdinalIgnoreCase) ||
            clean.Contains("1225", StringComparison.OrdinalIgnoreCase))
        {
            return $"The remote {protocol.ShortLabel()} server refused the connection ({clean}). Try OpenVPN TCP/UDP, SSL-VPN, or a different node.";
        }
        if (clean.Contains("789", StringComparison.OrdinalIgnoreCase))
        {
            return $"L2TP/IPsec negotiation failed ({clean}). Many routers block L2TP behind NAT — try OpenVPN TCP/UDP or MS-SSTP/SSL-VPN.";
        }
        if (clean.Contains("809", StringComparison.OrdinalIgnoreCase) || clean.Contains("800", StringComparison.OrdinalIgnoreCase))
        {
            return $"Remote {protocol.ShortLabel()} server unreachable or firewall-blocked ({clean}). Try OpenVPN TCP/UDP or another node.";
        }
        if (clean.Contains("691", StringComparison.OrdinalIgnoreCase))
        {
            return $"Authentication failed ({clean}). Check credentials in Settings (default: vpn / vpn).";
        }
        if (clean.Contains("619", StringComparison.OrdinalIgnoreCase) || exitCode == 619)
        {
            return protocol switch
            {
                VpnProtocol.L2TP_IPSEC =>
                    $"L2TP/IPsec closed by remote peer or NAT firewall (Error 619). Windows behind NAT often blocks L2TP — try OpenVPN TCP/UDP or MS-SSTP/SSL-VPN.",
                VpnProtocol.IKEV2_IPSEC =>
                    $"IKEv2/IPsec is not enabled on most VPN Gate relays (Error 619). Select OpenVPN TCP/UDP, MS-SSTP, or SSL-VPN.",
                _ =>
                    $"Remote {protocol.ShortLabel()} port closed during handshake (Error 619). This relay may be full or have {protocol.ShortLabel()} disabled — try OpenVPN TCP/UDP or another node."
            };
        }
        if (clean.Contains("623", StringComparison.OrdinalIgnoreCase))
        {
            return $"Windows phonebook entry error 623 ({clean}). Try restarting or switching to OpenVPN TCP/UDP.";
        }
        return string.IsNullOrWhiteSpace(clean)
            ? $"Windows VPN connection failed (exit code {exitCode})."
            : clean;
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
