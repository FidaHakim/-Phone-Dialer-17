package com.example.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.preferences.CallerIdDisplayMode
import com.example.localcall.LocalCallIpc
import com.example.telecom.CallNotificationHelper
import com.example.telecom.TelecomCallBridge
import com.example.ui.components.IncomingCallOverlay
import com.example.ui.screens.InCallScreen
import com.example.ui.theme.AiDialerTheme
import kotlinx.coroutines.delay

/**
 * Isolated WhatsApp-style standalone Call Activity (`taskAffinity="com.sufer.callservice.callui"`).
 * Renders ONLY incoming / ongoing calls (never Recents, Contacts, or Dialer tabs), wakes cleanly
 * over the lock screen, and removes its task via [finishAndRemoveTask] the moment a call is
 * declined or ends so the main app is never left open.
 */
class CallSessionActivity : ComponentActivity() {

    private lateinit var viewModel: DialerViewModel
    @Suppress("DEPRECATION")
    private var uiWakeLock: PowerManager.WakeLock? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        applyCallWakeAndLockscreenFlags()
        enableHighestRefreshRate()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        viewModel = ViewModelProvider(this)[DialerViewModel::class.java]
        viewModel.ensureCallSessionUiReady()
        handleCallIntent(intent)

        setContent {
            AiDialerTheme {
                val settings by viewModel.settings.collectAsStateWithLifecycle()
                val incomingCall by viewModel.incomingCall.collectAsStateWithLifecycle()
                val activeCall by viewModel.activeCall.collectAsStateWithLifecycle()
                val telecomSnap by TelecomCallBridge.snapshot.collectAsStateWithLifecycle()
                val translatorState by viewModel.translatorState.collectAsStateWithLifecycle()
                val noiseTelemetry by viewModel.noiseTelemetry.collectAsStateWithLifecycle()
                val remoteVideoFrame by viewModel.remoteVideoFrame.collectAsStateWithLifecycle()
                val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

                var sawSession by remember { mutableStateOf(incomingCall != null || activeCall != null || telecomSnap != null) }

                LaunchedEffect(statusBanner) {
                    if (!statusBanner.isNullOrBlank()) {
                        delay(3500L)
                        viewModel.clearStatusBanner()
                    }
                }

                LaunchedEffect(incomingCall, activeCall, telecomSnap) {
                    if (incomingCall != null || activeCall != null || telecomSnap != null) {
                        sawSession = true
                    } else if (sawSession) {
                        closeIsolatedCallTask()
                    } else {
                        // Brief grace window for IPC/Telecom state binding when cold-started from lockscreen
                        delay(2600L)
                        if (viewModel.incomingCall.value == null &&
                            viewModel.activeCall.value == null &&
                            TelecomCallBridge.snapshot.value == null
                        ) {
                            closeIsolatedCallTask()
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(androidx.compose.ui.graphics.Color(0xFF0B141A))
                ) {
                    activeCall?.let { call ->
                        InCallScreen(
                            callState = call,
                            settings = settings,
                            translatorState = translatorState,
                            noiseTelemetry = noiseTelemetry,
                            remoteVideoFrame = remoteVideoFrame,
                            onEndCall = {
                                viewModel.endActiveCall()
                                closeIsolatedCallTask()
                            },
                            onToggleMute = viewModel::toggleMute,
                            onToggleHold = viewModel::toggleHold,
                            onMergeCalls = viewModel::mergeCalls,
                            onHoldAndAnswerWaiting = viewModel::holdAndAnswerWaitingCall,
                            onEndAndAnswerWaiting = viewModel::endAndAnswerWaitingCall,
                            onDeclineWaiting = viewModel::declineWaitingCall,
                            onToggleSpeaker = viewModel::toggleSpeaker,
                            onSelectAudioRoute = viewModel::setAudioRoute,
                            onRequestVideoUpgrade = viewModel::requestVideoUpgrade,
                            onSwitchCamera = viewModel::switchLocalCamera,
                            onSendLocalVideoFrame = viewModel::sendLocalVideoFrame,
                            onToggleRecording = viewModel::toggleRecording,
                            onToggleDialpad = viewModel::toggleInCallDialpad,
                            onAppendDtmf = viewModel::appendInCallDtmf,
                            onCopyNumber = viewModel::copyPhoneNumberToClipboard,
                            onMinimizeCall = { closeIsolatedCallTask(removeTask = false) },
                            onOpenTranslator = viewModel::openCallTranslator,
                            onCollapseTranslator = viewModel::collapseCallTranslator,
                            onStopTranslator = viewModel::stopCallTranslator,
                            onSwapLanguages = viewModel::swapTranslatorLanguages,
                            onSelectOtherLanguage = viewModel::setOtherPersonLanguage,
                            onSelectMyLanguage = viewModel::setMyLanguage,
                            onToggleSpeakAloud = viewModel::toggleTranslatorSpeakAloud,
                            onSelectSpeakerMode = viewModel::setTranslatorSpeakerMode,
                            onTranslateUtterance = viewModel::translateCallUtterance,
                            onStartVoiceCapture = viewModel::startSpeechTranslation,
                            onStopVoiceCapture = viewModel::stopSpeechTranslation,
                            onToggleNoiseReduction = { enabled ->
                                viewModel.updateSettingBoolean("ai_noise_reduction", enabled)
                            },
                            onOpenContactsDuringCall = {
                                startActivity(
                                    Intent(this@CallSessionActivity, com.example.MainActivity::class.java).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                    }
                                )
                            },
                            onUpdateSyncIdentity = viewModel::updateTranslationSyncIdentity
                        )
                    }

                    incomingCall?.let { incoming ->
                        IncomingCallOverlay(
                            incomingCall = incoming,
                            settings = settings,
                            displayMode = CallerIdDisplayMode.FULLSCREEN,
                            fingerprintAnswerEnabled = settings.answerUsingFingerprint,
                            fingerprintRecordEnabled = settings.recordUsingFingerprint,
                            onAnswer = {
                                viewModel.answerIncomingCall(recordCall = false)
                            },
                            onAnswerWithSpeaker = {
                                viewModel.answerIncomingCall(recordCall = false, startOnSpeaker = true)
                            },
                            onAnswerWithRecord = {
                                viewModel.answerIncomingCall(recordCall = true)
                            },
                            onDecline = {
                                viewModel.declineIncomingCall()
                                closeIsolatedCallTask()
                            },
                            onSilenceRinger = viewModel::silenceIncomingRinger,
                            onSendQuickReply = { num, msg ->
                                viewModel.sendQuickSmsAndDecline(num, msg)
                                closeIsolatedCallTask()
                            },
                            onSetCallReminder = { name, num, mins ->
                                viewModel.scheduleCallReminderAndDecline(name, num, mins)
                                closeIsolatedCallTask()
                            },
                            onBlockAndDecline = { num ->
                                viewModel.blockAndDeclineIncomingCall(num)
                                closeIsolatedCallTask()
                            },
                            onCancelAutoAnswer = viewModel::cancelAutoAnswer
                        )
                    }

                    AnimatedVisibility(
                        visible = !statusBanner.isNullOrBlank(),
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 60.dp, start = 20.dp, end = 20.dp)
                    ) {
                        statusBanner?.let { banner ->
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = androidx.compose.ui.graphics.Color(0xE61F2A33)
                            ) {
                                Text(
                                    text = banner,
                                    color = androidx.compose.ui.graphics.Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyCallWakeAndLockscreenFlags()
        enableHighestRefreshRate()
        handleCallIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        TelecomCallBridge.setCallUiInForeground(true)
        applyCallWakeAndLockscreenFlags()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        applyCallWakeAndLockscreenFlags()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyCallWakeAndLockscreenFlags()
            enableHighestRefreshRate()
        }
    }

    override fun onPause() {
        TelecomCallBridge.setCallUiInForeground(false)
        releaseUiWakeLock()
        super.onPause()
    }

    override fun onDestroy() {
        TelecomCallBridge.setCallUiInForeground(false)
        releaseUiWakeLock()
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        when {
            level >= TRIM_MEMORY_RUNNING_LOW -> {
                com.example.ui.components.ContactPhotoCache.trimAll()
                com.example.ui.components.trimContactPosterCache()
            }
            level >= TRIM_MEMORY_UI_HIDDEN || level >= TRIM_MEMORY_RUNNING_MODERATE -> {
                com.example.ui.components.ContactPhotoCache.trimHalf()
                com.example.ui.components.trimContactPosterCacheHalf()
            }
        }
    }

    private fun applyCallWakeAndLockscreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        ensureScreenAwakeIfOff()
    }

    @Suppress("DEPRECATION")
    private fun ensureScreenAwakeIfOff() {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        if (pm.isInteractive) return
        runCatching {
            val wl = uiWakeLock ?: pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "com.sufer.callservice:CallSessionWake"
            ).apply { setReferenceCounted(false) }.also { uiWakeLock = it }
            wl.acquire(10_000L)
        }
    }

    private fun releaseUiWakeLock() {
        runCatching {
            if (uiWakeLock?.isHeld == true) uiWakeLock?.release()
        }
    }

    private fun handleCallIntent(intent: Intent?) {
        when (intent?.action) {
            LocalCallIpc.ACTION_OPEN_LOCAL_CALL -> {
                val peerName = intent.getStringExtra(LocalCallIpc.KEY_PEER_NAME).orEmpty()
                val phoneNumber = intent.getStringExtra(LocalCallIpc.KEY_PHONE_NUMBER).orEmpty()
                val transportName = intent.getStringExtra(LocalCallIpc.KEY_TRANSPORT).orEmpty()
                val isVideo = intent.getBooleanExtra(LocalCallIpc.KEY_IS_VIDEO, false)
                viewModel.openIncomingLocalCallFromIntent(peerName, phoneNumber, transportName, isVideo = isVideo)
            }

            LocalCallIpc.ACTION_ANSWER_LOCAL_CALL -> {
                val peerName = intent.getStringExtra(LocalCallIpc.KEY_PEER_NAME).orEmpty()
                val phoneNumber = intent.getStringExtra(LocalCallIpc.KEY_PHONE_NUMBER).orEmpty()
                val transportName = intent.getStringExtra(LocalCallIpc.KEY_TRANSPORT).orEmpty()
                val isVideo = intent.getBooleanExtra(LocalCallIpc.KEY_IS_VIDEO, false)
                if (peerName.isNotBlank()) {
                    viewModel.openIncomingLocalCallFromIntent(peerName, phoneNumber, transportName, isVideo = isVideo)
                }
                viewModel.answerIncomingLocalCallFromNotification()
            }

            CallNotificationHelper.ACTION_ANSWER_TELECOM_CALL -> {
                viewModel.answerIncomingCall(recordCall = false)
            }
        }
    }

    private fun closeIsolatedCallTask(removeTask: Boolean = true) {
        if (isFinishing || isDestroyed) return
        if (removeTask) {
            runCatching { finishAndRemoveTask() }.onFailure { finish() }
        } else {
            moveTaskToBack(true)
        }
    }
}
