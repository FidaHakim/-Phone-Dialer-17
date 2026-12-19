package com.example.audio

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "CallVoiceHelper"

internal interface SpeechRecognizerHandle {
    fun setRecognitionListener(listener: RecognitionListener?)
    fun startListening(intent: Intent)
    fun cancel()
    fun destroy()
}

private class AndroidSpeechRecognizerHandle(
    private val delegate: SpeechRecognizer
) : SpeechRecognizerHandle {
    override fun setRecognitionListener(listener: RecognitionListener?) {
        delegate.setRecognitionListener(listener)
    }

    override fun startListening(intent: Intent) {
        delegate.startListening(intent)
    }

    override fun cancel() {
        delegate.cancel()
    }

    override fun destroy() {
        delegate.destroy()
    }
}

internal interface SpeechRecognizerFactory {
    fun isAvailable(context: Context): Boolean
    fun create(context: Context): SpeechRecognizerHandle
    fun isOnDeviceAvailable(context: Context): Boolean = false
    fun createOnDevice(context: Context): SpeechRecognizerHandle? = null
}

private object DefaultSpeechRecognizerFactory : SpeechRecognizerFactory {
    override fun isAvailable(context: Context): Boolean =
        runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)

    override fun create(context: Context): SpeechRecognizerHandle =
        AndroidSpeechRecognizerHandle(SpeechRecognizer.createSpeechRecognizer(context))

    override fun isOnDeviceAvailable(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)

    override fun createOnDevice(context: Context): SpeechRecognizerHandle? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                AndroidSpeechRecognizerHandle(SpeechRecognizer.createOnDeviceSpeechRecognizer(context))
            }.getOrNull()
        } else null
}

