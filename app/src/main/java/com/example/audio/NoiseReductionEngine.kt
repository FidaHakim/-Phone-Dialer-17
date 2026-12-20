package com.example.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import com.example.data.preferences.VoiceExtrasPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

private const val TAG = "SoftwareAiNoiseEngine"

enum class NoiseSuppressionLevel(
    val label: String,
    val overSubtraction: Float,
    val spectralFloor: Float,
    val neuralBlend: Float
) {
    BALANCED("Balanced", 1.85f, 0.08f, 0.55f),
    STRONG("Strong", 2.85f, 0.032f, 0.72f),
    ULTRA("Ultra", 3.90f, 0.012f, 0.85f)
}

private val DEFAULT_WAVEFORM_BARS: List<Float> = List(16) { 0.08f }

@Immutable
data class NoiseReductionTelemetry(
    val isActive: Boolean = false,
    val hasMicPermission: Boolean = false,
    val softwareDspOnly: Boolean = true,
    val suppressionLevel: NoiseSuppressionLevel = NoiseSuppressionLevel.STRONG,
    val loopbackMonitorEnabled: Boolean = false,
    val rawLevelDb: Float = -60f,
    val suppressedLevelDb: Float = -60f,
    val attenuationDb: Float = 0f,
    val voiceConfidence: Float = 0f,
    val waveformLevels: List<Float> = DEFAULT_WAVEFORM_BARS,
    val statusNote: String = "Offline Neural AI DSP Ready (Zero Cloud · 24-Band Bark GRU)",
    val lastSampleWavBytes: ByteArray? = null,
    val voicePreset: VoiceExtrasPreset = VoiceExtrasPreset.NATURAL
)

/**
 * 100% Offline Hybrid Neural AI + MMSE-LSA Spectral Noise Cancellation Engine.
 * - Deliberately avoids hardware OEM NS/karaoke filters that color or muddle speech.
 * - Uses 512-point STFT (31.25 Hz resolution) + 24-band Bark GRU neural mask + Pitch Comb
 *   + 125 Hz Butterworth HPF + 50/60/100/120/150/180 Hz hum notches.
 * - Only allocates/plays AudioTrack when [loopbackMonitorEnabled] is explicitly true.
 */
class NoiseReductionEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var captureJob: Job? = null
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var audioTrack: AudioTrack? = null
    private val trackLock = Any()

    @Volatile
    private var cleanPcmConsumer: ((ShortArray, Int) -> Unit)? = null

    private val dsp = PureVoiceDspProcessor(sampleRate = 16_000, fftSize = 512, hopSize = 256)

    private val _telemetry = MutableStateFlow(
        NoiseReductionTelemetry(
            hasMicPermission = hasRecordPermission()
        )
    )
    val telemetry: StateFlow<NoiseReductionTelemetry> = _telemetry.asStateFlow()

    @Volatile
    private var currentLevel = NoiseSuppressionLevel.STRONG

    @Volatile
    private var loopbackEnabled = false

    @Volatile
    private var nrEnabled = true

    @Volatile
    private var currentVoicePreset = VoiceExtrasPreset.NATURAL

    fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun setCleanPcmConsumer(consumer: ((ShortArray, Int) -> Unit)?) {
        cleanPcmConsumer = consumer
    }

    fun setSuppressionLevel(level: NoiseSuppressionLevel) {
        currentLevel = level
        _telemetry.value = _telemetry.value.copy(suppressionLevel = level)
    }

    fun setVoicePreset(preset: VoiceExtrasPreset) {
        currentVoicePreset = preset
        _telemetry.value = _telemetry.value.copy(voicePreset = preset)
    }

    fun setLoopbackMonitor(enabled: Boolean) {
        loopbackEnabled = enabled
        if (!enabled) {
            releaseAudioTrack()
        } else if (captureJob?.isActive == true) {
            ensureAudioTrack(16_000)
        }
        _telemetry.value = _telemetry.value.copy(loopbackMonitorEnabled = enabled)
    }

    fun setNoiseReductionEnabled(enabled: Boolean) {
        nrEnabled = enabled
        if (!captureJob?.isActive.let { it == true }) {
            _telemetry.value = _telemetry.value.copy(
                statusNote = if (enabled) {
                    "Offline Neural AI (${currentLevel.label} · 24-Band Bark + MMSE)"
                } else {
                    "Pure Voice Off"
                }
            )
        }
    }

    private fun ensureAudioTrack(sampleRate: Int): AudioTrack? {
        synchronized(trackLock) {
            audioTrack?.let { return it }
            val outMinBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(outMinBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                    .apply { play() }
            }.getOrNull()
            audioTrack = track
            return track
        }
    }

    private fun releaseAudioTrack() {
        synchronized(trackLock) {
            val t = audioTrack
            audioTrack = null
            if (t != null) {
                runCatching { t.stop() }
                runCatching { t.release() }
            }
        }
    }

    fun start(enableNoiseReduction: Boolean, recordSampleForAiAnalysis: Boolean = true) {
        stop()
        nrEnabled = enableNoiseReduction
        if (!hasRecordPermission()) {
            _telemetry.value = NoiseReductionTelemetry(
                isActive = false,
                hasMicPermission = false,
                suppressionLevel = currentLevel,
                loopbackMonitorEnabled = loopbackEnabled,
                statusNote = "Microphone permission required for Pure Voice DSP"
            )
            return
        }

        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2048)

        try {
            val record = createBestAudioRecord(sampleRate, minBuf)
            if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
                record?.release()
                _telemetry.value = _telemetry.value.copy(
                    isActive = false,
                    hasMicPermission = true,
                    statusNote = "Microphone busy or unavailable on this device"
                )
                return
            }

            // Pure software DSP only — no hardware AEC/NS/karaoke filters attached
            dsp.reset()
            audioRecord = record
            if (loopbackEnabled) {
                ensureAudioTrack(sampleRate)
            }
            record.startRecording()

            captureJob = scope.launch {
                runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO) }
                val hopSize = dsp.hopSize
                val readBuffer = ShortArray(hopSize)
                val outBuffer = ShortArray(hopSize)
                val rawSampleBytes = if (recordSampleForAiAnalysis) ByteArrayOutputStream(16_384) else null
                var wavCapturedAtSize = 0
                var cachedWavSnapshot: ByteArray? = _telemetry.value.lastSampleWavBytes
                var frameCount = 0

                while (isActive) {
                    val read = record.read(readBuffer, 0, hopSize)
                    if (read <= 0) continue

                    if (rawSampleBytes != null && rawSampleBytes.size() < 128_000) {
                        for (i in 0 until read) {
                            val s = readBuffer[i].toInt()
                            rawSampleBytes.write(s and 0xFF)
                            rawSampleBytes.write((s shr 8) and 0xFF)
                        }
                    }

                    val levelCfg = currentLevel
                    val presetCfg = currentVoicePreset
                    val metrics = dsp.processFrame(
                        inputPcm = readBuffer,
                        sampleCount = read,
                        outputPcm = outBuffer,
                        enableNoiseReduction = nrEnabled,
                        level = levelCfg,
                        voicePreset = presetCfg
                    )

                    cleanPcmConsumer?.invoke(outBuffer, read)

                    if (loopbackEnabled) {
                        ensureAudioTrack(sampleRate)?.write(outBuffer, 0, read)
                    }

                    frameCount++
                    if (frameCount % 3 == 0) {
                        val capturedBytes = rawSampleBytes?.size() ?: 0
                        if (rawSampleBytes != null &&
                            capturedBytes >= 16_000 &&
                            (cachedWavSnapshot == null ||
                                (capturedBytes - wavCapturedAtSize >= 32_000) ||
                                (capturedBytes >= 128_000 && wavCapturedAtSize < 128_000))
                        ) {
                            cachedWavSnapshot = wrapPcmAsWav(rawSampleBytes.toByteArray(), sampleRate)
                            wavCapturedAtSize = capturedBytes
                        }

                        _telemetry.value = NoiseReductionTelemetry(
                            isActive = true,
                            hasMicPermission = true,
                            softwareDspOnly = true,
                            suppressionLevel = levelCfg,
                            loopbackMonitorEnabled = loopbackEnabled,
                            rawLevelDb = metrics.rawLevelDb,
                            suppressedLevelDb = metrics.suppressedLevelDb,
                            attenuationDb = metrics.attenuationDb,
                            voiceConfidence = metrics.voiceConfidence,
                            waveformLevels = metrics.spectrumBars,
                            statusNote = if (nrEnabled) {
                                "Offline Neural AI (${levelCfg.label} · ${presetCfg.label})"
                            } else {
                                "Raw Dry Mic Pass-Through (Zero Filters)"
                            },
                            lastSampleWavBytes = cachedWavSnapshot,
                            voicePreset = presetCfg
                        )
                    }
                }
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Missing microphone permission", e)
            stop()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start Pure Voice DSP", e)
            stop()
        }
    }

    private fun createBestAudioRecord(sampleRate: Int, bufferBytes: Int): AudioRecord? {
        // Use UNPROCESSED / VOICE_RECOGNITION / MIC instead of VOICE_COMMUNICATION to avoid
        // hardware OEM echo/karaoke/metallic voice effects; all noise suppression is done in software.
        val sources = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                add(MediaRecorder.AudioSource.UNPROCESSED)
            }
            add(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            add(MediaRecorder.AudioSource.MIC)
        }
        for (src in sources) {
            val rec = runCatching {
                AudioRecord(
                    src,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes
                )
            }.getOrNull()
            if (rec != null && rec.state == AudioRecord.STATE_INITIALIZED) {
                return rec
            }
            rec?.release()
        }
        return null
    }

    fun stop() {
        captureJob?.cancel()
        captureJob = null
        releaseAudioTrack()
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        _telemetry.value = _telemetry.value.copy(
            isActive = false,
            hasMicPermission = hasRecordPermission(),
            loopbackMonitorEnabled = loopbackEnabled,
            waveformLevels = DEFAULT_WAVEFORM_BARS,
            statusNote = "Offline Neural AI DSP Ready (Zero Cloud · 24-Band Bark GRU)"
        )
    }

    companion object {
        fun wrapPcmAsWav(pcmBytes: ByteArray, sampleRate: Int): ByteArray {
            val totalDataLen = pcmBytes.size + 36
            val byteRate = sampleRate * 2
            val header = ByteArray(44)
            header[0] = 'R'.code.toByte(); header[1] = 'I'.code.toByte(); header[2] = 'F'.code.toByte(); header[3] = 'F'.code.toByte()
            header[4] = (totalDataLen and 0xff).toByte()
            header[5] = ((totalDataLen shr 8) and 0xff).toByte()
            header[6] = ((totalDataLen shr 16) and 0xff).toByte()
            header[7] = ((totalDataLen shr 24) and 0xff).toByte()
            header[8] = 'W'.code.toByte(); header[9] = 'A'.code.toByte(); header[10] = 'V'.code.toByte(); header[11] = 'E'.code.toByte()
            header[12] = 'f'.code.toByte(); header[13] = 'm'.code.toByte(); header[14] = 't'.code.toByte(); header[15] = ' '.code.toByte()
            header[16] = 16; header[17] = 0; header[18] = 0; header[19] = 0
            header[20] = 1; header[21] = 0 // PCM
            header[22] = 1; header[23] = 0 // Mono
            header[24] = (sampleRate and 0xff).toByte()
            header[25] = ((sampleRate shr 8) and 0xff).toByte()
            header[26] = ((sampleRate shr 16) and 0xff).toByte()
            header[27] = ((sampleRate shr 24) and 0xff).toByte()
            header[28] = (byteRate and 0xff).toByte()
            header[29] = ((byteRate shr 8) and 0xff).toByte()
            header[30] = ((byteRate shr 16) and 0xff).toByte()
            header[31] = ((byteRate shr 24) and 0xff).toByte()
            header[32] = 2; header[33] = 0
            header[34] = 16; header[35] = 0
            header[36] = 'd'.code.toByte(); header[37] = 'a'.code.toByte(); header[38] = 't'.code.toByte(); header[39] = 'a'.code.toByte()
            header[40] = (pcmBytes.size and 0xff).toByte()
            header[41] = ((pcmBytes.size shr 8) and 0xff).toByte()
            header[42] = ((pcmBytes.size shr 16) and 0xff).toByte()
            header[43] = ((pcmBytes.size shr 24) and 0xff).toByte()
            return header + pcmBytes
        }

        fun saveRecordingFile(context: Context, namePrefix: String, pcmData: ByteArray): File {
            val dir = File(context.filesDir, "call_recordings").apply { mkdirs() }
            val safeName = namePrefix.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(24)
            val file = File(dir, "${safeName}_${System.currentTimeMillis()}.wav")
            FileOutputStream(file).use { it.write(wrapPcmAsWav(pcmData, 16000)) }
            return file
        }
    }
}
