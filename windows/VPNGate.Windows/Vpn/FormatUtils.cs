namespace VPNGate.Windows.Vpn;

public static class FormatUtils
{
    public static string FormatBytes(long bytes)
    {
        if (bytes < 1024) return $"{bytes} B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return $"{kb:F1} KB";
        double mb = kb / 1024.0;
        if (mb < 1024) return $"{mb:F1} MB";
        double gb = mb / 1024.0;
        return $"{gb:F2} GB";
    }

    public static string FormatBytesPerSec(long bps)
    {
        if (bps < 1024) return $"{bps} B/s";
        double kbps = bps / 1024.0;
        if (kbps < 1024) return $"{kbps:F1} KB/s";
        double mbps = kbps / 1024.0;
        return $"{mbps:F2} MB/s";
    }

    public static string FormatMbps(double mbps)
    {
        if (mbps <= 0) return "--";
        return mbps >= 10 ? $"{mbps:F0} Mbps" : $"{mbps:F1} Mbps";
    }

    public static string FormatUptime(long uptimeMs)
    {
        if (uptimeMs <= 0) return "--";
        var hours = uptimeMs / 3_600_000L;
        if (hours < 24) return $"{hours}h";
        var days = hours / 24;
        return $"{days}d {hours % 24}h";
    }
}
