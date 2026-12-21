package com.example.localcall

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Lightweight persisted JobScheduler keep-alive running in `:localcall`.
 * Uses API 31+ expedited jobs for fast recovery plus persisted periodic/delayed jobs so
 * [LocalCallListenerService] restarts reliably after task clears, crashes, or reboots
 * on Infinix Hot 30 (XOS 13 / Android 13) without showing Phone in Quick Settings "Active apps".
 */
class LocalCallKeepAliveJobService : JobService() {

    override fun onStartJob(params: JobParameters?): Boolean {
        val appCtx = applicationContext
        val prefs = appCtx.getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(LocalCallIpc.PREF_BG_ENABLED, true)) {
            cancelAll(appCtx)
            return false
        }

        val serviceIntent = Intent(appCtx, LocalCallListenerService::class.java).apply {
            action = LocalCallIpc.ACTION_WATCHDOG_PING
        }
        val started = runCatching {
            appCtx.startService(serviceIntent)
            true
        }.getOrDefault(false)

        prefs.edit().putBoolean(LocalCallIpc.PREF_BG_BLOCKED_BY_OS, !started).apply()
        if (!started) {
            scheduleNetworkWakeRetry(appCtx)
        }
        schedulePeriodicKeepAlive(appCtx)
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = false

    companion object {
        internal const val JOB_ID_PERIODIC = 9411
        internal const val JOB_ID_RESTART = 9412
        internal const val JOB_ID_NETWORK_WAKE = 9413
        internal const val JOB_ID_EXPEDITED_RESTART = 9414
        private const val PERIODIC_INTERVAL_MS = 15L * 60L * 1000L

        fun schedulePeriodicKeepAlive(context: Context) {
            val appCtx = context.applicationContext
            val prefs = appCtx.getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE)
            if (!prefs.getBoolean(LocalCallIpc.PREF_BG_ENABLED, true)) return

            val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            val alreadyScheduled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                scheduler.getPendingJob(JOB_ID_PERIODIC) != null
            } else {
                scheduler.allPendingJobs.any { it.id == JOB_ID_PERIODIC }
            }
            if (alreadyScheduled) return

            val builder = JobInfo.Builder(
                JOB_ID_PERIODIC,
                ComponentName(appCtx, LocalCallKeepAliveJobService::class.java)
            )
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
                .setPersisted(true)
                .setPeriodic(PERIODIC_INTERVAL_MS)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder.setRequiresBatteryNotLow(false)
                builder.setRequiresStorageNotLow(false)
            }
            runCatching { scheduler.schedule(builder.build()) }
        }

        fun scheduleImmediateRestart(context: Context, delayMs: Long = 2_000L) {
            val appCtx = context.applicationContext
            val prefs = appCtx.getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE)
            if (!prefs.getBoolean(LocalCallIpc.PREF_BG_ENABLED, true)) return

            val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching {
                    val expeditedJob = JobInfo.Builder(
                        JOB_ID_EXPEDITED_RESTART,
                        ComponentName(appCtx, LocalCallKeepAliveJobService::class.java)
                    )
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
                        .setExpedited(true)
                        .build()
                    scheduler.schedule(expeditedJob)
                }
            }

            val safeDelay = delayMs.coerceIn(1_000L, 60_000L)
            val fallbackBuilder = JobInfo.Builder(
                JOB_ID_RESTART,
                ComponentName(appCtx, LocalCallKeepAliveJobService::class.java)
            )
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
                .setMinimumLatency(safeDelay)
                .setOverrideDeadline(safeDelay + 5_000L)
                .setPersisted(true)

            runCatching { scheduler.schedule(fallbackBuilder.build()) }
        }

        private fun scheduleNetworkWakeRetry(context: Context) {
            val appCtx = context.applicationContext
            val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            val builder = JobInfo.Builder(
                JOB_ID_NETWORK_WAKE,
                ComponentName(appCtx, LocalCallKeepAliveJobService::class.java)
            )
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(15_000L)
                .setOverrideDeadline(5L * 60L * 1000L)

            runCatching { scheduler.schedule(builder.build()) }
        }

        fun cancelAll(context: Context) {
            val scheduler = context.applicationContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
                ?: return
            runCatching { scheduler.cancel(JOB_ID_PERIODIC) }
            runCatching { scheduler.cancel(JOB_ID_RESTART) }
            runCatching { scheduler.cancel(JOB_ID_NETWORK_WAKE) }
            runCatching { scheduler.cancel(JOB_ID_EXPEDITED_RESTART) }
        }
    }
}
