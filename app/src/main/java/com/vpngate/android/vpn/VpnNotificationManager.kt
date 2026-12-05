package com.vpngate.android.vpn

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import com.vpngate.android.MainActivity
import com.vpngate.android.R
import com.vpngate.android.model.PublicIpInfo
import com.vpngate.android.model.VpnServer
import com.vpngate.android.ui.components.FormatUtils

class VpnNotificationManager(private val context: Context) {

    companion object {
        const val CHANNEL_ID = "vpngate_connected_v3"
        const val NOTIFICATION_ID = 4102
        private const val LEGACY_NOTIFICATION_ID = 4101
    }

    private val systemManager = context.getSystemService(NotificationManager::class.java)

    init {
        ensureChannel()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Active VPN Connection",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Displays active VPN location, IP, data usage, and Disconnect control"
                setShowBadge(false)
            }
            systemManager.createNotificationChannel(channel)
        }
    }

    fun buildConnectedNotification(
        server: VpnServer,
        publicIpInfo: PublicIpInfo?,
        traffic: VpnTrafficStats
    ): Notification {
        val detectedLocation = (
            publicIpInfo?.country?.takeIf { it.isNotBlank() }
                ?: server.countryLong.takeIf { it.isNotBlank() }
                ?: "VPN"
            ).trim().uppercase()

        val actualIp = publicIpInfo?.ipAddress?.takeIf { it.isNotBlank() }
            ?: server.ip.ifBlank { server.hostName }

        val rxData = FormatUtils.formatBytes(traffic.downloadBytes)
        val txData = FormatUtils.formatBytes(traffic.uploadBytes)
        val rxSpeed = FormatUtils.formatBytesPerSec(traffic.downloadSpeedBps)
        val txSpeed = FormatUtils.formatBytesPerSec(traffic.uploadSpeedBps)

        val title = "VPN Connected - $detectedLocation"
        val body = "IP: $actualIp\n↓ $rxData ($rxSpeed)  ·  ↑ $txData ($txSpeed)"

        val openAppIntent = PendingIntent.getActivity(
            context,
            200,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disconnectPending = PendingIntent.getBroadcast(
            context,
            202,
            Intent(context, VpnControlReceiver::class.java)
                .setAction(VpnControlReceiver.ACTION_DISCONNECT)
                .setPackage(context.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_shield)
            .setContentTitle(title)
            .setContentText("IP: $actualIp · ↓ $rxData · ↑ $txData")
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Disconnect", disconnectPending)
            .build()
    }

    fun updateNotification(
        snapshot: VpnConnectionSnapshot,
        fallbackServer: VpnServer?,
        publicIpInfo: PublicIpInfo?
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        // Display notification ONLY when connected to a configuration
        if (snapshot.status != VpnStatus.CONNECTED) {
            cancelAllNotifications()
            return
        }

        val targetServer = snapshot.activeServer ?: fallbackServer ?: return
        val notification = buildConnectedNotification(
            server = targetServer,
            publicIpInfo = publicIpInfo,
            traffic = snapshot.traffic
        )

        val active = runCatching { systemManager.activeNotifications.toList() }.getOrDefault(emptyList())
        // Prefer replacing an existing foreground notification (e.g. from BongoVpn OpenVPNService or SstpVpnService)
        // so strictly ONE notification is ever displayed.
        val existingForeground = active.firstOrNull { sbn ->
            (sbn.notification.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0
        } ?: active.firstOrNull()

        if (existingForeground != null) {
            // Cancel any extra non-foreground duplicates so only 1 notification remains
            active.forEach { sbn ->
                if (sbn.id != existingForeground.id || sbn.tag != existingForeground.tag) {
                    runCatching { systemManager.cancel(sbn.tag, sbn.id) }
                }
            }
            runCatching {
                systemManager.notify(existingForeground.tag, existingForeground.id, notification)
            }
        } else {
            runCatching {
                systemManager.notify(NOTIFICATION_ID, notification)
            }
        }
    }

    fun cancelAllNotifications() {
        runCatching { systemManager.cancel(NOTIFICATION_ID) }
        runCatching { systemManager.cancel(LEGACY_NOTIFICATION_ID) }
        val active = runCatching { systemManager.activeNotifications.toList() }.getOrDefault(emptyList())
        active.forEach { sbn ->
            if ((sbn.notification.flags and Notification.FLAG_FOREGROUND_SERVICE) == 0 ||
                sbn.id == NOTIFICATION_ID ||
                sbn.id == LEGACY_NOTIFICATION_ID
            ) {
                runCatching { systemManager.cancel(sbn.tag, sbn.id) }
            }
        }
    }
}
