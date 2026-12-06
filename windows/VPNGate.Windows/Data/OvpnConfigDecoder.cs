using System.Text;
using System.Text.RegularExpressions;
using VPNGate.Windows.Models;

namespace VPNGate.Windows.Data;

public static class OvpnConfigDecoder
{
    public static OvpnConfigInfo? DecodeBase64(string base64Text, string fallbackHost = "")
    {
        if (string.IsNullOrWhiteSpace(base64Text)) return null;
        try
        {
            var cleaned = new string(base64Text.Where(c => !char.IsWhiteSpace(c)).ToArray());
            var bytes = Convert.FromBase64String(cleaned);
            var raw = Encoding.UTF8.GetString(bytes).Trim();
            return ParseOvpnText(raw, fallbackHost);
        }
        catch
        {
            return null;
        }
    }

    public static OvpnConfigInfo? ParseOvpnText(string rawText, string fallbackHost = "")
    {
        if (string.IsNullOrWhiteSpace(rawText)) return null;
        var proto = VpnProtocol.TCP;
        var remoteHost = fallbackHost;
        var remotePort = 443;
        string? cipher = null;
        string? auth = null;
        var hasAuthUserPass = false;

        foreach (var rawLine in rawText.Split(new[] { "\r\n", "\n" }, StringSplitOptions.None))
        {
            var line = rawLine.Trim();
            if (string.IsNullOrEmpty(line) || line.StartsWith('#') || line.StartsWith(';')) continue;
            var tokens = Regex.Split(line, @"\s+");
            if (tokens.Length == 0) continue;

            switch (tokens[0].ToLowerInvariant())
            {
                case "proto" when tokens.Length >= 2:
                    proto = tokens[1].StartsWith("udp", StringComparison.OrdinalIgnoreCase)
                        ? VpnProtocol.UDP
                        : VpnProtocol.TCP;
                    break;
                case "remote" when tokens.Length >= 2:
                    remoteHost = tokens[1];
                    if (tokens.Length >= 3 && int.TryParse(tokens[2], out var p) && p is >= 1 and <= 65535)
                        remotePort = p;
                    if (tokens.Length >= 4)
                    {
                        proto = tokens[3].StartsWith("udp", StringComparison.OrdinalIgnoreCase)
                            ? VpnProtocol.UDP
                            : VpnProtocol.TCP;
                    }
                    break;
                case "cipher" when tokens.Length >= 2:
                    cipher = tokens[1];
                    break;
                case "data-ciphers" when tokens.Length >= 2:
                    cipher ??= tokens[1];
                    break;
                case "auth" when tokens.Length >= 2:
                    auth = tokens[1];
                    break;
                case "auth-user-pass":
                    hasAuthUserPass = true;
                    break;
            }
        }

        return new OvpnConfigInfo(
            RawConfig: rawText,
            Protocol: proto,
            RemoteHost: remoteHost,
            RemotePort: remotePort,
            Cipher: cipher,
            AuthAlgorithm: auth,
            HasAuthUserPassDirective: hasAuthUserPass);
    }

    public static OvpnConfigInfo BuildManualOvpnConfig(string host, int port, VpnProtocol protocol)
    {
        var protoKeyword = protocol == VpnProtocol.UDP ? "udp" : "tcp-client";
        var raw = $"""
            client
            dev tun
            proto {protoKeyword}
            remote {host} {port}
            resolv-retry infinite
            nobind
            persist-key
            persist-tun
            auth-user-pass
            cipher AES-128-CBC
            verb 3
            """;
        return new OvpnConfigInfo(raw, protocol, host, port, "AES-128-CBC", null, true);
    }

