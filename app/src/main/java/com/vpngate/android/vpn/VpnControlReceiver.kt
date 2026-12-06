package com.vpngate.android.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.vpngate.android.MainActivity
import com.vpngate.android.data.AppStateStore
import com.vpngate.android.sstp.SstpRuntimeBus
import com.vpngate.android.sstp.service.ACTION_SSTP_DISCONNECT
import com.vpngate.android.sstp.service.SstpVpnService
import java.lang.ref.WeakReference

object VpnNotificationActionDispatcher {
    @Volatile
    var onConnectRequested: (() -> Unit)? = null

    @Volatile
    var onDisconnectRequested: (() -> Unit)? = null

    @Volatile
    var activeVpnManager: WeakReference<VpnManager>? = null
}

class VpnControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            ACTION_CONNECT -> {
                VpnNotificationActionDispatcher.onConnectRequested?.invoke()
            }
            ACTION_DISCONNECT -> {
                val appContext = context.applicationContext
                val store = AppStateStore(appContext)
                val saved = store.loadState()
                store.saveActiveConnectionMarker(
                    saved.lastConnectedServerId,
                    saved.lastConnectedProtocol,
                    isActive = false
                )

                // Always stop pure-Kotlin SSTP service directly if running
                if (SstpRuntimeBus.isServiceRunning.get()) {
                    runCatching {
                        appContext.startService(
                            Intent(appContext, SstpVpnService::class.java).setAction(ACTION_SSTP_DISCONNECT)
                        )
                    }
                }

                val uiHandler = VpnNotificationActionDispatcher.onDisconnectRequested
                val manager = VpnNotificationActionDispatcher.activeVpnManager?.get()
                when {
                    uiHandler != null -> uiHandler.invoke()
                    manager != null -> manager.disconnect()
                    else -> {
                        // MainActivity was destroyed while BongoVpn/OpenVPN service remained running:
                        // bring MainActivity briefly to tear down OpenVPN cleanly.
                        runCatching {
                            val launch = Intent(appContext, MainActivity::class.java).apply {
                                putExtra(EXTRA_DISCONNECT_FROM_NOTIFICATION, true)
                                addFlags(
                                    Intent.FLAG_ACTIVITY_NEW_TASK or
                                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                                )
                            }
                            appContext.startActivity(launch)
                        }
                    }
                }

                VpnNotificationManager(appContext).cancelAllNotifications()
            }
        }
    }

    companion object {
        const val ACTION_CONNECT = "com.vpngate.android.action.NOTIFICATION_CONNECT"
        const val ACTION_DISCONNECT = "com.vpngate.android.action.NOTIFICATION_DISCONNECT"
        const val EXTRA_DISCONNECT_FROM_NOTIFICATION = "extra_disconnect_from_notification"
    }
}
