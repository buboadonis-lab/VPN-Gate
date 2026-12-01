/*
 * Adapted from Open-SSTP-Client (MIT License)
 * Copyright (c) kittoku
 */
package com.vpngate.android.sstp.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import androidx.core.app.NotificationCompat
import com.vpngate.android.MainActivity
import com.vpngate.android.R
import com.vpngate.android.sstp.SharedBridge
import com.vpngate.android.sstp.SstpEngineState
import com.vpngate.android.sstp.SstpProfileConfig
import com.vpngate.android.sstp.SstpRuntimeBus
import com.vpngate.android.sstp.control.Controller
import com.vpngate.android.vpn.VpnControlReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

internal const val ACTION_SSTP_CONNECT = "com.vpngate.android.sstp.CONNECT"
internal const val ACTION_SSTP_DISCONNECT = "com.vpngate.android.sstp.DISCONNECT"
private const val SSTP_CHANNEL_ID = "vpngate_sstp_tunnel"
private const val SSTP_NOTIFICATION_ID = 4102

class SstpVpnService : VpnService() {

    internal lateinit var scope: CoroutineScope
    private var controller: Controller? = null

    override fun onCreate() {
        super.onCreate()
        SstpRuntimeBus.isServiceRunning.set(true)
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return when (intent?.action) {
            ACTION_SSTP_CONNECT -> {
                controller?.kill(cleanup = null, onDone = null)
                controller = null

                val config = SstpRuntimeBus.pendingConfig
                if (config == null) {
                    SstpRuntimeBus.updateState(
                        SstpEngineState.ERROR,
                        "Missing SSTP configuration",
                        "No SSTP profile was supplied."
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }

                if (prepare(this) != null) {
                    SstpRuntimeBus.updateState(
                        SstpEngineState.ERROR,
                        "VPN permission required",
                        "Grant VPN permission first before starting MS-SSTP."
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }

                val fgOk = runCatching { beForegrounded(config) }.isSuccess
                if (!fgOk) {
                    SstpRuntimeBus.updateState(
                        SstpEngineState.ERROR,
                        "Unable to start foreground VPN service",
                        "Android blocked starting the VPN foreground service."
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }

                SstpRuntimeBus.resetForConnect("Connecting ${config.protocolLabel} to ${config.hostname}:${config.port}...")
                controller = Controller(SharedBridge(this, config)).also {
                    it.launchJobMain()
                }
                START_STICKY
            }

            else -> {
                controller?.disconnect()
                controller = null
                close()
                START_NOT_STICKY
            }
        }
    }

    private fun beForegrounded(config: SstpProfileConfig) {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                SSTP_CHANNEL_ID,
                "MS-SSTP / SSL-VPN Tunnel",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }

        val openAppIntent = PendingIntent.getActivity(
            this,
            101,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disconnectIntent = PendingIntent.getBroadcast(
            this,
            102,
            Intent(this, VpnControlReceiver::class.java).setAction(VpnControlReceiver.ACTION_DISCONNECT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, SSTP_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_shield)
            .setContentTitle("VPN Gate · ${config.protocolLabel}")
            .setContentText("Tunnel active: ${config.serverDisplayName}")
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Disconnect", disconnectIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                SSTP_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
            )
        } else {
            startForeground(SSTP_NOTIFICATION_ID, notification)
        }
    }

    internal fun close() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onRevoke() {
        controller?.disconnect()
        controller = null
        SstpRuntimeBus.updateState(
            SstpEngineState.ERROR,
            "VPN revoked by system",
            "VPN permission was revoked"
        )
        close()
    }

    override fun onDestroy() {
        SstpRuntimeBus.isServiceRunning.set(false)
        controller?.kill(cleanup = null, onDone = null)
        controller = null
        scope.cancel()
        super.onDestroy()
    }
}
