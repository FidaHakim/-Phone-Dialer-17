package com.example.audio

import com.example.data.preferences.VoiceExtrasPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class OfflineNeuralNoiseCancellationTest {

    private fun rmsOf(samples: ShortArray): Double {
        var sum = 0.0
        for (s in samples) {
            val f = s / 32768.0
            sum += f * f
        }
        return sqrt(sum / samples.size.coerceAtLeast(1)).coerceAtLeast(1e-7)
    }

    private fun dbOf(rms: Double): Double = 20.0 * log10(rms.coerceAtLeast(1e-7))

    @Test
    fun stationaryHumAndBroadbandNoise_isHeavilyAttenuatedInUltraAndStrong() {
        val sampleRate = 16_000
        val hop = 256
        val dsp = PureVoiceDspProcessor(sampleRate = sampleRate, fftSize = 512, hopSize = hop)
        val input = ShortArray(hop)
        val output = ShortArray(hop)
        val rng = Random(42)

        var sampleIndex = 0
        var lastAttenDb = 0.0
        repeat(60) { frame ->
            for (i in 0 until hop) {
                val t = sampleIndex.toDouble() / sampleRate
                val hum = 0.22 * sin(2.0 * PI * 60.0 * t) + 0.12 * sin(2.0 * PI * 120.0 * t)
                val hiss = (rng.nextDouble() * 2.0 - 1.0) * 0.12
                val raw = ((hum + hiss) * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
                input[i] = raw
                sampleIndex++
            }
            val metrics = dsp.processFrame(
                inputPcm = input,
                sampleCount = hop,
                outputPcm = output,
                enableNoiseReduction = true,
                level = NoiseSuppressionLevel.ULTRA,
                voicePreset = VoiceExtrasPreset.NATURAL
            )
            assertFalse(metrics.rawLevelDb.isNaN())
            assertFalse(metrics.suppressedLevelDb.isNaN())
            if (frame >= 30) {
                lastAttenDb = dbOf(rmsOf(input)) - dbOf(rmsOf(output))
            }
        }

        assertTrue(
            "Expected > 18 dB offline AI attenuation on hum+noise, got $lastAttenDb dB",
            lastAttenDb > 18.0
        )
    }

    @Test
    fun voicedHarmonicSpeechWithNoise_preservesVoiceAndImprovesSnr() {
        val sampleRate = 16_000
        val hop = 256
        val dsp = PureVoiceDspProcessor(sampleRate = sampleRate, fftSize = 512, hopSize = hop)
        val rng = Random(1337)
        val input = ShortArray(hop)
        val output = ShortArray(hop)

        var sampleIdx = 0
        var noiseOnlyRmsOut = 0.0
        var noiseOnlyRmsIn = 0.0
        var noiseProbSum = 0f

        // Phase 1: 35 frames of steady engine/fan + rumble noise only (warmup & baseline)
        repeat(35) { frame ->
            for (i in 0 until hop) {
                val t = sampleIdx.toDouble() / sampleRate
                val rumble = 0.14 * sin(2.0 * PI * 75.0 * t)
                val noise = (rng.nextDouble() * 2.0 - 1.0) * 0.07 + rumble
                input[i] = (noise * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
                sampleIdx++
            }
            val metrics = dsp.processFrame(
                inputPcm = input,
                sampleCount = hop,
                outputPcm = output,
                enableNoiseReduction = true,
                level = NoiseSuppressionLevel.STRONG
            )
            if (frame >= 20) {
                noiseOnlyRmsIn += rmsOf(input)
                noiseOnlyRmsOut += rmsOf(output)
                noiseProbSum += metrics.neuralVoiceProb
            }
        }
        val avgNoiseProb = noiseProbSum / 15f
        val avgNoiseOut = noiseOnlyRmsOut / 15.0
        val avgNoiseIn = noiseOnlyRmsIn / 15.0

        // Phase 2: 30 frames of voiced pitch harmonics (180 Hz F0 + overtones) mixed into same noise
        var speechOutEnergy = 0.0
        var speechProbSum = 0f
        var speechActiveFrames = 0
        repeat(30) { frame ->
            for (i in 0 until hop) {
                val t = sampleIdx.toDouble() / sampleRate
                val voice = 0.22 * sin(2.0 * PI * 180.0 * t) +
                    0.26 * sin(2.0 * PI * 540.0 * t) +
                    0.18 * sin(2.0 * PI * 900.0 * t) +
                    0.12 * sin(2.0 * PI * 1440.0 * t)
                val rumble = 0.14 * sin(2.0 * PI * 75.0 * t)
                val noise = (rng.nextDouble() * 2.0 - 1.0) * 0.07 + rumble
                input[i] = ((voice + noise) * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
                sampleIdx++
            }
            val metrics = dsp.processFrame(
                inputPcm = input,
                sampleCount = hop,
                outputPcm = output,
                enableNoiseReduction = true,
                level = NoiseSuppressionLevel.STRONG
            )
            if (frame >= 8) {
                speechOutEnergy += rmsOf(output)
                speechProbSum += metrics.neuralVoiceProb
                if (metrics.isVoiceActive) speechActiveFrames++
            }
        }

        val avgSpeechOut = speechOutEnergy / 22.0
        val avgSpeechProb = speechProbSum / 22f

        assertTrue("Voice must preserve strong signal above cleaned noise floor", avgSpeechOut > avgNoiseOut * 3.0)
        assertTrue("Noise-only should be heavily cut vs noisy input", avgNoiseOut < avgNoiseIn * 0.25)
        assertTrue("Neural speech prob during speech ($avgSpeechProb) > noise ($avgNoiseProb)", avgSpeechProb > avgNoiseProb + 0.15f)
        assertTrue("Voice detector should stay active on voiced speech frames", speechActiveFrames >= 10)
    }

    @Test
    fun extremeTransientsAndSilenceEdges_neverProduceNaNOrOverflow() {
        val hop = 256
        val dsp = PureVoiceDspProcessor(sampleRate = 16_000, fftSize = 512, hopSize = hop)
        val input = ShortArray(hop)
        val output = ShortArray(hop)

        // Pure silence
        repeat(10) {
            val m = dsp.processFrame(input, hop, output, true, NoiseSuppressionLevel.ULTRA)
            assertFalse(m.attenuationDb.isNaN())
            assertTrue(m.spectrumBars.size == 16)
            assertTrue(m.spectrumBars.all { it in 0f..1f })
        }

        // Full-scale transient spike without harmonic pitch
        for (i in 0 until hop) {
            input[i] = if (i % 7 == 0) Short.MAX_VALUE else (Short.MIN_VALUE / 2).toShort()
        }
        val spikeMetrics = dsp.processFrame(input, hop, output, true, NoiseSuppressionLevel.ULTRA)
        assertFalse(spikeMetrics.rawLevelDb.isNaN())
        assertFalse(spikeMetrics.suppressedLevelDb.isNaN())
        assertTrue(output.all { abs(it.toInt()) <= 32767 })
    }

    @Test
    fun neuralSpeechEnhancer_barkMasksStayBoundedAndDetectPitchAndTransientDucking() {
        val enhancer = OfflineNeuralSpeechEnhancer(sampleRate = 16_000, fftSize = 512)
        val bins = 257
        val powers = FloatArray(bins) { 1e-4f }
        val noise = FloatArray(bins) { 1e-4f }
        val timeBuf = FloatArray(512)

        // Warm up on quiet noise
        repeat(12) {
            enhancer.analyzeFrame(powers, timeBuf, noise)
        }

        // Feed voiced 200 Hz periodic waveform
        for (i in 0 until 512) {
            val t = i / 16_000.0
            timeBuf[i] = (0.35 * sin(2.0 * PI * 200.0 * t) + 0.2 * sin(2.0 * PI * 600.0 * t)).toFloat()
        }
        powers[6] = 12f
        powers[19] = 8f
        powers[32] = 6f
        repeat(6) {
            enhancer.analyzeFrame(powers, timeBuf, noise)
        }
        val voicedOut = enhancer.output
        assertTrue("Expected high pitch correlation for harmonic speech", voicedOut.pitchCorrelation > 0.65f)
        assertTrue("Estimated pitch should sit near 200 Hz", voicedOut.estimatedPitchHz in 160f..240f)
        assertTrue("Neural speech probability should rise on harmonic input", voicedOut.neuralVoiceProb > 0.55f)
        assertTrue("All Bark bin neural masks must remain bounded in [0.01, 1]", voicedOut.binNeuralMask.all { it in 0.01f..1f })
    }

    @Test
    fun analyzeWavNoiseProfile_distinguishesHumWindAndQuietSamples() {
        val sampleRate = 16_000
        val count = 16_000

        // 1. Quiet WAV
        val quietPcm = ByteArray(count * 2)
        val quietProfile = PureVoiceDspProcessor.analyzeWavNoiseProfile(
            NoiseReductionEngine.wrapPcmAsWav(quietPcm, sampleRate)
        )
        assertEquals("Quiet", quietProfile.noiseType)
        assertEquals(NoiseSuppressionLevel.BALANCED, quietProfile.recommendedLevel)

        // 2. Electrical 60 Hz Hum WAV
        val humPcm = ByteArray(count * 2)
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val s = (0.18 * sin(2.0 * PI * 60.0 * t) * 32767.0).toInt().toShort()
            humPcm[i * 2] = (s.toInt() and 0xFF).toByte()
            humPcm[i * 2 + 1] = ((s.toInt() shr 8) and 0xFF).toByte()
        }
        val humProfile = PureVoiceDspProcessor.analyzeWavNoiseProfile(
            NoiseReductionEngine.wrapPcmAsWav(humPcm, sampleRate)
        )
        assertEquals("Electrical Hum", humProfile.noiseType)
        assertEquals(NoiseSuppressionLevel.STRONG, humProfile.recommendedLevel)

        // 3. Gusty low-frequency Wind / Motorbike WAV
        val windPcm = ByteArray(count * 2)
        val rng = Random(9)
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val env = if ((i / 2000) % 2 == 0) 0.35 else 0.04
            val v = env * (0.85 * sin(2.0 * PI * 90.0 * t) + (rng.nextDouble() * 2.0 - 1.0) * 0.12)
            val s = (v * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
            windPcm[i * 2] = (s.toInt() and 0xFF).toByte()
            windPcm[i * 2 + 1] = ((s.toInt() shr 8) and 0xFF).toByte()
        }
        val windProfile = PureVoiceDspProcessor.analyzeWavNoiseProfile(
            NoiseReductionEngine.wrapPcmAsWav(windPcm, sampleRate)
        )
        assertEquals("Wind / Motorbike", windProfile.noiseType)
        assertEquals(NoiseSuppressionLevel.ULTRA, windProfile.recommendedLevel)
    }
}
