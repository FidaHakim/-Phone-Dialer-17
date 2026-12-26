package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.telecom.CallAudioState
import android.telephony.PhoneNumberUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.CallMerge
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.SwapCalls
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material.icons.outlined.Voicemail
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.sufer.callservice.R
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import com.example.audio.CallVoiceHelper
import com.example.audio.NoiseReductionTelemetry
import com.example.data.preferences.DialerSettingsState
import com.example.localcall.DeviceVideoCapability
import com.example.localcall.LocalVideoPreview
import com.example.localcall.VideoCapabilityProbe
import com.example.ui.ActiveCallState
import com.example.ui.CallPhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.example.ui.TranslatorSpeaker
import com.example.ui.TranslatorUiState
import com.example.ui.components.ContactPosterBackdrop
import com.example.ui.components.ContactPosterHeroAvatar
import com.example.ui.components.DialpadNineDotsIcon
import com.example.ui.components.HdBadge
import com.example.ui.components.SimBadge
import com.example.ui.theme.CallAcceptGreen
import com.example.ui.theme.CallEndRed
import com.example.ui.theme.DialerGreen
import com.example.ui.theme.InCallGlassBorder
import com.example.ui.theme.InCallGlassDark
import com.example.ui.theme.InCallGlassSurface
import com.example.ui.theme.InCallPlumBottom
import com.example.ui.theme.InCallPlumMidLower
import com.example.ui.theme.InCallPlumMidUpper
import com.example.ui.theme.InCallPlumTop
import com.example.ui.theme.InCallWarmBokeh
import java.util.Locale

private fun Modifier.xos16CallBackdrop(): Modifier = this.drawWithCache {
    val verticalBrush = Brush.verticalGradient(
        colors = listOf(
            InCallPlumTop,
            InCallPlumMidUpper,
            InCallPlumMidLower,
            InCallPlumBottom
        )
    )
    val warmBokeh = Brush.radialGradient(
        colors = listOf(InCallWarmBokeh, Color.Transparent),
        center = Offset(size.width * 0.45f, size.height * 0.46f),
        radius = size.maxDimension * 0.56f
    )
    val coolBokeh = Brush.radialGradient(
        colors = listOf(Color(0x3D2D5A5C), Color.Transparent),
        center = Offset(size.width * 0.88f, size.height * 0.25f),
        radius = size.maxDimension * 0.5f
    )
    onDrawBehind {
        drawRect(brush = verticalBrush)
        drawRect(brush = warmBokeh)
        drawRect(brush = coolBokeh)
    }
}

