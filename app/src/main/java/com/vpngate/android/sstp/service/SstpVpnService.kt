/*
 * Adapted from Open-SSTP-Client (MIT License)
 * Copyright (c) kittoku
 */
package com.vpngate.android.sstp.service

import android.app.Notification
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
import com.vpngate.android.vpn.VpnNotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

internal const val ACTION_SSTP_CONNECT = "com.vpngate.android.sstp.CONNECT"
internal const val ACTION_SSTP_DISCONNECT = "com.vpngate.android.sstp.DISCONNECT"
internal const val EXTRA_START_FOREGROUND_EARLY = "extra_start_fg_early"

class SstpVpnService : VpnService() {

    internal lateinit var scope: CoroutineScope
    private var controller: Controller? = null
    private var busObserverJob: Job? = null
    private var isForegroundActive = false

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
                busObserverJob?.cancel()

                val config = SstpRuntimeBus.pendingConfig
                if (config == null) {
                    SstpRuntimeBus.updateState(
                        SstpEngineState.ERROR,
                        "Missing SSTP configuration",
                        "No SSTP profile was supplied."
                    )
                    close()
                    return START_NOT_STICKY
                }

                if (prepare(this) != null) {
                    SstpRuntimeBus.updateState(
                        SstpEngineState.ERROR,
                        "VPN permission required",
                        "Grant VPN permission first before starting MS-SSTP."
                    )
                    close()
                    return START_NOT_STICKY
                }

                // Only startForeground early if Android required startForegroundService (background start)
                if (intent.getBooleanExtra(EXTRA_START_FOREGROUND_EARLY, false)) {
                    runCatching { promoteToForeground(buildMinimalNotification(config)) }
                }

                SstpRuntimeBus.resetForConnect("Connecting ${config.protocolLabel} to ${config.hostname}:${config.port}...")

                busObserverJob = scope.launch {
                    SstpRuntimeBus.snapshot.collect { snap ->
                        when (snap.state) {
                            SstpEngineState.CONNECTED -> {
                                if (!isForegroundActive) {
                                    runCatching { promoteToForeground(buildMinimalNotification(config)) }
                                }
                            }
                            SstpEngineState.DISCONNECTED,
                            SstpEngineState.ERROR -> {
                                if (isForegroundActive) {
                                    runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                                    isForegroundActive = false
                                }
                            }
                            else -> Unit
                        }
                    }
                }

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

    private fun buildMinimalNotification(config: SstpProfileConfig): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                VpnNotificationManager.CHANNEL_ID,
                "Active VPN Connection",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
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
            Intent(this, VpnControlReceiver::class.java)
                .setAction(VpnControlReceiver.ACTION_DISCONNECT)
                .setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, VpnNotificationManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_shield)
            .setContentTitle("VPN Connected - ${config.serverDisplayName}")
            .setContentText("IP: ${config.hostname}")
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Disconnect", disconnectIntent)
            .build()
    }

    private fun promoteToForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                VpnNotificationManager.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
            )
        } else {
            startForeground(VpnNotificationManager.NOTIFICATION_ID, notification)
        }
        isForegroundActive = true
    }

    internal fun close() {
        busObserverJob?.cancel()
        if (isForegroundActive) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            isForegroundActive = false
        }
        runCatching {
            getSystemService(NotificationManager::class.java).cancel(VpnNotificationManager.NOTIFICATION_ID)
        }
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
        busObserverJob?.cancel()
        controller?.kill(cleanup = null, onDone = null)
        controller = null
        scope.cancel()
        super.onDestroy()
    }
}
