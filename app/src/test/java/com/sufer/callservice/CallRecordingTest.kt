package com.sufer.callservice

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.audio.CallAudioRecorder
import com.example.audio.RecordingPlaybackState
import com.example.audio.StreamingWavWriter
import com.example.data.preferences.DialerSettingsState
import com.example.ui.screens.RecordedCallsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AiDialerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class CallRecordingTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun streamingWavWriter_createsValidHeaderDiscardsEmptyAndParsesMetadata() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dir = CallAudioRecorder.recordingsDir(context)
        dir.listFiles()?.forEach { it.delete() }

        // Empty recording is discarded cleanly
        val emptyFile = File(dir, "Empty_Call_1766000000000.wav")
        val emptyWriter = StreamingWavWriter(emptyFile, 16000)
        assertNull(emptyWriter.finish(discardIfEmpty = true))
        assertFalse(emptyFile.exists())

        // 1 second of 16 kHz mono PCM16 (16000 samples = 32000 bytes)
        val ts = 1766000005000L
        val validFile = File(dir, "Alex_Carter_$ts.wav")
        val writer = StreamingWavWriter(validFile, 16000)
        val samples = ShortArray(16000) { idx -> ((idx % 100) * 120).toShort() }
        writer.writePcm16(samples, samples.size)
        val saved = writer.finish()
        assertNotNull(saved)
        assertEquals(32044L, validFile.length())

        val header = ByteBuffer.wrap(validFile.readBytes().copyOfRange(0, 44)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals('R'.code.toByte(), header.get(0))
        assertEquals('W'.code.toByte(), header.get(8))
        assertEquals(16000, header.getInt(24))
        assertEquals(32000, header.getInt(28))
        assertEquals(32000, header.getInt(40))

        // Header-only corrupt wav is excluded by listRecordings
        val corruptFile = File(dir, "Corrupt_1766000010000.wav")
        corruptFile.writeBytes(ByteArray(44))

        val list = CallAudioRecorder.listRecordings(context)
        assertEquals(1, list.size)
        assertEquals(validFile.absolutePath, list.first().absolutePath)

        val info = CallAudioRecorder.parseRecordingInfo(list.first())
        assertEquals("Alex Carter", info.displayTitle)
        assertEquals(ts, info.timestampMs)
        assertEquals(1000L, info.durationMs)
        assertEquals("WAV", info.formatLabel)
        assertEquals("00:01", CallAudioRecorder.formatDuration(info.durationMs))
    }

    @Test
    fun settingsScreen_showsRecordedCallsRowAndNavigates() {
        var navigated = false
        composeRule.setContent {
            AiDialerTheme {
                SettingsScreen(
                    settings = DialerSettingsState(autoRecordCalls = true),
                    onBack = {},
                    onToggleSetting = { _, _ -> },
                    onNavigateBlocked = {},
                    onNavigateUnknownId = {},
                    onNavigateSimNetwork = {},
                    onNavigateSounds = {},
                    onNavigateDialerCustomize = {},
                    onNavigateCallerIdDisplay = {},
                    onNavigateAdvanced = {},
                    onNavigateCarrierFeatures = {},
                    onNavigateRecordedCalls = { navigated = true },
                    recordedCallsCount = 3
                )
            }
        }

        composeRule.onNodeWithTag("nav_settings_recorded_calls").assertIsDisplayed()
        composeRule.onNodeWithText("Recorded Calls").assertIsDisplayed()
        composeRule.onNodeWithText("3 saved recordings · Play, share or delete").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_settings_recorded_calls").performClick()
        assertTrue(navigated)
    }

    @Test
    fun recordedCallsScreen_rendersSavedRecordingAndConfirmsDelete() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dir = CallAudioRecorder.recordingsDir(context)
        dir.listFiles()?.forEach { it.delete() }

        val recFile = File(dir, "Maya_Patel_1766000020000.wav")
        val writer = StreamingWavWriter(recFile, 16000)
        writer.writePcm16(ShortArray(32000) { 250 }, 32000)
        writer.finish()

        var deletedFile: File? = null
        var sharedFile: File? = null

        composeRule.setContent {
            AiDialerTheme {
                RecordedCallsScreen(
                    settings = DialerSettingsState(autoRecordCalls = true),
                    recordings = listOf(recFile),
                    playbackState = RecordingPlaybackState(),
                    onBack = {},
                    onRefresh = {},
                    onToggleAutoRecord = {},
                    onTogglePlayPause = {},
                    onStopPlayback = {},
                    onSeekPlayback = {},
                    onShareRecording = { sharedFile = it },
                    onDeleteRecording = { deletedFile = it }
                )
            }
        }

        composeRule.onNodeWithText("Maya Patel").assertIsDisplayed()
        composeRule.onNodeWithTag("recorded_calls_summary_card").assertIsDisplayed()
        composeRule.onNodeWithTag("recorded_call_share_button").performClick()
        assertEquals(recFile.absolutePath, sharedFile?.absolutePath)

        composeRule.onNodeWithTag("recorded_call_delete_button").performClick()
        composeRule.onNodeWithText("Delete recording?").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_delete_recording_button").performClick()
        assertEquals(recFile.absolutePath, deletedFile?.absolutePath)
    }
}
