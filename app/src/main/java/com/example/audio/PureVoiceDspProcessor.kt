package com.example.audio

import com.example.data.preferences.VoiceExtrasPreset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class DspFrameMetrics(
    val rawLevelDb: Float,
    val suppressedLevelDb: Float,
    val attenuationDb: Float,
    val voiceConfidence: Float,
    val isVoiceActive: Boolean,
    val spectrumBars: List<Float>
)

data class OfflineAcousticProfile(
    val noiseType: String,
    val recommendedLevel: NoiseSuppressionLevel,
    val avgRmsDb: Float,
    val dominantBandHz: Int,
    val summary: String
)

private class BiquadFilter(
    private val b0: Float,
    private val b1: Float,
    private val b2: Float,
    private val a1: Float,
    private val a2: Float
) {
    private var z1 = 0f
    private var z2 = 0f

    fun process(x: Float): Float {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y
    }

    fun reset() {
        z1 = 0f
        z2 = 0f
    }

    companion object {
        fun highPassButterworth(sampleRate: Int, cutoffHz: Float): BiquadFilter {
            val w0 = 2.0 * PI * cutoffHz / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * 0.70710678)
            val a0 = 1.0 + alpha
            val b0 = ((1.0 + cosW0) * 0.5) / a0
            val b1 = -(1.0 + cosW0) / a0
            val b2 = b0
            val a1 = (-2.0 * cosW0) / a0
            val a2 = (1.0 - alpha) / a0
            return BiquadFilter(b0.toFloat(), b1.toFloat(), b2.toFloat(), a1.toFloat(), a2.toFloat())
        }

        fun notch(sampleRate: Int, centerHz: Float, q: Float = 10f): BiquadFilter {
            val w0 = 2.0 * PI * centerHz / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            val b0 = 1.0 / a0
            val b1 = (-2.0 * cosW0) / a0
            val b2 = b0
            val a1 = b1
            val a2 = (1.0 - alpha) / a0
            return BiquadFilter(b0.toFloat(), b1.toFloat(), b2.toFloat(), a1.toFloat(), a2.toFloat())
        }
    }
}

/**
 * Pure-Kotlin STFT Decision-Directed Wiener + Biquad Rumble/Hum DSP processor.
 * Designed specifically to remove vehicle rumble, fan/AC whir, and 50/60/100/120 Hz
 * electrical humming in pure software WITHOUT echo, reverb, or karaoke/musical artifacts:
 * - Zero hardware AEC/NS/karaoke filters; natural dry voice timbre preserved.
 * - 2nd-order Butterworth 115 Hz high-pass cuts vehicle/road/wind sub-bass.
 * - Cascaded narrow IIR notches (50/60/100/120 Hz, Q=10) cancel electrical & fan hum.
 * - Root-Hann 50% overlap-add + 3-bin frequency-smoothed Decision-Directed Wiener gain
 *   eliminates stationary fan/traffic noise without watery karaoke warble.
 */
