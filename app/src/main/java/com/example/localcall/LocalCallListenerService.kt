package com.example.localcall

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.example.audio.DialerFeedbackHelper
import com.example.audio.NoiseSuppressionLevel
import com.example.data.preferences.VoiceExtrasPreset
import com.example.telecom.LockscreenDialerHelper
import com.example.ui.CallSessionActivity

/**
 * Isolated lightweight background service running in `android:process=":localcall"`.
 * Uses pure Handler/Looper + bounded threads (no heavy pools) to keep idle memory footprint
 * in the 20-40 MB range. Runs silently as a `START_STICKY` service when idle (NO foreground
 * notification, so Phone never appears in Android 13/14/15 "Active apps"), and promotes to
 * foreground ONLY during an active or ringing local call — matching WhatsApp's call/message lifecycle.
 */
class LocalCallListenerService : Service() {

    private lateinit var engine: LocalCallEngine
    private var feedbackHelper: DialerFeedbackHelper? = null
    private val clients = LinkedHashSet<Messenger>(2)

    @Volatile
    private var flashForCallsEnabled: Boolean = true

    @Volatile
    private var fullscreenCallerIdEnabled: Boolean = true

    @Volatile
    private var foregroundStarted: Boolean = false

    @Volatile
    private var foregroundMicAttached: Boolean = false

    @Volatile
    private var explicitlyStopped: Boolean = false

    @Suppress("DEPRECATION")
    private var screenWakeLock: PowerManager.WakeLock? = null

    private var connectivityManager: ConnectivityManager? = null
    private var wifiNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var systemStateReceiver: BroadcastReceiver? = null

