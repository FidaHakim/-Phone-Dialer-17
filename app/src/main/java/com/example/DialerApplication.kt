package com.example

import android.app.Application
import android.os.Build
import android.os.Process
import com.example.data.cache.InstantLaunchCache
import com.example.data.local.DialerDatabase
import com.example.data.preferences.DialerSettingsStore
import com.example.localcall.LocalPeerIdentity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

/**
 * Custom Application class that kicks off zero-main-thread parallel pre-warming during cold start
 * (and immediately after process restart) so Room WAL, DataStore settings, saved SIMs, and the
 * real Recents snapshot are warm before [MainActivity] renders frame 1.
 *
 * Skips pre-warming inside the lightweight `:localcall` background listener process and never
 * creates a foreground notification or "Active apps" entry.
 */
class DialerApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        if (!isMainProcess()) return

        // Parallel native-priority thread warms disk & SQLite while Activity inflates its window
        val warmThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_MORE_FAVORABLE)
            runCatching { InstantLaunchCache.loadRecentsSnapshotIntoMemory(this@DialerApplication) }
            runCatching {
                val sims = LocalPeerIdentity.getRegisteredSimNumbers(this@DialerApplication)
                if (sims.isNotEmpty()) {
                    InstantLaunchCache.cachedSimNumbers = sims
                }
            }
            runCatching {
                val db = DialerDatabase.getInstance(this@DialerApplication).openHelper.readableDatabase
                db.query("SELECT 1").use { it.moveToFirst() }
            }
        }, "dialer-prewarm")
        warmThread.isDaemon = true
        warmThread.start()

        appScope.launch {
            runCatching {
                InstantLaunchCache.cachedSettings = DialerSettingsStore(this@DialerApplication)
                    .settingsFlow
                    .firstOrNull()
            }
        }
    }

    private fun isMainProcess(): Boolean {
        val processName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            getProcessName()
        } else {
            runCatching {
                java.io.File("/proc/self/cmdline").readText().trim('\u0000', ' ', '\n', '\r')
            }.getOrNull()
        }
        return processName.isNullOrBlank() || processName == packageName
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!isMainProcess()) return
        when {
            level == TRIM_MEMORY_RUNNING_CRITICAL ||
                level == TRIM_MEMORY_RUNNING_LOW ||
                level >= TRIM_MEMORY_COMPLETE -> {
                com.example.ui.components.ContactPhotoCache.trimAll()
                com.example.ui.components.trimContactPosterCache()
            }
            level >= TRIM_MEMORY_MODERATE -> {
                com.example.ui.components.ContactPhotoCache.trimHalf()
                com.example.ui.components.trimContactPosterCacheHalf()
            }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (!isMainProcess()) return
        com.example.ui.components.ContactPhotoCache.trimAll()
        com.example.ui.components.trimContactPosterCache()
    }
}
