package com.example.localcall

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/**
 * Restarts the lightweight `:localcall` background listener after device reboot or app update
 * when the user has Local Call background listening enabled, without waking the main UI process.
 */
class LocalCallBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val prefs = context.applicationContext.getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(LocalCallIpc.PREF_BG_ENABLED, true)) {
            return
        }
        val serviceIntent = Intent(context.applicationContext, LocalCallListenerService::class.java).apply {
            this.action = LocalCallIpc.ACTION_START_LISTENER
        }
        runCatching {
            ContextCompat.startForegroundService(context.applicationContext, serviceIntent)
        }
    }
}