    private val serviceHandler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            val data = msg.data
            when (msg.what) {
                LocalCallIpc.MSG_REGISTER_CLIENT -> {
                    msg.replyTo?.let { client ->
                        clients.add(client)
                        sendToClient(client, LocalCallIpc.EVENT_SESSION_STATE, LocalCallIpc.encodeSession(engine.session.value))
                        sendToClient(client, LocalCallIpc.EVENT_SETUP_PROMPT, LocalCallIpc.encodePrompt(engine.setupPrompt.value))
                        sendToClient(client, LocalCallIpc.EVENT_REGISTERED_PEERS, LocalCallIpc.encodePeerList(engine.registeredPeers.value))
                    }
                    if (data.containsKey(LocalCallIpc.KEY_FLASH_FOR_CALLS)) {
                        flashForCallsEnabled = data.getBoolean(LocalCallIpc.KEY_FLASH_FOR_CALLS, true)
                        persistServicePrefs(flashEnabled = flashForCallsEnabled)
                    }
                    if (data.containsKey(LocalCallIpc.KEY_FULLSCREEN_CALLER_ID)) {
                        fullscreenCallerIdEnabled = data.getBoolean(LocalCallIpc.KEY_FULLSCREEN_CALLER_ID, true)
                        persistServicePrefs(fullscreenCallerId = fullscreenCallerIdEnabled)
                    }
                    applyNoiseBundlePrefs(data)
                    persistServicePrefs(bgEnabled = true)
                    explicitlyStopped = false
                    engine.startPassiveListeners()
                    engine.publishRegisteredPeers()
                }

                LocalCallIpc.MSG_UNREGISTER_CLIENT -> {
                    msg.replyTo?.let { clients.remove(it) }
                }

                LocalCallIpc.MSG_START_PASSIVE -> {
                    explicitlyStopped = false
                    engine.startPassiveListeners()
                }

                LocalCallIpc.MSG_START_AUTO_CALL -> {
                    val contact = data.getString(LocalCallIpc.KEY_CONTACT_NAME).orEmpty()
                    val number = data.getString(LocalCallIpc.KEY_PHONE_NUMBER).orEmpty()
                    val isVideo = data.getBoolean(LocalCallIpc.KEY_IS_VIDEO, false)
                    engine.startAutomaticLocalCall(contact, number, isVideo = isVideo)
                }

                LocalCallIpc.MSG_SET_SELF_PHONE_NUMBER -> {
                    val phones = data.getStringArrayList(LocalCallIpc.KEY_PHONE_NUMBERS).orEmpty()
                    if (phones.isNotEmpty()) {
                        engine.setSelfPhoneNumbers(phones)
                    } else {
                        val phone = data.getString(LocalCallIpc.KEY_PHONE_NUMBER).orEmpty()
                        if (phone.isNotBlank()) engine.setSelfPhoneNumber(phone)
                    }
                }

                LocalCallIpc.MSG_BIND_CONTACT_DEVICE -> {
                    val contact = data.getString(LocalCallIpc.KEY_CONTACT_NAME).orEmpty()
                    val number = data.getString(LocalCallIpc.KEY_PHONE_NUMBER).orEmpty()
                    val btAddr = data.getString(LocalCallIpc.KEY_BT_ADDRESS).orEmpty()
                    val devName = data.getString(LocalCallIpc.KEY_DEVICE_NAME).orEmpty()
                    if (btAddr.isNotBlank()) {
                        engine.bindContactDevice(number, contact, btAddr, devName)
                    }
                }

                LocalCallIpc.MSG_REFRESH_PEERS -> {
                    engine.refreshDiscoveredPeers()
                }

                LocalCallIpc.MSG_START_BT_CALL -> {
                    val contact = data.getString(LocalCallIpc.KEY_CONTACT_NAME).orEmpty()
                    val number = data.getString(LocalCallIpc.KEY_PHONE_NUMBER).orEmpty()
                    val addr = data.getString(LocalCallIpc.KEY_BT_ADDRESS).orEmpty()
                    val isVideo = data.getBoolean(LocalCallIpc.KEY_IS_VIDEO, false)
                    if (addr.isNotBlank()) {
                        engine.startBluetoothCallToDevice(contact, number, addr, isVideo = isVideo)
                    }
                }

                LocalCallIpc.MSG_DISMISS_PROMPT -> engine.dismissSetupPrompt()

                LocalCallIpc.MSG_ANSWER_CALL -> {
                    stopAlertsAndCancelRingNotification()
                    engine.answerIncomingLocalCall()
                }

                LocalCallIpc.MSG_DECLINE_CALL -> {
                    stopAlertsAndCancelRingNotification()
                    engine.declineIncomingLocalCall()
                }

                LocalCallIpc.MSG_TOGGLE_MUTE -> engine.toggleMute()
                LocalCallIpc.MSG_TOGGLE_SPEAKER -> engine.toggleSpeaker()
                LocalCallIpc.MSG_TOGGLE_RECORDING -> engine.toggleRecording()
                LocalCallIpc.MSG_SET_RECORDING -> {
                    val enabled = data.getBoolean(LocalCallIpc.KEY_IS_RECORDING, false)
                    engine.setRecordingEnabled(enabled)
                }
                LocalCallIpc.MSG_TOGGLE_LOCAL_VIDEO -> {
                    val explicit = if (data.containsKey(LocalCallIpc.KEY_IS_LOCAL_VIDEO)) {
                        data.getBoolean(LocalCallIpc.KEY_IS_LOCAL_VIDEO)
                    } else null
                    engine.setLocalVideoEnabled(explicit)
                }
                LocalCallIpc.MSG_SWITCH_CAMERA -> engine.switchCamera()
                LocalCallIpc.MSG_SEND_VIDEO_FRAME -> {
                    val bytes = data.getByteArray(LocalCallIpc.KEY_VIDEO_FRAME)
                    if (bytes != null && bytes.isNotEmpty()) {
                        engine.queueOutgoingVideoFrame(bytes)
                    }
                }
                LocalCallIpc.MSG_SET_MIC_YIELD -> {
                    val yielded = data.getBoolean(LocalCallIpc.KEY_MIC_YIELDED, false)
                    engine.setMicYieldedForExternalSpeech(yielded)
                }

                LocalCallIpc.MSG_SEND_TRANSLATION -> {
                    LocalCallIpc.decodeTranslation(data)?.let { packet ->
                        engine.queueOutgoingTranslation(packet)
                    }
                }

                LocalCallIpc.MSG_END_CALL -> {
                    stopAlertsAndCancelRingNotification()
                    val reason = data.getString(LocalCallIpc.KEY_REASON)
                    engine.endLocalCall(reason)
                }

                LocalCallIpc.MSG_SILENCE_RINGER -> {
                    feedbackHelper?.stopAllIncomingAlerts()
                }

                LocalCallIpc.MSG_UPDATE_PREFS -> {
                    if (data.containsKey(LocalCallIpc.KEY_FLASH_FOR_CALLS)) {
                        flashForCallsEnabled = data.getBoolean(LocalCallIpc.KEY_FLASH_FOR_CALLS, true)
                        persistServicePrefs(flashEnabled = flashForCallsEnabled)
                    }
                    if (data.containsKey(LocalCallIpc.KEY_FULLSCREEN_CALLER_ID)) {
                        fullscreenCallerIdEnabled = data.getBoolean(LocalCallIpc.KEY_FULLSCREEN_CALLER_ID, true)
                        persistServicePrefs(fullscreenCallerId = fullscreenCallerIdEnabled)
                    }
                    applyNoiseBundlePrefs(data)
                }
            }
        }
    }

    private val watchdogRunnable = object : Runnable {
        override fun run() {
            if (!explicitlyStopped) {
                engine.refreshPassiveListeners()
                engine.enforceMemoryBudget(aggressive = engine.session.value == null && clients.isEmpty())
                serviceHandler.postDelayed(this, WATCHDOG_INTERVAL_MS)
            }
        }
    }

    private val releaseScreenWakeRunnable = Runnable {
        releaseScreenWakeLock()
    }

    private fun runWakeLaunchRetry(forceFullScreenAlert: Boolean) {
        val current = engine.session.value ?: return
        val lockedOrOff = LockscreenDialerHelper.isDeviceLockedOrScreenOff(this)
        val screenOff = LockscreenDialerHelper.isScreenOff(this)
        if (current.direction == LocalCallDirection.INCOMING &&
            current.phase == LocalCallPhase.RINGING &&
            (lockedOrOff || screenOff || fullscreenCallerIdEnabled)
        ) {
            if (lockedOrOff || screenOff) {
                wakeScreenForIncomingCall()
            }
            val openPending = postIncomingRingNotification(
                current,
                forceFullScreenAlert = forceFullScreenAlert && (lockedOrOff || screenOff)
            )
            launchCallSessionOrSendPending(current, openPending)
        }
    }

    private val postWakeLaunchRetryRunnable = Runnable {
        runWakeLaunchRetry(forceFullScreenAlert = false)
    }

    private val secondaryWakeLaunchRetryRunnable = Runnable {
        runWakeLaunchRetry(forceFullScreenAlert = true)
    }

    private val serviceMessenger = Messenger(serviceHandler)

    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE)
        flashForCallsEnabled = prefs.getBoolean(LocalCallIpc.PREF_FLASH_ENABLED, true)
        fullscreenCallerIdEnabled = prefs.getBoolean(LocalCallIpc.PREF_FULLSCREEN_CALLER_ID, true)
        engine = LocalCallEngine(applicationContext)
        val savedNoiseEnabled = prefs.getBoolean(LocalCallIpc.PREF_AI_NOISE_ENABLED, true)
        val savedNoiseLevel = runCatching {
            NoiseSuppressionLevel.valueOf(prefs.getString(LocalCallIpc.PREF_AI_NOISE_LEVEL, null) ?: "STRONG")
        }.getOrDefault(NoiseSuppressionLevel.STRONG)
        val savedVoicePreset = runCatching {
            VoiceExtrasPreset.valueOf(prefs.getString(LocalCallIpc.PREF_AI_VOICE_PRESET, null) ?: "NATURAL")
        }.getOrDefault(VoiceExtrasPreset.NATURAL)
        engine.updateNoiseCancellation(savedNoiseEnabled, savedNoiseLevel, savedVoicePreset)
        engine.onIncomingLocalRing = { incoming ->
            serviceHandler.post { handleIncomingLocalRing(incoming) }
        }
        engine.onLocalStatusMessage = { status ->
            serviceHandler.post {
                broadcastBundle(
                    LocalCallIpc.EVENT_STATUS_MESSAGE,
                    Bundle().apply { putString(LocalCallIpc.KEY_MESSAGE, status) }
                )
            }
        }
        engine.onSessionChanged = { session ->
            serviceHandler.post { handleSessionUpdated(session) }
        }
        engine.onSetupPromptChanged = { prompt ->
            serviceHandler.post {
                broadcastBundle(LocalCallIpc.EVENT_SETUP_PROMPT, LocalCallIpc.encodePrompt(prompt))
            }
        }
        engine.onRemoteVideoFrame = { frameBytes ->
            if (clients.isNotEmpty()) {
                serviceHandler.post {
                    if (clients.isNotEmpty()) {
                        broadcastBundle(
                            LocalCallIpc.EVENT_REMOTE_VIDEO_FRAME,
                            Bundle().apply { putByteArray(LocalCallIpc.KEY_VIDEO_FRAME, frameBytes) }
                        )
                    }
                }
            }
        }
        engine.onRemoteTranslation = { packet ->
            serviceHandler.post {
                if (clients.isNotEmpty()) {
                    broadcastBundle(
                        LocalCallIpc.EVENT_REMOTE_TRANSLATION,
                        LocalCallIpc.encodeTranslation(packet)
                    )
                }
            }
        }
        engine.onRegisteredPeersChanged = { peers ->
            serviceHandler.post {
                if (clients.isNotEmpty()) {
                    broadcastBundle(
                        LocalCallIpc.EVENT_REGISTERED_PEERS,
                        LocalCallIpc.encodePeerList(peers)
                    )
                }
            }
        }

        cleanupLegacyIdleChannelsAndNotifications()
        getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(LocalCallIpc.PREF_BG_BLOCKED_BY_OS, false).apply()
        registerSystemListeners()
        engine.startPassiveListeners()
        engine.publishRegisteredPeers()
        if (isBackgroundListenerEnabled()) {
            LocalCallKeepAliveJobService.schedulePeriodicKeepAlive(this)
        }
        serviceHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS)
    }

    private fun applyNoiseBundlePrefs(data: Bundle) {
        val hasEnabled = data.containsKey(LocalCallIpc.KEY_AI_NOISE_ENABLED)
        val hasLevel = data.containsKey(LocalCallIpc.KEY_AI_NOISE_LEVEL)
        val hasPreset = data.containsKey(LocalCallIpc.KEY_AI_VOICE_PRESET)
        if (!hasEnabled && !hasLevel && !hasPreset) return
        val prefs = getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE)
        val enabled = if (hasEnabled) {
            data.getBoolean(LocalCallIpc.KEY_AI_NOISE_ENABLED, true)
        } else {
            prefs.getBoolean(LocalCallIpc.PREF_AI_NOISE_ENABLED, true)
        }
        val levelName = if (hasLevel) {
            data.getString(LocalCallIpc.KEY_AI_NOISE_LEVEL)
        } else {
            prefs.getString(LocalCallIpc.PREF_AI_NOISE_LEVEL, null)
        }
        val presetName = if (hasPreset) {
            data.getString(LocalCallIpc.KEY_AI_VOICE_PRESET)
        } else {
            prefs.getString(LocalCallIpc.PREF_AI_VOICE_PRESET, null)
        }
        val level = runCatching { NoiseSuppressionLevel.valueOf(levelName ?: "STRONG") }
            .getOrDefault(NoiseSuppressionLevel.STRONG)
        val preset = runCatching { VoiceExtrasPreset.valueOf(presetName ?: "NATURAL") }
            .getOrDefault(VoiceExtrasPreset.NATURAL)
        engine.updateNoiseCancellation(enabled, level, preset)
        persistServicePrefs(
            aiNoiseEnabled = if (hasEnabled) enabled else null,
            aiNoiseLevel = if (hasLevel) level.name else null,
            aiVoicePreset = if (hasPreset) preset.name else null
        )
    }

    private fun persistServicePrefs(
        bgEnabled: Boolean? = null,
        flashEnabled: Boolean? = null,
        fullscreenCallerId: Boolean? = null,
        aiNoiseEnabled: Boolean? = null,
        aiNoiseLevel: String? = null,
        aiVoicePreset: String? = null
    ) {
        runCatching {
            val prefs = getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE)
            val editor = prefs.edit()
            if (bgEnabled != null) editor.putBoolean(LocalCallIpc.PREF_BG_ENABLED, bgEnabled)
            if (flashEnabled != null) editor.putBoolean(LocalCallIpc.PREF_FLASH_ENABLED, flashEnabled)
            if (fullscreenCallerId != null) editor.putBoolean(LocalCallIpc.PREF_FULLSCREEN_CALLER_ID, fullscreenCallerId)
            if (aiNoiseEnabled != null) editor.putBoolean(LocalCallIpc.PREF_AI_NOISE_ENABLED, aiNoiseEnabled)
            if (aiNoiseLevel != null) editor.putString(LocalCallIpc.PREF_AI_NOISE_LEVEL, aiNoiseLevel)
            if (aiVoicePreset != null) editor.putString(LocalCallIpc.PREF_AI_VOICE_PRESET, aiVoicePreset)
            editor.apply()
        }
    }

    private fun handleSessionUpdated(session: LocalCallSessionState?) {
        broadcastBundle(LocalCallIpc.EVENT_SESSION_STATE, LocalCallIpc.encodeSession(session))
        when {
            session == null -> {
                stopAlertsAndCancelRingNotification()
                demoteForegroundToIdleListener()
                feedbackHelper?.release()
                feedbackHelper = null
                releaseScreenWakeLock()
                engine.enforceMemoryBudget(aggressive = clients.isEmpty())
            }

            session.direction == LocalCallDirection.INCOMING && session.phase == LocalCallPhase.RINGING -> {
                // Incoming ringtone + CallStyle.forIncomingCall managed by handleIncomingLocalRing
            }

            session.phase == LocalCallPhase.CONNECTED -> {
                feedbackHelper?.stopAllIncomingAlerts()
                releaseScreenWakeLock()
                postOngoingLocalCallNotification(session, includeMicrophone = true)
            }

            else -> {
                feedbackHelper?.stopAllIncomingAlerts()
                releaseScreenWakeLock()
                postOngoingLocalCallNotification(session, includeMicrophone = false)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        explicitlyStopped = false
        when (intent?.action) {
            LocalCallIpc.ACTION_START_LISTENER -> {
                persistServicePrefs(bgEnabled = true)
                LocalCallKeepAliveJobService.schedulePeriodicKeepAlive(this)
                engine.startPassiveListeners()
                engine.refreshPassiveListeners()
            }

            LocalCallIpc.ACTION_STOP_LISTENER -> {
                persistServicePrefs(bgEnabled = false)
                LocalCallKeepAliveJobService.cancelAll(this)
                if (engine.session.value == null) {
                    explicitlyStopped = true
                    cancelWatchdogRestartAlarm()
                    serviceHandler.removeCallbacks(watchdogRunnable)
                    stopAlertsAndCancelRingNotification()
                    demoteForegroundToIdleListener()
                    stopSelf()
                    return START_NOT_STICKY
                }
            }

            LocalCallIpc.ACTION_ANSWER_LOCAL_CALL -> {
                stopAlertsAndCancelRingNotification()
                engine.answerIncomingLocalCall()
            }

            LocalCallIpc.ACTION_DECLINE_LOCAL_CALL -> {
                stopAlertsAndCancelRingNotification()
                engine.declineIncomingLocalCall()
            }

            LocalCallIpc.ACTION_END_LOCAL_CALL -> {
                stopAlertsAndCancelRingNotification()
                engine.endLocalCall()
            }

            LocalCallIpc.ACTION_WATCHDOG_PING -> {
                engine.startPassiveListeners()
                engine.refreshPassiveListeners()
            }

            else -> {
                // Covers null Intent sticky redelivery after OS/OEM process kill
                if (isBackgroundListenerEnabled()) {
                    LocalCallKeepAliveJobService.schedulePeriodicKeepAlive(this)
                }
                engine.startPassiveListeners()
                engine.refreshPassiveListeners()
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder {
        explicitlyStopped = false
        engine.startPassiveListeners()
        return serviceMessenger.binder
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Deliberately keep :localcall alive when Recents / "Clear All Apps" runs.
        // Schedule staggered post-kill restart waves AFTER XOS 13 Clear All finishes sweeping.
        if (explicitlyStopped || !isBackgroundListenerEnabled()) return
        engine.startPassiveListeners()
        engine.refreshPassiveListeners()
        engine.enforceMemoryBudget(aggressive = engine.session.value == null)
        triggerBackgroundSelfRestart(delayMs = 2_000L, sendImmediateBroadcast = false)
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (engine.session.value == null) {
            feedbackHelper?.release()
            feedbackHelper = null
        }
        engine.enforceMemoryBudget(aggressive = level >= TRIM_MEMORY_BACKGROUND)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (engine.session.value == null) {
            feedbackHelper?.release()
            feedbackHelper = null
        }
        engine.enforceMemoryBudget(aggressive = true)
    }

    override fun onDestroy() {
        val shouldRestart = !explicitlyStopped && isBackgroundListenerEnabled()
        serviceHandler.removeCallbacks(watchdogRunnable)
        serviceHandler.removeCallbacks(releaseScreenWakeRunnable)
        serviceHandler.removeCallbacks(postWakeLaunchRetryRunnable)
        serviceHandler.removeCallbacks(secondaryWakeLaunchRetryRunnable)
        unregisterSystemListeners()
        stopAlertsAndCancelRingNotification()
        demoteForegroundToIdleListener()
        releaseScreenWakeLock()
        feedbackHelper?.release()
        feedbackHelper = null
        engine.release()
        clients.clear()
        if (shouldRestart) {
            triggerBackgroundSelfRestart(delayMs = 1_200L, sendImmediateBroadcast = true)
        }
        super.onDestroy()
    }

    private fun isBackgroundListenerEnabled(): Boolean {
        return getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(LocalCallIpc.PREF_BG_ENABLED, true)
    }

    private fun demoteForegroundToIdleListener() {
        if (foregroundStarted) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } else {
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                }
            }
        }
        foregroundStarted = false
        foregroundMicAttached = false
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(RING_NOTIF_ID)
            nm?.cancel(IDLE_NOTIF_ID)
        }
    }

    private fun ensureCallForegroundStarted(
        notification: Notification,
        includeMicrophone: Boolean
    ): Boolean {
        val wantMic = includeMicrophone &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (foregroundStarted && foregroundMicAttached == wantMic) return false

        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val hasBtConnect = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED
                var fgsType = if (hasBtConnect) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                }
                if (wantMic) {
                    fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                startForeground(RING_NOTIF_ID, notification, fgsType)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                if (wantMic) {
                    fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                startForeground(RING_NOTIF_ID, notification, fgsType)
            } else {
                startForeground(RING_NOTIF_ID, notification)
            }
            true
        }.getOrElse {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                runCatching {
                    startForeground(RING_NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                    true
                }.getOrDefault(false)
            } else {
                false
            }
        }
        if (started) {
            foregroundStarted = true
            foregroundMicAttached = wantMic
        }
        return started
    }

    private fun registerSystemListeners() {
        runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            connectivityManager = cm
            if (cm != null && ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_NETWORK_STATE) == PackageManager.PERMISSION_GRANTED) {
                val request = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build()
                val cb = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        serviceHandler.post { engine.refreshPassiveListeners() }
                    }

                    override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                        serviceHandler.post { engine.refreshPassiveListeners() }
                    }

                    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                        serviceHandler.post { engine.refreshPassiveListeners() }
                    }
                }
                wifiNetworkCallback = cb
                cm.registerNetworkCallback(request, cb)
            }
        }

        runCatching {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    serviceHandler.post { engine.refreshPassiveListeners() }
                }
            }
            val filter = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
            systemStateReceiver = receiver
        }
    }

    private fun unregisterSystemListeners() {
        wifiNetworkCallback?.let { cb ->
            runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
        }
        wifiNetworkCallback = null
        systemStateReceiver?.let { r ->
            runCatching { unregisterReceiver(r) }
        }
        systemStateReceiver = null
    }

    private fun triggerBackgroundSelfRestart(delayMs: Long, sendImmediateBroadcast: Boolean) {
        if (sendImmediateBroadcast) {
            runCatching {
                sendBroadcast(
                    Intent(this, LocalCallBootReceiver::class.java).apply {
                        action = LocalCallIpc.ACTION_RESTART_LISTENER
                    }
                )
            }
        }
        scheduleWatchdogRestartAlarm(delayMs, WATCHDOG_REQ_CODE)
        scheduleWatchdogRestartAlarm((delayMs + 5_500L).coerceAtLeast(7_500L), WATCHDOG_REQ_CODE_SECONDARY)
        LocalCallKeepAliveJobService.scheduleImmediateRestart(applicationContext, delayMs)
        LocalCallKeepAliveJobService.schedulePeriodicKeepAlive(applicationContext)
    }

    private fun scheduleWatchdogRestartAlarm(delayMs: Long = 2_000L, requestCode: Int = WATCHDOG_REQ_CODE) {
        val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = watchdogPendingIntent(requestCode) ?: return
        val triggerAt = SystemClock.elapsedRealtime() + delayMs
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            runCatching { am.canScheduleExactAlarms() }.getOrDefault(false)
        runCatching {
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending)
            }
        }.onFailure {
            runCatching {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending)
            }
        }
    }

    private fun cancelWatchdogRestartAlarm() {
        val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        watchdogPendingIntent(WATCHDOG_REQ_CODE)?.let { runCatching { am.cancel(it) } }
        watchdogPendingIntent(WATCHDOG_REQ_CODE_SECONDARY)?.let { runCatching { am.cancel(it) } }
    }

    private fun watchdogPendingIntent(requestCode: Int = WATCHDOG_REQ_CODE): PendingIntent? {
        val intent = Intent(this, LocalCallBootReceiver::class.java).apply {
            action = LocalCallIpc.ACTION_RESTART_LISTENER
        }
        return PendingIntent.getBroadcast(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun handleIncomingLocalRing(incoming: LocalCallSessionState) {
        // Wake display FIRST so Android 13 / Infinix XOS 13 panel controller is already powering on
        // before SystemUI evaluates fullScreenIntent or CallSessionActivity window flags.
        wakeScreenForIncomingCall()
        val helper = feedbackHelper ?: DialerFeedbackHelper(applicationContext).also { feedbackHelper = it }
        helper.startIncomingRingtoneAndVibration()
        if (flashForCallsEnabled) {
            helper.startFlashForIncomingCall()
        }
        val openPending = postIncomingRingNotification(incoming, forceFullScreenAlert = true)
        maybeLaunchIncomingCallUiDirectly(incoming, openPending)
    }

    @Suppress("DEPRECATION")
    private fun wakeScreenForIncomingCall() {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        runCatching {
            if (screenWakeLock == null) {
                screenWakeLock = runCatching {
                    pm.newWakeLock(
                        PowerManager.FULL_WAKE_LOCK or
                            PowerManager.ACQUIRE_CAUSES_WAKEUP,
                        "SuferLocal:IncomingScreenWake"
                    )
                }.getOrElse {
                    runCatching {
                        pm.newWakeLock(
                            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                                PowerManager.ACQUIRE_CAUSES_WAKEUP,
                            "SuferLocal:IncomingScreenWake"
                        )
                    }.getOrElse {
                        pm.newWakeLock(
                            PowerManager.PARTIAL_WAKE_LOCK,
                            "SuferLocal:IncomingScreenWake"
                        )
                    }
                }.apply { setReferenceCounted(false) }
            }
            screenWakeLock?.acquire(INCOMING_WAKE_TIMEOUT_MS)
            serviceHandler.removeCallbacks(releaseScreenWakeRunnable)
            serviceHandler.postDelayed(releaseScreenWakeRunnable, INCOMING_WAKE_TIMEOUT_MS)
        }
    }

    private fun releaseScreenWakeLock() {
        runCatching {
            if (screenWakeLock?.isHeld == true) screenWakeLock?.release()
        }
    }

    private fun maybeLaunchIncomingCallUiDirectly(
        incoming: LocalCallSessionState,
        openPending: PendingIntent?
    ) {
        val lockedOrScreenOff = LockscreenDialerHelper.isDeviceLockedOrScreenOff(this)
        val notifDenied = !LockscreenDialerHelper.hasPostNotificationsPermission(this)
        val channelDegraded = !LockscreenDialerHelper.isNotificationChannelHighImportance(this, RING_CHANNEL_ID)
        val fsiDisallowed = !LockscreenDialerHelper.canUseFullScreenIntentCompat(this)
        // Exact WhatsApp behavior when unlocked & POPUP mode: heads-up CallStyle notification;
        // on Lockscreen / Screen Off (or Fullscreen mode / blocked FSI), wake directly into CallSessionActivity.
        if (lockedOrScreenOff || notifDenied || channelDegraded || fsiDisallowed || fullscreenCallerIdEnabled) {
            launchCallSessionOrSendPending(incoming, openPending)
            serviceHandler.removeCallbacks(postWakeLaunchRetryRunnable)
            serviceHandler.removeCallbacks(secondaryWakeLaunchRetryRunnable)
            serviceHandler.postDelayed(postWakeLaunchRetryRunnable, WAKE_LAUNCH_RETRY_DELAY_MS)
            serviceHandler.postDelayed(secondaryWakeLaunchRetryRunnable, WAKE_LAUNCH_SECONDARY_RETRY_MS)
        }
    }

    private fun launchCallSessionOrSendPending(
        session: LocalCallSessionState,
        openPending: PendingIntent?
    ) {
        val started = runCatching {
            startActivity(buildCallSessionIntent(LocalCallIpc.ACTION_OPEN_LOCAL_CALL, session))
            true
        }.getOrDefault(false)
        if (!started && openPending != null) {
            runCatching { openPending.send() }
        }
    }

    private fun buildCallSessionIntent(
        action: String,
        session: LocalCallSessionState,
        wakeNonce: Long = 0L
    ): Intent {
        return Intent(this, CallSessionActivity::class.java).apply {
            this.action = action
            putExtra(LocalCallIpc.KEY_CALL_ID, session.callId)
            putExtra(LocalCallIpc.KEY_PEER_NAME, session.peerName)
            putExtra(LocalCallIpc.KEY_PHONE_NUMBER, session.phoneNumber)
            putExtra(LocalCallIpc.KEY_TRANSPORT, session.transport.name)
            putExtra(LocalCallIpc.KEY_IS_VIDEO, session.isVideoCall)
            if (wakeNonce != 0L) {
                putExtra("com.sufer.callservice.local.WAKE_NONCE", wakeNonce)
            }
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                Intent.FLAG_ACTIVITY_NO_USER_ACTION
        }
    }

    private fun stopAlertsAndCancelRingNotification() {
        serviceHandler.removeCallbacks(postWakeLaunchRetryRunnable)
        serviceHandler.removeCallbacks(secondaryWakeLaunchRetryRunnable)
        serviceHandler.removeCallbacks(releaseScreenWakeRunnable)
        feedbackHelper?.stopAllIncomingAlerts()
        releaseScreenWakeLock()
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(RING_NOTIF_ID)
        }
    }

    private fun cleanupLegacyIdleChannelsAndNotifications() {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.cancel(IDLE_NOTIF_ID)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.deleteNotificationChannel(LEGACY_IDLE_CHANNEL_ID)
                nm.deleteNotificationChannel(IDLE_CHANNEL_ID)
                nm.deleteNotificationChannel(LEGACY_RING_CHANNEL_ID)
            }
        }
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        // Ensure legacy idle channels never linger on upgrades
        runCatching { nm.deleteNotificationChannel(LEGACY_IDLE_CHANNEL_ID) }
        runCatching { nm.deleteNotificationChannel(IDLE_CHANNEL_ID) }
        runCatching { nm.deleteNotificationChannel(LEGACY_RING_CHANNEL_ID) }

        if (nm.getNotificationChannel(RING_CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    RING_CHANNEL_ID,
                    "Incoming Local Calls",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Incoming Wi-Fi and Bluetooth local call full-screen wake"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setBypassDnd(true)
                    enableLights(true)
                    setShowBadge(true)
                    setSound(null, null)
                }
            )
        }
        if (nm.getNotificationChannel(ONGOING_CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    ONGOING_CHANNEL_ID,
                    "Ongoing Local Calls",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Active local call controls"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setSound(null, null)
                }
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun postIncomingRingNotification(
        session: LocalCallSessionState,
        forceFullScreenAlert: Boolean = true
    ): PendingIntent? {
        val wakeNonce = SystemClock.elapsedRealtime()
        val openPending = PendingIntent.getActivity(
            this,
            RING_NOTIF_ID,
            buildCallSessionIntent(LocalCallIpc.ACTION_OPEN_LOCAL_CALL, session, wakeNonce = wakeNonce),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        runCatching {
            ensureChannels()
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return openPending
            val answerPending = PendingIntent.getActivity(
                this,
                RING_NOTIF_ID + 1,
                buildCallSessionIntent(LocalCallIpc.ACTION_ANSWER_LOCAL_CALL, session, wakeNonce = wakeNonce),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val declinePending = PendingIntent.getService(
                this,
                RING_NOTIF_ID + 2,
                Intent(this, LocalCallListenerService::class.java).setAction(LocalCallIpc.ACTION_DECLINE_LOCAL_CALL),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val callerName = session.peerName.ifBlank { "Local Caller" }
            val callerPerson = Person.Builder()
                .setName(callerName)
                .setImportant(true)
                .build()

            val transportLabel = when {
                session.isVideoCall && session.transport == LocalCallTransport.WIFI_LAN ->
                    "End-to-end encrypted · Wi-Fi Video Call"
                session.isVideoCall ->
                    "End-to-end encrypted · Bluetooth Video Call"
                session.transport == LocalCallTransport.WIFI_LAN ->
                    "End-to-end encrypted · Wi-Fi Local Call"
                else ->
                    "End-to-end encrypted · Bluetooth Local Call"
            }

            // Do NOT call .setSilent(true): Android 13 / Infinix XOS 13 suppresses heads-up and
            // fullScreenIntent wake when setSilent(true) is applied. Audio is silenced on the channel.
            val builder = NotificationCompat.Builder(this, RING_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.sym_call_incoming)
                .setContentTitle(callerName)
                .setContentText(transportLabel)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setDefaults(0)
                .setSound(null)
                .setOnlyAlertOnce(!forceFullScreenAlert)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(openPending)
                .addPerson(callerPerson)
                .setStyle(NotificationCompat.CallStyle.forIncomingCall(callerPerson, declinePending, answerPending))

            if (LockscreenDialerHelper.canUseFullScreenIntentCompat(this)) {
                builder.setFullScreenIntent(openPending, true)
            }

            val notif = builder.build()
            val promotedNow = ensureCallForegroundStarted(notif, includeMicrophone = false)

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                if (forceFullScreenAlert && !promotedNow) {
                    runCatching { nm.cancel(RING_NOTIF_ID) }
                }
                if (!promotedNow || forceFullScreenAlert) {
                    nm.notify(RING_NOTIF_ID, notif)
                }
            }
        }
        return openPending
    }

    @SuppressLint("MissingPermission")
    private fun postOngoingLocalCallNotification(
        session: LocalCallSessionState,
        includeMicrophone: Boolean
    ) {
        runCatching {
            ensureChannels()
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val openPending = PendingIntent.getActivity(
                this,
                RING_NOTIF_ID,
                buildCallSessionIntent(LocalCallIpc.ACTION_OPEN_LOCAL_CALL, session),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val hangupPending = PendingIntent.getService(
                this,
                RING_NOTIF_ID + 3,
                Intent(this, LocalCallListenerService::class.java).setAction(LocalCallIpc.ACTION_END_LOCAL_CALL),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val callerName = session.peerName.ifBlank { "Local Caller" }
            val callerPerson = Person.Builder()
                .setName(callerName)
                .setImportant(true)
                .build()
            val subtitle = when (session.phase) {
                LocalCallPhase.DISCOVERING -> session.statusDetail.ifBlank { "Connecting locally…" }
                LocalCallPhase.RINGING -> if (session.isVideoCall) "Ringing local video…" else "Ringing locally…"
                LocalCallPhase.CONNECTED -> when {
                    session.isVideoCall && session.transport == LocalCallTransport.WIFI_LAN -> "Wi-Fi Local Video"
                    session.isVideoCall -> "Bluetooth Local Video"
                    session.transport == LocalCallTransport.WIFI_LAN -> "Wi-Fi Local Call"
                    else -> "Bluetooth Local Call"
                }
            }
            val notif = NotificationCompat.Builder(this, ONGOING_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_phone_call)
                .setContentTitle(callerName)
                .setContentText(subtitle)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setOngoing(true)
                .setUsesChronometer(session.phase == LocalCallPhase.CONNECTED)
                .setContentIntent(openPending)
                .addPerson(callerPerson)
                .setStyle(NotificationCompat.CallStyle.forOngoingCall(callerPerson, hangupPending))
                .build()

            ensureCallForegroundStarted(notif, includeMicrophone = includeMicrophone)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                nm.notify(RING_NOTIF_ID, notif)
            }
        }
    }

    private fun broadcastBundle(what: Int, bundle: Bundle) {
        if (clients.isEmpty()) return
        val dead = ArrayList<Messenger>(1)
        for (client in clients) {
            if (!sendToClient(client, what, Bundle(bundle))) {
                dead.add(client)
            }
        }
        clients.removeAll(dead)
    }

    private fun sendToClient(client: Messenger, what: Int, bundle: Bundle): Boolean {
        return runCatching {
            val m = Message.obtain(null, what)
            m.data = bundle
            client.send(m)
            true
        }.getOrDefault(false)
    }

    companion object {
        private const val LEGACY_IDLE_CHANNEL_ID = "sufer_local_call_listener"
        private const val LEGACY_RING_CHANNEL_ID = "sufer_local_incoming_call"
        private const val IDLE_CHANNEL_ID = "sufer_local_listener_silent_v2"
        internal const val RING_CHANNEL_ID = "sufer_local_incoming_call_v2"
        private const val ONGOING_CHANNEL_ID = "sufer_local_ongoing_call"
        private const val IDLE_NOTIF_ID = 9400
        private const val RING_NOTIF_ID = 9402
        private const val WATCHDOG_REQ_CODE = 9409
        private const val WATCHDOG_REQ_CODE_SECONDARY = 9410
        private const val WATCHDOG_INTERVAL_MS = 25_000L
        private const val INCOMING_WAKE_TIMEOUT_MS = 35_000L
        private const val WAKE_LAUNCH_RETRY_DELAY_MS = 220L
        private const val WAKE_LAUNCH_SECONDARY_RETRY_MS = 900L
    }
}
