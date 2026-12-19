package com.example.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.preferences.VoiceExtrasPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File

private const val TAG = "CallAudioRecorder"

class CallAudioRecorder(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var recordJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var mediaPlayer: MediaPlayer? = null
    private val pcmStream = ByteArrayOutputStream()
    private var activeContactLabel: String = "call"
    @Volatile
    private var usingExternalFeed: Boolean = false

    @Volatile
    var isRecording: Boolean = false
        private set

    fun startRecording(
        contactLabel: String,
        applyPureVoice: Boolean = false,
        suppressionLevel: NoiseSuppressionLevel = NoiseSuppressionLevel.STRONG,
        voicePreset: VoiceExtrasPreset = VoiceExtrasPreset.NATURAL
    ): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return false
        }
        stopRecording()
        activeContactLabel = contactLabel
        usingExternalFeed = false
        synchronized(pcmStream) { pcmStream.reset() }

        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2048)

        return try {
            val rec = createRecorderAudioRecord(sampleRate, minBuf)
            if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
                rec?.release()
                false
            } else {
                audioRecord = rec
                rec.startRecording()
                isRecording = true
                recordJob = scope.launch {
                    val dsp = if (applyPureVoice) {
                        PureVoiceDspProcessor(sampleRate = sampleRate, fftSize = 512, hopSize = 256)
                    } else {
                        null
                    }
                    val frameSize = dsp?.hopSize ?: (minBuf / 2).coerceAtLeast(256)
                    val readShorts = ShortArray(frameSize)
                    val outShorts = ShortArray(frameSize)
                    while (isRecording) {
                        val read = rec.read(readShorts, 0, frameSize)
                        if (read > 0) {
                            val sourceBuf = if (dsp != null) {
                                dsp.processFrame(
                                    inputPcm = readShorts,
                                    sampleCount = read,
                                    outputPcm = outShorts,
                                    enableNoiseReduction = true,
                                    level = suppressionLevel,
                                    voicePreset = voicePreset
                                )
                                outShorts
                            } else {
                                readShorts
                            }
                            synchronized(pcmStream) {
                                for (i in 0 until read) {
                                    val s = sourceBuf[i].toInt()
                                    pcmStream.write(s and 0xFF)
                                    pcmStream.write((s shr 8) and 0xFF)
                                }
                            }
                        }
                    }
                }
                true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start call recording", e)
            isRecording = false
            false
        }
    }

    private fun createRecorderAudioRecord(sampleRate: Int, bufferBytes: Int): AudioRecord? {
        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.MIC
        )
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

    /**
     * Shares a single AudioRecord capture from Pure Voice DSP so simultaneous noise reduction
     * and call recording do not fight over the device microphone and saves noise-cleaned audio.
     */
    fun startExternalFeed(contactLabel: String): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return false
        }
        stopRecording()
        activeContactLabel = contactLabel
        usingExternalFeed = true
        synchronized(pcmStream) { pcmStream.reset() }
        isRecording = true
        return true
    }

    fun appendExternalPcm(samples: ShortArray, sampleCount: Int) {
        if (!isRecording || !usingExternalFeed || sampleCount <= 0) return
        synchronized(pcmStream) {
            for (i in 0 until sampleCount) {
                val s = samples[i].toInt()
                pcmStream.write(s and 0xFF)
                pcmStream.write((s shr 8) and 0xFF)
            }
        }
    }

    fun stopRecording(): File? {
        if (!isRecording) return null
        isRecording = false
        usingExternalFeed = false
        recordJob?.cancel()
        recordJob = null
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null

        val pcmBytes = synchronized(pcmStream) { pcmStream.toByteArray() }
        pcmStream.reset()
        return if (pcmBytes.isNotEmpty()) {
            NoiseReductionEngine.saveRecordingFile(context, activeContactLabel, pcmBytes)
        } else {
            null
        }
    }

    fun listRecordings(): List<File> {
        val dir = File(context.filesDir, "call_recordings")
        if (!dir.exists()) return emptyList()
        return dir.listFiles()?.filter { it.extension == "wav" }?.sortedByDescending { it.lastModified() }.orEmpty()
    }

    fun playRecording(file: File, onComplete: () -> Unit) {
        stopPlayback()
        try {
            mediaPlayer = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                prepare()
                setOnCompletionListener {
                    stopPlayback()
                    onComplete()
                }
                start()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Playback failed", e)
            onComplete()
        }
    }

    fun stopPlayback() {
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
    }
}
