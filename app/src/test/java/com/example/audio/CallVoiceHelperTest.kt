package com.example.audio

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CallVoiceHelperTest {

    @Test
    fun startListening_recoversAfterConsecutiveEarphoneAudioErrors() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        var attempts = 0

        val fakeFactory = object : SpeechRecognizerFactory {
            override fun isAvailable(context: Context): Boolean = true

            override fun create(context: Context): SpeechRecognizerHandle = object : SpeechRecognizerHandle {
                private var listener: RecognitionListener? = null

                override fun setRecognitionListener(listener: RecognitionListener?) {
                    this.listener = listener
                }

                override fun startListening(intent: Intent) {
                    attempts++
                    if (attempts <= 4) {
                        listener?.onError(SpeechRecognizer.ERROR_AUDIO)
                    } else {
                        listener?.onReadyForSpeech(Bundle())
                        val results = Bundle().apply {
                            putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf("Hello from headset"))
                        }
                        listener?.onResults(results)
                    }
                }

                override fun cancel() {}
                override fun destroy() {}
            }
        }

        val helper = CallVoiceHelper(app, fakeFactory)
        var capturedResult = ""
        var fatalError: String? = null
        var conflictRecoveryCalls = 0

        helper.startListening(
            languageName = "English",
            continuousMode = true,
            inCall = true,
            onRecoverAudioConflict = { conflictRecoveryCalls++ },
            onPartial = {},
            onResult = { capturedResult = it },
            onSilenceRetry = {},
            onFatalError = { fatalError = it }
        )

        // Advance Robolectric main looper across the 4 ERROR_AUDIO retry backoffs cleanly.
        val mainLooperShadow = Shadows.shadowOf(Looper.getMainLooper())
        repeat(6) {
            mainLooperShadow.idleFor(Duration.ofSeconds(2))
        }

        assertEquals(5, attempts)
        assertEquals(4, conflictRecoveryCalls)
        assertEquals("Hello from headset", capturedResult)
        assertNull(fatalError)
        assertTrue(helper.recommendedRestartDelayMs(postTts = true) >= 260L)
        helper.release()
    }
}