class PureVoiceDspProcessor(
    val sampleRate: Int = 16_000,
    val fftSize: Int = 256,
    val hopSize: Int = 128
) {
    private val bins = fftSize / 2 + 1
    private val binHz = sampleRate.toFloat() / fftSize
    private val speechStartBin = max(1, (280f / binHz).toInt())
    private val speechEndBin = min(bins - 1, (3450f / binHz).toInt())
    private val lowRumbleEndBin = max(2, (240f / binHz).toInt())
    private val fanRoarEndBin = min(bins - 1, max(lowRumbleEndBin + 1, (650f / binHz).toInt()))
    private val speechBinCount = max(1, speechEndBin - speechStartBin + 1)

    // Pre-filters: 115 Hz Butterworth HPF + 50/60/100/120 Hz hum notches
    private val rumbleHighPass = BiquadFilter.highPassButterworth(sampleRate, 115f)
    private val humNotch50 = BiquadFilter.notch(sampleRate, 50f, q = 10f)
    private val humNotch60 = BiquadFilter.notch(sampleRate, 60f, q = 10f)
    private val humNotch100 = BiquadFilter.notch(sampleRate, 100f, q = 10f)
    private val humNotch120 = BiquadFilter.notch(sampleRate, 120f, q = 10f)

    // Root-Hann window: w[i]^2 + w[i + hop]^2 == 1.0 identically for 50% overlap-add
    private val rootHann = FloatArray(fftSize) { i ->
        sqrt(0.5 * (1.0 - cos(2.0 * PI * i / fftSize))).toFloat()
    }

    private val inputRing = FloatArray(fftSize)
    private val outputOverlap = FloatArray(fftSize)
    private val noisePsd = FloatArray(bins) { 1e-6f }
    private val minTracker = FloatArray(bins) { 1e-4f }
    private val prevPostGainPower = FloatArray(bins) { 1e-6f }
    private val rawTargetGains = FloatArray(bins) { 1f }
    private val smoothedGain = FloatArray(bins) { 1f }
    private val fftReal = FloatArray(fftSize)
    private val fftImag = FloatArray(fftSize)
    private val mag = FloatArray(bins)
    private val powers = FloatArray(bins)
    private val filteredHopBuffer = FloatArray(hopSize)

    private var frameCount = 0

    fun reset() {
        inputRing.fill(0f)
        outputOverlap.fill(0f)
        noisePsd.fill(1e-6f)
        minTracker.fill(1e-4f)
        prevPostGainPower.fill(1e-6f)
        rawTargetGains.fill(1f)
        smoothedGain.fill(1f)
        rumbleHighPass.reset()
        humNotch50.reset()
        humNotch60.reset()
        humNotch100.reset()
        humNotch120.reset()
        frameCount = 0
    }

    fun processFrame(
        inputPcm: ShortArray,
        sampleCount: Int = hopSize,
        outputPcm: ShortArray,
        enableNoiseReduction: Boolean,
        level: NoiseSuppressionLevel,
        voicePreset: VoiceExtrasPreset = VoiceExtrasPreset.NATURAL
    ): DspFrameMetrics {
        val count = sampleCount.coerceIn(0, hopSize)
        System.arraycopy(inputRing, hopSize, inputRing, 0, fftSize - hopSize)

        var sumSqRaw = 0.0
        for (i in 0 until count) {
            val raw = inputPcm[i] / 32768f
            sumSqRaw += raw * raw

            val sampleForRing = if (enableNoiseReduction) {
                var s = rumbleHighPass.process(raw)
                s = humNotch50.process(s)
                s = humNotch60.process(s)
                s = humNotch100.process(s)
                s = humNotch120.process(s)
                s
            } else {
                raw
            }
            filteredHopBuffer[i] = sampleForRing
            inputRing[fftSize - hopSize + i] = sampleForRing
        }
        for (i in count until hopSize) {
            filteredHopBuffer[i] = 0f
            inputRing[fftSize - hopSize + i] = 0f
        }

        for (i in 0 until fftSize) {
            fftReal[i] = inputRing[i] * rootHann[i]
            fftImag[i] = 0f
        }
        fftRadix2(fftReal, fftImag, inverse = false)

        // Pass 1: inspect spectrum, compute voice-band energy & VAD speech confidence
        var speechEnergy = 0f
        var speechExcessRatioSum = 0f
        var totalEnergy = 1e-9f

        for (k in 0 until bins) {
            val re = fftReal[k]
            val im = fftImag[k]
            val p = re * re + im * im
            powers[k] = p
            mag[k] = sqrt(p)
            totalEnergy += p
            if (k in speechStartBin..speechEndBin) {
                speechEnergy += p
                val binNoise = max(noisePsd[k], 1e-7f)
                speechExcessRatioSum += min(p / binNoise, 25f)
            }
        }

        val rawRms = sqrt(sumSqRaw / max(1, count)).toFloat().coerceAtLeast(1e-5f)
        val voiceBandFraction = (speechEnergy / totalEnergy).coerceIn(0f, 1f)
        val meanSpeechSnr = speechExcessRatioSum / speechBinCount

        val isVoiceActive = frameCount >= 2 &&
            rawRms > 0.006f &&
            meanSpeechSnr > 2.4f &&
            voiceBandFraction > 0.34f

        val snrScore = ((meanSpeechSnr - 1.2f) / 6.0f).coerceIn(0f, 1f)
        val voiceConf = (voiceBandFraction * 0.45f + snrScore * 0.55f)
            .let { if (rawRms < 0.004f) it * 0.25f else it }
            .coerceIn(0f, 1f)

        // Pass 2a: VAD-gated noise PSD update & pure Decision-Directed Wiener raw gains
        val overSub = level.overSubtraction
        val floor = level.spectralFloor
        val ddAlpha = 0.90f

        for (k in 0 until bins) {
            val p = powers[k]

            if (frameCount == 0) {
                noisePsd[k] = min(p, 0.08f)
                minTracker[k] = max(noisePsd[k], 1e-7f)
            } else {
                minTracker[k] = min(minTracker[k] * 1.004f, max(p, 1e-7f))
                if (!isVoiceActive && p < noisePsd[k] * 2.5f) {
                    noisePsd[k] = noisePsd[k] * 0.85f + p * 0.15f
                } else if (p < noisePsd[k]) {
                    noisePsd[k] = noisePsd[k] * 0.72f + p * 0.28f
                } else {
                    noisePsd[k] = max(minTracker[k] * 1.15f, noisePsd[k] * 0.996f)
                }
            }

            rawTargetGains[k] = if (enableNoiseReduction) {
                val safeNoise = max(noisePsd[k], 1e-8f)
                val snrPost = p / safeNoise
                val snrInst = max(snrPost - 1f, 0f)
                val xiPrev = prevPostGainPower[k] / safeNoise
                val xi = ddAlpha * xiPrev + (1f - ddAlpha) * snrInst

                // Smooth Decision-Directed Wiener (no hard subtraction that creates karaoke warble)
                val wiener = xi / (xi + 0.65f * overSub)
                val bandWeight = when {
                    k < lowRumbleEndBin -> 0.42f // Extra vehicle/road rumble & hum cut
                    k < fanRoarEndBin && snrPost < 2.3f -> 0.68f // Stationary fan/AC low roar cut
                    k in speechStartBin..speechEndBin -> 1.0f // Natural core speech band
                    else -> 0.82f // Gentle air/hiss control without metallic artifacts
                }
                val weighted = (wiener * bandWeight).coerceIn(floor, 1f)
                if (isVoiceActive && k in speechStartBin..speechEndBin) {
                    max(weighted, 0.28f)
                } else {
                    weighted
                }
            } else {
                1f
            }
        }

        // Pass 2b: 3-bin cross-frequency smoothing eliminates musical/karaoke peaks cleanly
        for (k in 0 until bins) {
            val re = fftReal[k]
            val im = fftImag[k]
            val p = powers[k]

            val targetGain = if (enableNoiseReduction && k in 1 until bins - 1) {
                (0.20f * rawTargetGains[k - 1] +
                    0.60f * rawTargetGains[k] +
                    0.20f * rawTargetGains[k + 1]).coerceIn(floor, 1f)
            } else {
                rawTargetGains[k]
            }

            // Fast speech-onset attack (0.68), smooth release (0.28)
            val smoothAlpha = if (targetGain > smoothedGain[k]) 0.68f else 0.28f
            smoothedGain[k] = smoothedGain[k] * (1f - smoothAlpha) + targetGain * smoothAlpha

            val freqHz = k * binHz
            val voiceContour = when (voicePreset) {
                VoiceExtrasPreset.NATURAL -> 1f
                VoiceExtrasPreset.STUDIO_CRISP -> when {
                    freqHz in 1800f..3600f -> 1.18f
                    freqHz < 220f -> 0.88f
                    else -> 1f
                }
                VoiceExtrasPreset.WARM_TONE -> when {
                    freqHz in 180f..550f -> 1.16f
                    freqHz > 3000f -> 0.90f
                    else -> 1f
                }
                VoiceExtrasPreset.BRIGHT_VOICE -> when {
                    freqHz in 2200f..4200f -> 1.22f
                    freqHz in 1000f..2200f -> 1.08f
                    else -> 0.96f
                }
            }

            val g = (smoothedGain[k] * voiceContour).coerceIn(0f, 1.35f)
            prevPostGainPower[k] = p * g * g

            fftReal[k] = re * g
            fftImag[k] = im * g
            if (k in 1 until fftSize / 2) {
                val mirror = fftSize - k
                fftReal[mirror] = fftReal[mirror] * g
                fftImag[mirror] = fftImag[mirror] * g
            }
        }

        // Inverse FFT + Root-Hann Overlap-Add (unity reconstruction: w1^2 + w2^2 == 1.0)
        fftRadix2(fftReal, fftImag, inverse = true)
        for (i in 0 until fftSize) {
            outputOverlap[i] += fftReal[i] * rootHann[i]
        }

        var sumSqClean = 0.0
        for (i in 0 until hopSize) {
            val cleaned = if (enableNoiseReduction) {
                softClip(outputOverlap[i])
            } else {
                filteredHopBuffer[i].coerceIn(-0.98f, 0.98f)
            }
            sumSqClean += cleaned * cleaned
            if (i < outputPcm.size) {
                outputPcm[i] = (cleaned * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            }
        }
        System.arraycopy(outputOverlap, hopSize, outputOverlap, 0, fftSize - hopSize)
        for (i in fftSize - hopSize until fftSize) {
            outputOverlap[i] = 0f
        }

        frameCount++

        val cleanRms = sqrt(sumSqClean / max(1, count)).toFloat().coerceAtLeast(1e-5f)
        val rawDb = (20.0 * log10(rawRms.toDouble())).toFloat().coerceIn(-60f, 0f)
        val cleanDb = (20.0 * log10(cleanRms.toDouble())).toFloat().coerceIn(-60f, 0f)
        val attenuation = if (enableNoiseReduction) (rawDb - cleanDb).coerceAtLeast(0f) else 0f

        // Dynamic Log-dB scaled 16-band spectrum bars spanning 100 Hz .. 4000 Hz
        val barMinBin = max(1, (100f / binHz).toInt())
        val barMaxBin = min(bins, max(barMinBin + 16, (4000f / binHz).toInt()))
        val binsPerBar = max(1f, (barMaxBin - barMinBin) / 16f)
        val scaleRef = sqrt(fftSize.toFloat()) * 2f

        val bars = (0 until 16).map { band ->
            val startBin = min(bins - 1, barMinBin + (band * binsPerBar).toInt())
            val endBin = min(bins, max(startBin + 1, barMinBin + ((band + 1) * binsPerBar).toInt()))
            var bandPower = 0f
            for (b in startBin until endBin) {
                val m = mag[b] * smoothedGain[b]
                bandPower += m * m
            }
            val avgMag = sqrt(bandPower / max(1, endBin - startBin)).coerceAtLeast(1e-5f)
            val db = (20.0 * log10((avgMag / scaleRef).toDouble())).toFloat()
            ((db + 52f) / 46f).coerceIn(0.06f, 1f)
        }

        return DspFrameMetrics(
            rawLevelDb = rawDb,
            suppressedLevelDb = cleanDb,
            attenuationDb = attenuation,
            voiceConfidence = voiceConf,
            isVoiceActive = isVoiceActive,
            spectrumBars = bars
        )
    }

    private fun softClip(x: Float): Float {
        return when {
            x > 0.95f -> 0.95f + 0.03f * ((x - 0.95f) / (1f + (x - 0.95f)))
            x < -0.95f -> -0.95f - 0.03f * ((-x - 0.95f) / (1f + (-x - 0.95f)))
            else -> x
        }.coerceIn(-0.98f, 0.98f)
    }

    companion object {
        fun fftRadix2(real: FloatArray, imag: FloatArray, inverse: Boolean) {
            val n = real.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j xor bit
                if (i < j) {
                    val tr = real[i]; val ti = imag[i]
                    real[i] = real[j]; imag[i] = imag[j]
                    real[j] = tr; imag[j] = ti
                }
            }

            var len = 2
            while (len <= n) {
                val ang = (if (inverse) 2.0 else -2.0) * PI / len
                val wlenCos = cos(ang).toFloat()
                val wlenSin = sin(ang).toFloat()
                var i = 0
                while (i < n) {
                    var wCos = 1f
                    var wSin = 0f
                    for (k in 0 until len / 2) {
                        val evenIdx = i + k
                        val oddIdx = i + k + len / 2
                        val uRe = real[evenIdx]
                        val uIm = imag[evenIdx]
                        val vRe = real[oddIdx] * wCos - imag[oddIdx] * wSin
                        val vIm = real[oddIdx] * wSin + imag[oddIdx] * wCos
                        real[evenIdx] = uRe + vRe
                        imag[evenIdx] = uIm + vIm
                        real[oddIdx] = uRe - vRe
                        imag[oddIdx] = uIm - vIm
                        val nextCos = wCos * wlenCos - wSin * wlenSin
                        wSin = wCos * wlenSin + wSin * wlenCos
                        wCos = nextCos
                    }
                    i += len
                }
                len = len shl 1
            }

            if (inverse) {
                val invN = 1f / n
                for (i in 0 until n) {
                    real[i] *= invN
                    imag[i] *= invN
                }
            }
        }

        /**
         * Offline Mega-Brain Acoustic Spectrum Profiler.
         * Analyzes captured 16kHz PCM16 WAV bytes without any cloud call.
         */
        fun analyzeWavNoiseProfile(wavBytes: ByteArray): OfflineAcousticProfile {
            val headerSize = 44
            if (wavBytes.size <= headerSize + 512) {
                return OfflineAcousticProfile(
                    noiseType = "Quiet",
                    recommendedLevel = NoiseSuppressionLevel.BALANCED,
                    avgRmsDb = -52f,
                    dominantBandHz = 250,
                    summary = "Sample too short or quiet; Pure Software DSP ready."
                )
            }

            val pcmLen = wavBytes.size - headerSize
            val sampleCount = pcmLen / 2
            val samples = FloatArray(sampleCount)
            var sumSqAll = 0.0
            for (i in 0 until sampleCount) {
                val lo = wavBytes[headerSize + i * 2].toInt() and 0xFF
                val hi = wavBytes[headerSize + i * 2 + 1].toInt() shl 8
                val s = (hi or lo).toShort() / 32768f
                samples[i] = s
                sumSqAll += s * s
            }

            val avgRms = sqrt(sumSqAll / sampleCount).toFloat().coerceAtLeast(1e-5f)
            val avgRmsDb = (20.0 * log10(avgRms.toDouble())).toFloat().coerceIn(-60f, 0f)

            val n = 256
            val hop = 128
            val bins = n / 2 + 1
            val hann = FloatArray(n) { i -> (0.5 * (1.0 - cos(2.0 * PI * i / n))).toFloat() }
            val avgPower = FloatArray(bins)
            val re = FloatArray(n)
            val im = FloatArray(n)
            var frameRmsMin = Float.MAX_VALUE
            var frameRmsMax = 0f
            var frames = 0

            var pos = 0
            while (pos + n <= sampleCount) {
                var fSq = 0.0
                for (i in 0 until n) {
                    val x = samples[pos + i]
                    fSq += x * x
                    re[i] = x * hann[i]
                    im[i] = 0f
                }
                val fRms = sqrt(fSq / n).toFloat()
                frameRmsMin = min(frameRmsMin, fRms)
                frameRmsMax = max(frameRmsMax, fRms)

                fftRadix2(re, im, inverse = false)
                for (k in 0 until bins) {
                    avgPower[k] += re[k] * re[k] + im[k] * im[k]
                }
                frames++
                pos += hop
            }

            if (frames == 0) {
                return OfflineAcousticProfile(
                    noiseType = "Quiet",
                    recommendedLevel = NoiseSuppressionLevel.BALANCED,
                    avgRmsDb = avgRmsDb,
                    dominantBandHz = 250,
                    summary = "Quiet room (${avgRmsDb.toInt()} dBFS). Balanced pure software mode preserves natural voice."
                )
            }

            var totalP = 1e-9
            var lowP = 0.0
            var speechP = 0.0
            var highP = 0.0
            var logGeomSum = 0.0
            var arithSum = 0.0
            var peakBin = 1
            var peakPower = -1f

            for (k in 1 until bins) {
                val p = (avgPower[k] / frames).coerceAtLeast(1e-10f)
                totalP += p
                when {
                    k <= 5 -> lowP += p
                    k <= 51 -> speechP += p
                    else -> highP += p
                }
                logGeomSum += ln(p.toDouble())
                arithSum += p
                if (p > peakPower) {
                    peakPower = p
                    peakBin = k
                }
            }

            val dominantHz = (peakBin * 16_000f / n).toInt()
            val lowRatio = (lowP / totalP).toFloat()
            val speechRatio = (speechP / totalP).toFloat()
            val highRatio = (highP / totalP).toFloat()
            val geomMean = kotlin.math.exp(logGeomSum / (bins - 1))
            val arithMean = (arithSum / (bins - 1)).coerceAtLeast(1e-10)
            val spectralFlatness = (geomMean / arithMean).toFloat().coerceIn(0f, 1f)
            val crestRatio = (frameRmsMax / max(frameRmsMin, 1e-4f)).coerceIn(1f, 30f)

            val (noiseType, level) = when {
                avgRmsDb < -44f -> "Quiet" to NoiseSuppressionLevel.BALANCED
                lowRatio > 0.50f && crestRatio > 2.4f -> "Wind" to NoiseSuppressionLevel.ULTRA
                lowRatio > 0.34f && crestRatio <= 2.4f -> "Fan/AC" to NoiseSuppressionLevel.STRONG
                speechRatio > 0.48f && avgRmsDb > -36f -> "Crowd" to NoiseSuppressionLevel.ULTRA
                avgRmsDb > -28f || (highRatio > 0.25f && spectralFlatness > 0.32f) ->
                    "Street Traffic" to NoiseSuppressionLevel.ULTRA
                avgRmsDb > -36f -> "Street Traffic" to NoiseSuppressionLevel.STRONG
                else -> "Fan/AC" to NoiseSuppressionLevel.BALANCED
            }

            val summary = "Measured ${avgRmsDb.toInt()} dBFS room floor (peak ~${dominantHz} Hz, " +
                "${(lowRatio * 100).toInt()}% low-band). Detected $noiseType — ${level.label} pure software cut active."

            return OfflineAcousticProfile(
                noiseType = noiseType,
                recommendedLevel = level,
                avgRmsDb = avgRmsDb,
                dominantBandHz = dominantHz,
                summary = summary
            )
        }
    }
}