@Composable
fun InCallScreen(
    callState: ActiveCallState,
    settings: DialerSettingsState,
    translatorState: TranslatorUiState,
    noiseTelemetry: NoiseReductionTelemetry,
    remoteVideoFrame: ImageBitmap? = null,
    onEndCall: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleHold: () -> Unit,
    onMergeCalls: () -> Unit,
    onHoldAndAnswerWaiting: () -> Unit = {},
    onEndAndAnswerWaiting: () -> Unit = {},
    onDeclineWaiting: () -> Unit = {},
    onToggleSpeaker: () -> Unit,
    onSelectAudioRoute: (Int) -> Unit,
    onRequestVideoUpgrade: () -> Unit,
    onSwitchCamera: () -> Unit = {},
    onSendLocalVideoFrame: (ByteArray) -> Unit = {},
    onToggleRecording: () -> Unit,
    onToggleDialpad: () -> Unit,
    onAppendDtmf: (String) -> Unit,
    onCopyNumber: (String) -> Unit = {},
    onMinimizeCall: () -> Unit = {},
    onOpenTranslator: () -> Unit,
    onCollapseTranslator: () -> Unit,
    onStopTranslator: () -> Unit,
    onSwapLanguages: () -> Unit,
    onSelectOtherLanguage: (String) -> Unit,
    onSelectMyLanguage: (String) -> Unit,
    onToggleSpeakAloud: () -> Unit,
    onSelectSpeakerMode: (TranslatorSpeaker) -> Unit,
    onTranslateUtterance: (String, TranslatorSpeaker) -> Unit,
    onStartVoiceCapture: (TranslatorSpeaker) -> Unit,
    onStopVoiceCapture: () -> Unit,
    onToggleNoiseReduction: (Boolean) -> Unit,
    onOpenContactsDuringCall: () -> Unit,
    onUpdateSyncIdentity: (String, String) -> Unit = { _, _ -> }
) {
    BackHandler {
        if (callState.isTranslatorScreenOpen) {
            onCollapseTranslator()
        } else if (callState.isDialpadOpen) {
            onToggleDialpad()
        } else {
            onMinimizeCall()
        }
    }

    val isLocalVideoStage = callState.isLocalCall && callState.isVideoCall && !callState.isTranslatorScreenOpen

    Box(modifier = Modifier.fillMaxSize()) {
        if (isLocalVideoStage) {
            LocalVideoStageBackdrop(
                callState = callState,
                remoteVideoFrame = remoteVideoFrame,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            ContactPosterBackdrop(
                settings = settings,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            AnimatedContent(
                targetState = callState.isTranslatorScreenOpen,
                transitionSpec = {
                    (slideInVertically(tween(240)) { it / 8 } + fadeIn(tween(220))) togetherWith
                        (slideOutVertically(tween(200)) { it / 8 } + fadeOut(tween(160)))
                },
                label = "incall_translator_transition"
            ) { translatorOpen ->
                if (translatorOpen) {
                    RealTimeCallTranslatorContent(
                        title = callState.contactName,
                        subtitle = "${formatCallTimer(callState.durationSeconds)} · ${translatorState.engineMode}",
                        showEndCallButton = true,
                        settings = settings,
                        translatorState = translatorState,
                        onBack = onCollapseTranslator,
                        onEndCall = onEndCall,
                        onStopTranslating = onStopTranslator,
                        onSwapLanguages = onSwapLanguages,
                        onSelectOtherLanguage = onSelectOtherLanguage,
                        onSelectMyLanguage = onSelectMyLanguage,
                        onToggleSpeakAloud = onToggleSpeakAloud,
                        onSelectSpeakerMode = onSelectSpeakerMode,
                        onTranslateUtterance = onTranslateUtterance,
                        onStartVoiceCapture = onStartVoiceCapture,
                        onStopVoiceCapture = onStopVoiceCapture,
                        onUpdateSyncIdentity = onUpdateSyncIdentity,
                        isLocalCall = callState.isLocalCall
                    )
                } else {
                    StandardInCallContent(
                        callState = callState,
                        settings = settings,
                        noiseTelemetry = noiseTelemetry,
                        onEndCall = onEndCall,
                        onToggleMute = onToggleMute,
                        onToggleHold = onToggleHold,
                        onMergeCalls = onMergeCalls,
                        onHoldAndAnswerWaiting = onHoldAndAnswerWaiting,
                        onEndAndAnswerWaiting = onEndAndAnswerWaiting,
                        onDeclineWaiting = onDeclineWaiting,
                        onToggleSpeaker = onToggleSpeaker,
                        onSelectAudioRoute = onSelectAudioRoute,
                        onRequestVideoUpgrade = onRequestVideoUpgrade,
                        onSwitchCamera = onSwitchCamera,
                        onSendLocalVideoFrame = onSendLocalVideoFrame,
                        onToggleRecording = onToggleRecording,
                        onToggleDialpad = onToggleDialpad,
                        onAppendDtmf = onAppendDtmf,
                        onCopyNumber = onCopyNumber,
                        onMinimizeCall = onMinimizeCall,
                        onOpenTranslator = onOpenTranslator,
                        onToggleNoiseReduction = onToggleNoiseReduction,
                        onOpenContactsDuringCall = onOpenContactsDuringCall
                    )
                }
            }

            // Floating live caption when the other phone sends a translation and translator panel is closed
            val remoteCaption = translatorState.remoteLiveCaption
            if (!callState.isTranslatorScreenOpen && !remoteCaption.isNullOrBlank()) {
                Surface(
                    color = Color(0xE6101B20),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, DialerGreen.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                        .clickable(onClick = onOpenTranslator)
                        .testTag("remote_live_caption_banner")
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Text(
                            text = "LIVE TRANSLATION · ${callState.contactName}",
                            color = DialerGreen,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = remoteCaption,
                            color = Color.White,
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        translatorState.remoteLiveCaptionOriginal?.let { orig ->
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = orig,
                                color = Color.White.copy(alpha = 0.62f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalVideoStageBackdrop(
    callState: ActiveCallState,
    remoteVideoFrame: ImageBitmap?,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.background(Color(0xFF0A1117)),
        contentAlignment = Alignment.Center
    ) {
        if (callState.isRemoteVideoEnabled && remoteVideoFrame != null) {
            Image(
                bitmap = remoteVideoFrame,
                contentDescription = "Remote video from ${callState.contactName}",
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Medium,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.56f),
                                Color.Transparent,
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.68f)
                            )
                        )
                    )
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .xos16CallBackdrop()
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(bottom = 110.dp)
            ) {
                ContactPosterHeroAvatar(
                    name = callState.contactName,
                    photoUri = callState.photoUri,
                    size = 118.dp,
                    fontSizeSp = 46
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Black.copy(alpha = 0.34f),
                    border = BorderStroke(0.8.dp, InCallGlassBorder)
                ) {
                    Text(
                        text = if (callState.isRemoteVideoEnabled) {
                            "Connecting video stream…"
                        } else if (callState.phase == CallPhase.CONNECTED) {
                            "${callState.contactName}'s camera is off"
                        } else {
                            "Waiting for answer…"
                        },
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun StandaloneTranslatorScreen(
    settings: DialerSettingsState,
    translatorState: TranslatorUiState,
    onBack: () -> Unit,
    onStopTranslating: () -> Unit,
    onSwapLanguages: () -> Unit,
    onSelectOtherLanguage: (String) -> Unit,
    onSelectMyLanguage: (String) -> Unit,
    onToggleSpeakAloud: () -> Unit,
    onSelectSpeakerMode: (TranslatorSpeaker) -> Unit,
    onTranslateUtterance: (String, TranslatorSpeaker) -> Unit,
    onStartVoiceCapture: (TranslatorSpeaker) -> Unit,
    onStopVoiceCapture: () -> Unit
) {
    BackHandler { onBack() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .xos16CallBackdrop()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        RealTimeCallTranslatorContent(
            title = "Live Conversation Translator",
            subtitle = translatorState.engineMode,
            showEndCallButton = false,
            settings = settings,
            translatorState = translatorState,
            onBack = onBack,
            onEndCall = onBack,
            onStopTranslating = onStopTranslating,
            onSwapLanguages = onSwapLanguages,
            onSelectOtherLanguage = onSelectOtherLanguage,
            onSelectMyLanguage = onSelectMyLanguage,
            onToggleSpeakAloud = onToggleSpeakAloud,
            onSelectSpeakerMode = onSelectSpeakerMode,
            onTranslateUtterance = onTranslateUtterance,
            onStartVoiceCapture = onStartVoiceCapture,
            onStopVoiceCapture = onStopVoiceCapture
        )
    }
}

@Composable
private fun StandardInCallContent(
    callState: ActiveCallState,
    settings: DialerSettingsState,
    noiseTelemetry: NoiseReductionTelemetry,
    onEndCall: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleHold: () -> Unit,
    onMergeCalls: () -> Unit,
    onHoldAndAnswerWaiting: () -> Unit,
    onEndAndAnswerWaiting: () -> Unit,
    onDeclineWaiting: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onSelectAudioRoute: (Int) -> Unit,
    onRequestVideoUpgrade: () -> Unit,
    onSwitchCamera: () -> Unit,
    onSendLocalVideoFrame: (ByteArray) -> Unit,
    onToggleRecording: () -> Unit,
    onToggleDialpad: () -> Unit,
    onAppendDtmf: (String) -> Unit,
    onCopyNumber: (String) -> Unit,
    onMinimizeCall: () -> Unit,
    onOpenTranslator: () -> Unit,
    onToggleNoiseReduction: (Boolean) -> Unit,
    onOpenContactsDuringCall: () -> Unit
) {
    val isConnected = callState.phase == CallPhase.CONNECTED
    val isLocalVideoStage = callState.isLocalCall && callState.isVideoCall
    val context = LocalContext.current
    var showMoreDrawer by remember { mutableStateOf(false) }
    var showAudioRouteMenu by remember { mutableStateOf(false) }
    var areVideoControlsVisible by rememberSaveable { mutableStateOf(true) }
    var controlsInteractionTick by remember { mutableIntStateOf(0) }

    val videoCapability by produceState(
        initialValue = DeviceVideoCapability.DEFAULT_FALLBACK,
        key1 = context
    ) {
        value = withContext(Dispatchers.IO) {
            VideoCapabilityProbe.probe(context)
        }
    }
    val activeVideoConfig = remember(
        settings.videoCallResolution,
        settings.videoCallFps,
        callState.isFrontCamera,
        callState.isBluetooth,
        videoCapability
    ) {
        VideoCapabilityProbe.resolveCaptureConfig(
            resolutionKey = settings.videoCallResolution,
            requestedFps = settings.videoCallFps,
            isFrontCamera = callState.isFrontCamera,
            isBluetooth = callState.isBluetooth,
            capability = videoCapability
        )
    }

    LaunchedEffect(
        isLocalVideoStage,
        areVideoControlsVisible,
        controlsInteractionTick,
        showMoreDrawer,
        callState.isDialpadOpen,
        showAudioRouteMenu
    ) {
        if (!isLocalVideoStage) {
            areVideoControlsVisible = true
            return@LaunchedEffect
        }
        if (areVideoControlsVisible && !showMoreDrawer && !callState.isDialpadOpen && !showAudioRouteMenu) {
            delay(4_000L)
            areVideoControlsVisible = false
        }
    }

    val showOverlayButtons = !isLocalVideoStage || areVideoControlsVisible || showMoreDrawer || callState.isDialpadOpen || showAudioRouteMenu
    val registerControlInteraction: () -> Unit = {
        areVideoControlsVisible = true
        controlsInteractionTick++
    }

    val formattedNumber = remember(callState.phoneNumber) {
        PhoneNumberUtils.formatNumber(callState.phoneNumber, Locale.getDefault().country) ?: callState.phoneNumber
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onToggleNoiseReduction(true)
        }
    }

    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        cameraGranted = granted
        if (granted && callState.isLocalCall && !callState.isLocalVideoEnabled) {
            onRequestVideoUpgrade()
        }
    }

    val toggleVideoWithPermission: () -> Unit = {
        registerControlInteraction()
        if (callState.isLocalCall) {
            val hasCamera = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
            cameraGranted = hasCamera
            if (!callState.isLocalVideoEnabled && !hasCamera) {
                cameraPermLauncher.launch(Manifest.permission.CAMERA)
            } else {
                onRequestVideoUpgrade()
            }
        } else {
            onRequestVideoUpgrade()
        }
    }

    val togglePureVoice: () -> Unit = {
        registerControlInteraction()
        if (!settings.aiNoiseReduction &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            onToggleNoiseReduction(!settings.aiNoiseReduction)
        }
    }

    val stageTapInteraction = remember { MutableInteractionSource() }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        if (isLocalVideoStage) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = stageTapInteraction,
                        indication = null
                    ) {
                        if (!areVideoControlsVisible) {
                            areVideoControlsVisible = true
                            controlsInteractionTick++
                        } else if (showMoreDrawer) {
                            showMoreDrawer = false
                            controlsInteractionTick++
                        } else if (!callState.isDialpadOpen && !showAudioRouteMenu) {
                            areVideoControlsVisible = false
                        }
                    }
                    .testTag("incall_video_stage_tap_surface")
            )
        }
        val isCompactHeight = maxHeight < 640.dp
        val isVeryCompactHeight = maxHeight < 520.dp
        val isNarrowWidth = maxWidth < 360.dp
        val showHeroAvatar = !isLocalVideoStage &&
            !callState.isDialpadOpen &&
            settings.posterMode == "poster" &&
            !showMoreDrawer &&
            !isCompactHeight &&
            !((callState.hasWaitingCall || callState.hasSecondCall) && maxHeight < 740.dp)
        val actionSize = when {
            isVeryCompactHeight -> 48.dp
            isCompactHeight -> 58.dp
            else -> 72.dp
        }
        val endButtonSize = when {
            isVeryCompactHeight -> 52.dp
            isCompactHeight -> 62.dp
            else -> 72.dp
        }
        val actionIconSize = when {
            isVeryCompactHeight -> 20.dp
            isCompactHeight -> 24.dp
            else -> 28.dp
        }
        val columnWidth = when {
            isVeryCompactHeight -> 82.dp
            isCompactHeight -> 92.dp
            else -> 102.dp
        }
        val dtmfKeySize = when {
            isVeryCompactHeight -> 48.dp
            isCompactHeight -> 58.dp
            else -> 72.dp
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (isNarrowWidth) 16.dp else 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Utility Row: Minimize Call Chevron | SIM + HD + Timer/Status | Translator
            AnimatedVisibility(
                visible = showOverlayButtons,
                enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { -it / 3 },
                exit = fadeOut(tween(220)) + slideOutVertically(tween(200)) { -it / 3 }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (isVeryCompactHeight) 2.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.22f))
                            .border(0.8.dp, InCallGlassBorder, CircleShape)
                            .clickable {
                                registerControlInteraction()
                                onMinimizeCall()
                            }
                            .testTag("incall_minimize_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowDown,
                            contentDescription = "Minimize call",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color.Black.copy(alpha = 0.26f),
                        border = BorderStroke(0.8.dp, InCallGlassBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SimBadge(slot = callState.simSlot, tint = Color.White.copy(alpha = 0.88f))
                            if (callState.isHd) {
                                HdBadge(tint = Color.White.copy(alpha = 0.88f))
                            }
                            if (callState.isConference) {
                                Text(
                                    text = "Conference (${callState.conferenceParticipantCount.coerceAtLeast(2)})",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Text(
                                text = when {
                                    !isConnected -> stringResource(R.string.calling_status)
                                    callState.isOnHold -> "On Hold · ${formatCallTimer(callState.durationSeconds)}"
                                    else -> formatCallTimer(callState.durationSeconds)
                                },
                                color = if (callState.isOnHold) Color(0xFFFFD166) else Color.White.copy(alpha = 0.94f),
                                style = TextStyle(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFeatureSettings = "tnum"
                                )
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (callState.isTranslatorActive) DialerGreen.copy(alpha = 0.88f)
                                else Color.Black.copy(alpha = 0.22f)
                            )
                            .border(0.8.dp, InCallGlassBorder, CircleShape)
                            .clickable {
                                registerControlInteraction()
                                onOpenTranslator()
                            }
                            .testTag("incall_top_translator_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Translate,
                            contentDescription = stringResource(R.string.real_time_call_translator),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Call Waiting Banner when a second incoming call arrives mid-session
            if (callState.hasWaitingCall && !callState.waitingCallName.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(if (isVeryCompactHeight) 4.dp else 10.dp))
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color(0xEB151D24),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("incall_waiting_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(
                            horizontal = 14.dp,
                            vertical = if (isVeryCompactHeight) 8.dp else 12.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(if (isVeryCompactHeight) 4.dp else 8.dp)
                    ) {
                        Text(
                            text = "Call waiting · ${callState.waitingCallName}",
                            color = Color.White,
                            fontSize = if (isVeryCompactHeight) 13.sp else 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!isVeryCompactHeight) {
                            callState.waitingCallNumber?.takeIf { it.isNotBlank() && it != callState.waitingCallName }?.let { num ->
                                Text(
                                    text = num,
                                    color = Color.White.copy(alpha = 0.72f),
                                    style = TextStyle(fontSize = 12.sp, fontFeatureSettings = "tnum"),
                                    maxLines = 1
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            WaitingActionChip(
                                label = "End & Answer",
                                color = Color(0xFF283540),
                                modifier = Modifier.weight(1f),
                                tag = "incall_waiting_end_answer",
                                onClick = onEndAndAnswerWaiting
                            )
                            WaitingActionChip(
                                label = "Hold & Answer",
                                color = CallAcceptGreen,
                                modifier = Modifier.weight(1f),
                                tag = "incall_waiting_hold_answer",
                                onClick = onHoldAndAnswerWaiting
                            )
                            WaitingActionChip(
                                label = "Decline",
                                color = CallEndRed,
                                modifier = Modifier.weight(0.8f),
                                tag = "incall_waiting_decline",
                                onClick = onDeclineWaiting
                            )
                        }
                    }
                }
            } else if (callState.hasSecondCall && !callState.secondaryCallName.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(if (isVeryCompactHeight) 4.dp else 10.dp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = InCallGlassSurface,
                    border = BorderStroke(1.dp, InCallGlassBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("incall_held_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "On hold: ${callState.secondaryCallName}",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color.White.copy(alpha = 0.22f),
                                modifier = Modifier
                                    .clickable(onClick = onToggleHold)
                                    .testTag("incall_banner_swap")
                            ) {
                                Text(
                                    text = "Swap",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                            if (callState.canMergeCalls) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = DialerGreen.copy(alpha = 0.85f),
                                    modifier = Modifier
                                        .clickable(onClick = onMergeCalls)
                                        .testTag("incall_banner_merge")
                                ) {
                                    Text(
                                        text = "Merge",
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (isLocalVideoStage) {
                Spacer(modifier = Modifier.height(if (isVeryCompactHeight) 4.dp else 10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp)
                    ) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showOverlayButtons,
                            enter = fadeIn(tween(180)),
                            exit = fadeOut(tween(220))
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = callState.contactName,
                                    color = Color.White,
                                    fontSize = if (isVeryCompactHeight) 18.sp else 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val activePresetShort = when {
                                    activeVideoConfig.longEdgePx >= 3840 -> "4K"
                                    activeVideoConfig.longEdgePx >= 2560 -> "2K"
                                    activeVideoConfig.longEdgePx >= 1920 -> "1080p"
                                    activeVideoConfig.longEdgePx >= 1280 -> "720p"
                                    activeVideoConfig.longEdgePx >= 640 -> "480p"
                                    else -> "BT"
                                }
                                val videoSubtitle = listOfNotNull(
                                    callState.operatorName?.takeIf { it.isNotBlank() },
                                    "$activePresetShort · ${activeVideoConfig.targetFps}fps",
                                    formattedNumber.takeIf { it.isNotBlank() && it != callState.contactName }
                                ).joinToString(" · ")
                                if (videoSubtitle.isNotEmpty()) {
                                    Text(
                                        text = videoSubtitle,
                                        color = Color.White.copy(alpha = 0.82f),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    if (callState.isLocalVideoEnabled && !callState.isDialpadOpen) {
                        val pipW = if (isCompactHeight) 92.dp else 112.dp
                        val pipH = if (isCompactHeight) 128.dp else 156.dp
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFF10181E),
                            border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.36f)),
                            shadowElevation = 8.dp,
                            modifier = Modifier
                                .size(width = pipW, height = pipH)
                                .testTag("incall_local_video_pip")
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                if (cameraGranted) {
                                    LocalVideoPreview(
                                        isFrontCamera = callState.isFrontCamera,
                                        targetWidth = activeVideoConfig.longEdgePx,
                                        jpegQuality = activeVideoConfig.jpegQuality,
                                        minFrameIntervalMs = activeVideoConfig.minFrameIntervalMs,
                                        targetShortEdge = activeVideoConfig.shortEdgePx,
                                        maxFrameBytes = activeVideoConfig.maxFrameBytes,
                                        aeFpsRange = activeVideoConfig.aeFpsRange,
                                        modifier = Modifier.fillMaxSize(),
                                        onFrameCaptured = onSendLocalVideoFrame
                                    )
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = showOverlayButtons,
                                        enter = fadeIn(tween(160)),
                                        exit = fadeOut(tween(180)),
                                        modifier = Modifier.align(Alignment.BottomEnd)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clickable {
                                                    registerControlInteraction()
                                                    onSwitchCamera()
                                                }
                                                .padding(6.dp)
                                                .testTag("incall_pip_flip_camera"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(28.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.56f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Cameraswitch,
                                                    contentDescription = "Switch camera",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clickable {
                                                registerControlInteraction()
                                                cameraPermLauncher.launch(Manifest.permission.CAMERA)
                                            }
                                            .padding(8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Videocam,
                                            contentDescription = "Grant camera permission",
                                            tint = Color.White,
                                            modifier = Modifier.size(24.dp)
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = "Tap for Camera",
                                            color = Color.White.copy(alpha = 0.9f),
                                            fontSize = 11.sp,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Spacer(
                    modifier = Modifier.height(
                        when {
                            isVeryCompactHeight -> 6.dp
                            isCompactHeight -> 12.dp
                            showHeroAvatar -> 18.dp
                            else -> 28.dp
                        }
                    )
                )

                // Flagship Caller Identity Header
                Text(
                    text = callState.contactName,
                    color = Color.White,
                    fontSize = if (isVeryCompactHeight) 22.sp else if (isCompactHeight) 26.sp else 30.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(if (isVeryCompactHeight) 2.dp else 4.dp))
                Text(
                    text = formattedNumber,
                    color = Color.White.copy(alpha = 0.82f),
                    style = TextStyle(
                        fontSize = if (isVeryCompactHeight) 13.sp else 15.sp,
                        fontFeatureSettings = "tnum"
                    ),
                    textAlign = TextAlign.Center
                )

                val countryAndOperator = remember(callState.countryName, callState.operatorName) {
                    listOfNotNull(
                        callState.countryName?.takeIf { it.isNotBlank() },
                        callState.operatorName?.takeIf { it.isNotBlank() }
                    ).joinToString(" · ")
                }
                if (countryAndOperator.isNotEmpty() && !isVeryCompactHeight) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = countryAndOperator,
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("incall_country_operator")
                    )
                }

                if (settings.aiNoiseReduction && isConnected && !isVeryCompactHeight) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = DialerGreen.copy(alpha = 0.18f),
                        border = BorderStroke(0.8.dp, DialerGreen.copy(alpha = 0.45f)),
                        modifier = Modifier.testTag("incall_noise_badge")
                    ) {
                        Text(
                            text = if (noiseTelemetry.isActive && noiseTelemetry.attenuationDb > 0.5f) {
                                "Pure Voice · -${noiseTelemetry.attenuationDb.toInt()} dB"
                            } else {
                                "Pure Voice · ${noiseTelemetry.suppressionLevel.label}"
                            },
                            color = Color(0xFF9AF0B9),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            if (showHeroAvatar) {
                Spacer(modifier = Modifier.weight(0.5f))
                ContactPosterHeroAvatar(
                    name = callState.contactName,
                    photoUri = callState.photoUri,
                    size = 116.dp,
                    fontSizeSp = 46
                )
                Spacer(modifier = Modifier.weight(0.5f))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Expandable Frosted "More" Menu right above the main control grid
            AnimatedVisibility(
                visible = showOverlayButtons && showMoreDrawer && !callState.isDialpadOpen,
                enter = fadeIn(tween(160)) + slideInVertically(tween(180)) { it / 4 },
                exit = fadeOut(tween(130)) + slideOutVertically(tween(150)) { it / 4 }
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color(0xDC141A20),
                    border = BorderStroke(1.dp, InCallGlassBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = if (isCompactHeight) 8.dp else 16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = if (isVeryCompactHeight) 8.dp else 14.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        MoreSheetQuickAction(
                            icon = Icons.Outlined.Translate,
                            label = "Translator",
                            onClick = {
                                registerControlInteraction()
                                showMoreDrawer = false
                                onOpenTranslator()
                            }
                        )
                        MoreSheetQuickAction(
                            icon = if (callState.isLocalVideoEnabled) Icons.Outlined.VideocamOff else Icons.Outlined.Videocam,
                            label = if (callState.isLocalVideoEnabled) "Camera off" else "Video call",
                            enabled = isConnected || callState.isLocalCall,
                            onClick = {
                                showMoreDrawer = false
                                toggleVideoWithPermission()
                            }
                        )
                        MoreSheetQuickAction(
                            icon = Icons.Filled.GraphicEq,
                            label = if (callState.isRecording) "Stop Rec" else "Record",
                            enabled = isConnected,
                            onClick = {
                                registerControlInteraction()
                                showMoreDrawer = false
                                onToggleRecording()
                            }
                        )
                        MoreSheetQuickAction(
                            icon = Icons.Filled.Person,
                            label = "Contacts",
                            onClick = {
                                registerControlInteraction()
                                showMoreDrawer = false
                                onOpenContactsDuringCall()
                            }
                        )
                        MoreSheetQuickAction(
                            icon = Icons.Filled.ContentCopy,
                            label = "Copy",
                            onClick = {
                                registerControlInteraction()
                                showMoreDrawer = false
                                onCopyNumber(callState.phoneNumber)
                            }
                        )
                    }
                }
            }

            // Bottom Action Dock & Persistent End Bar (auto-hides after 4s in video calls, tap anywhere to show)
            val hasBluetooth = (callState.supportedAudioRoutes and CallAudioState.ROUTE_BLUETOOTH) != 0
            val hasWiredHeadset = ((callState.supportedAudioRoutes and CallAudioState.ROUTE_WIRED_HEADSET) != 0) ||
                callState.isWiredHeadset
            val audioRouteHighlighted = callState.isSpeakerOn || callState.isBluetooth || callState.isWiredHeadset
            val audioRouteIcon = when {
                callState.isBluetooth -> Icons.Filled.BluetoothAudio
                callState.isWiredHeadset -> Icons.Filled.Headset
                else -> Icons.AutoMirrored.Filled.VolumeUp
            }
            val audioRouteLabel = when {
                callState.isBluetooth -> "Bluetooth"
                callState.isWiredHeadset -> "Headset"
                callState.isSpeakerOn -> "Speaker"
                else -> "Speaker"
            }

            AnimatedVisibility(
                visible = showOverlayButtons,
                enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 4 },
                exit = fadeOut(tween(220)) + slideOutVertically(tween(200)) { it / 4 }
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Switch cleanly between Glass 3x2 Controls, Video Quick Dock, and Glass 3x4 DTMF Dialpad
                    AnimatedContent(
                        targetState = callState.isDialpadOpen,
                        transitionSpec = {
                            (slideInVertically(tween(220)) { it / 6 } + fadeIn(tween(200))) togetherWith
                                (slideOutVertically(tween(180)) { it / 6 } + fadeOut(tween(150)))
                        },
                        label = "incall_dialpad_transition"
                    ) { dialpadOpen ->
                        if (dialpadOpen) {
                            InCallDtmfPad(
                                enteredDigits = callState.dtmfDigits,
                                keySize = dtmfKeySize,
                                rowSpacing = if (isVeryCompactHeight) 6.dp else if (isCompactHeight) 9.dp else 12.dp,
                                onDigit = {
                                    registerControlInteraction()
                                    onAppendDtmf(it)
                                }
                            )
                        } else if (isLocalVideoStage) {
                            Surface(
                                shape = RoundedCornerShape(26.dp),
                                color = Color(0xBD0D1419),
                                border = BorderStroke(1.dp, InCallGlassBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("incall_video_controls_dock")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    VideoDockCircleAction(
                                        icon = if (callState.isLocalVideoEnabled) Icons.Outlined.Videocam else Icons.Outlined.VideocamOff,
                                        label = if (callState.isLocalVideoEnabled) "Cam On" else "Cam Off",
                                        isActive = callState.isLocalVideoEnabled,
                                        tag = "incall_video_toggle_button",
                                        onClick = toggleVideoWithPermission
                                    )
                                    VideoDockCircleAction(
                                        icon = Icons.Filled.Cameraswitch,
                                        label = "Flip",
                                        isActive = false,
                                        enabled = callState.isLocalVideoEnabled,
                                        tag = "incall_switch_camera_button",
                                        onClick = {
                                            registerControlInteraction()
                                            onSwitchCamera()
                                        }
                                    )
                                    VideoDockCircleAction(
                                        icon = Icons.Filled.MicOff,
                                        label = if (callState.isMuted) "Muted" else "Mute",
                                        isActive = callState.isMuted,
                                        tag = "incall_mute_button",
                                        onClick = {
                                            registerControlInteraction()
                                            onToggleMute()
                                        }
                                    )
                                    VideoDockCircleAction(
                                        icon = Icons.Outlined.Translate,
                                        label = "Translate",
                                        isActive = callState.isTranslatorActive,
                                        tag = "incall_video_translator_button",
                                        onClick = {
                                            registerControlInteraction()
                                            onOpenTranslator()
                                        }
                                    )
                                    VideoDockCircleAction(
                                        icon = if (showMoreDrawer) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                                        label = "More",
                                        isActive = showMoreDrawer,
                                        tag = "incall_more_button",
                                        onClick = {
                                            registerControlInteraction()
                                            showMoreDrawer = !showMoreDrawer
                                        }
                                    )
                                }
                            }
                        } else {
                            val gridAlpha = if (isConnected || callState.isLocalCall) 1f else 0.48f
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .alpha(gridAlpha),
                                verticalArrangement = Arrangement.spacedBy(
                                    if (isVeryCompactHeight) 6.dp else if (isCompactHeight) 10.dp else 18.dp
                                )
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    InCallGlassCircleAction(
                                        icon = Icons.Filled.GraphicEq,
                                        label = if (callState.isRecording) {
                                            "Rec ${formatCallTimer(callState.recordingSeconds)}"
                                        } else {
                                            "Record"
                                        },
                                        isActive = callState.isRecording,
                                        activeCircleColor = CallEndRed,
                                        activeIconColor = Color.White,
                                        enabled = isConnected,
                                        circleSize = actionSize,
                                        iconSize = actionIconSize,
                                        containerWidth = columnWidth,
                                        tag = "incall_record_button",
                                        onClick = onToggleRecording
                                    )
                                    InCallGlassCircleAction(
                                        icon = Icons.Filled.MicOff,
                                        label = if (callState.isMuted) "Muted" else "Mute",
                                        isActive = callState.isMuted,
                                        enabled = true,
                                        circleSize = actionSize,
                                        iconSize = actionIconSize,
                                        containerWidth = columnWidth,
                                        tag = "incall_mute_button",
                                        onClick = onToggleMute
                                    )
                                    if (callState.isLocalCall) {
                                        InCallGlassCircleAction(
                                            icon = if (callState.isLocalVideoEnabled) Icons.Outlined.VideocamOff else Icons.Outlined.Videocam,
                                            label = "Video",
                                            isActive = callState.isVideoCall,
                                            enabled = true,
                                            circleSize = actionSize,
                                            iconSize = actionIconSize,
                                            containerWidth = columnWidth,
                                            tag = "incall_video_toggle_button",
                                            onClick = toggleVideoWithPermission
                                        )
                                    } else {
                                        InCallGlassCircleAction(
                                            icon = if (callState.hasSecondCall) Icons.Filled.SwapCalls else Icons.Filled.Pause,
                                            label = when {
                                                callState.hasSecondCall -> "Swap"
                                                callState.isOnHold -> "Resume"
                                                else -> "Hold"
                                            },
                                            isActive = callState.isOnHold,
                                            enabled = isConnected && (callState.canHold || callState.hasSecondCall),
                                            circleSize = actionSize,
                                            iconSize = actionIconSize,
                                            containerWidth = columnWidth,
                                            tag = "incall_hold_button",
                                            onClick = onToggleHold
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    PureVoiceGlassAction(
                                        isActive = settings.aiNoiseReduction,
                                        circleSize = actionSize,
                                        containerWidth = columnWidth,
                                        onClick = togglePureVoice,
                                        tag = "incall_pure_voice_button"
                                    )
                                    InCallGlassCircleAction(
                                        icon = if (callState.canMergeCalls) Icons.Filled.CallMerge else Icons.Filled.Add,
                                        label = if (callState.canMergeCalls) "Merge" else "Add Call",
                                        isActive = false,
                                        enabled = isConnected && !callState.isLocalCall,
                                        circleSize = actionSize,
                                        iconSize = actionIconSize,
                                        containerWidth = columnWidth,
                                        tag = "incall_add_call_button",
                                        onClick = {
                                            if (callState.canMergeCalls) {
                                                onMergeCalls()
                                            } else {
                                                onOpenContactsDuringCall()
                                            }
                                        }
                                    )
                                    InCallGlassCircleAction(
                                        icon = if (showMoreDrawer) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                                        label = "More",
                                        isActive = showMoreDrawer,
                                        enabled = true,
                                        circleSize = actionSize,
                                        iconSize = actionIconSize,
                                        containerWidth = columnWidth,
                                        tag = "incall_more_button",
                                        onClick = { showMoreDrawer = !showMoreDrawer }
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(if (isVeryCompactHeight) 8.dp else if (isCompactHeight) 14.dp else 24.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = if (isVeryCompactHeight) 8.dp else if (isCompactHeight) 14.dp else 26.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    modifier = Modifier
                                        .size(actionSize)
                                        .clip(CircleShape)
                                        .background(if (audioRouteHighlighted) Color.White else InCallGlassSurface)
                                        .border(1.dp, InCallGlassBorder, CircleShape)
                                        .clickable {
                                            registerControlInteraction()
                                            if (hasBluetooth || hasWiredHeadset) {
                                                showAudioRouteMenu = true
                                            } else {
                                                onToggleSpeaker()
                                            }
                                        }
                                        .testTag("incall_speaker_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = audioRouteIcon,
                                        contentDescription = audioRouteLabel,
                                        tint = if (audioRouteHighlighted) InCallPlumTop else Color.White,
                                        modifier = Modifier.size(actionIconSize)
                                    )
                                }
                                Spacer(modifier = Modifier.height(if (isVeryCompactHeight) 3.dp else 6.dp))
                                Text(
                                    text = audioRouteLabel,
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = if (isVeryCompactHeight) 11.sp else 12.sp
                                )
                            }
                            DropdownMenu(
                                expanded = showAudioRouteMenu,
                                onDismissRequest = {
                                    showAudioRouteMenu = false
                                    registerControlInteraction()
                                }
                            ) {
                                if (hasBluetooth) {
                                    DropdownMenuItem(
                                        text = { Text("Bluetooth Audio") },
                                        leadingIcon = { Icon(Icons.Filled.BluetoothAudio, contentDescription = null) },
                                        trailingIcon = if (callState.isBluetooth) {
                                            { Icon(Icons.Filled.Check, contentDescription = null) }
                                        } else null,
                                        onClick = {
                                            showAudioRouteMenu = false
                                            registerControlInteraction()
                                            onSelectAudioRoute(CallAudioState.ROUTE_BLUETOOTH)
                                        }
                                    )
                                }
                                if (hasWiredHeadset) {
                                    DropdownMenuItem(
                                        text = { Text("Wired Headset") },
                                        leadingIcon = { Icon(Icons.Filled.Headset, contentDescription = null) },
                                        trailingIcon = if (callState.isWiredHeadset) {
                                            { Icon(Icons.Filled.Check, contentDescription = null) }
                                        } else null,
                                        onClick = {
                                            showAudioRouteMenu = false
                                            registerControlInteraction()
                                            onSelectAudioRoute(CallAudioState.ROUTE_WIRED_HEADSET)
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Speaker") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null) },
                                    trailingIcon = if (callState.isSpeakerOn) {
                                        { Icon(Icons.Filled.Check, contentDescription = null) }
                                    } else null,
                                    onClick = {
                                        showAudioRouteMenu = false
                                        registerControlInteraction()
                                        onSelectAudioRoute(CallAudioState.ROUTE_SPEAKER)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Phone Earpiece") },
                                    leadingIcon = { Icon(Icons.Filled.PhoneAndroid, contentDescription = null) },
                                    trailingIcon = if (!callState.isSpeakerOn && !callState.isBluetooth && !callState.isWiredHeadset) {
                                        { Icon(Icons.Filled.Check, contentDescription = null) }
                                    } else null,
                                    onClick = {
                                        showAudioRouteMenu = false
                                        registerControlInteraction()
                                        onSelectAudioRoute(CallAudioState.ROUTE_EARPIECE)
                                    }
                                )
                            }
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(endButtonSize)
                                    .clip(CircleShape)
                                    .background(CallEndRed)
                                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                                    .clickable {
                                        registerControlInteraction()
                                        onEndCall()
                                    }
                                    .testTag("incall_end_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CallEnd,
                                    contentDescription = "End Call",
                                    tint = Color.White,
                                    modifier = Modifier.size(if (isVeryCompactHeight) 24.dp else 32.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(if (isVeryCompactHeight) 3.dp else 6.dp))
                            Text(
                                text = "End",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = if (isVeryCompactHeight) 11.sp else 12.sp
                            )
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(actionSize)
                                    .clip(CircleShape)
                                    .background(if (callState.isDialpadOpen) Color.White else InCallGlassSurface)
                                    .border(1.dp, InCallGlassBorder, CircleShape)
                                    .clickable {
                                        registerControlInteraction()
                                        showMoreDrawer = false
                                        onToggleDialpad()
                                    }
                                    .testTag("incall_dialpad_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                DialpadNineDotsIcon(
                                    tint = if (callState.isDialpadOpen) InCallPlumTop else Color.White,
                                    modifier = Modifier.size(if (isVeryCompactHeight) 20.dp else 26.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(if (isVeryCompactHeight) 3.dp else 6.dp))
                            Text(
                                text = "Keypad",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = if (isVeryCompactHeight) 11.sp else 12.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WaitingActionChip(
    label: String,
    color: Color,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = color,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun InCallGlassCircleAction(
    icon: ImageVector,
    label: String,
    isActive: Boolean,
    activeCircleColor: Color = Color.White,
    activeIconColor: Color = InCallPlumTop,
    enabled: Boolean,
    circleSize: androidx.compose.ui.unit.Dp = 72.dp,
    iconSize: androidx.compose.ui.unit.Dp = 28.dp,
    containerWidth: androidx.compose.ui.unit.Dp = 102.dp,
    tag: String,
    onClick: () -> Unit
) {
    val compact = circleSize < 60.dp
    Column(
        modifier = Modifier
            .width(containerWidth)
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = if (compact) 2.dp else 4.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(circleSize)
                .clip(CircleShape)
                .background(if (isActive) activeCircleColor else InCallGlassSurface)
                .border(1.dp, InCallGlassBorder, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (isActive) activeIconColor else Color.White,
                modifier = Modifier.size(iconSize)
            )
        }
        Spacer(modifier = Modifier.height(if (compact) 4.dp else 8.dp))
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.88f),
            style = TextStyle(
                fontSize = if (compact) 11.sp else 13.sp,
                fontFeatureSettings = "tnum"
            ),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PureVoiceGlassAction(
    isActive: Boolean,
    circleSize: androidx.compose.ui.unit.Dp = 72.dp,
    containerWidth: androidx.compose.ui.unit.Dp = 102.dp,
    onClick: () -> Unit,
    tag: String
) {
    val compact = circleSize < 60.dp
    Column(
        modifier = Modifier
            .width(containerWidth)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = if (compact) 2.dp else 4.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(circleSize)
                .clip(CircleShape)
                .background(if (isActive) Color.White else InCallGlassSurface)
                .border(1.dp, InCallGlassBorder, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Box(modifier = Modifier.size(if (compact) 24.dp else 30.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.PhoneInTalk,
                    contentDescription = "Pure Voice",
                    tint = if (isActive) InCallPlumTop else Color.White,
                    modifier = Modifier.size(if (compact) 20.dp else 25.dp)
                )
                Icon(
                    imageVector = Icons.Filled.GraphicEq,
                    contentDescription = null,
                    tint = if (isActive) DialerGreen else Color.White,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 3.dp, y = (-2).dp)
                        .size(if (compact) 10.dp else 12.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(if (compact) 4.dp else 8.dp))
        Text(
            text = "Pure Voice",
            color = Color.White.copy(alpha = 0.88f),
            fontSize = if (compact) 11.sp else 13.sp,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

@Composable
private fun MoreSheetQuickAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .alpha(if (enabled) 1f else 0.45f),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 11.sp
        )
    }
}

@Composable
private fun VideoDockCircleAction(
    icon: ImageVector,
    label: String,
    isActive: Boolean,
    enabled: Boolean = true,
    tag: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f)
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(if (isActive) Color.White else Color.White.copy(alpha = 0.14f))
                .border(0.8.dp, InCallGlassBorder, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (isActive) InCallPlumTop else Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.88f),
            fontSize = 10.sp,
            maxLines = 1
        )
    }
}

private data class InCallDialKey(
    val digit: String,
    val letters: String,
    val isVoicemail: Boolean = false
)

private val inCallDialRows = listOf(
    listOf(
        InCallDialKey("1", "", isVoicemail = true),
        InCallDialKey("2", "ABC"),
        InCallDialKey("3", "DEF")
    ),
    listOf(
        InCallDialKey("4", "GHI"),
        InCallDialKey("5", "JKL"),
        InCallDialKey("6", "MNO")
    ),
    listOf(
        InCallDialKey("7", "PQRS"),
        InCallDialKey("8", "TUV"),
        InCallDialKey("9", "WXYZ")
    ),
    listOf(
        InCallDialKey("*", ""),
        InCallDialKey("0", "+"),
        InCallDialKey("#", "")
    )
)

@Composable
private fun InCallDtmfPad(
    enteredDigits: String,
    keySize: androidx.compose.ui.unit.Dp = 72.dp,
    rowSpacing: androidx.compose.ui.unit.Dp = 12.dp,
    onDigit: (String) -> Unit
) {
    val compact = keySize < 60.dp
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(rowSpacing)
    ) {
        if (enteredDigits.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color.Black.copy(alpha = 0.25f),
                border = BorderStroke(0.8.dp, InCallGlassBorder),
                modifier = Modifier.padding(bottom = if (compact) 2.dp else 4.dp)
            ) {
                Text(
                    text = enteredDigits,
                    color = Color.White,
                    style = TextStyle(
                        fontSize = if (compact) 18.sp else 22.sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum"
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
        }
        inCallDialRows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                row.forEach { key ->
                    Box(
                        modifier = Modifier
                            .size(keySize)
                            .clip(CircleShape)
                            .background(InCallGlassSurface)
                            .border(1.dp, InCallGlassBorder, CircleShape)
                            .clickable { onDigit(key.digit) }
                            .testTag("incall_dtmf_key_${key.digit}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = key.digit,
                                color = Color.White,
                                fontSize = if (compact) 20.sp else if (key.digit == "*" || key.digit == "#") 26.sp else 27.sp,
                                fontWeight = FontWeight.Normal,
                                lineHeight = if (compact) 22.sp else 28.sp
                            )
                            if (key.isVoicemail) {
                                Icon(
                                    imageVector = Icons.Outlined.Voicemail,
                                    contentDescription = "Voicemail",
                                    tint = Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.size(if (compact) 10.dp else 13.dp)
                                )
                            } else if (key.letters.isNotEmpty()) {
                                Text(
                                    text = key.letters,
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = if (compact) 8.sp else 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    letterSpacing = 0.6.sp,
                                    lineHeight = if (compact) 9.sp else 11.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RealTimeCallTranslatorContent(
    title: String,
    subtitle: String,
    showEndCallButton: Boolean,
    settings: DialerSettingsState,
    translatorState: TranslatorUiState,
    onBack: () -> Unit,
    onEndCall: () -> Unit,
    onStopTranslating: () -> Unit,
    onSwapLanguages: () -> Unit,
    onSelectOtherLanguage: (String) -> Unit,
    onSelectMyLanguage: (String) -> Unit,
    onToggleSpeakAloud: () -> Unit,
    onSelectSpeakerMode: (TranslatorSpeaker) -> Unit,
    onTranslateUtterance: (String, TranslatorSpeaker) -> Unit,
    onStartVoiceCapture: (TranslatorSpeaker) -> Unit,
    onStopVoiceCapture: () -> Unit,
    onUpdateSyncIdentity: (String, String) -> Unit = { _, _ -> },
    isLocalCall: Boolean = false
) {
    val context = LocalContext.current
    var inputDraft by remember { mutableStateOf("") }
    var hasRequestedMicAuto by remember { mutableStateOf(false) }
    var showSyncPairDialog by remember { mutableStateOf(false) }
    val selectedSpeaker = translatorState.activeSpeaker
    val listState = rememberLazyListState()

    val speechPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onStartVoiceCapture(translatorState.activeSpeaker)
        }
    }

    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            if (!translatorState.isListeningMic) {
                onStartVoiceCapture(translatorState.activeSpeaker)
            }
        } else if (!hasRequestedMicAuto) {
            hasRequestedMicAuto = true
            speechPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onStopVoiceCapture()
        }
    }

    LaunchedEffect(
        translatorState.messages.size,
        translatorState.streamingText,
        translatorState.partialSpeechText,
        translatorState.livePartialTranslation
    ) {
        if (translatorState.messages.isNotEmpty()) {
            listState.animateScrollToItem(translatorState.messages.lastIndex)
        }
    }

    val submitDraft: () -> Unit = {
        if (inputDraft.isNotBlank()) {
            val txt = inputDraft
            inputDraft = ""
            onTranslateUtterance(txt, selectedSpeaker)
        }
    }

    val livePulseAlpha = if (translatorState.isListeningMic) {
        val livePulseTransition = rememberInfiniteTransition(label = "live_mic_pulse")
        val animatedPulse by livePulseTransition.animateFloat(
            initialValue = 1f,
            targetValue = 0.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(650),
                repeatMode = RepeatMode.Reverse
            ),
            label = "live_mic_alpha"
        )
        animatedPulse
    } else {
        1f
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("translator_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (translatorState.syncStatusLabel.isNotBlank()) {
                val isSynced = translatorState.syncStatusLabel.startsWith("Synced")
                Surface(
                    color = if (isSynced) DialerGreen.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        1.dp,
                        if (isSynced) DialerGreen.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.28f)
                    ),
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .minimumInteractiveComponentSize()
                        .clickable(enabled = !isLocalCall) { showSyncPairDialog = true }
                        .testTag("translator_sync_status_pill")
                ) {
                    Text(
                        text = if (isSynced) "LIVE SYNC" else "PAIR SYNC",
                        color = if (isSynced) DialerGreen else Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                }
            }
            if (showEndCallButton) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(CallEndRed)
                        .clickable(onClick = onEndCall)
                        .testTag("translator_end_call_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.CallEnd,
                        contentDescription = "End Call",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        if (showSyncPairDialog) {
            var myNumberInput by remember { mutableStateOf(settings.myPhoneNumber) }
            var pairCodeInput by remember { mutableStateOf(settings.translationPairCode) }
            AlertDialog(
                onDismissRequest = { showSyncPairDialog = false },
                title = { Text("Pair Live Translation") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Both phones sync encrypted translations automatically when SIM numbers are detected. If your carrier hides your number, enter your number or a shared 4-digit call code.",
                            fontSize = 13.sp
                        )
                        OutlinedTextField(
                            value = myNumberInput,
                            onValueChange = { myNumberInput = it },
                            label = { Text("My phone number (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = pairCodeInput,
                            onValueChange = { pairCodeInput = it },
                            label = { Text("Shared call code (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        onUpdateSyncIdentity(myNumberInput, pairCodeInput)
                        showSyncPairDialog = false
                    }) {
                        Text("Save & Sync")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showSyncPairDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            items(translatorState.messages, key = { it.id }) { msg ->
                if (msg.isSystemInfo) {
                    Text(
                        text = msg.translatedText,
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                } else {
                    val isMe = msg.speaker == TranslatorSpeaker.ME
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (isMe) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.22f)
                            )
                            .padding(12.dp)
                    ) {
                        Text(
                            text = when {
                                msg.isFromRemotePeer -> "Live from caller → ${settings.translatorMyLanguage}"
                                isMe -> "Me (${settings.translatorMyLanguage} → ${settings.translatorOtherLanguage})"
                                else -> "Other Person (${settings.translatorOtherLanguage} → ${settings.translatorMyLanguage})"
                            },
                            color = if (msg.isFromRemotePeer) DialerGreen else Color.White.copy(alpha = 0.65f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = msg.translatedText,
                            color = Color.White,
                            fontSize = 15.sp,
                            lineHeight = 21.sp
                        )
                        if (msg.originalText.isNotBlank()) {
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = msg.originalText,
                                color = Color.White.copy(alpha = 0.6f),
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            if (translatorState.isListeningMic || translatorState.livePartialTranslation.isNotBlank()) {
                item {
                    Surface(
                        color = DialerGreen.copy(alpha = 0.24f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, DialerGreen.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("translator_live_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(DialerGreen.copy(alpha = livePulseAlpha))
                                )
                                val modeHeader = when (selectedSpeaker) {
                                    TranslatorSpeaker.AUTO -> {
                                        translatorState.detectedSpeakerLabel?.let { "LIVE AUTO · $it" }
                                            ?: "LIVE AUTO-DETECT (${settings.translatorOtherLanguage} ↔ ${settings.translatorMyLanguage})"
                                    }
                                    TranslatorSpeaker.OTHER_PERSON -> "LIVE · Other Person (${settings.translatorOtherLanguage})"
                                    TranslatorSpeaker.ME -> "LIVE · Me (${settings.translatorMyLanguage})"
                                }
                                Text(
                                    text = "$modeHeader · ${translatorState.engineMode}",
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (translatorState.partialSpeechText.isNotBlank()) {
                                Text(
                                    text = translatorState.partialSpeechText,
                                    color = Color.White.copy(alpha = 0.82f),
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp
                                )
                            } else if (translatorState.livePartialTranslation.isBlank()) {
                                Text(
                                    text = "Listening continuously — speak naturally...",
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 13.sp
                                )
                            }

                            if (translatorState.livePartialTranslation.isNotBlank()) {
                                Text(
                                    text = translatorState.livePartialTranslation,
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium,
                                    lineHeight = 22.sp
                                )
                            }
                        }
                    }
                }
            }

            if (translatorState.isTranslating) {
                item {
                    Surface(
                        color = Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = translatorState.streamingText.ifBlank { "Translating live..." },
                            color = Color.White,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            translatorState.errorMessage?.let { err ->
                item {
                    Surface(
                        color = CallEndRed.copy(alpha = 0.28f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CallEndRed.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = err,
                            color = Color.White,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    SpeakerToggleChip(
                        label = "Auto-Detect",
                        selected = selectedSpeaker == TranslatorSpeaker.AUTO,
                        onClick = { onSelectSpeakerMode(TranslatorSpeaker.AUTO) }
                    )
                }
                item {
                    SpeakerToggleChip(
                        label = "Other Person",
                        selected = selectedSpeaker == TranslatorSpeaker.OTHER_PERSON,
                        onClick = { onSelectSpeakerMode(TranslatorSpeaker.OTHER_PERSON) }
                    )
                }
                item {
                    SpeakerToggleChip(
                        label = "Me",
                        selected = selectedSpeaker == TranslatorSpeaker.ME,
                        onClick = { onSelectSpeakerMode(TranslatorSpeaker.ME) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (translatorState.isListeningMic) CallEndRed else InCallGlassSurface)
                        .clickable {
                            if (translatorState.isListeningMic) {
                                onStopVoiceCapture()
                            } else {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    onStartVoiceCapture(selectedSpeaker)
                                } else {
                                    speechPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                        }
                        .testTag("translator_mic_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (translatorState.isListeningMic) Icons.Filled.MicOff else Icons.Filled.Mic,
                        contentDescription = if (translatorState.isListeningMic) "Pause live listening" else "Start live listening",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }

                OutlinedTextField(
                    value = inputDraft,
                    onValueChange = { inputDraft = it },
                    placeholder = {
                        Text(
                            text = "Auto-listening active · or type phrase...",
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 13.sp
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submitDraft() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color.White.copy(alpha = 0.45f),
                        unfocusedBorderColor = Color.White.copy(alpha = 0.24f),
                        cursorColor = Color.White
                    ),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("translator_text_input")
                )

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(DialerGreen)
                        .clickable { submitDraft() }
                        .testTag("translator_send_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Translate",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = InCallGlassDark,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LanguageSelectorColumn(
                        title = "Other Person",
                        selectedLanguage = settings.translatorOtherLanguage,
                        onSelectLanguage = onSelectOtherLanguage,
                        tag = "translator_other_lang_dropdown",
                        modifier = Modifier.weight(1f)
                    )

                    IconButton(
                        onClick = onSwapLanguages,
                        modifier = Modifier.testTag("translator_swap_languages")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SwapHoriz,
                            contentDescription = "Swap languages",
                            tint = Color.White.copy(alpha = 0.85f)
                        )
                    }

                    LanguageSelectorColumn(
                        title = "Me",
                        selectedLanguage = settings.translatorMyLanguage,
                        onSelectLanguage = onSelectMyLanguage,
                        tag = "translator_my_lang_dropdown",
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = Color.White.copy(alpha = 0.14f),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .clickable(onClick = onStopTranslating)
                            .testTag("stop_translating_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.stop_translating),
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = if (settings.translatorSpeakAloud) {
                            Color.White.copy(alpha = 0.24f)
                        } else {
                            Color.White.copy(alpha = 0.10f)
                        },
                        modifier = Modifier
                            .width(80.dp)
                            .height(48.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .clickable(onClick = onToggleSpeakAloud)
                            .testTag("translator_speak_aloud_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "Speak translations aloud",
                                tint = if (settings.translatorSpeakAloud) Color.White else Color.White.copy(alpha = 0.45f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeakerToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) Color.White.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.1f),
        border = if (selected) BorderStroke(1.dp, Color.White.copy(alpha = 0.55f)) else null,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun LanguageSelectorColumn(
    title: String,
    selectedLanguage: String,
    onSelectLanguage: (String) -> Unit,
    tag: String,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable { expanded = true }
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .testTag(tag)
        ) {
            Text(
                text = title,
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 12.sp
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = selectedLanguage,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = "Select $title language",
                    tint = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            CallVoiceHelper.SUPPORTED_LANGUAGES.forEach { lang ->
                DropdownMenuItem(
                    text = { Text(lang) },
                    onClick = {
                        expanded = false
                        onSelectLanguage(lang)
                    }
                )
            }
        }
    }
}

private fun formatCallTimer(seconds: Int): String {
    val mins = seconds / 60
    val secs = seconds % 60
    return "%02d:%02d".format(mins, secs)
}
