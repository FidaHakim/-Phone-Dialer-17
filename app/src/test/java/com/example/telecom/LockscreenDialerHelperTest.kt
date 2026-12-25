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

        var openedOverlay = false
        var openedAutostart = false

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
                    canDrawOverlays = false,
                    isTranssionDevice = true,
                    onOpenFullScreenSettings = { openedFullScreen = true },
                    onOpenOverlaySettings = { openedOverlay = true },
                    onOpenLockscreenPermissions = { openedInfinixPerms = true },
                    onOpenAutostartSettings = { openedAutostart = true }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("lockscreen_readiness_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("allow_fullscreen_intent_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("infinix_lockscreen_permissions_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("allow_overlay_wake_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("infinix_autostart_button").performScrollTo().performClick()

        assertTrue(openedFullScreen)
        assertTrue(openedInfinixPerms)
        assertTrue(openedOverlay)
        assertTrue(openedAutostart)
    }

    @Test
    @Config(sdk = [33])
    fun incomingCallNotification_usesHighImportancePublicChannelWithFullScreenIntentAndNotSilent() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager

        val pending = CallNotificationHelper.postOrUpdateForSnapshot(
            app,
            TelecomCallSnapshot(
                phoneNumber = "+919876543210",
                callerDisplayName = "Mom",
                status = TelecomCallStatus.RINGING
            ),
            forceFullScreenAlert = true
        )

        assertNotNull(pending)
        val channel = nm.getNotificationChannel(CallNotificationHelper.INCOMING_CHANNEL_ID)
        assertNotNull(channel)
        assertEquals(android.app.NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertEquals(android.app.Notification.VISIBILITY_PUBLIC, channel.lockscreenVisibility)
        assertTrue(channel.shouldShowLights())
        assertTrue(CallNotificationHelper.isIncomingChannelHealthy(app))

        val posted = shadowOf(nm).allNotifications.firstOrNull()
        assertNotNull(posted)
        assertNotNull(posted!!.fullScreenIntent)
        assertEquals(android.app.Notification.CATEGORY_CALL, posted.category)
        assertEquals(android.app.Notification.VISIBILITY_PUBLIC, posted.visibility)
        assertTrue((posted.flags and android.app.Notification.FLAG_ONLY_ALERT_ONCE) == 0)
    }

    @Test
    fun isNotificationChannelHighImportance_detectsDowngradedIncomingChannel() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val lowChannelId = "test_low_incoming_channel"
        nm.createNotificationChannel(
            android.app.NotificationChannel(
                lowChannelId,
                "Low",
                android.app.NotificationManager.IMPORTANCE_LOW
            )
        )
        assertFalse(LockscreenDialerHelper.isNotificationChannelHighImportance(app, lowChannelId))
        assertTrue(LockscreenDialerHelper.isNotificationChannelHighImportance(app, "uncreated_channel"))
    }

    @Test
    fun callSessionActivity_closesAndClearsKeepScreenOnWhenMissedCallDisconnects() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        TelecomCallBridge.setSnapshotForTesting(
            TelecomCallSnapshot(
                phoneNumber = "+919876543210",
                callerDisplayName = "Mom",
                status = TelecomCallStatus.RINGING
            )
        )
        val launch = CallNotificationHelper.buildCallSessionIntent(
            app,
            CallNotificationHelper.ACTION_OPEN_TELECOM_CALL
        )
        val controller = Robolectric.buildActivity(CallSessionActivity::class.java, launch)
            .create().start().resume()
        val activity = controller.get()
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(activity.isFinishing)
        assertTrue(
            (activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        )

        // Remote caller hangs up / missed call -> Telecom emits DISCONNECTED even before onCallRemoved
        TelecomCallBridge.setSnapshotForTesting(
            TelecomCallSnapshot(
                phoneNumber = "+919876543210",
                callerDisplayName = "Mom",
                status = TelecomCallStatus.DISCONNECTED
            )
        )
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(
            0,
            activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
        assertTrue(activity.isFinishing)

        controller.pause().stop().destroy()
    }

    @Test
    fun mainActivity_clearsKeepScreenOnWhenPopupModeMissedCallDisconnects() {
        TelecomCallBridge.setSnapshotForTesting(
            TelecomCallSnapshot(
                phoneNumber = "+919876543210",
                callerDisplayName = "Mom",
                status = TelecomCallStatus.RINGING
            )
        )
        val controller = Robolectric.buildActivity(com.example.MainActivity::class.java)
            .create().start().resume()
        val activity = controller.get()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(
            (activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        )

        TelecomCallBridge.setSnapshotForTesting(
            TelecomCallSnapshot(
                phoneNumber = "+919876543210",
                callerDisplayName = "Mom",
                status = TelecomCallStatus.DISCONNECTED
            )
        )
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(
            0,
            activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )

        controller.pause().stop().destroy()
    }
}
