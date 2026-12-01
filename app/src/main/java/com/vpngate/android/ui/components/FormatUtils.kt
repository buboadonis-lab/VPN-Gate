package com.vpngate.android.ui.components

import java.util.Locale

object FormatUtils {
    fun formatMbps(mbps: Double): String {
        if (mbps <= 0.0) return "-- Mbps"
        return String.format(Locale.US, "%.1f Mbps", mbps)
    }

    fun formatBytesPerSec(bps: Long): String {
        if (bps <= 0L) return "0 B/s"
        val kb = bps / 1024.0
        val mb = kb / 1024.0
        return when {
            mb >= 1.0 -> String.format(Locale.US, "%.2f MB/s", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.1f KB/s", kb)
            else -> "$bps B/s"
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        val tb = gb / 1024.0
        return when {
            tb >= 1.0 -> String.format(Locale.US, "%.2f TB", tb)
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.1f KB", kb)
            else -> "$bytes B"
        }
    }

    fun formatUptime(uptimeMs: Long): String {
        if (uptimeMs <= 0L) return "N/A"
        val totalMinutes = uptimeMs / 60_000L
        val hours = totalMinutes / 60L
        val days = hours / 24L
        return when {
            days > 0 -> "${days}d ${hours % 24}h"
            hours > 0 -> "${hours}h ${totalMinutes % 60}m"
            else -> "${totalMinutes.coerceAtLeast(1)}m"
        }
    }

    fun formatCompactCount(value: Long): String {
        return when {
            value >= 1_000_000_000L -> String.format(Locale.US, "%.2fB", value / 1_000_000_000.0)
            value >= 1_000_000L -> String.format(Locale.US, "%.2fM", value / 1_000_000.0)
            value >= 1_000L -> String.format(Locale.US, "%.1fK", value / 1_000.0)
            else -> value.toString()
        }
    }
}
