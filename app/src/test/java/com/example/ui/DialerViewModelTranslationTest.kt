package com.example.ui

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.telecom.TelecomCallBridge
import com.example.telecom.TelecomCallSnapshot
import com.example.telecom.TelecomCallStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DialerViewModelTranslationTest {

    @After
    fun tearDown() {
        TelecomCallBridge.setSnapshotForTesting(null)
    }

    @Test
    fun openCallTranslator_survivesDialingToActiveTransitionAndStandaloneFallback() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = DialerViewModel(app)
        viewModel.ensureCallSessionUiReady()
        viewModel.updateSettingBoolean("ai_call_translation", false)
        delay(80L)

        // When no call is active, openCallTranslator enables the feature and opens Standalone mode.
        viewModel.openCallTranslator()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(viewModel.isStandaloneTranslatorOpen.value)
        viewModel.collapseCallTranslator()
        assertFalse(viewModel.isStandaloneTranslatorOpen.value)

        // Simulate real carrier DIALING snapshot via TelecomCallBridge.
        TelecomCallBridge.setSnapshotForTesting(
            TelecomCallSnapshot(
                phoneNumber = "+15550192",
                callerDisplayName = "Ammu 2",
                status = TelecomCallStatus.DIALING,
                simSlot = 1
            )
        )
        val dialDeadline = System.currentTimeMillis() + 1500L
        while (System.currentTimeMillis() < dialDeadline && viewModel.activeCall.value == null) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            delay(20L)
        }
        assertNotNull(viewModel.activeCall.value)
        assertEquals(CallPhase.CALLING, viewModel.activeCall.value?.phase)

        // Open translator while DIALING.
        viewModel.openCallTranslator()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(viewModel.activeCall.value?.isTranslatorScreenOpen == true)
        assertTrue(viewModel.activeCall.value?.isTranslatorActive == true)

        // Transition to ACTIVE (answered call) -> translator MUST stay open without closing glitch.
        TelecomCallBridge.setSnapshotForTesting(
            TelecomCallSnapshot(
                phoneNumber = "+15550192",
                callerDisplayName = "Ammu 2",
                status = TelecomCallStatus.ACTIVE,
                simSlot = 1,
                connectTimeMillis = System.currentTimeMillis()
            )
        )
        val activeDeadline = System.currentTimeMillis() + 1500L
        while (System.currentTimeMillis() < activeDeadline &&
            viewModel.activeCall.value?.phase != CallPhase.CONNECTED
        ) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            delay(20L)
        }
        assertEquals(CallPhase.CONNECTED, viewModel.activeCall.value?.phase)
        assertTrue(viewModel.activeCall.value?.isTranslatorScreenOpen == true)
        assertTrue(viewModel.activeCall.value?.isTranslatorActive == true)

        viewModel.collapseCallTranslator()
        assertFalse(viewModel.activeCall.value?.isTranslatorScreenOpen ?: true)
        assertTrue(viewModel.activeCall.value?.isTranslatorActive == true)

        viewModel.stopCallTranslator()
        assertFalse(viewModel.activeCall.value?.isTranslatorActive ?: true)

        TelecomCallBridge.setSnapshotForTesting(
            TelecomCallSnapshot(
                phoneNumber = "+15550192",
                callerDisplayName = "Ammu 2",
                status = TelecomCallStatus.DISCONNECTED,
                simSlot = 1
            )
        )
        delay(80L)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(null, viewModel.activeCall.value)
    }
}
