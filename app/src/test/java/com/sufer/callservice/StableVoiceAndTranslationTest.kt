package com.sufer.callservice

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.ai.CallTranslationEngine
import com.example.ai.OfflineDictionaryTranslator
import com.example.ai.PublicCallerIdClient
import com.example.ai.PublicCallerLookupResult
import com.example.audio.NoiseReductionEngine
import com.example.audio.NoiseSuppressionLevel
import com.example.audio.PureVoiceDspProcessor
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StableVoiceAndTranslationTest {

    @Test
    fun appVersionMatchesExpectedReleaseVersion() {
        assertEquals("7.3.5.467", BuildConfig.VERSION_NAME)
        assertEquals(70305467, BuildConfig.VERSION_CODE)
    }

    @Test
    fun contactPhotoCache_classifiesEntryLevelAndMidRangeRamAccurately() {
        // 2 GB entry-level device -> classified as low-RAM
        assertTrue(com.example.ui.components.ContactPhotoCache.classifyLowEndRam(false, 1950L, 192L))
        assertTrue(com.example.ui.components.ContactPhotoCache.classifyLowEndRam(true, 4096L, 256L))
        // 4 GB / 8 GB devices with standard 256 MB VM heap must NOT be throttled down
        assertFalse(com.example.ui.components.ContactPhotoCache.classifyLowEndRam(false, 3800L, 256L))
        assertFalse(com.example.ui.components.ContactPhotoCache.classifyLowEndRam(false, 7800L, 256L))
    }

    @Test
    fun manifestAndComponents_resolveUnderSuferCallservicePackage() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertEquals("com.sufer.callservice", app.packageName)

        val pm = app.packageManager
        val launchIntent = pm.getLaunchIntentForPackage("com.sufer.callservice")
        assertNotNull("Launcher intent must resolve for com.sufer.callservice", launchIntent)
        val resolvedActivity = launchIntent!!.component
        assertNotNull(resolvedActivity)
        assertEquals("com.example.MainActivity", resolvedActivity!!.className)

        // Verify exact class loading works without ClassNotFoundException
        val clazz = Class.forName(resolvedActivity.className)
        assertEquals(MainActivity::class.java, clazz)

        // Verify DialerInCallService resolves
        val inCallIntent = Intent("android.telecom.InCallService").setPackage("com.sufer.callservice")
        val services = pm.queryIntentServices(inCallIntent, 0)
        assertTrue(
            "DialerInCallService should resolve under com.sufer.callservice",
            services.any { it.serviceInfo.name == "com.example.telecom.DialerInCallService" }
        )

        val splashIcon = ContextCompat.getDrawable(app, R.drawable.ic_splash_transparent)
        assertNotNull("Transparent cold-start splash icon must inflate cleanly", splashIcon)

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        assertNotNull("MainActivity must instantiate and boot cleanly", controller.get())
    }

    @Test
    fun pureVoiceDsp_attenuatesVehicleFanHumAndPreservesVoiceEnergy() {
        val dsp = PureVoiceDspProcessor(sampleRate = 16_000, fftSize = 512, hopSize = 256)
        val hop = dsp.hopSize
        val input = ShortArray(hop)
        val output = ShortArray(hop)

        // Warm up 12 frames with combined 60 Hz hum + 75 Hz vehicle engine rumble + 120 Hz harmonic
        var sampleIdx = 0
        var humSumSq = 0.0
        repeat(12) {
            for (i in 0 until hop) {
                val t = sampleIdx / 16_000.0
                val noise = 2200.0 * sin(2.0 * PI * 60.0 * t) +
                    1800.0 * sin(2.0 * PI * 75.0 * t) +
                    1200.0 * sin(2.0 * PI * 120.0 * t)
                input[i] = noise.toInt().coerceIn(-32768, 32767).toShort()
                sampleIdx++
            }
            dsp.processFrame(input, hop, output, enableNoiseReduction = true, level = NoiseSuppressionLevel.STRONG)
            if (it >= 8) {
                for (s in output) {
                    val f = s / 32768.0
                    humSumSq += f * f
                }
            }
        }

        val noiseMetrics = dsp.processFrame(input, hop, output, enableNoiseReduction = true, level = NoiseSuppressionLevel.STRONG)
        assertTrue("Vehicle/fan/hum attenuation should be positive, was ${noiseMetrics.attenuationDb}", noiseMetrics.attenuationDb > 2.5f)
        val residualHumRms = sqrt(humSumSq / (4 * hop))
        assertTrue("Residual hum RMS should be strongly suppressed: $residualHumRms", residualHumRms < 0.04)

        // Feed clear 1 kHz voice-band tone and verify clean unity pass-through without echo/loss
        var voiceSumSq = 0.0
        repeat(6) {
            for (i in 0 until hop) {
                val t = sampleIdx / 16_000.0
                val voice = 9000.0 * sin(2.0 * PI * 1000.0 * t)
                input[i] = voice.toInt().toShort()
                sampleIdx++
            }
            val m = dsp.processFrame(input, hop, output, enableNoiseReduction = true, level = NoiseSuppressionLevel.BALANCED)
            if (it >= 2) {
                for (s in output) {
                    val f = s / 32768.0
                    voiceSumSq += f * f
                }
                assertTrue("Voice-band confidence should rise for 1 kHz speech tone: ${m.voiceConfidence}", m.voiceConfidence > 0.35f)
            }
        }
        val outputRms = sqrt(voiceSumSq / (4 * hop))
        assertTrue("Speech output RMS should stay strong without -6dB loss: $outputRms", outputRms > 0.14)
    }

    @Test
    fun pureVoiceDsp_analyzesWavProfileOffline() {
        val sampleCount = 16_000 // 1 second
        val pcm = ByteArray(sampleCount * 2)
        for (i in 0 until sampleCount) {
            val t = i / 16_000.0
            val s = (4500.0 * sin(2.0 * PI * 140.0 * t)).toInt().coerceIn(-32768, 32767)
            pcm[i * 2] = (s and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
        val wav = NoiseReductionEngine.wrapPcmAsWav(pcm, 16_000)
        val profile = PureVoiceDspProcessor.analyzeWavNoiseProfile(wav)
        assertTrue(
            "Unexpected noiseType: ${profile.noiseType}",
            profile.noiseType in listOf(
                "Fan / AC",
                "Wind / Motorbike",
                "Street Traffic",
                "Crowd / Babble",
                "Electrical Hum",
                "Keyboard / Clatter",
                "Quiet"
            )
        )
        assertTrue(profile.summary.isNotBlank())
    }

    @Test
    fun megaBrainOffline_handlesLargeMemoryTemplatesContractionsRomanizedUrduAndLearning() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        OfflineDictionaryTranslator.warmUp(app)

        // Contraction & phrase translation EN -> BN
        val bn = OfflineDictionaryTranslator.translate("I'm fine, thank you", "English", "Bangla")
        assertTrue("Expected Bangla output, got: $bn", bn.contains("ভালো") && bn.contains("ধন্যবাদ"))

        // Template: my name is ...
        val templateTx = OfflineDictionaryTranslator.translate("My name is Rahim", "English", "Bangla")
        assertTrue("Expected template translation with Rahim, got: $templateTx", templateTx.contains("নাম") && templateTx.contains("Rahim"))

        // Romanized Bangla auto-detection -> English
        val (fromOtherRomanBn, romanEn) = OfflineDictionaryTranslator.detectAndTranslateAuto(
            "ami bhalo achi dhonnobad",
            "Bangla",
            "English"
        )
        assertTrue(fromOtherRomanBn)
        assertTrue("Expected English output from Romanized Bangla, got: $romanEn", romanEn.lowercase().contains("fine"))

        // Nastaliq Urdu with Arabic/Urdu question mark '؟' -> English
        val (fromOtherUr, urToEn) = OfflineDictionaryTranslator.detectAndTranslateAuto(
            "آپ کیسے ہیں؟",
            "Urdu",
            "English"
        )
        assertTrue("Urdu utterance should be detected as Other Person", fromOtherUr)
        assertTrue("Expected English greeting question from Urdu, got: $urToEn", urToEn.lowercase().contains("how are you"))

        // Large memory capacity: store > 2,200 distinct learned phrases without eviction
        for (idx in 0 until 2250) {
            OfflineDictionaryTranslator.learnPhrase(
                "English",
                "custom offline phrase $idx",
                "Bangla",
                "কাস্টম বাক্য $idx"
            )
        }
        assertEquals("কাস্টম বাক্য 0", OfflineDictionaryTranslator.translate("custom offline phrase 0", "English", "Bangla"))
        assertEquals("কাস্টম বাক্য 2249", OfflineDictionaryTranslator.translate("custom offline phrase 2249", "English", "Bangla"))

        // Fuzzy polite filler stripping hits exact learned phrase
        OfflineDictionaryTranslator.learnPhrase("English", "see you at the station", "Bangla", "স্টেশনে দেখা হবে")
        val recalled = OfflineDictionaryTranslator.translate("Please see you at the station", "English", "Bangla")
        assertEquals("স্টেশনে দেখা হবে", recalled)
        assertEquals(
            "স্টেশনে দেখা হবে",
            OfflineDictionaryTranslator.lookupLearnedExact("see you at the station", "English", "Bangla")
        )

        // Multi-clause natural spoken sentence translation
        val multiClause = OfflineDictionaryTranslator.translate("Thank you, on the way.", "English", "Bangla")
        assertTrue("Expected multi-clause translation, got: $multiClause", multiClause.contains("ধন্যবাদ") && multiClause.contains("পথে"))

        // Expanded call, delivery & safety offline corpus
        val otpSafe = OfflineDictionaryTranslator.translate("never share otp", "English", "Bangla")
        assertTrue("Expected OTP safety Bangla phrase, got: $otpSafe", otpSafe.contains("ওটিপি"))
        val callDropped = OfflineDictionaryTranslator.translate("call dropped", "English", "Bangla")
        assertTrue("Expected call dropped Bangla phrase, got: $callDropped", callDropped.contains("কেটে"))

        // Engine offline flow without Firebase
        val engine = CallTranslationEngine(app)
        val chunks = engine.translateUtteranceStream(
            utterance = "thank you",
            sourceLanguage = "English",
            targetLanguage = "Bangla",
            speakerLabel = "Me",
            context = app,
            allowOnlineApi = false
        ).toList()
        assertEquals(1, chunks.size)
        assertEquals("Offline Mega-Brain", chunks.first().engineMode)
        assertTrue(chunks.first().translatedText.contains("ধন্যবাদ"))

        // Caller analysis works offline without Firebase
        val risk = engine.analyzeUnknownCaller(
            phoneNumber = "+18005550199",
            contextNote = "Flagged in user's local Blocklist",
            publicLookup = PublicCallerLookupResult(
                metadata = PublicCallerIdClient.parseNumberMetadata("+18005550199"),
                matchedAiRobocallBlacklist = false,
                matchedCommunitySpamBlacklist = false,
                publicCallerName = null,
                publicEntityDescription = null,
                wikipediaSnippets = emptyList(),
                duckDuckGoSummary = null,
                sourcesChecked = listOf("libphonenumber")
            )
        )
        assertTrue(risk.isLikelyFraud)
        assertFalse(risk.confidenceNote.isBlank())
    }

    @Test
    fun callVoiceHelper_recoversFromTransientAudioErrorAndLanguagePackFallback() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        var createCount = 0
        var destroyedCount = 0
        val capturedIntents = mutableListOf<Intent>()
        var lastListener: android.speech.RecognitionListener? = null

        val fakeFactory = object : com.example.audio.SpeechRecognizerFactory {
            override fun isAvailable(context: android.content.Context): Boolean = true
            override fun create(context: android.content.Context): com.example.audio.SpeechRecognizerHandle {
                createCount++
                return object : com.example.audio.SpeechRecognizerHandle {
                    override fun setRecognitionListener(listener: android.speech.RecognitionListener?) {
                        lastListener = listener
                    }

                    override fun startListening(intent: Intent) {
                        capturedIntents += intent
                    }

                    override fun cancel() {}
                    override fun destroy() {
                        destroyedCount++
                    }
                }
            }
        }

        val helper = com.example.audio.CallVoiceHelper(app, fakeFactory)
        var resultText = ""
        var fatalText: String? = null

        helper.startListening(
            languageName = null,
            allowedAutoLanguages = listOf("English", "Bangla"),
            continuousMode = true,
            onPartial = {},
            onResult = { resultText = it },
            onSilenceRetry = {},
            onFatalError = { fatalText = it }
        )
        assertEquals(1, createCount)

        // Simulate transient ERROR_AUDIO on first start -> must destroy and retry, NOT fail immediately
        lastListener?.onError(android.speech.SpeechRecognizer.ERROR_AUDIO)
        assertEquals("Fatal error must not trigger on first transient ERROR_AUDIO", null, fatalText)
        assertEquals(1, destroyedCount)

        org.robolectric.shadows.ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals("Recognizer should recreate and retry automatically", 2, createCount)

        // Simulate API 33+ language detection pack missing (error 12) -> fallback & retry cleanly
        lastListener?.onError(12)
        assertEquals(null, fatalText)
        org.robolectric.shadows.ShadowLooper.idleMainLooper(200, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(3, createCount)

        val resultBundle = android.os.Bundle().apply {
            putStringArrayList(
                android.speech.SpeechRecognizer.RESULTS_RECOGNITION,
                arrayListOf("Hello there")
            )
        }
        lastListener?.onResults(resultBundle)
        assertEquals("Hello there", resultText)

        // Verify speak pauses active listening cleanly and runs completion callback safely
        var speakDone = false
        helper.speak("Hola", "Spanish", inCall = true) {
            speakDone = true
        }
        assertEquals("Speaking TTS should release recognizer before playback", 3, destroyedCount)
        org.robolectric.shadows.ShadowLooper.idleMainLooper(3500, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertTrue("TTS completion callback must always fire so continuous listening never stalls", speakDone)

        helper.release()
    }

    @Test
    fun dialerViewModel_neverHijacksCallMicDuringLiveCellularCall() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = com.example.ui.DialerViewModel(app)
        // Attempting to start live Noise Lab DSP when idle updates cleanly without crash;
        // noiseEngine must remain inactive until explicitly requested by Noise Lab UI.
        assertFalse(vm.noiseTelemetry.value.isActive)
        vm.updateSettingBoolean("ai_noise_reduction", true)
        assertFalse(
            "Pure Voice preference must not spawn an unsolicited AudioRecord outside Noise Lab",
            vm.noiseTelemetry.value.isActive
        )
    }
}