class CallVoiceHelper internal constructor(
    private val context: Context,
    private val recognizerFactory: SpeechRecognizerFactory = DefaultSpeechRecognizerFactory
) {
    constructor(context: Context) : this(context, DefaultSpeechRecognizerFactory)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val utteranceCallbacks = ConcurrentHashMap<String, () -> Unit>()
    private val utteranceTimeouts = ConcurrentHashMap<String, Runnable>()
    private val sessionToken = AtomicLong(0L)

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var lastTtsInCall: Boolean? = null
    private var pendingSpeakText: String? = null
    private var pendingSpeakLanguage: String? = null
    private var pendingSpeakInCall: Boolean = false
    private var pendingSpeakOnDone: (() -> Unit)? = null
    private var pendingInitTimeoutRunnable: Runnable? = null

    private val audioManager: AudioManager? by lazy {
        runCatching { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }.getOrNull()
    }
    private var activeFocusRequest: AudioFocusRequest? = null

    private var speechRecognizer: SpeechRecognizerHandle? = null
    private var currentRecognizerLangKey: String? = null
    private var autoCycleIndex: Int = 0
    private var pendingRetryRunnable: Runnable? = null

    private var disableTiramisuAutoLangExtra: Boolean = false
    private var preferGenericLocaleTag: Boolean = false
    private var preferOnDeviceFallback: Boolean = false
    private var forceBuiltinMicFallback: Boolean = false
    private var audioErrorRetries: Int = 0
    private var busyErrorRetries: Int = 0
    private var languageErrorRetries: Int = 0

    @Volatile
    var isSpeakingTts: Boolean = false
        private set

    fun hasExternalAudioAccessoryConnected(): Boolean {
        val am = audioManager ?: return false
        return runCatching {
            val devices = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS) + am.getDevices(AudioManager.GET_DEVICES_INPUTS)
            devices.any { dev ->
                when (dev.type) {
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_USB_DEVICE,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_HEARING_AID -> true
                    AudioDeviceInfo.TYPE_BLE_HEADSET -> true
                    else -> false
                }
            }
        }.getOrDefault(false)
    }

    private fun hasWiredHeadphonesWithoutMic(): Boolean {
        val am = audioManager ?: return false
        return runCatching {
            val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS)
            val hasOutputHeadphones = outputs.any { it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES }
            val hasHeadsetMic = inputs.any {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
            hasOutputHeadphones && !hasHeadsetMic
        }.getOrDefault(false)
    }

    fun recommendedRestartDelayMs(postTts: Boolean = false): Long {
        val externalAttached = hasExternalAudioAccessoryConnected()
        return when {
            externalAttached && postTts -> 650L
            externalAttached -> 520L
            postTts -> 260L
            else -> 180L
        }
    }

    private fun prepareAudioRouteForSpeechCapture(inCall: Boolean, forceBuiltinFallback: Boolean) {
        if (!isSpeakingTts) {
            abandonTransientVoiceFocus()
        }
        val am = audioManager ?: return
        runCatching {
            if (!inCall) {
                if (forceBuiltinFallback || hasWiredHeadphonesWithoutMic()) {
                    @Suppress("DEPRECATION")
                    if (am.isBluetoothScoOn) {
                        @Suppress("DEPRECATION")
                        am.stopBluetoothSco()
                        @Suppress("DEPRECATION")
                        am.isBluetoothScoOn = false
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        am.clearCommunicationDevice()
                    }
                }
                if (am.mode != AudioManager.MODE_NORMAL) {
                    am.mode = AudioManager.MODE_NORMAL
                }
            } else if (forceBuiltinFallback) {
                // Ensure lingering TTS focus/output isn't holding the communication path during an active call.
                tts?.stop()
                isSpeakingTts = false
                abandonTransientVoiceFocus()
                // In VoIP/Local Call (MODE_IN_COMMUNICATION), reset conflicting SCO / plug-in route when retrying after ERROR_AUDIO.
                // Never override carrier telephony MODE_IN_CALL routing.
                if (am.mode == AudioManager.MODE_IN_COMMUNICATION &&
                    (hasWiredHeadphonesWithoutMic() || forceBuiltinFallback)
                ) {
                    @Suppress("DEPRECATION")
                    if (am.isBluetoothScoOn) {
                        @Suppress("DEPRECATION")
                        am.stopBluetoothSco()
                        @Suppress("DEPRECATION")
                        am.isBluetoothScoOn = false
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasWiredHeadphonesWithoutMic()) {
                        am.clearCommunicationDevice()
                    }
                }
            }
        }
    }

    fun warmUp() {
        ensureTts(inCall = false)
    }

    private fun configureTtsAudioAttributes(inCall: Boolean) {
        val engine = tts ?: return
        if (lastTtsInCall == inCall) return
        lastTtsInCall = inCall
        val attrs = AudioAttributes.Builder()
            .setUsage(
                if (inCall) AudioAttributes.USAGE_VOICE_COMMUNICATION
                else AudioAttributes.USAGE_MEDIA
            )
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        runCatching { engine.setAudioAttributes(attrs) }
    }

    private fun requestTransientVoiceFocus(inCall: Boolean) {
        val am = audioManager ?: return
        val attrs = AudioAttributes.Builder()
            .setUsage(
                if (inCall) AudioAttributes.USAGE_VOICE_COMMUNICATION
                else AudioAttributes.USAGE_MEDIA
            )
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val prev = activeFocusRequest
            if (prev != null) {
                runCatching { am.abandonAudioFocusRequest(prev) }
                activeFocusRequest = null
            }
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener { }
                .build()
            activeFocusRequest = req
            runCatching { am.requestAudioFocus(req) }
        } else {
            @Suppress("DEPRECATION")
            val stream = if (inCall) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC
            @Suppress("DEPRECATION")
            runCatching { am.requestAudioFocus(null, stream, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK) }
        }
    }

    private fun abandonTransientVoiceFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activeFocusRequest?.let { req ->
                runCatching { am.abandonAudioFocusRequest(req) }
                activeFocusRequest = null
            }
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.abandonAudioFocus(null) }
        }
    }

    private fun completeUtterance(utteranceId: String) {
        isSpeakingTts = false
        utteranceTimeouts.remove(utteranceId)?.let { mainHandler.removeCallbacks(it) }
        abandonTransientVoiceFocus()
        val cb = utteranceCallbacks.remove(utteranceId)
        if (cb != null) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                cb.invoke()
            } else {
                mainHandler.post(cb)
            }
        }
    }

    private fun ensureTts(inCall: Boolean) {
        if (tts == null) {
            tts = TextToSpeech(context.applicationContext) { status ->
                ttsReady = (status == TextToSpeech.SUCCESS)
                if (ttsReady) {
                    configureTtsAudioAttributes(pendingSpeakInCall || inCall)
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            isSpeakingTts = true
                        }

                        override fun onDone(utteranceId: String?) {
                            if (utteranceId != null) {
                                completeUtterance(utteranceId)
                            } else {
                                isSpeakingTts = false
                                abandonTransientVoiceFocus()
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (utteranceId != null) {
                                completeUtterance(utteranceId)
                            } else {
                                isSpeakingTts = false
                                abandonTransientVoiceFocus()
                            }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            if (utteranceId != null) {
                                completeUtterance(utteranceId)
                            } else {
                                isSpeakingTts = false
                                abandonTransientVoiceFocus()
                            }
                        }
                    })
                    pendingInitTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                    pendingInitTimeoutRunnable = null
                    val queuedText = pendingSpeakText
                    val queuedLang = pendingSpeakLanguage
                    val queuedInCall = pendingSpeakInCall
                    val queuedDone = pendingSpeakOnDone
                    pendingSpeakText = null
                    pendingSpeakLanguage = null
                    pendingSpeakInCall = false
                    pendingSpeakOnDone = null
                    if (!queuedText.isNullOrBlank() && !queuedLang.isNullOrBlank()) {
                        speak(queuedText, queuedLang, inCall = queuedInCall, onComplete = queuedDone)
                    }
                } else {
                    Log.w(TAG, "TextToSpeech init status=$status")
                    pendingInitTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                    pendingInitTimeoutRunnable = null
                    val failedDone = pendingSpeakOnDone
                    pendingSpeakText = null
                    pendingSpeakLanguage = null
                    pendingSpeakInCall = false
                    pendingSpeakOnDone = null
                    isSpeakingTts = false
                    abandonTransientVoiceFocus()
                    failedDone?.let { mainHandler.post(it) }
                }
            }
        }
    }

    fun speak(
        text: String,
        languageName: String,
        inCall: Boolean = false,
        onComplete: (() -> Unit)? = null
    ) {
        if (text.isBlank()) {
            onComplete?.invoke()
            return
        }

        // Release mic capture before speaking so TTS audio never collides with or feeds into SpeechRecognizer.
        pauseRecognizerForTts()

        // Complete any superseded queued callback cleanly so callers never stall waiting.
        val previousPendingDone = pendingSpeakOnDone
        if (previousPendingDone != null && !ttsReady) {
            pendingSpeakOnDone = null
            mainHandler.post(previousPendingDone)
        }

        if (!ttsReady) {
            pendingInitTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingSpeakText = text
            pendingSpeakLanguage = languageName
            pendingSpeakInCall = inCall
            pendingSpeakOnDone = onComplete
            val initTimeout = Runnable {
                pendingInitTimeoutRunnable = null
                if (!ttsReady) {
                    val cb = pendingSpeakOnDone
                    pendingSpeakText = null
                    pendingSpeakLanguage = null
                    pendingSpeakInCall = false
                    pendingSpeakOnDone = null
                    isSpeakingTts = false
                    abandonTransientVoiceFocus()
                    cb?.invoke()
                }
            }
            pendingInitTimeoutRunnable = initTimeout
            mainHandler.postDelayed(initTimeout, 2000L)
            ensureTts(inCall)
            return
        }

        configureTtsAudioAttributes(inCall)
        val locale = languageToLocale(languageName)
        val langResult = tts?.setLanguage(locale) ?: TextToSpeech.LANG_NOT_SUPPORTED
        if ((langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) &&
            (languageName.equals("Bangla", ignoreCase = true) || languageName.equals("Bengali", ignoreCase = true))
        ) {
            tts?.setLanguage(Locale.forLanguageTag("bn-IN"))
        }

        val utteranceId = "call_tx_${System.nanoTime()}"
        if (onComplete != null) {
            utteranceCallbacks[utteranceId] = onComplete
        }
        val safetyTimeoutMs = (text.length * 95L).coerceIn(2500L, 12_000L)
        val timeoutRunnable = Runnable {
            completeUtterance(utteranceId)
        }
        utteranceTimeouts[utteranceId] = timeoutRunnable
        mainHandler.postDelayed(timeoutRunnable, safetyTimeoutMs)

        requestTransientVoiceFocus(inCall)
        isSpeakingTts = true
        val params = Bundle().apply {
            putInt(
                TextToSpeech.Engine.KEY_PARAM_STREAM,
                if (inCall) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC
            )
        }
        val res = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (res != TextToSpeech.SUCCESS) {
            completeUtterance(utteranceId)
        }
    }

    fun startListening(
        languageName: String?,
        allowedAutoLanguages: List<String> = emptyList(),
        continuousMode: Boolean = false,
        inCall: Boolean = false,
        onRecoverAudioConflict: ((attempt: Int) -> Unit)? = null,
        onPartial: (String) -> Unit,
        onResult: (String) -> Unit,
        onSilenceRetry: () -> Unit,
        onFatalError: (String) -> Unit
    ) {
        audioErrorRetries = 0
        busyErrorRetries = 0
        languageErrorRetries = 0
        forceBuiltinMicFallback = false
        preferOnDeviceFallback = false
        startListeningInternal(
            token = sessionToken.incrementAndGet(),
            languageName = languageName,
            allowedAutoLanguages = allowedAutoLanguages,
            continuousMode = continuousMode,
            inCall = inCall,
            onRecoverAudioConflict = onRecoverAudioConflict,
            onPartial = onPartial,
            onResult = onResult,
            onSilenceRetry = onSilenceRetry,
            onFatalError = onFatalError
        )
    }

    private fun startListeningInternal(
        token: Long,
        languageName: String?,
        allowedAutoLanguages: List<String>,
        continuousMode: Boolean,
        inCall: Boolean,
        onRecoverAudioConflict: ((attempt: Int) -> Unit)?,
        onPartial: (String) -> Unit,
        onResult: (String) -> Unit,
        onSilenceRetry: () -> Unit,
        onFatalError: (String) -> Unit
    ) {
        cancelPendingRetry()
        if (sessionToken.get() != token) return

        if (!recognizerFactory.isAvailable(context) && !recognizerFactory.isOnDeviceAvailable(context)) {
            onFatalError("Speech recognition service unavailable on this device. You can type a phrase below to translate.")
            return
        }

        prepareAudioRouteForSpeechCapture(
            inCall = inCall,
            forceBuiltinFallback = forceBuiltinMicFallback
        )

        val normalizedAllowed = allowedAutoLanguages.distinct()
        val langKey = (languageName ?: "__AUTO__:${normalizedAllowed.joinToString(",")}") +
            ":dt=$disableTiramisuAutoLangExtra:gen=$preferGenericLocaleTag:od=$preferOnDeviceFallback"
        val existing = speechRecognizer
        if (existing != null && currentRecognizerLangKey != langKey) {
            destroyRecognizer()
        }

        val recognizer = speechRecognizer ?: runCatching {
            val handle = if (preferOnDeviceFallback && recognizerFactory.isOnDeviceAvailable(context)) {
                recognizerFactory.createOnDevice(context) ?: recognizerFactory.create(context)
            } else {
                recognizerFactory.create(context)
            }
            handle.also {
                speechRecognizer = it
                currentRecognizerLangKey = langKey
            }
        }.getOrElse { e ->
            onFatalError(e.localizedMessage ?: "Failed to initialize live speech recognizer")
            return
        }

        var deliveredFinal = false

        fun scheduleTransientRetry(delayMs: Long, destroyFirst: Boolean) {
            if (sessionToken.get() != token) return
            if (destroyFirst) {
                destroyRecognizer()
            }
            val r = Runnable {
                if (sessionToken.get() != token) return@Runnable
                startListeningInternal(
                    token = token,
                    languageName = languageName,
                    allowedAutoLanguages = normalizedAllowed,
                    continuousMode = continuousMode,
                    inCall = inCall,
                    onRecoverAudioConflict = onRecoverAudioConflict,
                    onPartial = onPartial,
                    onResult = onResult,
                    onSilenceRetry = onSilenceRetry,
                    onFatalError = onFatalError
                )
            }
            pendingRetryRunnable = r
            mainHandler.postDelayed(r, delayMs)
        }

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (sessionToken.get() != token) return
                audioErrorRetries = 0
                busyErrorRetries = 0
            }

            override fun onBeginningOfSpeech() {
                if (sessionToken.get() != token) return
                audioErrorRetries = 0
                busyErrorRetries = 0
            }

            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                if (sessionToken.get() != token || speechRecognizer !== recognizer) return
                when (error) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        destroyRecognizer()
                        onFatalError("Microphone permission required for live speech detection")
                    }
                    SpeechRecognizer.ERROR_AUDIO -> {
                        if (audioErrorRetries < MAX_AUDIO_ERROR_RETRIES) {
                            val nextAttempt = audioErrorRetries + 1
                            runCatching { onRecoverAudioConflict?.invoke(nextAttempt) }
                            val baseDelayMs = AUDIO_RETRY_BACKOFFS_MS[audioErrorRetries]
                            val minInCallDelay = if (inCall) 480L else baseDelayMs
                            val delayMs = if (hasExternalAudioAccessoryConnected()) {
                                maxOf(baseDelayMs, 620L)
                            } else {
                                maxOf(baseDelayMs, minInCallDelay)
                            }
                            audioErrorRetries = nextAttempt
                            if (nextAttempt >= 1) {
                                forceBuiltinMicFallback = true
                            }
                            if (nextAttempt >= 2 && recognizerFactory.isOnDeviceAvailable(context)) {
                                preferOnDeviceFallback = true
                            }
                            Log.w(TAG, "SpeechRecognizer ERROR_AUDIO, retrying #$audioErrorRetries in ${delayMs}ms (inCall=$inCall earphone=${hasExternalAudioAccessoryConnected()})")
                            scheduleTransientRetry(delayMs = delayMs, destroyFirst = true)
                        } else {
                            destroyRecognizer()
                            onFatalError("Microphone is busy or blocked by call audio. Tap mic to retry or type below.")
                        }
                    }
                    12, // ERROR_LANGUAGE_NOT_SUPPORTED (API 31+)
                    13  // ERROR_LANGUAGE_UNAVAILABLE (API 31+)
                    -> {
                        if (languageName == null && !disableTiramisuAutoLangExtra && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            disableTiramisuAutoLangExtra = true
                            Log.w(TAG, "Disabling API 33+ multi-language detection extra after error=$error; falling back to rotating language tags")
                            scheduleTransientRetry(delayMs = 120L, destroyFirst = true)
                        } else if (!preferGenericLocaleTag && languageErrorRetries < 1) {
                            preferGenericLocaleTag = true
                            languageErrorRetries++
                            scheduleTransientRetry(delayMs = 120L, destroyFirst = true)
                        } else {
                            destroyRecognizer()
                            onFatalError("Selected speech language pack is not installed on this device. Type a phrase or install the voice pack in system settings.")
                        }
                    }
                    SpeechRecognizer.ERROR_CLIENT -> {
                        if (!deliveredFinal) {
                            if (languageName == null && !disableTiramisuAutoLangExtra && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                disableTiramisuAutoLangExtra = true
                                scheduleTransientRetry(delayMs = 180L, destroyFirst = true)
                            } else if (continuousMode && busyErrorRetries < MAX_BUSY_ERROR_RETRIES) {
                                busyErrorRetries++
                                runCatching { onRecoverAudioConflict?.invoke(busyErrorRetries) }
                                scheduleTransientRetry(delayMs = 240L, destroyFirst = true)
                            } else {
                                destroyRecognizer()
                                onSilenceRetry()
                            }
                        }
                    }
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                        if (!deliveredFinal) {
                            if (languageName == null && normalizedAllowed.size > 1) {
                                autoCycleIndex = (autoCycleIndex + 1) % normalizedAllowed.size
                            }
                            onSilenceRetry()
                        }
                    }
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                        if (!deliveredFinal) {
                            if (busyErrorRetries < MAX_BUSY_ERROR_RETRIES) {
                                val nextBusy = busyErrorRetries + 1
                                runCatching { onRecoverAudioConflict?.invoke(nextBusy) }
                                val delayMs = BUSY_RETRY_BACKOFFS_MS[busyErrorRetries]
                                busyErrorRetries = nextBusy
                                scheduleTransientRetry(delayMs = delayMs, destroyFirst = true)
                            } else {
                                destroyRecognizer()
                                onSilenceRetry()
                            }
                        }
                    }
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                        if (!deliveredFinal) {
                            if (continuousMode) {
                                scheduleTransientRetry(delayMs = 300L, destroyFirst = true)
                            } else {
                                onSilenceRetry()
                            }
                        }
                    }
                    else -> {
                        if (!deliveredFinal) {
                            onSilenceRetry()
                        }
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                if (sessionToken.get() != token || speechRecognizer !== recognizer) return
                deliveredFinal = true
                audioErrorRetries = 0
                busyErrorRetries = 0
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val spoken = matches?.firstOrNull().orEmpty().trim()
                if (isSpeakingTts) {
                    onSilenceRetry()
                    return
                }
                if (spoken.isNotBlank()) {
                    onResult(spoken)
                } else {
                    onSilenceRetry()
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (sessionToken.get() != token || speechRecognizer !== recognizer) return
                if (isSpeakingTts) return
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val partial = matches?.firstOrNull().orEmpty().trim()
                if (partial.isNotBlank()) {
                    audioErrorRetries = 0
                    busyErrorRetries = 0
                    onPartial(partial)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = buildRecognitionIntent(
            languageName = languageName,
            allowedAutoLanguages = normalizedAllowed,
            continuousMode = continuousMode
        )
        try {
            recognizer.startListening(intent)
        } catch (e: Exception) {
            if (audioErrorRetries < MAX_AUDIO_ERROR_RETRIES) {
                val baseDelayMs = AUDIO_RETRY_BACKOFFS_MS[audioErrorRetries]
                val delayMs = if (hasExternalAudioAccessoryConnected()) maxOf(baseDelayMs, 580L) else baseDelayMs
                audioErrorRetries++
                forceBuiltinMicFallback = true
                scheduleTransientRetry(delayMs = delayMs, destroyFirst = true)
            } else {
                destroyRecognizer()
                onFatalError(e.localizedMessage ?: "Failed to start live speech listener")
            }
        }
    }

    private fun buildRecognitionIntent(
        languageName: String?,
        allowedAutoLanguages: List<String>,
        continuousMode: Boolean
    ): Intent {
        val offlineOnly = !isNetworkOnline()
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            if (!languageName.isNullOrBlank()) {
                val tag = resolveTag(languageName)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, tag)
            } else if (allowedAutoLanguages.isNotEmpty()) {
                val tags = allowedAutoLanguages.map { resolveTag(it) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !disableTiramisuAutoLangExtra) {
                    putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                    putStringArrayListExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,
                        ArrayList(tags)
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, tags.first())
                } else {
                    val chosenTag = tags[autoCycleIndex % tags.size]
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, chosenTag)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, chosenTag)
                }
            } else {
                val defaultTag = Locale.getDefault().toLanguageTag()
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, defaultTag)
            }
            if (offlineOnly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                if (continuousMode) 2800L else 1200L
            )
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                if (continuousMode) 1800L else 800L
            )
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 150L)
        }
    }

    private fun resolveTag(languageName: String): String {
        val locale = languageToLocale(languageName)
        return if (preferGenericLocaleTag) {
            locale.language.ifBlank { locale.toLanguageTag() }
        } else {
            locale.toLanguageTag()
        }
    }

    private fun isNetworkOnline(): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return@runCatching true
        val net = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(net) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)

    private fun cancelPendingRetry() {
        pendingRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRetryRunnable = null
    }

    private fun pauseRecognizerForTts() {
        sessionToken.incrementAndGet()
        cancelPendingRetry()
        destroyRecognizer()
    }

    private fun destroyRecognizer() {
        val current = speechRecognizer ?: return
        speechRecognizer = null
        currentRecognizerLangKey = null
        runCatching {
            current.setRecognitionListener(null)
            current.cancel()
            current.destroy()
        }
    }

    fun stopListening() {
        sessionToken.incrementAndGet()
        cancelPendingRetry()
        pendingInitTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingInitTimeoutRunnable = null
        pendingSpeakOnDone = null
        destroyRecognizer()
    }

    fun release() {
        stopListening()
        pendingInitTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingInitTimeoutRunnable = null
        utteranceTimeouts.values.forEach { mainHandler.removeCallbacks(it) }
        utteranceTimeouts.clear()
        utteranceCallbacks.clear()
        isSpeakingTts = false
        abandonTransientVoiceFocus()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        ttsReady = false
        lastTtsInCall = null
    }

    companion object {
        private const val MAX_AUDIO_ERROR_RETRIES = 5
        private const val MAX_BUSY_ERROR_RETRIES = 3
        private val AUDIO_RETRY_BACKOFFS_MS = longArrayOf(240L, 480L, 850L, 1200L, 1600L)
        private val BUSY_RETRY_BACKOFFS_MS = longArrayOf(220L, 420L, 700L)

        val SUPPORTED_LANGUAGES = listOf(
            "English",
            "Bangla",
            "Urdu",
            "Arabic",
            "Hindi",
            "Spanish",
            "French",
            "German",
            "Chinese",
            "Japanese",
            "Turkish",
            "Portuguese",
            "Korean",
            "Italian",
            "Russian"
        )

        fun languageToLocale(languageName: String): Locale = when (languageName) {
            "Bangla", "Bengali" -> Locale.forLanguageTag("bn-BD")
            "Urdu" -> Locale.forLanguageTag("ur-PK")
            "Arabic" -> Locale.forLanguageTag("ar-SA")
            "Spanish" -> Locale.forLanguageTag("es-ES")
            "Hindi" -> Locale.forLanguageTag("hi-IN")
            "French" -> Locale.FRENCH
            "German" -> Locale.GERMAN
            "Chinese" -> Locale.SIMPLIFIED_CHINESE
            "Japanese" -> Locale.JAPANESE
            "Turkish" -> Locale.forLanguageTag("tr-TR")
            "Portuguese" -> Locale.forLanguageTag("pt-BR")
            "Korean" -> Locale.KOREAN
            "Italian" -> Locale.ITALIAN
            "Russian" -> Locale.forLanguageTag("ru-RU")
            else -> Locale.US
        }
    }
}
