package com.vpngate.android.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

object VpnNotificationActionDispatcher {
    @Volatile
    var onConnectRequested: (() -> Unit)? = null

    @Volatile
    var onDisconnectRequested: (() -> Unit)? = null
}

class VpnControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            ACTION_CONNECT -> {
                VpnNotificationActionDispatcher.onConnectRequested?.invoke()
            }
            ACTION_DISCONNECT -> {
                VpnNotificationActionDispatcher.onDisconnectRequested?.invoke()
            }
        }
    }

    companion object {
        const val ACTION_CONNECT = "com.vpngate.android.action.NOTIFICATION_CONNECT"
        const val ACTION_DISCONNECT = "com.vpngate.android.action.NOTIFICATION_DISCONNECT"
    }
}
