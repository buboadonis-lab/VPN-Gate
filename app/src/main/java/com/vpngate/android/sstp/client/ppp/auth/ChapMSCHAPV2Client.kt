package com.vpngate.android.sstp.client.ppp.auth

import com.vpngate.android.sstp.ControlMessage
import com.vpngate.android.sstp.Result
import com.vpngate.android.sstp.SharedBridge
import com.vpngate.android.sstp.Where
import com.vpngate.android.sstp.unit.ppp.auth.ChapChallenge
import com.vpngate.android.sstp.unit.ppp.auth.ChapFailure
import com.vpngate.android.sstp.unit.ppp.auth.ChapMessageFrame
import com.vpngate.android.sstp.unit.ppp.auth.ChapResponse
import com.vpngate.android.sstp.unit.ppp.auth.ChapSuccess


internal class ChapMSCHAPV2Client(bridge: SharedBridge) : ChapClient(bridge) {
    private val authClient = MSCHAPV2Client(bridge)

    override suspend fun responseChallenge(challenge: ChapChallenge) {
        ChapResponse().also {
            it.id = challengeID
            it.valueName = authClient.processChallenge(challenge.valueName)

            bridge.sslTerminal!!.send(it.toByteBuffer())
        }
    }

    override suspend fun processResult(result: ChapMessageFrame) {
        when (result) {
            is ChapSuccess -> {
                if (authClient.verifyAuthenticator(result.message)) {
                    authClient.prepareHlak()

                    bridge.controlMailbox.send(
                        ControlMessage(Where.CHAP, Result.PROCEEDED)
                    )
                } else {
                    bridge.controlMailbox.send(
                        ControlMessage(Where.MSCHAPV2, Result.ERR_VERIFICATION_FAILED)
                    )
                }
            }

            is ChapFailure -> {
                bridge.controlMailbox.send(
                    ControlMessage(Where.MSCHAPV2, Result.ERR_AUTHENTICATION_FAILED)
                )
            }
        }
    }
}
