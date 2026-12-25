package com.sufer.callservice

import android.util.Range
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.audio.NoiseReductionTelemetry
import com.example.data.preferences.DialerSettingsState
import com.example.localcall.CameraLensCapability
import com.example.localcall.DeviceVideoCapability
import com.example.localcall.VideoCapabilityProbe
import com.example.localcall.VideoFpsPreset
import com.example.localcall.VideoResolutionPreset
import com.example.ui.ActiveCallState
import com.example.ui.CallPhase
import com.example.ui.TranslatorUiState
import com.example.ui.screens.CarrierFeaturesScreen
import com.example.ui.screens.InCallScreen
import com.example.ui.theme.AiDialerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class VideoQualityAndControlsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun videoCapabilityProbe_resolves4k120fpsWhenSupportedAndClampsPerLensAndBluetooth() {
        val flagshipCap = DeviceVideoCapability(
            maxLongEdge = 3840,
            maxShortEdge = 2160,
            maxFps = 120,
            front = CameraLensCapability(
                maxLongEdge = 1920,
                maxShortEdge = 1080,
                maxFps = 60,
                supportedFpsRanges = listOf(Range(30, 30), Range(30, 60))
            ),
            back = CameraLensCapability(
                maxLongEdge = 3840,
                maxShortEdge = 2160,
                maxFps = 120,
                supportedFpsRanges = listOf(Range(30, 30), Range(60, 60), Range(120, 120))
            )
        )

        assertTrue(flagshipCap.supports4K)
        assertTrue(flagshipCap.supports120Fps)
        assertTrue(flagshipCap.supportsPreset(VideoResolutionPreset.UHD_4K))
        assertTrue(flagshipCap.supportsFps(VideoFpsPreset.FPS_120))

        // Back camera gets full 4K @ 120 fps
        val backConfig = VideoCapabilityProbe.resolveCaptureConfig(
            resolutionKey = VideoResolutionPreset.UHD_4K.key,
            requestedFps = 120,
            isFrontCamera = false,
            isBluetooth = false,
            capability = flagshipCap
        )
        assertEquals(3840, backConfig.longEdgePx)
        assertEquals(2160, backConfig.shortEdgePx)
        assertEquals(120, backConfig.targetFps)
        assertEquals(8L, backConfig.minFrameIntervalMs)
        assertEquals(Range(120, 120), backConfig.aeFpsRange)

        // Front camera gracefully clamps 4K@120fps -> 1080p@60fps without failing
        val frontConfig = VideoCapabilityProbe.resolveCaptureConfig(
            resolutionKey = VideoResolutionPreset.UHD_4K.key,
            requestedFps = 120,
            isFrontCamera = true,
            isBluetooth = false,
            capability = flagshipCap
        )
        assertEquals(1920, frontConfig.longEdgePx)
        assertEquals(1080, frontConfig.shortEdgePx)
        assertEquals(60, frontConfig.targetFps)
        assertEquals(Range(30, 60), frontConfig.aeFpsRange)

        // Bluetooth call stays lightweight to preserve voice stream
        val btConfig = VideoCapabilityProbe.resolveCaptureConfig(
            resolutionKey = VideoResolutionPreset.UHD_4K.key,
            requestedFps = 120,
            isFrontCamera = false,
            isBluetooth = true,
            capability = flagshipCap
        )
        assertEquals(320, btConfig.longEdgePx)
        assertEquals(9, btConfig.targetFps)
        assertEquals(110L, btConfig.minFrameIntervalMs)

        // Mid-range device without 4K/120fps reports support accurately
        val midRangeCap = DeviceVideoCapability(
            maxLongEdge = 1920,
            maxShortEdge = 1080,
            maxFps = 30,
            front = CameraLensCapability(1280, 720, 30),
            back = CameraLensCapability(1920, 1080, 30)
        )
        assertFalse(midRangeCap.supports4K)
        assertFalse(midRangeCap.supports120Fps)
        assertFalse(midRangeCap.supportsPreset(VideoResolutionPreset.UHD_4K))
        assertTrue(midRangeCap.supportsPreset(VideoResolutionPreset.FHD_1080P))
        assertFalse(midRangeCap.supportsFps(VideoFpsPreset.FPS_120))
        assertTrue(midRangeCap.supportsFps(VideoFpsPreset.FPS_30))
    }

    @Test
    fun carrierFeaturesScreen_displaysVideoQualitySettingsSection() {
        var selectedRes = ""
        var selectedFps = -1

        composeRule.setContent {
            AiDialerTheme {
                CarrierFeaturesScreen(
                    settings = DialerSettingsState(
                        videoCallResolution = VideoResolutionPreset.HD_720P.key,
                        videoCallFps = 30
                    ),
                    onBack = {},
                    onToggleSetting = { _, _ -> },
                    onSelectVideoResolution = { selectedRes = it },
                    onSelectVideoFps = { selectedFps = it }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Video Call Quality").assertIsDisplayed()
        composeRule.onNodeWithTag("carrier_video_capability_card").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_video_call_resolution").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_video_call_fps").assertIsDisplayed()
        composeRule.onNodeWithTag("chip_video_res_auto").performClick()
        assertEquals("AUTO", selectedRes)

        composeRule.onNodeWithTag("chip_video_fps_30").performClick()
        assertEquals(30, selectedFps)
    }

    @Test
    fun inCallVideoScreen_autoHidesButtonsAfterDelayAndShowsOnTap() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AiDialerTheme {
                InCallScreen(
                    callState = ActiveCallState(
                        contactName = "Hannah Lin",
                        phoneNumber = "+15550148",
                        simSlot = 1,
                        phase = CallPhase.CONNECTED,
                        isLocalCall = true,
                        isVideoCall = true,
                        isLocalVideoEnabled = false,
                        isRemoteVideoEnabled = false,
                        durationSeconds = 18
                    ),
                    settings = DialerSettingsState(),
                    translatorState = TranslatorUiState(),
                    noiseTelemetry = NoiseReductionTelemetry(),
                    onEndCall = {},
                    onToggleMute = {},
                    onToggleHold = {},
                    onMergeCalls = {},
                    onToggleSpeaker = {},
                    onSelectAudioRoute = {},
                    onRequestVideoUpgrade = {},
                    onToggleRecording = {},
                    onToggleDialpad = {},
                    onAppendDtmf = {},
                    onOpenTranslator = {},
                    onCollapseTranslator = {},
                    onStopTranslator = {},
                    onSwapLanguages = {},
                    onSelectOtherLanguage = {},
                    onSelectMyLanguage = {},
                    onToggleSpeakAloud = {},
                    onSelectSpeakerMode = {},
                    onTranslateUtterance = { _, _ -> },
                    onStartVoiceCapture = {},
                    onStopVoiceCapture = {},
                    onToggleNoiseReduction = {},
                    onOpenContactsDuringCall = {}
                )
            }
        }

        // Pump initial frame & SubcomposeLayout pass before advancing the 4s auto-hide timer
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("incall_video_controls_dock").assertIsDisplayed()
        composeRule.onNodeWithTag("incall_end_button").assertIsDisplayed()

        // After 4+ seconds of inactivity + exit animation duration, buttons hide automatically
        composeRule.mainClock.advanceTimeBy(4_500L)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("incall_video_controls_dock").assertDoesNotExist()
        composeRule.onNodeWithTag("incall_end_button").assertDoesNotExist()

        // Tapping the video stage reveals buttons again immediately
        composeRule.onNodeWithTag("incall_video_stage_tap_surface").performClick()
        composeRule.mainClock.advanceTimeBy(300L)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("incall_video_controls_dock").assertIsDisplayed()
        composeRule.onNodeWithTag("incall_end_button").assertIsDisplayed()
    }
}
