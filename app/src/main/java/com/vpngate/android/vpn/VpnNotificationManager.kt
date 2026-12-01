package com.vpngate.android.vpn

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.vpngate.android.MainActivity
import com.vpngate.android.R
import com.vpngate.android.model.PublicIpInfo
import com.vpngate.android.model.VpnProtocol
import com.vpngate.android.model.VpnServer

class VpnNotificationManager(private val context: Context) {

    companion object {
        private const val CHANNEL_ID = "vpngate_control_channel"
        private const val NOTIFICATION_ID = 4101
    }

    init {
        ensureChannel()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "VPN Gate Control",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Manual Connect & Disconnect controls for VPN Gate"
            }
            manager.createNotificationChannel(channel)
        }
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

        val targetServer = snapshot.activeServer ?: fallbackServer ?: return
        val protocol = snapshot.activeProtocol ?: targetServer.selectedProtocol

        val openAppIntent = PendingIntent.getActivity(
            context,
            200,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val connectPending = PendingIntent.getBroadcast(
            context,
            201,
            Intent(context, VpnControlReceiver::class.java).setAction(VpnControlReceiver.ACTION_CONNECT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disconnectPending = PendingIntent.getBroadcast(
            context,
            202,
            Intent(context, VpnControlReceiver::class.java).setAction(VpnControlReceiver.ACTION_DISCONNECT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when (snapshot.status) {
            VpnStatus.CONNECTED -> "VPN Gate Connected · ${targetServer.countryLong}"
            VpnStatus.CONNECTING -> "VPN Gate Connecting · ${protocol.shortLabel}"
            VpnStatus.RECONNECTING -> "VPN Gate Reconnecting (#${snapshot.reconnectAttempt})"
            VpnStatus.DISCONNECTING -> "VPN Gate Disconnecting..."
            VpnStatus.ERROR -> "VPN Gate Error · ${targetServer.countryShort}"
            VpnStatus.DISCONNECTED -> "VPN Gate Ready · ${targetServer.countryLong}"
        }

        val text = when (snapshot.status) {
            VpnStatus.CONNECTED -> {
                val ipLine = if (publicIpInfo != null && publicIpInfo.hasData) {
                    " · Public IP ${publicIpInfo.ipAddress} (${publicIpInfo.locationSummary})"
                } else {
                    " (${targetServer.ip})"
                }
                "${protocol.label} · ${targetServer.hostName}$ipLine"
            }
            VpnStatus.RECONNECTING -> snapshot.statusDetail
            VpnStatus.ERROR -> snapshot.errorMessage ?: snapshot.statusDetail
            VpnStatus.DISCONNECTED -> "Tap Connect for ${targetServer.hostName} (${protocol.shortLabel})"
            else -> snapshot.statusDetail
        }

        val isActiveOrRetrying = snapshot.status == VpnStatus.CONNECTED ||
            snapshot.status == VpnStatus.CONNECTING ||
            snapshot.status == VpnStatus.RECONNECTING ||
            snapshot.status == VpnStatus.DISCONNECTING

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_shield)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openAppIntent)
            .setOngoing(isActiveOrRetrying)
            .setOnlyAlertOnce(true)

        if (isActiveOrRetrying) {
            builder.addAction(0, "Disconnect", disconnectPending)
        } else {
            builder.addAction(0, "Connect", connectPending)
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
        }
    }
}
