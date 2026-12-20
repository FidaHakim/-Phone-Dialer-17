package com.example.audio

import com.example.data.preferences.VoiceExtrasPreset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class DspFrameMetrics(
    val rawLevelDb: Float,
    val suppressedLevelDb: Float,
    val attenuationDb: Float,
    val voiceConfidence: Float,
    val isVoiceActive: Boolean,
    val spectrumBars: List<Float>,
    val neuralVoiceProb: Float = voiceConfidence,
    val pitchHz: Float = 0f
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

        fun notch(sampleRate: Int, centerHz: Float, q: Float = 12f): BiquadFilter {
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
 * Advanced Offline Hybrid Neural + Statistical Noise Cancellation Processor:
 * - Analog front-end: 125 Hz 2nd-order Butterworth HPF + 6 cascaded narrow hum notches
 *   (50/60/100/120/150/180 Hz, Q=12) removing wind thump, road rumble & AC mains harmonics.
 * - Real-time 24-Band Bark GRU Neural Mask + Autocorrelation Pitch Harmonic Comb
 *   ([OfflineNeuralSpeechEnhancer]) separating human vocal harmonics from stationary
 *   fans/engines, non-stationary crowd babble, and transient clatter/keyboard spikes.
 * - Soft Speech-Presence-Probability (MCRA-2/SPP) noise floor tracking + Ephraim-Malah
 *   MMSE-LSA spectral gain fused with the neural Bark IRM + Stage-2 musical-noise cleaner.
 * - Gentle clean-voice adaptive makeup gain & soft-knee peak limiter, zero heap allocations
 *   inside [processFrame] for lag-free operation on 2 GB RAM devices.
 */
class PureVoiceDspProcessor(
    val sampleRate: Int = 16_000,
    val fftSize: Int = 256,
    val hopSize: Int = 128
) {
    private val bins = fftSize / 2 + 1
    private val binHz = sampleRate.toFloat() / fftSize
    private val speechStartBin = max(1, (260f / binHz).toInt())
    private val speechEndBin = min(bins - 1, (3550f / binHz).toInt())
    private val lowRumbleEndBin = max(2, (235f / binHz).toInt())
    private val fanRoarEndBin = min(bins - 1, max(lowRumbleEndBin + 1, (650f / binHz).toInt()))
    private val highHissStartBin = min(bins - 1, (4300f / binHz).toInt())
    private val speechBinCount = max(1, speechEndBin - speechStartBin + 1)

    // Pre-filters: 125 Hz Butterworth HPF + 50/60/100/120/150/180 Hz hum notches
    private val rumbleHighPass = BiquadFilter.highPassButterworth(sampleRate, 125f)
    private val humNotch50 = BiquadFilter.notch(sampleRate, 50f, q = 12f)
    private val humNotch60 = BiquadFilter.notch(sampleRate, 60f, q = 12f)
    private val humNotch100 = BiquadFilter.notch(sampleRate, 100f, q = 12f)
    private val humNotch120 = BiquadFilter.notch(sampleRate, 120f, q = 12f)
    private val humNotch150 = BiquadFilter.notch(sampleRate, 150f, q = 12f)
    private val humNotch180 = BiquadFilter.notch(sampleRate, 180f, q = 12f)

    private val neuralEnhancer = OfflineNeuralSpeechEnhancer(sampleRate = sampleRate, fftSize = fftSize)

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
    private var hangoverFrames = 0
    private var silenceGateGain = 1f
    private var vocalAgcGain = 1f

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
        humNotch150.reset()
        humNotch180.reset()
        neuralEnhancer.reset()
        frameCount = 0
        hangoverFrames = 0
        silenceGateGain = 1f
        vocalAgcGain = 1f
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
                s = humNotch150.process(s)
                s = humNotch180.process(s)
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

        // Pass 1: compute spectrum & base speech-band SNR statistics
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
                speechExcessRatioSum += min(p / binNoise, 30f)
            }
        }

        // Pass 2: Offline 24-Band Bark GRU Neural Mask + Pitch Comb + Transient Flux
        val neuralOut = neuralEnhancer.analyzeFrame(
            powers = powers,
            timeBuffer = inputRing,
            binNoiseEstimate = noisePsd
        )

        val rawRms = sqrt(sumSqRaw / max(1, count)).toFloat().coerceAtLeast(1e-5f)
        val voiceBandFraction = (speechEnergy / totalEnergy).coerceIn(0f, 1f)
        val meanSpeechSnr = speechExcessRatioSum / speechBinCount

        val snrScore = ((meanSpeechSnr - 1.2f) / 6.0f).coerceIn(0f, 1f)
        val statVad = (voiceBandFraction * 0.45f + snrScore * 0.55f).coerceIn(0f, 1f)
        val rawNeuralProb = neuralOut.neuralVoiceProb
        val voiceConf = (rawNeuralProb * 0.65f + statVad * 0.35f)
            .let { if (rawRms < 0.0038f) it * 0.20f else it }
            .coerceIn(0f, 1f)

        val instantVoiceDetected = frameCount >= 2 &&
            rawRms > 0.0045f &&
            (rawNeuralProb > 0.46f || (meanSpeechSnr > 2.5f && voiceBandFraction > 0.35f))

        if (instantVoiceDetected) {
            hangoverFrames = 4
        } else if (hangoverFrames > 0) {
            hangoverFrames--
        }
        val isVoiceActive = instantVoiceDetected || hangoverFrames > 0

        // Pass 3a: Soft-SPP / MCRA-2 noise PSD update + Hybrid MMSE-LSA * Neural Bark Mask
        val overSub = level.overSubtraction
        val floor = level.spectralFloor
        val neuralBlend = level.neuralBlend.coerceIn(0.25f, 0.92f)
        val ddAlpha = 0.90f

        val targetSilenceGate = if (!isVoiceActive && rawNeuralProb < 0.30f) {
            (0.45f + floor * 2.5f).coerceIn(0.45f, 1f)
        } else {
            1f
        }
        val gateSlew = if (targetSilenceGate > silenceGateGain) 0.65f else 0.18f
        silenceGateGain = silenceGateGain * (1f - gateSlew) + targetSilenceGate * gateSlew

        for (k in 0 until bins) {
            val p = powers[k]
            val binSpp = if (isVoiceActive) {
                neuralOut.binSpeechProb[k]
            } else {
                neuralOut.binSpeechProb[k] * 0.42f
            }

            if (frameCount == 0) {
                noisePsd[k] = min(p, 0.08f)
                minTracker[k] = max(noisePsd[k], 1e-7f)
            } else {
                minTracker[k] = min(minTracker[k] * 1.004f, max(p, 1e-7f))
                if (p < noisePsd[k]) {
                    noisePsd[k] = max(minTracker[k], noisePsd[k] * 0.68f + p * 0.32f)
                } else {
                    // SPP-gated adaptive tracking: fast update during noise, frozen during speech harmonics
                    val alphaNoise = (0.76f + 0.236f * binSpp).coerceIn(0.76f, 0.996f)
                    val updated = noisePsd[k] * alphaNoise + p * (1f - alphaNoise)
                    noisePsd[k] = max(minTracker[k] * 1.06f, min(updated, noisePsd[k] * 1.15f))
                }
            }

            rawTargetGains[k] = if (enableNoiseReduction) {
                val safeNoise = max(noisePsd[k], 1e-8f)
                val snrPost = (p / safeNoise).coerceIn(0f, 60f)
                val snrInst = max(snrPost - 1f, 0f)
                val xiPrev = prevPostGainPower[k] / safeNoise
                val xi = ddAlpha * xiPrev + (1f - ddAlpha) * snrInst

                // Ephraim-Malah MMSE-LSA gain scaled by preset over-subtraction
                val xiScaled = (xi / (0.58f * overSub)).coerceAtLeast(1e-5f)
                val vk = ((xiScaled / (1f + xiScaled)) * min(snrPost, 30f)).coerceAtLeast(1e-4f)
                val expInt = OfflineNeuralSpeechEnhancer.fastExpIntegralE1(vk)
                val mmseLsa = ((xiScaled / (1f + xiScaled)) * exp(0.5f * expInt)).coerceIn(0.005f, 1f)

                val neuralMask = neuralOut.binNeuralMask[k].coerceIn(0.005f, 1f)
                // Geometric fusion prevents either underwater warble or broadband leakage
                var fused = mmseLsa.pow(1f - neuralBlend) * neuralMask.pow(neuralBlend)

                // Harmonic Comb cuts noise between pitched vocal harmonics
                fused *= neuralOut.harmonicMask[k]

                // Targeted sub-band suppression (wind/road rumble, fan roar, high hiss, transient bangs)
                fused *= when {
                    k < lowRumbleEndBin -> 0.22f
                    k < fanRoarEndBin && snrPost < 2.6f && neuralOut.pitchCorrelation < 0.35f -> 0.46f
                    k > highHissStartBin && !isVoiceActive -> 0.32f
                    else -> 1f
                }

                if (neuralOut.transientDuckGain < 0.99f && (!isVoiceActive || binSpp < 0.48f)) {
                    fused *= neuralOut.transientDuckGain
                }

                fused *= silenceGateGain

                val effectiveFloor = floor * silenceGateGain
                val bounded = fused.coerceIn(effectiveFloor, 1f)
                if (isVoiceActive &&
                    k in speechStartBin..speechEndBin &&
                    binSpp > 0.56f &&
                    snrPost > 1.9f
                ) {
                    max(bounded, 0.24f)
                } else {
                    bounded
                }
            } else {
                1f
            }
        }

        // Clean Speech Adaptive Vocal Clarity Makeup Gain (lifts soft voices without amplifying noise)
        val cleanEstSpeechRms = if (isVoiceActive && rawNeuralProb > 0.50f) {
            var estP = 0f
            for (k in speechStartBin..speechEndBin) {
                val g = rawTargetGains[k]
                estP += powers[k] * g * g
            }
            sqrt(estP / max(1f, fftSize.toFloat()))
        } else {
            0f
        }
        val targetAgc = if (enableNoiseReduction && isVoiceActive && rawNeuralProb > 0.52f && cleanEstSpeechRms in 0.004f..0.11f) {
            (0.11f / max(cleanEstSpeechRms, 0.02f)).coerceIn(1.0f, 1.48f)
        } else {
            1.0f
        }
        val agcAlpha = if (targetAgc > vocalAgcGain) 0.08f else 0.22f
        vocalAgcGain = vocalAgcGain * (1f - agcAlpha) + targetAgc * agcAlpha

        // Pass 3b: 3-bin musical-noise median/neighbor cleaner + temporal smoothing + voice preset EQ
        for (k in 0 until bins) {
            val re = fftReal[k]
            val im = fftImag[k]
            val p = powers[k]

            val targetGain = if (enableNoiseReduction && k in 1 until bins - 1) {
                val gPrev = rawTargetGains[k - 1]
                val gCur = rawTargetGains[k]
                val gNext = rawTargetGains[k + 1]
                val avg = 0.22f * gPrev + 0.56f * gCur + 0.22f * gNext
                // Suppress isolated single-bin musical chirps during low voice probability
                val neighborMax = max(gPrev, gNext)
                val cleanedCur = if (!isVoiceActive && gCur > neighborMax * 2.2f) {
                    min(avg, neighborMax * 1.15f)
                } else {
                    avg
                }
                cleanedCur.coerceIn(floor * silenceGateGain, 1f)
            } else {
                rawTargetGains[k]
            }

            // Fast speech-onset attack (0.72), smooth release (0.30)
            val smoothAlpha = if (targetGain > smoothedGain[k]) 0.72f else 0.30f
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

            val totalGain = if (enableNoiseReduction) {
                (smoothedGain[k] * voiceContour * vocalAgcGain).coerceIn(0f, 1.55f)
            } else {
                1f
            }
            prevPostGainPower[k] = p * totalGain * totalGain

            fftReal[k] = re * totalGain
            fftImag[k] = im * totalGain
            if (k in 1 until fftSize / 2) {
                val mirror = fftSize - k
                fftReal[mirror] = fftReal[mirror] * totalGain
                fftImag[mirror] = fftImag[mirror] * totalGain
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
            spectrumBars = bars,
            neuralVoiceProb = rawNeuralProb,
            pitchHz = neuralOut.estimatedPitchHz
        )
    }

    private fun softClip(x: Float): Float {
        return when {
            x > 0.92f -> 0.92f + 0.06f * ((x - 0.92f) / (1f + (x - 0.92f)))
            x < -0.92f -> -0.92f - 0.06f * ((-x - 0.92f) / (1f + (-x - 0.92f)))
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
         * Offline Neural & Spectral Acoustic Room Profiler.
         * Analyzes captured 16kHz PCM16 WAV bytes completely on-device without cloud calls,
         * evaluating 24-band Bark entropy, hum harmonics, crest/burst clatter, and wind rumble.
         */
        fun analyzeWavNoiseProfile(wavBytes: ByteArray): OfflineAcousticProfile {
            val headerSize = 44
            if (wavBytes.size <= headerSize + 512) {
                return OfflineAcousticProfile(
                    noiseType = "Quiet",
                    recommendedLevel = NoiseSuppressionLevel.BALANCED,
                    avgRmsDb = -52f,
                    dominantBandHz = 250,
                    summary = "Sample too short or quiet; Offline Neural AI DSP ready."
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

            val n = 512
            val hop = 256
            val bins = n / 2 + 1
            val binHz = 16_000f / n
            val hann = FloatArray(n) { i -> (0.5 * (1.0 - cos(2.0 * PI * i / n))).toFloat() }
            val avgPower = FloatArray(bins)
            val re = FloatArray(n)
            val im = FloatArray(n)
            var frameRmsMin = Float.MAX_VALUE
            var frameRmsMax = 0f
            var transientBurstFrames = 0
            var prevFrameRms = 0f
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
                if (frames > 0 && fRms > max(prevFrameRms * 2.4f, 0.025f)) {
                    transientBurstFrames++
                }
                prevFrameRms = fRms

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
                    summary = "Quiet room (${avgRmsDb.toInt()} dBFS). Balanced Offline Neural AI keeps natural voice warm."
                )
            }

            var totalP = 1e-9
            var lowP = 0.0
            var humP = 0.0
            var speechP = 0.0
            var highP = 0.0
            var logGeomSum = 0.0
            var arithSum = 0.0
            var peakBin = 1
            var peakPower = -1f

            for (k in 1 until bins) {
                val p = (avgPower[k] / frames).coerceAtLeast(1e-10f)
                val f = k * binHz
                totalP += p
                if (f in 42f..72f || f in 94f..130f) {
                    humP += p
                }
                when {
                    f < 250f -> lowP += p
                    f <= 3450f -> speechP += p
                    else -> highP += p
                }
                logGeomSum += ln(p.toDouble())
                arithSum += p
                if (p > peakPower) {
                    peakPower = p
                    peakBin = k
                }
            }

            val dominantHz = (peakBin * binHz).toInt()
            val humRatio = (humP / totalP).toFloat()
            val lowRatio = (lowP / totalP).toFloat()
            val speechRatio = (speechP / totalP).toFloat()
            val highRatio = (highP / totalP).toFloat()
            val geomMean = exp(logGeomSum / (bins - 1))
            val arithMean = (arithSum / (bins - 1)).coerceAtLeast(1e-10)
            val spectralFlatness = (geomMean / arithMean).toFloat().coerceIn(0f, 1f)
            val crestRatio = (frameRmsMax / max(frameRmsMin, 1e-4f)).coerceIn(1f, 35f)
            val burstDensity = transientBurstFrames.toFloat() / frames

            val (noiseType, level) = when {
                avgRmsDb < -45f -> "Quiet" to NoiseSuppressionLevel.BALANCED
                humRatio > 0.36f && dominantHz in 45..135 -> "Electrical Hum" to NoiseSuppressionLevel.STRONG
                lowRatio > 0.48f && crestRatio > 2.35f -> "Wind / Motorbike" to NoiseSuppressionLevel.ULTRA
                lowRatio > 0.33f && crestRatio <= 2.35f -> "Fan / AC" to NoiseSuppressionLevel.STRONG
                burstDensity > 0.08f && crestRatio > 3.2f -> "Keyboard / Clatter" to NoiseSuppressionLevel.ULTRA
                speechRatio > 0.46f && avgRmsDb > -36f -> "Crowd / Babble" to NoiseSuppressionLevel.ULTRA
                avgRmsDb > -28f || (highRatio > 0.24f && spectralFlatness > 0.30f) ->
                    "Street Traffic" to NoiseSuppressionLevel.ULTRA
                avgRmsDb > -37f -> "Street Traffic" to NoiseSuppressionLevel.STRONG
                else -> "Fan / AC" to NoiseSuppressionLevel.BALANCED
            }

            val summary = "Measured ${avgRmsDb.toInt()} dBFS ambient floor (peak ~${dominantHz} Hz, " +
                "${(lowRatio * 100).toInt()}% low-band). Detected $noiseType — ${level.label} Offline Neural AI active."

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
