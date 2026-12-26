package com.example.audio

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.data.preferences.VoiceExtrasPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

private const val TAG = "CallAudioRecorder"

enum class RecordingStartResult {
    STARTED,
    STARTED_FALLBACK_MIC,
    ALREADY_RECORDING,
    PERMISSION_DENIED,
    SOURCE_UNAVAILABLE
}

data class RecordingPlaybackState(
    val filePath: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0,
    val errorMessage: String? = null
)

data class CallRecordingInfo(
    val file: File,
    val displayTitle: String,
    val timestampMs: Long,
    val durationMs: Long,
    val sizeBytes: Long,
    val formatLabel: String
)

/**
 * Shared streaming WAV recorder for PCM16 mono audio.
 * Writes directly to disk with a placeholder 44-byte header and patches RIFF/data sizes on close
 * so long calls never exhaust memory and partial recordings stay playable even if interrupted.
 */
class StreamingWavWriter(
    private val targetFile: File,
    val sampleRate: Int
) {
    private var out: BufferedOutputStream? = null
    private var dataBytesWritten: Long = 0L
    private var closed: Boolean = false
    private var scratchPcmBuf: ByteArray = ByteArray(1024)
    private val lock = Any()

    init {
        targetFile.parentFile?.mkdirs()
        val fos = FileOutputStream(targetFile)
        val bos = BufferedOutputStream(fos, 8192)
        bos.write(ByteArray(WAV_HEADER_SIZE))
        bos.flush()
        out = bos
    }

    fun writePcm16(samples: ShortArray, sampleCount: Int) {
        if (sampleCount <= 0) return
        val byteLen = sampleCount * 2
        synchronized(lock) {
            val stream = out ?: return
            if (closed) return
            if (scratchPcmBuf.size < byteLen) {
                scratchPcmBuf = ByteArray(byteLen)
            }
            val bytes = scratchPcmBuf
            for (i in 0 until sampleCount) {
                val s = samples[i].toInt()
                bytes[i * 2] = (s and 0xFF).toByte()
                bytes[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
            }
            stream.write(bytes, 0, byteLen)
            dataBytesWritten += byteLen.toLong()
        }
    }

    fun writePcmBytes(bytes: ByteArray, length: Int = bytes.size) {
        if (length <= 0) return
        synchronized(lock) {
            val stream = out ?: return
            if (closed) return
            stream.write(bytes, 0, length)
            dataBytesWritten += length.toLong()
        }
    }

    fun bytesWritten(): Long = synchronized(lock) { dataBytesWritten }

    fun finish(discardIfEmpty: Boolean = true): File? {
        synchronized(lock) {
            if (closed) return if (targetFile.exists() && targetFile.length() > WAV_HEADER_SIZE) targetFile else null
            closed = true
            runCatching {
                out?.flush()
                out?.close()
            }
            out = null
            if (dataBytesWritten <= 0L) {
                if (discardIfEmpty) runCatching { targetFile.delete() }
                return null
            }
            return runCatching {
                patchWavHeader(targetFile, sampleRate, dataBytesWritten)
                targetFile
            }.onFailure {
                Log.e(TAG, "Failed to finalize WAV header for ${targetFile.name}", it)
            }.getOrNull()
        }
    }

    companion object {
        const val WAV_HEADER_SIZE = 44

        fun patchWavHeader(file: File, sampleRate: Int, dataBytes: Long) {
            val safeData = dataBytes.coerceAtMost(0xFFFF_FFFFL - 36L)
            val totalDataLen = safeData + 36L
            val byteRate = sampleRate * 2L
            val header = ByteBuffer.allocate(WAV_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN).apply {
                put('R'.code.toByte()); put('I'.code.toByte()); put('F'.code.toByte()); put('F'.code.toByte())
                putInt(totalDataLen.toInt())
                put('W'.code.toByte()); put('A'.code.toByte()); put('V'.code.toByte()); put('E'.code.toByte())
                put('f'.code.toByte()); put('m'.code.toByte()); put('t'.code.toByte()); put(' '.code.toByte())
                putInt(16) // PCM subchunk size
                putShort(1) // PCM format
                putShort(1) // Mono channel
                putInt(sampleRate)
                putInt(byteRate.toInt())
                putShort(2) // Block align
                putShort(16) // Bits per sample
                put('d'.code.toByte()); put('a'.code.toByte()); put('t'.code.toByte()); put('a'.code.toByte())
                putInt(safeData.toInt())
            }.array()
            RandomAccessFile(file, "rw").use { raf ->
                raf.seek(0L)
                raf.write(header)
            }
        }
    }
}

class CallAudioRecorder(private val context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var recordThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var wavWriter: StreamingWavWriter? = null
    private var mediaPlayer: MediaPlayer? = null

    private val recordingActive = AtomicBoolean(false)
    @Volatile
    private var usingExternalFeed: Boolean = false
    @Volatile
    private var activeContactLabel: String = "call"
    @Volatile
    private var activeSourceLabel: String = ""
    @Volatile
    private var capturedPeakAmplitude: Int = 0
    @Volatile
    private var lastSavedFile: File? = null

    private val _playbackState = MutableStateFlow(RecordingPlaybackState())
    val playbackState: StateFlow<RecordingPlaybackState> = _playbackState.asStateFlow()

    private val progressRunnable = object : Runnable {
        override fun run() {
            val mp = mediaPlayer ?: return
            runCatching {
                if (mp.isPlaying) {
                    _playbackState.value = _playbackState.value.copy(
                        isPlaying = true,
                        positionMs = mp.currentPosition.coerceAtLeast(0),
                        durationMs = mp.duration.coerceAtLeast(0)
                    )
                    mainHandler.postDelayed(this, PLAYBACK_PROGRESS_INTERVAL_MS)
                }
            }
        }
    }

    val isRecording: Boolean
        get() = recordingActive.get()

    val currentSourceLabel: String
        get() = activeSourceLabel

    val hasCapturedAudibleSignal: Boolean
        get() = capturedPeakAmplitude > SILENCE_PEAK_THRESHOLD

    fun startRecordingDetailed(
        contactLabel: String,
        applyPureVoice: Boolean = false,
        suppressionLevel: NoiseSuppressionLevel = NoiseSuppressionLevel.STRONG,
        voicePreset: VoiceExtrasPreset = VoiceExtrasPreset.NATURAL,
        preferVoiceCallSource: Boolean = true
    ): RecordingStartResult {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return RecordingStartResult.PERMISSION_DENIED
        }
        // Prevent MainActivity and CallSessionActivity ViewModels from fighting over AudioRecord.
        synchronized(processCaptureLock) {
            if (activeProcessOwner != null && activeProcessOwner !== this && recordingActive.get()) {
                return RecordingStartResult.ALREADY_RECORDING
            }
            if (recordingActive.get()) {
                return RecordingStartResult.ALREADY_RECORDING
            }
            activeProcessOwner = this
        }

        activeContactLabel = contactLabel.ifBlank { "call" }
        usingExternalFeed = false
        capturedPeakAmplitude = 0
        activeSourceLabel = ""
        lastSavedFile = null

        val candidate = openWorkingAudioRecord(preferVoiceCallSource = preferVoiceCallSource)
        if (candidate == null) {
            releaseOwner()
            Log.w(TAG, "No usable AudioRecord source available for call recording")
            return RecordingStartResult.SOURCE_UNAVAILABLE
        }

        val (rec, sampleRate, bufferBytes, source, sourceName) = candidate
        val targetFile = createRecordingFile(appContext, activeContactLabel)
        val writer = runCatching { StreamingWavWriter(targetFile, sampleRate) }.getOrElse {
            Log.e(TAG, "Unable to create WAV file", it)
            runCatching { rec.stop() }
            runCatching { rec.release() }
            releaseOwner()
            return RecordingStartResult.SOURCE_UNAVAILABLE
        }

        audioRecord = rec
        wavWriter = writer
        activeSourceLabel = sourceName
        recordingActive.set(true)

        val thread = Thread({
            var activeRec = rec
            var activeSampleRate = sampleRate
            var activeWriter = writer
            try {
                runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO) }
                val dsp = if (applyPureVoice && activeSampleRate == 16000) {
                    PureVoiceDspProcessor(sampleRate = activeSampleRate, fftSize = 512, hopSize = 256)
                } else {
                    null
                }
                val frameSize = dsp?.hopSize ?: (bufferBytes / 4).coerceIn(256, 1024)
                val readShorts = ShortArray(frameSize)
                val outShorts = ShortArray(frameSize)
                var consecutiveErrors = 0
                var emptyReads = 0
                var peakLocal = 0
                var triedFallback = false

                while (recordingActive.get()) {
                    val read = try {
                        activeRec.read(readShorts, 0, frameSize)
                    } catch (e: Exception) {
                        Log.w(TAG, "AudioRecord read exception: ${e.message}")
                        -1
                    }

                    if (read > 0) {
                        consecutiveErrors = 0
                        emptyReads = 0
                        var framePeak = 0
                        for (i in 0 until read) {
                            val a = abs(readShorts[i].toInt())
                            if (a > framePeak) framePeak = a
                        }
                        if (framePeak > peakLocal) {
                            peakLocal = framePeak
                            capturedPeakAmplitude = peakLocal
                        }
                        val sourceBuf = if (dsp != null && activeSampleRate == 16000) {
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
                        activeWriter.writePcm16(sourceBuf, read)
                    } else if (read == 0) {
                        emptyReads++
                        if (emptyReads >= 25 && !triedFallback && source == MediaRecorder.AudioSource.VOICE_CALL) {
                            triedFallback = true
                            val fallback = openWorkingAudioRecord(
                                preferVoiceCallSource = false,
                                excludedSources = setOf(source)
                            )
                            if (fallback != null) {
                                runCatching { activeRec.stop() }
                                runCatching { activeRec.release() }
                                activeRec = fallback.record
                                activeSampleRate = fallback.sampleRate
                                audioRecord = activeRec
                                activeSourceLabel = fallback.sourceName
                                emptyReads = 0
                                if (activeSampleRate != activeWriter.sampleRate) {
                                    activeWriter.finish(discardIfEmpty = true)
                                    activeWriter = StreamingWavWriter(createRecordingFile(appContext, activeContactLabel), activeSampleRate)
                                    wavWriter = activeWriter
                                }
                            }
                        }
                        runCatching { Thread.sleep(10L) }
                    } else {
                        consecutiveErrors++
                        Log.w(TAG, "AudioRecord read error code=$read (count=$consecutiveErrors)")
                        if (consecutiveErrors >= 8) {
                            if (!triedFallback && source == MediaRecorder.AudioSource.VOICE_CALL) {
                                triedFallback = true
                                val fallback = openWorkingAudioRecord(
                                    preferVoiceCallSource = false,
                                    excludedSources = setOf(source)
                                )
                                if (fallback != null) {
                                    runCatching { activeRec.stop() }
                                    runCatching { activeRec.release() }
                                    activeRec = fallback.record
                                    activeSampleRate = fallback.sampleRate
                                    audioRecord = activeRec
                                    activeSourceLabel = fallback.sourceName
                                    consecutiveErrors = 0
                                    if (activeSampleRate != activeWriter.sampleRate) {
                                        activeWriter.finish(discardIfEmpty = true)
                                        activeWriter = StreamingWavWriter(createRecordingFile(appContext, activeContactLabel), activeSampleRate)
                                        wavWriter = activeWriter
                                    }
                                    continue
                                }
                            }
                            break
                        }
                        runCatching { Thread.sleep(20L) }
                    }
                }
            } finally {
                recordingActive.set(false)
                runCatching { activeRec.stop() }
                runCatching { activeRec.release() }
                if (audioRecord === activeRec) {
                    audioRecord = null
                }
                val saved = activeWriter.finish(discardIfEmpty = true)
                lastSavedFile = saved
                if (wavWriter === activeWriter) {
                    wavWriter = null
                }
                releaseOwner()
            }
        }, "Sufer-CallRec")
        thread.isDaemon = true
        recordThread = thread
        thread.start()

        return if (source == MediaRecorder.AudioSource.VOICE_CALL) {
            RecordingStartResult.STARTED
        } else {
            RecordingStartResult.STARTED_FALLBACK_MIC
        }
    }

    fun startRecording(
        contactLabel: String,
        applyPureVoice: Boolean = false,
        suppressionLevel: NoiseSuppressionLevel = NoiseSuppressionLevel.STRONG,
        voicePreset: VoiceExtrasPreset = VoiceExtrasPreset.NATURAL
    ): Boolean {
        val result = startRecordingDetailed(
            contactLabel = contactLabel,
            applyPureVoice = applyPureVoice,
            suppressionLevel = suppressionLevel,
            voicePreset = voicePreset
        )
        return result == RecordingStartResult.STARTED || result == RecordingStartResult.STARTED_FALLBACK_MIC
    }

    private data class AudioRecordCandidate(
        val record: AudioRecord,
        val sampleRate: Int,
        val bufferBytes: Int,
        val source: Int,
        val sourceName: String
    )

    private fun openWorkingAudioRecord(
        preferVoiceCallSource: Boolean,
        excludedSources: Set<Int> = emptySet()
    ): AudioRecordCandidate? {
        val orderedSources = buildList {
            if (preferVoiceCallSource) {
                add(MediaRecorder.AudioSource.VOICE_CALL to "VOICE_CALL")
            }
            add(MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION")
            add(MediaRecorder.AudioSource.VOICE_COMMUNICATION to "VOICE_COMMUNICATION")
            add(MediaRecorder.AudioSource.MIC to "MIC")
        }.filterNot { it.first in excludedSources }

        val sampleRates = intArrayOf(16000, 44100, 48000, 8000)
        for ((src, name) in orderedSources) {
            for (rate in sampleRates) {
                val minBuf = AudioRecord.getMinBufferSize(
                    rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBuf <= 0) continue
                val bufSize = (minBuf * 2).coerceAtLeast(4096)
                val rec = runCatching {
                    AudioRecord(
                        src,
                        rate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufSize
                    )
                }.getOrNull() ?: continue

                if (rec.state != AudioRecord.STATE_INITIALIZED) {
                    runCatching { rec.release() }
                    continue
                }
                val started = runCatching {
                    rec.startRecording()
                    rec.recordingState == AudioRecord.RECORDSTATE_RECORDING
                }.getOrDefault(false)
                if (!started) {
                    runCatching { rec.stop() }
                    runCatching { rec.release() }
                    continue
                }
                Log.i(TAG, "Opened call recorder source=$name sampleRate=$rate buf=$bufSize")
                return AudioRecordCandidate(rec, rate, bufSize, src, name)
            }
        }
        return null
    }

    /**
     * Shares a single AudioRecord capture from Pure Voice DSP so simultaneous noise reduction
     * and call recording do not fight over the device microphone and saves noise-cleaned audio.
     */
    fun startExternalFeed(contactLabel: String, sampleRate: Int = 16000): Boolean {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return false
        }
        stopRecording()
        activeContactLabel = contactLabel.ifBlank { "call" }
        usingExternalFeed = true
        capturedPeakAmplitude = 0
        lastSavedFile = null
        val file = createRecordingFile(appContext, activeContactLabel)
        wavWriter = runCatching { StreamingWavWriter(file, sampleRate) }.getOrNull() ?: return false
        activeSourceLabel = "PURE_VOICE_FEED"
        recordingActive.set(true)
        synchronized(processCaptureLock) { activeProcessOwner = this }
        return true
    }

    fun appendExternalPcm(samples: ShortArray, sampleCount: Int) {
        if (!recordingActive.get() || !usingExternalFeed || sampleCount <= 0) return
        var peak = capturedPeakAmplitude
        for (i in 0 until sampleCount) {
            val a = abs(samples[i].toInt())
            if (a > peak) peak = a
        }
        capturedPeakAmplitude = peak
        wavWriter?.writePcm16(samples, sampleCount)
    }

    fun stopRecording(): File? {
        val wasRecording = recordingActive.getAndSet(false)
        if (!wasRecording && wavWriter == null && recordThread == null) {
            return null
        }

        val wasExternal = usingExternalFeed
        usingExternalFeed = false

        val rec = audioRecord
        runCatching { rec?.stop() }

        val thread = recordThread
        recordThread = null
        if (thread != null && thread !== Thread.currentThread()) {
            runCatching { thread.join(1800L) }
        }

        val saved = if (wasExternal) {
            val w = wavWriter
            wavWriter = null
            releaseOwner()
            w?.finish(discardIfEmpty = true)
        } else {
            val fromThread = lastSavedFile
            lastSavedFile = null
            if (fromThread != null) {
                fromThread
            } else {
                val w = wavWriter
                wavWriter = null
                releaseOwner()
                w?.finish(discardIfEmpty = true)
            }
        }
        return saved?.takeIf { it.exists() && it.length() > StreamingWavWriter.WAV_HEADER_SIZE }
    }

    private fun releaseOwner() {
        synchronized(processCaptureLock) {
            if (activeProcessOwner === this) {
                activeProcessOwner = null
            }
        }
    }

    fun listRecordings(): List<File> = listRecordings(appContext)

    fun listRecordingInfos(): List<CallRecordingInfo> = listRecordings(appContext).map { file ->
        parseRecordingInfo(file)
    }

    fun playRecording(file: File, onComplete: () -> Unit) {
        stopPlayback()
        if (!file.exists() || file.length() <= 0L) {
            _playbackState.value = RecordingPlaybackState(errorMessage = "Recording file is missing")
            onComplete()
            return
        }
        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    stopPlayback()
                    onComplete()
                }
                setOnErrorListener { _, _, _ ->
                    _playbackState.value = RecordingPlaybackState(errorMessage = "Could not play this recording")
                    stopPlayback()
                    onComplete()
                    true
                }
                prepare()
                start()
            }
            mediaPlayer = mp
            _playbackState.value = RecordingPlaybackState(
                filePath = file.absolutePath,
                isPlaying = true,
                positionMs = 0,
                durationMs = mp.duration.coerceAtLeast(0),
                errorMessage = null
            )
            mainHandler.removeCallbacks(progressRunnable)
            mainHandler.postDelayed(progressRunnable, PLAYBACK_PROGRESS_INTERVAL_MS)
        } catch (e: Exception) {
            Log.e(TAG, "Playback failed for ${file.name}", e)
            _playbackState.value = RecordingPlaybackState(errorMessage = "Playback failed: ${e.localizedMessage ?: "error"}")
            stopPlayback()
            onComplete()
        }
    }

    fun pauseOrResumePlayback(file: File, onComplete: () -> Unit) {
        val current = _playbackState.value
        val mp = mediaPlayer
        if (mp != null && current.filePath == file.absolutePath) {
            runCatching {
                if (mp.isPlaying) {
                    mp.pause()
                    mainHandler.removeCallbacks(progressRunnable)
                    _playbackState.value = current.copy(
                        isPlaying = false,
                        positionMs = mp.currentPosition.coerceAtLeast(0)
                    )
                } else {
                    mp.start()
                    _playbackState.value = current.copy(isPlaying = true)
                    mainHandler.removeCallbacks(progressRunnable)
                    mainHandler.postDelayed(progressRunnable, PLAYBACK_PROGRESS_INTERVAL_MS)
                }
            }.onFailure {
                playRecording(file, onComplete)
            }
        } else {
            playRecording(file, onComplete)
        }
    }

    fun seekPlayback(positionMs: Int) {
        val mp = mediaPlayer ?: return
        runCatching {
            val clamped = positionMs.coerceIn(0, mp.duration.coerceAtLeast(0))
            mp.seekTo(clamped)
            _playbackState.value = _playbackState.value.copy(positionMs = clamped)
        }
    }

    fun stopPlayback() {
        mainHandler.removeCallbacks(progressRunnable)
        val mp = mediaPlayer
        mediaPlayer = null
        if (mp != null) {
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
        _playbackState.value = RecordingPlaybackState()
    }

    fun shareRecording(context: Context, file: File): Boolean {
        if (!file.exists()) return false
        return runCatching {
            val authority = "${context.packageName}.fileprovider"
            val uri = FileProvider.getUriForFile(context, authority, file)
            val mime = when (file.extension.lowercase()) {
                "wav" -> "audio/wav"
                "m4a", "mp4" -> "audio/mp4"
                "3gp" -> "audio/3gpp"
                "amr" -> "audio/amr"
                "mp3" -> "audio/mpeg"
                else -> "audio/*"
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Share call recording").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.onFailure {
            Log.e(TAG, "Failed to share recording ${file.name}", it)
        }.getOrDefault(false)
    }

    companion object {
        private const val PLAYBACK_PROGRESS_INTERVAL_MS = 180L
        private const val SILENCE_PEAK_THRESHOLD = 120
        private val SUPPORTED_EXTENSIONS = setOf("wav", "m4a", "3gp", "amr", "mp3")
        private val processCaptureLock = Any()
        @Volatile
        private var activeProcessOwner: CallAudioRecorder? = null

        fun recordingsDir(context: Context): File =
            File(context.applicationContext.filesDir, "call_recordings").apply { mkdirs() }

        fun createRecordingFile(context: Context, contactLabel: String): File {
            val dir = recordingsDir(context)
            val safeName = contactLabel
                .trim()
                .replace(Regex("[^a-zA-Z0-9_-]+"), "_")
                .trim('_')
                .ifBlank { "call" }
                .take(28)
            return File(dir, "${safeName}_${System.currentTimeMillis()}.wav")
        }

        fun listRecordings(context: Context): List<File> {
            val dir = File(context.applicationContext.filesDir, "call_recordings")
            if (!dir.exists()) return emptyList()
            return dir.listFiles()
                ?.filter { file ->
                    file.isFile &&
                        file.extension.lowercase() in SUPPORTED_EXTENSIONS &&
                        if (file.extension.equals("wav", ignoreCase = true)) {
                            file.length() > StreamingWavWriter.WAV_HEADER_SIZE
                        } else {
                            file.length() > 0L
                        }
                }
                ?.sortedByDescending { it.lastModified() }
                .orEmpty()
        }

        fun parseRecordingInfo(file: File): CallRecordingInfo {
            val baseName = file.nameWithoutExtension
            val lastUnderscore = baseName.lastIndexOf('_')
            val possibleTs = if (lastUnderscore > 0) baseName.substring(lastUnderscore + 1).toLongOrNull() else null
            val rawLabel = if (possibleTs != null && possibleTs > 1_000_000_000_000L) {
                baseName.substring(0, lastUnderscore)
            } else {
                baseName
            }
            val displayTitle = rawLabel
                .replace('_', ' ')
                .replace(Regex("\\s+"), " ")
                .trim()
                .ifBlank { "Call recording" }
            val timestampMs = possibleTs?.takeIf { it > 1_000_000_000_000L } ?: file.lastModified()
            val durationMs = computeDurationMs(file)
            return CallRecordingInfo(
                file = file,
                displayTitle = displayTitle,
                timestampMs = timestampMs,
                durationMs = durationMs,
                sizeBytes = file.length(),
                formatLabel = file.extension.uppercase().ifBlank { "WAV" }
            )
        }

        fun computeDurationMs(file: File): Long {
            if (!file.exists()) return 0L
            if (file.extension.equals("wav", ignoreCase = true) && file.length() > StreamingWavWriter.WAV_HEADER_SIZE) {
                val wavDuration = runCatching {
                    RandomAccessFile(file, "r").use { raf ->
                        val header = ByteArray(StreamingWavWriter.WAV_HEADER_SIZE)
                        raf.readFully(header)
                        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
                        val byteRate = buf.getInt(28).toLong() and 0xFFFF_FFFFL
                        val dataBytes = (file.length() - StreamingWavWriter.WAV_HEADER_SIZE).coerceAtLeast(0L)
                        if (byteRate > 0L) (dataBytes * 1000L) / byteRate else 0L
                    }
                }.getOrDefault(0L)
                if (wavDuration > 0L) return wavDuration
            }
            return runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.absolutePath)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                } finally {
                    retriever.release()
                }
            }.getOrDefault(0L)
        }

        fun formatDuration(durationMs: Long): String {
            val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0L) {
                "%d:%02d:%02d".format(hours, minutes, seconds)
            } else {
                "%02d:%02d".format(minutes, seconds)
            }
        }

        fun formatFileSize(bytes: Long): String {
            return when {
                bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
                bytes >= 1024L -> "${(bytes / 1024L).coerceAtLeast(1L)} KB"
                else -> "$bytes B"
            }
        }
    }
}
