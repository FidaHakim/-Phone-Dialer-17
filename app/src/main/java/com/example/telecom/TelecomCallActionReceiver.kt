package com.example.telecom

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Handles Decline / Hang Up / Silence actions directly from WhatsApp-style Telecom CallStyle
 * notifications without bringing the main Dialer app into the foreground.
 */
class TelecomCallActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            ACTION_DECLINE_CALL,
            ACTION_HANGUP_CALL -> {
                TelecomCallBridge.disconnectCall()
                CallNotificationHelper.cancel(context)
            }

            ACTION_SILENCE_CALL -> {
                TelecomCallBridge.silenceRinger(context)
            }
        }
    }

    companion object {
        const val ACTION_DECLINE_CALL = "com.sufer.callservice.telecom.ACTION_DECLINE"
        const val ACTION_HANGUP_CALL = "com.sufer.callservice.telecom.ACTION_HANGUP"
        const val ACTION_SILENCE_CALL = "com.sufer.callservice.telecom.ACTION_SILENCE"
    }
}
