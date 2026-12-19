package com.example.audio

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

private const val TAG = "DialerFeedback"

class DialerFeedbackHelper(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val feedbackExecutor = ThreadPoolExecutor(
        0,
        1,
        10L,
        TimeUnit.SECONDS,
        LinkedBlockingQueue()
    ) { runnable ->
        Thread(null, runnable, "DialerFeedback", 65536L).apply {
            isDaemon = true
        }
    }.apply { allowCoreThreadTimeOut(true) }

    @Volatile
    private var toneGenerator: ToneGenerator? = null
    @Volatile
    private var activeRingtone: Ringtone? = null
    @Volatile
    private var torchActive: Boolean = false
    @Volatile
    private var ringLoopActive: Boolean = false

    private val ringLoopRunnable = object : Runnable {
        override fun run() {
            if (!ringLoopActive) return
            val r = activeRingtone ?: return
            if (!r.isPlaying) {
                runCatching { r.play() }
            }
            mainHandler.postDelayed(this, 2800L)
        }
    }

    private val cachedVibrator: Vibrator? by lazy {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Exception) {
            null
        }
    }

    private val hasVibratorCached: Boolean by lazy {
        try {
            cachedVibrator?.hasVibrator() == true
        } catch (_: Exception) {
            false
        }
    }

    private val dialpadTapEffect: VibrationEffect? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            VibrationEffect.createOneShot(16L, VibrationEffect.DEFAULT_AMPLITUDE)
        } else {
            null
        }
    }

    fun warmUpToneGeneratorAsync() {
        if (toneGenerator != null || feedbackExecutor.isShutdown) return
        runCatching {
            feedbackExecutor.execute {
                ensureToneGenerator()
            }
        }
    }

    @Synchronized
    private fun ensureToneGenerator(): ToneGenerator? {
        if (toneGenerator == null) {
            toneGenerator = try {
                ToneGenerator(AudioManager.STREAM_DTMF, 65)
            } catch (e: Exception) {
                Log.w(TAG, "ToneGenerator unavailable", e)
                null
            }
        }
        return toneGenerator
    }

    fun playDtmfDigit(digit: String, playTone: Boolean, vibrate: Boolean) {
        if ((!playTone && !vibrate) || feedbackExecutor.isShutdown) return
        val tone = if (playTone) dtmfToneForDigit(digit) else -1
        runCatching {
            feedbackExecutor.execute {
                if (tone != -1) {
                    try {
                        ensureToneGenerator()?.startTone(tone, 80)
                    } catch (_: Exception) {
                    }
                }
                if (vibrate) {
                    vibrateInternal(16L, dialpadTapEffect)
                }
            }
        }
    }

    private fun dtmfToneForDigit(digit: String): Int = when (digit) {
        "0" -> ToneGenerator.TONE_DTMF_0
        "1" -> ToneGenerator.TONE_DTMF_1
        "2" -> ToneGenerator.TONE_DTMF_2
        "3" -> ToneGenerator.TONE_DTMF_3
        "4" -> ToneGenerator.TONE_DTMF_4
        "5" -> ToneGenerator.TONE_DTMF_5
        "6" -> ToneGenerator.TONE_DTMF_6
        "7" -> ToneGenerator.TONE_DTMF_7
        "8" -> ToneGenerator.TONE_DTMF_8
        "9" -> ToneGenerator.TONE_DTMF_9
        "*" -> ToneGenerator.TONE_DTMF_S
        "#" -> ToneGenerator.TONE_DTMF_P
        else -> -1
    }

    fun vibrateShort(durationMs: Long = 35L) {
        if (feedbackExecutor.isShutdown) return
        runCatching {
            feedbackExecutor.execute {
                vibrateInternal(durationMs, null)
            }
        }
    }

    private fun vibrateInternal(durationMs: Long, prebuiltEffect: VibrationEffect?) {
        try {
            val vibrator = cachedVibrator ?: return
            if (!hasVibratorCached) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = prebuiltEffect
                    ?: VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
        } catch (_: Exception) {
        }
    }

    fun startFlashForIncomingCall() {
        stopFlashForIncomingCall()
        if (feedbackExecutor.isShutdown) return
        torchActive = true
        runCatching {
            feedbackExecutor.execute {
                val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                val backFlashId = try {
                    cameraManager?.cameraIdList?.firstOrNull { id ->
                        val chars = cameraManager.getCameraCharacteristics(id)
                        chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                    }
                } catch (_: Exception) {
                    null
                }
                if (cameraManager == null || backFlashId == null) {
                    torchActive = false
                    return@execute
                }

                var isOn = false
                try {
                    while (torchActive) {
                        isOn = !isOn
                        cameraManager.setTorchMode(backFlashId, isOn)
                        Thread.sleep(if (isOn) 180L else 320L)
                    }
                } catch (_: Exception) {
                } finally {
                    try {
                        cameraManager.setTorchMode(backFlashId, false)
                    } catch (_: Exception) {
                    }
                    torchActive = false
                }
            }
        }
    }

    fun stopFlashForIncomingCall() {
        val wasActive = torchActive
        torchActive = false
        if (!wasActive || feedbackExecutor.isShutdown) return
        runCatching {
            feedbackExecutor.execute {
                try {
                    val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return@execute
                    for (id in cameraManager.cameraIdList) {
                        val chars = cameraManager.getCameraCharacteristics(id)
                        if (chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true) {
                            cameraManager.setTorchMode(id, false)
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    fun startIncomingRingtoneAndVibration() {
        stopIncomingRingtoneAndVibration()
        mainHandler.post {
            try {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val ringerMode = am?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL

                if (ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                    val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    if (uri != null) {
                        val ringtone = RingtoneManager.getRingtone(context, uri)
                        if (ringtone != null) {
                            ringtone.audioAttributes = AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                ringtone.isLooping = true
                            }
                            activeRingtone = ringtone
                            ringtone.play()
                        }
                    }
                }

                if (ringerMode == AudioManager.RINGER_MODE_NORMAL || ringerMode == AudioManager.RINGER_MODE_VIBRATE) {
                    val vibrator = cachedVibrator
                    if (vibrator != null && hasVibratorCached) {
                        val pattern = longArrayOf(0L, 600L, 800L)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
                        } else {
                            @Suppress("DEPRECATION")
                            vibrator.vibrate(pattern, 0)
                        }
                    }
                }

                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P && activeRingtone != null) {
                    ringLoopActive = true
                    mainHandler.postDelayed(ringLoopRunnable, 2800L)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Unable to play incoming ringtone: ${e.message}")
            }
        }
    }

    fun stopIncomingRingtoneAndVibration() {
        ringLoopActive = false
        mainHandler.removeCallbacks(ringLoopRunnable)
        runCatching {
            activeRingtone?.stop()
        }
        activeRingtone = null
        runCatching {
            cachedVibrator?.cancel()
        }
    }

    fun stopAllIncomingAlerts() {
        stopFlashForIncomingCall()
        stopIncomingRingtoneAndVibration()
    }

    fun release() {
        stopAllIncomingAlerts()
        runCatching {
            feedbackExecutor.execute {
                try {
                    toneGenerator?.release()
                } catch (_: Exception) {
                }
                toneGenerator = null
            }
        }
        feedbackExecutor.shutdown()
    }
}
