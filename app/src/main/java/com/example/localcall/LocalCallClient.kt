package com.example.localcall

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import com.example.audio.NoiseSuppressionLevel
import com.example.data.preferences.VoiceExtrasPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * UI-process IPC client for [LocalCallListenerService] running in `android:process=":localcall"`.
 * Unbinding when the main app closes or is cleared from Recents deliberately leaves the
 * lightweight `:localcall` service running unless explicitly stopped.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalCallClient(private val context: Context) {

    private val appContext = context.applicationContext
    private val decodeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

    private val _session = MutableStateFlow<LocalCallSessionState?>(null)
    val session: StateFlow<LocalCallSessionState?> = _session.asStateFlow()

    private val _sessionSyncEpoch = MutableStateFlow(0)
    val sessionSyncEpoch: StateFlow<Int> = _sessionSyncEpoch.asStateFlow()

    private val _setupPrompt = MutableStateFlow<LocalCallSetupPrompt?>(null)
    val setupPrompt: StateFlow<LocalCallSetupPrompt?> = _setupPrompt.asStateFlow()

    private val _remoteVideoFrame = MutableStateFlow<ImageBitmap?>(null)
    val remoteVideoFrame: StateFlow<ImageBitmap?> = _remoteVideoFrame.asStateFlow()

    private val _remoteTranslations = MutableSharedFlow<RemoteTranslationPacket>(extraBufferCapacity = 24)
    val remoteTranslations: SharedFlow<RemoteTranslationPacket> = _remoteTranslations.asSharedFlow()

    private val _registeredPeers = MutableStateFlow<List<LocalPeerDevice>>(emptyList())
    val registeredPeers: StateFlow<List<LocalPeerDevice>> = _registeredPeers.asStateFlow()

    var onLocalStatusMessage: ((String) -> Unit)? = null

    @Volatile
    private var serviceMessenger: Messenger? = null
    @Volatile
    private var isBound: Boolean = false
    @Volatile
    private var lastFlashForCalls: Boolean = true
    @Volatile
    private var lastFullscreenCallerId: Boolean = true
    @Volatile
    private var lastNoiseEnabled: Boolean = true
    @Volatile
    private var lastNoiseLevelName: String = NoiseSuppressionLevel.STRONG.name
    @Volatile
    private var lastVoicePresetName: String = VoiceExtrasPreset.NATURAL.name
    private val pendingVideoFrame = AtomicReference<ByteArray?>(null)
    private val videoDecodeRunning = AtomicBoolean(false)
    private val useCompactVideoBitmap: Boolean by lazy {
        runCatching {
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            if (am?.isLowRamDevice == true) return@runCatching true
            if (am != null) {
                val info = android.app.ActivityManager.MemoryInfo()
                am.getMemoryInfo(info)
                val totalRamMb = info.totalMem / (1024L * 1024L)
                if (totalRamMb in 1L..4600L) return@runCatching true
            }
            false
        }.getOrDefault(false)
    }
    private val crispDecodeOptions = BitmapFactory.Options().apply {
        inPreferredConfig = if (useCompactVideoBitmap) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        inScaled = false
    }

    private val pendingQueue = ArrayDeque<Pair<Int, Bundle>>()

    private val clientHandler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            val data = msg.data ?: return
            when (msg.what) {
                LocalCallIpc.EVENT_SESSION_STATE -> {
                    val decoded = LocalCallIpc.decodeSession(data)
                    _session.value = decoded
                    _sessionSyncEpoch.value = _sessionSyncEpoch.value + 1
                    if (decoded == null || !decoded.isRemoteVideoEnabled) {
                        pendingVideoFrame.set(null)
                        _remoteVideoFrame.value = null
                    }
                }
                LocalCallIpc.EVENT_SETUP_PROMPT -> {
                    _setupPrompt.value = LocalCallIpc.decodePrompt(data)
                }
                LocalCallIpc.EVENT_STATUS_MESSAGE -> {
                    val text = data.getString(LocalCallIpc.KEY_MESSAGE).orEmpty()
                    if (text.isNotBlank()) {
                        onLocalStatusMessage?.invoke(text)
                    }
                }
                LocalCallIpc.EVENT_REMOTE_VIDEO_FRAME -> {
                    val bytes = data.getByteArray(LocalCallIpc.KEY_VIDEO_FRAME)
                    if (bytes == null || bytes.isEmpty()) {
                        pendingVideoFrame.set(null)
                        _remoteVideoFrame.value = null
                    } else {
                        pendingVideoFrame.set(bytes)
                        scheduleVideoDecode()
                    }
                }
                LocalCallIpc.EVENT_REMOTE_TRANSLATION -> {
                    LocalCallIpc.decodeTranslation(data)?.let { packet ->
                        _remoteTranslations.tryEmit(packet)
                    }
                }
                LocalCallIpc.EVENT_REGISTERED_PEERS -> {
                    _registeredPeers.value = LocalCallIpc.decodePeerList(data)
                }
            }
        }
    }

    private val clientMessenger = Messenger(clientHandler)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val messenger = service?.let { Messenger(it) } ?: return
            serviceMessenger = messenger
            sendRaw(
                LocalCallIpc.MSG_REGISTER_CLIENT,
                Bundle().apply {
                    putBoolean(LocalCallIpc.KEY_FLASH_FOR_CALLS, lastFlashForCalls)
                    putBoolean(LocalCallIpc.KEY_FULLSCREEN_CALLER_ID, lastFullscreenCallerId)
                    putBoolean(LocalCallIpc.KEY_AI_NOISE_ENABLED, lastNoiseEnabled)
                    putString(LocalCallIpc.KEY_AI_NOISE_LEVEL, lastNoiseLevelName)
                    putString(LocalCallIpc.KEY_AI_VOICE_PRESET, lastVoicePresetName)
                },
                withReplyTo = true
            )
            synchronized(pendingQueue) {
                while (pendingQueue.isNotEmpty()) {
                    val (what, bundle) = pendingQueue.removeFirst()
                    sendRaw(what, bundle, withReplyTo = false)
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            serviceMessenger = null
        }

        override fun onBindingDied(name: ComponentName?) {
            serviceMessenger = null
            isBound = false
        }
    }

    fun isServiceConnected(): Boolean = serviceMessenger != null

    fun startPassiveListeners(keepBackgroundAlive: Boolean = true) {
        val intent = Intent(appContext, LocalCallListenerService::class.java).apply {
            action = LocalCallIpc.ACTION_START_LISTENER
        }
        if (keepBackgroundAlive) {
            runCatching { appContext.startService(intent) }
            LocalCallKeepAliveJobService.schedulePeriodicKeepAlive(appContext)
        }
        ensureBound()
        sendCommand(LocalCallIpc.MSG_START_PASSIVE)
    }

    fun setKeepBackgroundAlive(enabled: Boolean) {
        if (enabled) {
            startPassiveListeners(keepBackgroundAlive = true)
        } else {
            LocalCallKeepAliveJobService.cancelAll(appContext)
            val stopIntent = Intent(appContext, LocalCallListenerService::class.java).apply {
                action = LocalCallIpc.ACTION_STOP_LISTENER
            }
            runCatching { appContext.startService(stopIntent) }
        }
    }

    fun updateFlashForCalls(flashForCalls: Boolean) {
        lastFlashForCalls = flashForCalls
        sendCommand(
            LocalCallIpc.MSG_UPDATE_PREFS,
            Bundle().apply { putBoolean(LocalCallIpc.KEY_FLASH_FOR_CALLS, flashForCalls) }
        )
    }

    fun updateFullscreenCallerId(fullscreenCallerId: Boolean) {
        lastFullscreenCallerId = fullscreenCallerId
        sendCommand(
            LocalCallIpc.MSG_UPDATE_PREFS,
            Bundle().apply { putBoolean(LocalCallIpc.KEY_FULLSCREEN_CALLER_ID, fullscreenCallerId) }
        )
    }

    fun updateNoiseConfig(
        enabled: Boolean,
        level: NoiseSuppressionLevel,
        preset: VoiceExtrasPreset
    ) {
        lastNoiseEnabled = enabled
        lastNoiseLevelName = level.name
        lastVoicePresetName = preset.name
        sendCommand(
            LocalCallIpc.MSG_UPDATE_PREFS,
            Bundle().apply {
                putBoolean(LocalCallIpc.KEY_AI_NOISE_ENABLED, enabled)
                putString(LocalCallIpc.KEY_AI_NOISE_LEVEL, level.name)
                putString(LocalCallIpc.KEY_AI_VOICE_PRESET, preset.name)
            }
        )
    }

    fun startAutomaticLocalCall(
        contactName: String,
        phoneNumber: String,
        keepBackgroundAlive: Boolean = true,
        isVideo: Boolean = false
    ) {
        startPassiveListeners(keepBackgroundAlive = keepBackgroundAlive)
        sendCommand(
            LocalCallIpc.MSG_START_AUTO_CALL,
            Bundle().apply {
                putString(LocalCallIpc.KEY_CONTACT_NAME, contactName)
                putString(LocalCallIpc.KEY_PHONE_NUMBER, phoneNumber)
                putBoolean(LocalCallIpc.KEY_IS_VIDEO, isVideo)
            }
        )
    }

    fun setSelfPhoneNumber(phoneNumber: String) {
        if (phoneNumber.isBlank()) return
        sendCommand(
            LocalCallIpc.MSG_SET_SELF_PHONE_NUMBER,
            Bundle().apply { putString(LocalCallIpc.KEY_PHONE_NUMBER, phoneNumber) }
        )
    }

    fun setSelfPhoneNumbers(phoneNumbers: List<String>) {
        val clean = phoneNumbers.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return
        sendCommand(
            LocalCallIpc.MSG_SET_SELF_PHONE_NUMBER,
            Bundle().apply {
                putString(LocalCallIpc.KEY_PHONE_NUMBER, clean.first())
                putStringArrayList(LocalCallIpc.KEY_PHONE_NUMBERS, ArrayList(clean))
            }
        )
    }

    fun bindContactDevice(
        phoneNumber: String,
        contactName: String,
        bluetoothAddress: String,
        deviceName: String
    ) {
        sendCommand(
            LocalCallIpc.MSG_BIND_CONTACT_DEVICE,
            Bundle().apply {
                putString(LocalCallIpc.KEY_PHONE_NUMBER, phoneNumber)
                putString(LocalCallIpc.KEY_CONTACT_NAME, contactName)
                putString(LocalCallIpc.KEY_BT_ADDRESS, bluetoothAddress)
                putString(LocalCallIpc.KEY_DEVICE_NAME, deviceName)
            }
        )
    }

    fun refreshRegisteredPeers() {
        startPassiveListeners(keepBackgroundAlive = true)
        sendCommand(LocalCallIpc.MSG_REFRESH_PEERS)
    }

    fun startBluetoothCallToDevice(
        contactName: String,
        phoneNumber: String,
        bluetoothAddress: String,
        isVideo: Boolean = false
    ) {
        startPassiveListeners(keepBackgroundAlive = true)
        sendCommand(
            LocalCallIpc.MSG_START_BT_CALL,
            Bundle().apply {
                putString(LocalCallIpc.KEY_CONTACT_NAME, contactName)
                putString(LocalCallIpc.KEY_PHONE_NUMBER, phoneNumber)
                putString(LocalCallIpc.KEY_BT_ADDRESS, bluetoothAddress)
                putBoolean(LocalCallIpc.KEY_IS_VIDEO, isVideo)
            }
        )
    }

    fun dismissSetupPrompt() {
        _setupPrompt.value = null
        sendCommand(LocalCallIpc.MSG_DISMISS_PROMPT)
    }

    fun answerIncomingLocalCall() {
        sendCommand(LocalCallIpc.MSG_ANSWER_CALL)
    }

    fun declineIncomingLocalCall() {
        sendCommand(LocalCallIpc.MSG_DECLINE_CALL)
    }

    fun silenceIncomingRinger() {
        sendCommand(LocalCallIpc.MSG_SILENCE_RINGER)
    }

    fun toggleMute() {
        sendCommand(LocalCallIpc.MSG_TOGGLE_MUTE)
    }

    fun toggleSpeaker() {
        sendCommand(LocalCallIpc.MSG_TOGGLE_SPEAKER)
    }

    fun toggleRecording() {
        sendCommand(LocalCallIpc.MSG_TOGGLE_RECORDING)
    }

    fun setRecordingEnabled(enabled: Boolean) {
        sendCommand(
            LocalCallIpc.MSG_SET_RECORDING,
            Bundle().apply { putBoolean(LocalCallIpc.KEY_IS_RECORDING, enabled) }
        )
    }

    fun toggleLocalVideo(enabled: Boolean? = null) {
        val bundle = Bundle().apply {
            if (enabled != null) putBoolean(LocalCallIpc.KEY_IS_LOCAL_VIDEO, enabled)
        }
        sendCommand(LocalCallIpc.MSG_TOGGLE_LOCAL_VIDEO, bundle)
    }

    fun switchLocalCamera() {
        sendCommand(LocalCallIpc.MSG_SWITCH_CAMERA)
    }

    fun sendLocalVideoFrame(jpegBytes: ByteArray) {
        val messenger = serviceMessenger ?: return
        if (jpegBytes.isEmpty()) return
        runCatching {
            val msg = Message.obtain(null, LocalCallIpc.MSG_SEND_VIDEO_FRAME)
            msg.data = Bundle().apply { putByteArray(LocalCallIpc.KEY_VIDEO_FRAME, jpegBytes) }
            messenger.send(msg)
        }
    }

    fun sendTranslationPacket(packet: RemoteTranslationPacket) {
        sendCommand(LocalCallIpc.MSG_SEND_TRANSLATION, LocalCallIpc.encodeTranslation(packet))
    }

    fun setMicYieldedForTranslator(yielded: Boolean) {
        sendCommand(
            LocalCallIpc.MSG_SET_MIC_YIELD,
            Bundle().apply { putBoolean(LocalCallIpc.KEY_MIC_YIELDED, yielded) }
        )
    }

    private fun scheduleVideoDecode() {
        if (!videoDecodeRunning.compareAndSet(false, true)) return
        decodeScope.launch {
            try {
                while (true) {
                    val nextBytes = pendingVideoFrame.getAndSet(null) ?: break
                    try {
                        val bmp = BitmapFactory.decodeByteArray(
                            nextBytes,
                            0,
                            nextBytes.size,
                            crispDecodeOptions
                        )
                        if (bmp != null) {
                            _remoteVideoFrame.value = bmp.asImageBitmap()
                        }
                    } catch (_: OutOfMemoryError) {
                        com.example.ui.components.ContactPhotoCache.trimAll()
                        com.example.ui.components.trimContactPosterCache()
                        runCatching {
                            val fallbackOpts = BitmapFactory.Options().apply {
                                inPreferredConfig = Bitmap.Config.RGB_565
                                inSampleSize = 2
                                inScaled = false
                            }
                            BitmapFactory.decodeByteArray(nextBytes, 0, nextBytes.size, fallbackOpts)?.let {
                                _remoteVideoFrame.value = it.asImageBitmap()
                            }
                        }
                    } catch (_: Throwable) {
                    }
                }
            } finally {
                videoDecodeRunning.set(false)
                if (pendingVideoFrame.get() != null) {
                    scheduleVideoDecode()
                }
            }
        }
    }

    fun endLocalCall(reason: String? = null) {
        pendingVideoFrame.set(null)
        _remoteVideoFrame.value = null
        sendCommand(
            LocalCallIpc.MSG_END_CALL,
            Bundle().apply { if (reason != null) putString(LocalCallIpc.KEY_REASON, reason) }
        )
    }

    fun unbindKeepingServiceAlive() {
        pendingVideoFrame.set(null)
        _remoteVideoFrame.value = null
        runCatching { decodeScope.cancel() }
        if (serviceMessenger != null) {
            sendRaw(LocalCallIpc.MSG_UNREGISTER_CLIENT, Bundle(), withReplyTo = true)
        }
        if (isBound) {
            runCatching { appContext.unbindService(connection) }
            isBound = false
        }
        serviceMessenger = null
    }

    private fun ensureBound() {
        if (isBound) return
        val intent = Intent(appContext, LocalCallListenerService::class.java)
        isBound = runCatching {
            appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
    }

    private fun sendCommand(what: Int, bundle: Bundle = Bundle()) {
        ensureBound()
        val messenger = serviceMessenger
        if (messenger == null) {
            synchronized(pendingQueue) {
                if (pendingQueue.size >= 8) pendingQueue.removeFirst()
                pendingQueue.addLast(what to bundle)
            }
            return
        }
        sendRaw(what, bundle, withReplyTo = false)
    }

    private fun sendRaw(what: Int, bundle: Bundle, withReplyTo: Boolean) {
        val messenger = serviceMessenger ?: return
        runCatching {
            val msg = Message.obtain(null, what)
            msg.data = bundle
            if (withReplyTo) msg.replyTo = clientMessenger
            messenger.send(msg)
        }.onFailure {
            serviceMessenger = null
        }
    }
}
