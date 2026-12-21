package com.example.localcall

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.TelecomManager
import android.telephony.TelephonyManager

/**
 * Restarts the lightweight `:localcall` background listener after device reboot, app update,
 * phone/dialer state events, task removal, or unexpected process kill without calling
 * `startForegroundService()` while idle (preventing Android 13+ "Active apps" entries).
 */
class LocalCallBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in SUPPORTED_ACTIONS) return
        ensureListenerRunning(context)
    }

    companion object {
        private val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_LOCALE_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            TelephonyManager.ACTION_PHONE_STATE_CHANGED,
            TelecomManager.ACTION_DEFAULT_DIALER_CHANGED,
            LocalCallIpc.ACTION_RESTART_LISTENER,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON"
        )

        fun ensureListenerRunning(context: Context) {
            val appCtx = context.applicationContext
            val prefs = appCtx.getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE)
            if (!prefs.getBoolean(LocalCallIpc.PREF_BG_ENABLED, true)) {
                LocalCallKeepAliveJobService.cancelAll(appCtx)
                return
            }

            LocalCallKeepAliveJobService.schedulePeriodicKeepAlive(appCtx)

            val serviceIntent = Intent(appCtx, LocalCallListenerService::class.java).apply {
                this.action = LocalCallIpc.ACTION_START_LISTENER
            }
            val started = runCatching {
                appCtx.startService(serviceIntent)
                true
            }.getOrDefault(false)

            prefs.edit().putBoolean(LocalCallIpc.PREF_BG_BLOCKED_BY_OS, !started).apply()
            if (!started) {
                LocalCallKeepAliveJobService.scheduleImmediateRestart(appCtx, delayMs = 2_000L)
            }
        }
    }
}
