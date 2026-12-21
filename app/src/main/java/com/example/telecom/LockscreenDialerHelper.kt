package com.example.telecom

import android.Manifest
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Shared lockscreen / screen-off detection and OEM permission helpers tuned for
 * Infinix Hot 30 (Transsion XOS 13) devices alongside standard Android 10–15 handsets.
 */
object LockscreenDialerHelper {

    fun isScreenOff(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return pm?.isInteractive == false
    }

    fun isDeviceLockedOrScreenOff(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val screenOff = pm?.isInteractive == false
        val keyguardLocked = km?.isKeyguardLocked == true
        val deviceLocked = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
            km?.isDeviceLocked == true
        } else {
            false
        }
        return screenOff || keyguardLocked || deviceLocked
    }

    fun canUseFullScreenIntentCompat(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return true
        return runCatching { nm.canUseFullScreenIntent() }.getOrDefault(true)
    }

    fun hasPostNotificationsPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * When granted, Android 10–13 and Transsion XOS 13 exempt background services from
     * Background Activity Launch (BAL) blocking so incoming calls wake straight to full screen.
     */
    fun canDrawOverlaysCompat(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
        } else {
            true
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)
    }

    fun isNotificationChannelHighImportance(context: Context, channelId: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return true
        if (!nm.areNotificationsEnabled()) return false
        val channel = nm.getNotificationChannel(channelId) ?: return true
        return channel.importance >= NotificationManager.IMPORTANCE_HIGH
    }

    fun isTranssionInfinixDevice(
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty()
    ): Boolean {
        val combined = "$manufacturer $brand".lowercase()
        return combined.contains("infinix") ||
            combined.contains("tecno") ||
            combined.contains("itel") ||
            combined.contains("transsion")
    }

    fun openFullScreenIntentSettings(context: Context): Boolean {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                add(
                    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                add(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    }
                )
            }
            add(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
            )
        }
        return launchFirstResolvable(context, candidates)
    }

    fun openOverlayPermissionSettings(context: Context): Boolean {
        val pkg = context.packageName
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                add(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                        data = Uri.parse("package:$pkg")
                    }
                )
            }
            add(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$pkg")
                }
            )
        }
        return launchFirstResolvable(context, candidates)
    }

    fun openBatteryOptimizationSettings(context: Context): Boolean {
        val pkg = context.packageName
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                add(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:$pkg")
                    }
                )
                add(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
            add(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$pkg")
                }
            )
        }
        return launchFirstResolvable(context, candidates)
    }

    fun openLockscreenAppPermissions(context: Context): Boolean {
        val pkg = context.packageName
        val candidates = buildList {
            if (isTranssionInfinixDevice()) {
                add(
                    Intent().apply {
                        component = ComponentName(
                            "com.transsion.phonemaster",
                            "com.transsion.phonemaster.permission.PermissionManagerActivity"
                        )
                        putExtra("packageName", pkg)
                        putExtra(Intent.EXTRA_PACKAGE_NAME, pkg)
                    }
                )
                add(
                    Intent().apply {
                        component = ComponentName(
                            "com.transsion.phonemaster",
                            "com.cyin.himgr.permission.AppPermissionActivity"
                        )
                        putExtra("packageName", pkg)
                        putExtra(Intent.EXTRA_PACKAGE_NAME, pkg)
                    }
                )
                add(
                    Intent("android.intent.action.MANAGE_APP_PERMISSIONS").apply {
                        putExtra(Intent.EXTRA_PACKAGE_NAME, pkg)
                    }
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                add(
                    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                        data = Uri.parse("package:$pkg")
                    }
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                add(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
                    }
                )
            }
            add(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$pkg")
                }
            )
        }
        return launchFirstResolvable(context, candidates)
    }

    fun openTranssionAutostartSettings(context: Context): Boolean {
        val pkg = context.packageName
        val candidates = buildList {
            if (isTranssionInfinixDevice()) {
                add(
                    Intent().apply {
                        component = ComponentName(
                            "com.transsion.phonemaster",
                            "com.cyin.himgr.autostart.AutoStartActivity"
                        )
                        putExtra("packageName", pkg)
                        putExtra(Intent.EXTRA_PACKAGE_NAME, pkg)
                    }
                )
                add(
                    Intent().apply {
                        component = ComponentName(
                            "com.transsion.phonemaster",
                            "com.transsion.phonemaster.autostart.AutoStartActivity"
                        )
                        putExtra("packageName", pkg)
                        putExtra(Intent.EXTRA_PACKAGE_NAME, pkg)
                    }
                )
                add(
                    Intent().apply {
                        component = ComponentName(
                            "com.transsion.phonemaster",
                            "com.cyin.himgr.applicationmanager.AutoStartActivity"
                        )
                        putExtra("packageName", pkg)
                        putExtra(Intent.EXTRA_PACKAGE_NAME, pkg)
                    }
                )
                add(
                    Intent().apply {
                        component = ComponentName(
                            "com.transsion.powercenter",
                            "com.transsion.powercenter.autostart.AutoStartActivity"
                        )
                        putExtra("packageName", pkg)
                        putExtra(Intent.EXTRA_PACKAGE_NAME, pkg)
                    }
                )
                add(
                    Intent().apply {
                        component = ComponentName(
                            "com.transsion.phonemaster",
                            "com.transsion.phonemaster.main.MainActivity"
                        )
                    }
                )
                add(
                    Intent().apply {
                        component = ComponentName(
                            "com.transsion.phonemaster",
                            "com.cyin.himgr.MainActivity"
                        )
                    }
                )
            }
            add(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$pkg")
                }
            )
        }
        return launchFirstResolvable(context, candidates)
    }

    private fun launchFirstResolvable(context: Context, intents: List<Intent>): Boolean {
        val pm = context.packageManager
        for (intent in intents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val resolved = runCatching { pm.resolveActivity(intent, 0) }.getOrNull() ?: continue
            if (resolved.activityInfo != null) {
                val started = runCatching {
                    context.startActivity(intent)
                    true
                }.getOrDefault(false)
                if (started) return true
            }
        }
        return false
    }
}
