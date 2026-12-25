package com.example.telecom

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.InCallService
import com.example.data.preferences.CallerIdDisplayMode
import com.example.data.preferences.DialerSettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class DialerInCallService : InCallService() {

    private var proximityWakeLock: PowerManager.WakeLock? = null
    @Suppress("DEPRECATION")
    private var incomingScreenWakeLock: PowerManager.WakeLock? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lastLaunchedCallKey: String? = null

    private fun runWakeAndLaunchRetry(forceFullScreenAlert: Boolean) {
        val current = TelecomCallBridge.snapshot.value ?: return
        if (current.status != TelecomCallStatus.RINGING) return
        val lockedOrOff = LockscreenDialerHelper.isDeviceLockedOrScreenOff(this)
        val screenOff = LockscreenDialerHelper.isScreenOff(this)
        if ((!TelecomCallBridge.isCallUiInForeground() || screenOff) &&
            (lockedOrOff || TelecomCallBridge.isFullscreenCallerIdPreferred())
        ) {
            if (lockedOrOff) {
                wakeScreenForIncomingTelecomCall()
            }
            val openPending = CallNotificationHelper.postOrUpdateForSnapshot(
                this,
                current,
                forceFullScreenAlert = forceFullScreenAlert
            )
            launchCallSessionActivityNow(openPending)
        }
    }

    private val postWakeLaunchRetryRunnable = Runnable {
        runWakeAndLaunchRetry(forceFullScreenAlert = false)
    }

    private val secondaryWakeLaunchRetryRunnable = Runnable {
        runWakeAndLaunchRetry(forceFullScreenAlert = true)
    }

    override fun onCreate() {
        super.onCreate()
        TelecomCallBridge.attachService(this)
        com.example.localcall.LocalCallBootReceiver.ensureListenerRunning(this)
        TelecomCallBridge.registerProximityRefreshCallback {
            mainHandler.post { refreshProximityWakeLock() }
        }
        TelecomCallBridge.registerSnapshotUpdateCallback { snap ->
            mainHandler.post {
                if (snap == null || snap.status != TelecomCallStatus.RINGING) {
                    if (!snap.isAlive()) {
                        lastLaunchedCallKey = null
                    }
                    clearWakeRetries()
                    releaseIncomingScreenWakeLock()
                    releaseProximityWakeLock()
                    CallNotificationHelper.postOrUpdateForSnapshot(this, snap)
                } else {
                    maybeLaunchCallSessionForSnapshot(snap, fromCallAdded = false)
                }
            }
        }
        serviceScope.launch {
            runCatching {
                DialerSettingsStore(applicationContext).settingsFlow.first()
            }.onSuccess { settings ->
                TelecomCallBridge.setProximitySensorEnabled(settings.proximitySensorEnabled)
                TelecomCallBridge.setFullscreenCallerIdPreferred(
                    settings.callerIdDisplayMode == CallerIdDisplayMode.FULLSCREEN
                )
                mainHandler.post {
                    refreshProximityWakeLock()
                    maybeLaunchCallSessionForSnapshot(
                        TelecomCallBridge.snapshot.value,
                        fromCallAdded = false
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        clearWakeRetries()
        TelecomCallBridge.registerSnapshotUpdateCallback(null)
        TelecomCallBridge.registerProximityRefreshCallback(null)
        serviceScope.cancel()
        CallNotificationHelper.cancel(this)
        releaseIncomingScreenWakeLock()
        releaseProximityWakeLock()
        TelecomCallBridge.detachService(this)
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        TelecomCallBridge.onCallAdded(call)
        refreshProximityWakeLock()
        val snap = TelecomCallBridge.snapshot.value
        maybeLaunchCallSessionForSnapshot(snap, fromCallAdded = true)
    }

    private fun maybeLaunchCallSessionForSnapshot(
        snap: TelecomCallSnapshot?,
        fromCallAdded: Boolean
    ) {
        if (snap == null ||
            snap.status == TelecomCallStatus.NONE ||
            snap.status == TelecomCallStatus.DISCONNECTED
        ) {
            lastLaunchedCallKey = null
            clearWakeRetries()
            CallNotificationHelper.postOrUpdateForSnapshot(this, snap)
            return
        }

        val stateKey = "${snap.status}:${snap.phoneNumber}"
        val shouldEvaluate = when (snap.status) {
            TelecomCallStatus.DIALING, TelecomCallStatus.RINGING -> {
                fromCallAdded || lastLaunchedCallKey != stateKey
            }
            else -> false
        }
        if (!shouldEvaluate) {
            CallNotificationHelper.postOrUpdateForSnapshot(this, snap)
            return
        }

        val isLockedOrOff = LockscreenDialerHelper.isDeviceLockedOrScreenOff(this)
        val notifBlocked = !LockscreenDialerHelper.hasPostNotificationsPermission(this)
        val channelDegraded = !CallNotificationHelper.isIncomingChannelHealthy(this)
        val fsiDisallowed = !LockscreenDialerHelper.canUseFullScreenIntentCompat(this)
        val wantsFullscreen = TelecomCallBridge.isFullscreenCallerIdPreferred()

        val shouldOpenCallSessionNow = when (snap.status) {
            TelecomCallStatus.DIALING -> true
            TelecomCallStatus.RINGING ->
                isLockedOrOff || notifBlocked || channelDegraded || fsiDisallowed || wantsFullscreen
            else -> false
        }

        // Wake display FIRST so XOS 13 / Android 13 display controller is already powering on
        // before SystemUI evaluates fullScreenIntent or CallSessionActivity window flags.
        if (snap.status == TelecomCallStatus.RINGING && isLockedOrOff) {
            wakeScreenForIncomingTelecomCall()
        }

        val openPending = CallNotificationHelper.postOrUpdateForSnapshot(
            this,
            snap,
            forceFullScreenAlert = snap.status == TelecomCallStatus.RINGING && shouldOpenCallSessionNow
        )

        if (shouldOpenCallSessionNow) {
            lastLaunchedCallKey = stateKey
            launchCallSessionActivityNow(openPending)
            if (snap.status == TelecomCallStatus.RINGING) {
                clearWakeRetries()
                mainHandler.postDelayed(postWakeLaunchRetryRunnable, WAKE_LAUNCH_RETRY_DELAY_MS)
                mainHandler.postDelayed(secondaryWakeLaunchRetryRunnable, WAKE_LAUNCH_SECONDARY_RETRY_MS)
            }
        }
    }

    private fun launchCallSessionActivityNow(openPending: PendingIntent? = null) {
        val started = runCatching {
            startActivity(
                CallNotificationHelper.buildCallSessionIntent(
                    this,
                    CallNotificationHelper.ACTION_OPEN_TELECOM_CALL
                )
            )
            true
        }.getOrDefault(false)

        if (!started && openPending != null) {
            runCatching { openPending.send() }
        }
    }

    private fun clearWakeRetries() {
        mainHandler.removeCallbacks(postWakeLaunchRetryRunnable)
        mainHandler.removeCallbacks(secondaryWakeLaunchRetryRunnable)
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        TelecomCallBridge.onCallRemoved(call)
        val snap = TelecomCallBridge.snapshot.value
        if (snap == null) {
            lastLaunchedCallKey = null
            clearWakeRetries()
            CallNotificationHelper.cancel(this)
            releaseIncomingScreenWakeLock()
            releaseProximityWakeLock()
        } else {
            CallNotificationHelper.postOrUpdateForSnapshot(this, snap)
            refreshProximityWakeLock()
        }
    }

    @Suppress("DEPRECATION")
    private fun wakeScreenForIncomingTelecomCall() {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        runCatching {
            val wl = incomingScreenWakeLock ?: runCatching {
                pm.newWakeLock(
                    PowerManager.FULL_WAKE_LOCK or
                        PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "com.sufer.callservice:TelecomIncomingWake"
                )
            }.getOrElse {
                runCatching {
                    pm.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                            PowerManager.ACQUIRE_CAUSES_WAKEUP,
                        "com.sufer.callservice:TelecomIncomingWake"
                    )
                }.getOrElse {
                    pm.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK,
                        "com.sufer.callservice:TelecomIncomingWake"
                    )
                }
            }.apply { setReferenceCounted(false) }.also { incomingScreenWakeLock = it }
            wl.acquire(INCOMING_WAKE_TIMEOUT_MS)
        }
    }

    private fun releaseIncomingScreenWakeLock() {
        runCatching {
            if (incomingScreenWakeLock?.isHeld == true) incomingScreenWakeLock?.release()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        @Suppress("DEPRECATION")
        super.onCallAudioStateChanged(audioState)
        TelecomCallBridge.onAudioStateChanged(audioState)
        updateProximityWakeLock(audioState?.route)
    }

    override fun onCallEndpointChanged(callEndpoint: CallEndpoint) {
        super.onCallEndpointChanged(callEndpoint)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            TelecomCallBridge.onCallEndpointChanged(callEndpoint)
            val route = TelecomCallBridge.endpointTypeToRoute(callEndpoint.endpointType)
            updateProximityWakeLock(route)
        }
    }

    override fun onAvailableCallEndpointsChanged(availableEndpoints: List<CallEndpoint>) {
        super.onAvailableCallEndpointsChanged(availableEndpoints)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            TelecomCallBridge.onAvailableEndpointsChanged(availableEndpoints)
        }
    }

    override fun onMuteStateChanged(isMuted: Boolean) {
        super.onMuteStateChanged(isMuted)
        TelecomCallBridge.onMuteStateChanged(isMuted)
    }

    private fun refreshProximityWakeLock() {
        @Suppress("DEPRECATION")
        val route = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            TelecomCallBridge.snapshot.value?.audioRoute ?: callAudioState?.route
        } else {
            callAudioState?.route
        }
        updateProximityWakeLock(route)
    }

    @SuppressLint("WakelockTimeout")
    private fun updateProximityWakeLock(route: Int?) {
        val snap = TelecomCallBridge.snapshot.value
        val shouldUseProximity = TelecomCallBridge.isProximitySensorEnabled() &&
            snap != null &&
            (snap.status == TelecomCallStatus.DIALING ||
                snap.status == TelecomCallStatus.ACTIVE ||
                snap.status == TelecomCallStatus.HOLDING) &&
            (route == null || route == CallAudioState.ROUTE_EARPIECE)

        if (shouldUseProximity) {
            acquireProximityWakeLock()
        } else {
            releaseProximityWakeLock()
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireProximityWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            if (!pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
            val wl = proximityWakeLock ?: pm.newWakeLock(
                PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                "com.sufer.callservice:InCallProximity"
            ).apply {
                setReferenceCounted(false)
            }.also { proximityWakeLock = it }
            if (!wl.isHeld) {
                wl.acquire(4 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releaseProximityWakeLock() {
        runCatching {
            val wl = proximityWakeLock ?: return
            if (wl.isHeld) {
                wl.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
            }
        }
    }

    companion object {
        private const val INCOMING_WAKE_TIMEOUT_MS = 35_000L
        private const val WAKE_LAUNCH_RETRY_DELAY_MS = 220L
        private const val WAKE_LAUNCH_SECONDARY_RETRY_MS = 900L
    }
}