    public static string PrepareConfigForConnection(
        OvpnConfigInfo ovpnConfig,
        string serverIp,
        bool preferDirectIp,
        List<string> customDnsServers,
        string? sniHostname,
        string? authFilePath,
        VpnProtocol targetProtocol,
        int? targetPort)
    {
        var protoKeyword = targetProtocol == VpnProtocol.UDP ? "udp" : "tcp-client";
        var output = new List<string>();
        var sawProto = false;
        var sawAuthUserPass = false;
        var sawDataCiphers = false;
        var sawDataCiphersFallback = false;
        var sawTlsCipher = false;

        var normalizedAuthPath = string.IsNullOrWhiteSpace(authFilePath)
            ? null
            : authFilePath.Replace('\\', '/');

        foreach (var rawLine in ovpnConfig.RawConfig.Split(new[] { "\r\n", "\n" }, StringSplitOptions.None))
        {
            var trimmed = rawLine.Trim();
            if (trimmed.StartsWith("proto ", StringComparison.OrdinalIgnoreCase))
            {
                sawProto = true;
                output.Add($"proto {protoKeyword}");
            }
            else if (trimmed.StartsWith("remote ", StringComparison.OrdinalIgnoreCase))
            {
                var tokens = Regex.Split(trimmed, @"\s+");
                var host = preferDirectIp && !string.IsNullOrWhiteSpace(serverIp)
                    ? serverIp
                    : (tokens.Length >= 2 ? tokens[1] : serverIp);
                var port = targetPort ?? (tokens.Length >= 3 && int.TryParse(tokens[2], out var p) ? p : ovpnConfig.RemotePort);
                output.Add($"remote {host} {port}");
            }
            else if (trimmed.StartsWith("auth-user-pass", StringComparison.OrdinalIgnoreCase))
            {
                sawAuthUserPass = true;
                output.Add(!string.IsNullOrWhiteSpace(normalizedAuthPath)
                    ? $"auth-user-pass \"{normalizedAuthPath}\""
                    : "auth-user-pass");
            }
            else if (trimmed.Equals("auth-nocache", StringComparison.OrdinalIgnoreCase))
            {
                output.Add("#auth-nocache");
            }
            else if ((targetProtocol == VpnProtocol.TCP || targetProtocol == VpnProtocol.SSL_VPN) &&
                     trimmed.StartsWith("explicit-exit-notify", StringComparison.OrdinalIgnoreCase))
            {
                // SoftEther SSL-VPN (like OpenVPN over TLS) does not use explicit-exit-notify
                output.Add($"# {trimmed}");
            }
            else
            {
                if (trimmed.StartsWith("data-ciphers ", StringComparison.OrdinalIgnoreCase))
                    sawDataCiphers = true;
                else if (trimmed.StartsWith("data-ciphers-fallback ", StringComparison.OrdinalIgnoreCase))
                    sawDataCiphersFallback = true;
                else if (trimmed.StartsWith("tls-cipher ", StringComparison.OrdinalIgnoreCase))
                    sawTlsCipher = true;
                output.Add(rawLine);
            }
        }

        var extra = new List<string>();
        if (!sawProto)
            extra.Add($"proto {protoKeyword}");
        if (!sawDataCiphers)
            extra.Add("data-ciphers AES-256-GCM:AES-128-GCM:CHACHA20-POLY1305:AES-128-CBC");
        if (!sawDataCiphersFallback)
            extra.Add("data-ciphers-fallback AES-128-CBC");
        if (!sawTlsCipher)
            extra.Add("tls-cipher DEFAULT:@SECLEVEL=0");
        if (!sawAuthUserPass)
        {
            extra.Add(!string.IsNullOrWhiteSpace(normalizedAuthPath)
                ? $"auth-user-pass \"{normalizedAuthPath}\""
                : "auth-user-pass");
        }

        foreach (var dns in customDnsServers.Where(d => !string.IsNullOrWhiteSpace(d)))
        {
            extra.Add($"dhcp-option DNS {dns.Trim()}");
        }
        if (customDnsServers.Count > 0)
        {
            extra.Add("block-outside-dns");
        }

        if (!string.IsNullOrWhiteSpace(sniHostname) && targetProtocol == VpnProtocol.TCP)
        {
            extra.Add($"http-proxy-option CUSTOM-HEADER Host {sniHostname.Trim()}");
        }

        if (extra.Count > 0)
        {
            var caIdx = output.FindIndex(l => l.TrimStart().StartsWith("<ca>", StringComparison.OrdinalIgnoreCase));
            if (caIdx >= 0)
                output.InsertRange(caIdx, extra);
            else
                output.AddRange(extra);
        }

        return string.Join(Environment.NewLine, output);
    }
}
