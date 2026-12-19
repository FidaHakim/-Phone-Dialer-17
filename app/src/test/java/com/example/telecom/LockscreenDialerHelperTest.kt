package com.example.telecom

import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.os.PowerManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.preferences.CallerIdDisplayMode
import com.example.data.preferences.DialerSettingsState
import com.example.ui.CallSessionActivity
import com.example.ui.screens.CallerIdDisplayScreen
import com.example.ui.theme.AiDialerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LockscreenDialerHelperTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        TelecomCallBridge.setSnapshotForTesting(null)
        TelecomCallBridge.setFullscreenCallerIdPreferred(false)
        TelecomCallBridge.setCallUiInForeground(false)
    }

    @Test
    fun isTranssionInfinixDevice_matchesInfinixTecnoItelTranssionOnly() {
        assertTrue(LockscreenDialerHelper.isTranssionInfinixDevice("Infinix", "Infinix"))
        assertTrue(LockscreenDialerHelper.isTranssionInfinixDevice("INFINIX MOBILITY LIMITED", "Infinix X6833B"))
        assertTrue(LockscreenDialerHelper.isTranssionInfinixDevice("TECNO", "TECNO"))
        assertTrue(LockscreenDialerHelper.isTranssionInfinixDevice("itel", "itel"))
        assertTrue(LockscreenDialerHelper.isTranssionInfinixDevice("TRANSSION", "XOS"))
        assertFalse(LockscreenDialerHelper.isTranssionInfinixDevice("Google", "Pixel 8"))
        assertFalse(LockscreenDialerHelper.isTranssionInfinixDevice("OPPO", "CPH2401"))
    }

    @Test
    fun isDeviceLockedOrScreenOff_detectsScreenOffKeyguardAndDeviceLock() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager

        shadowOf(pm).setIsInteractive(true)
        shadowOf(km).setKeyguardLocked(false)
        shadowOf(km).setIsDeviceLocked(false)
        assertFalse(LockscreenDialerHelper.isDeviceLockedOrScreenOff(app))

        shadowOf(km).setKeyguardLocked(true)
        assertTrue(LockscreenDialerHelper.isDeviceLockedOrScreenOff(app))

        shadowOf(km).setKeyguardLocked(false)
        shadowOf(km).setIsDeviceLocked(true)
        assertTrue(LockscreenDialerHelper.isDeviceLockedOrScreenOff(app))

        shadowOf(km).setIsDeviceLocked(false)
        shadowOf(pm).setIsInteractive(false)
        assertTrue(LockscreenDialerHelper.isDeviceLockedOrScreenOff(app))
    }

    @Test
    fun buildCallSessionIntent_hasFullLockscreenWakeFlags() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val intent = CallNotificationHelper.buildCallSessionIntent(
            app,
            CallNotificationHelper.ACTION_OPEN_TELECOM_CALL
        )
        assertEquals(CallSessionActivity::class.java.name, intent.component?.className)
        assertEquals(CallNotificationHelper.ACTION_OPEN_TELECOM_CALL, intent.action)
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0)
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0)
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_REORDER_TO_FRONT) != 0)
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_NO_USER_ACTION) != 0)
    }

    @Test
    fun dialerInCallService_lateRingingTransitionOnLockscreenLaunchesCallSessionActivity() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        shadowOf(pm).setIsInteractive(false)
        shadowOf(km).setKeyguardLocked(true)

        val controller = Robolectric.buildService(DialerInCallService::class.java).create()
        shadowOf(Looper.getMainLooper()).idle()

        TelecomCallBridge.setSnapshotForTesting(
            TelecomCallSnapshot(
                phoneNumber = "+919876543210",
                callerDisplayName = "Ammu 2",
                status = TelecomCallStatus.RINGING
            )
        )
        shadowOf(Looper.getMainLooper()).idle()

        val started = shadowOf(app).nextStartedActivity
        assertNotNull(started)
        assertEquals(CallSessionActivity::class.java.name, started.component?.className)
        assertEquals(CallNotificationHelper.ACTION_OPEN_TELECOM_CALL, started.action)

        controller.destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun callerIdDisplayScreen_showsInfinixLockscreenSetupCardAndInvokesCallbacks() {
        var openedFullScreen = false
        var openedInfinixPerms = false

        composeRule.setContent {
            AiDialerTheme {
                CallerIdDisplayScreen(
                    settings = DialerSettingsState(callerIdDisplayMode = CallerIdDisplayMode.POPUP),
                    isDefaultDialer = true,
                    onBack = {},
                    onSelectMode = {},
                    onRequestDefaultDialer = {},
                    canUseFullScreenIntent = false,
                    hasNotificationsPermission = true,
                    isTranssionDevice = true,
                    onOpenFullScreenSettings = { openedFullScreen = true },
                    onOpenLockscreenPermissions = { openedInfinixPerms = true }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("lockscreen_readiness_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("allow_fullscreen_intent_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("infinix_lockscreen_permissions_button").performScrollTo().performClick()

        assertTrue(openedFullScreen)
        assertTrue(openedInfinixPerms)
    }
}
