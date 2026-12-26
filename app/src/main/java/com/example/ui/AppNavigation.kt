package com.example.ui

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.data.preferences.CallerIdDisplayMode
import com.example.localcall.LocalPeerIdentity
import com.example.telecom.LockscreenDialerHelper
import com.example.telecom.TelecomCallBridge
import com.example.ui.components.IncomingCallOverlay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import com.example.ui.screens.AboutScreen
import com.example.ui.screens.AccessibilityScreen
import com.example.ui.screens.AdvancedSettingsScreen
import com.example.ui.screens.AiFeaturesScreen
import com.example.ui.screens.BlockedScreen
import com.example.ui.screens.CallerIdDisplayScreen
import com.example.ui.screens.CarrierFeaturesScreen
import com.example.ui.screens.ContactInfoScreen
import com.example.ui.screens.DialerCustomizeScreen
import com.example.ui.screens.EditContactScreen
import com.example.ui.screens.InCallScreen
import com.example.ui.screens.MainDialerScreen
import com.example.ui.screens.RecordedCallsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SimNetworkSettingsScreen
import com.example.ui.screens.SoundsVibrationScreen
import com.example.ui.screens.SpeedDialSettingsScreen
import com.example.ui.screens.StandaloneTranslatorScreen
import com.example.ui.screens.UnknownIdentificationScreen
import com.example.ui.theme.DialerGreen
import com.example.ui.theme.DialerGreenDark
import androidx.compose.runtime.withFrameNanos

object DialerRoutes {
    const val MAIN = "main"
    const val CONTACT_INFO = "contact_info"
    const val EDIT_CONTACT = "edit_contact"
    const val SETTINGS = "settings"
    const val DIALER_CUSTOMIZE = "dialer_customize"
    const val BLOCKED = "blocked"
    const val UNKNOWN_ID = "unknown_id"
    const val SIM_NETWORK = "sim_network"
    const val SOUNDS = "sounds"
    const val CALLER_ID = "caller_id"
    const val ADVANCED = "advanced"
    const val CARRIER = "carrier"
    const val SPEED_DIAL = "speed_dial"
    const val ACCESSIBILITY = "accessibility"
    const val AI_FEATURES = "ai_features"
    const val RECORDED_CALLS = "recorded_calls"
    const val ABOUT = "about"
}

@Composable
fun DialerAppRoot(
    viewModel: DialerViewModel
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val activeCall by viewModel.activeCall.collectAsStateWithLifecycle()
    val incomingCall by viewModel.incomingCall.collectAsStateWithLifecycle()
    val isStandaloneTranslatorOpen by viewModel.isStandaloneTranslatorOpen.collectAsStateWithLifecycle()
    val localCallSetupPrompt by viewModel.localCallSetupPrompt.collectAsStateWithLifecycle()
    val registeredSimNumbers by viewModel.registeredSimNumbers.collectAsStateWithLifecycle()

    val localCallPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val pendingPrompt = viewModel.localCallSetupPrompt.value
        if (pendingPrompt != null) {
            viewModel.dismissLocalCallSetupPrompt()
            viewModel.startLocalCall(pendingPrompt.contactName, pendingPrompt.phoneNumber)
        }
    }

    val btEnableLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        val pendingPrompt = viewModel.localCallSetupPrompt.value
        if (pendingPrompt != null) {
            viewModel.dismissLocalCallSetupPrompt()
            viewModel.startLocalCall(pendingPrompt.contactName, pendingPrompt.phoneNumber)
        }
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { (context as? Activity)?.reportFullyDrawn() }
        viewModel.onFirstFrameRendered()
    }

    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (resumeTick > 0) {
                    viewModel.refreshSystemRoles()
                }
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var pendingBatteryOptOnboarding by rememberSaveable { mutableStateOf(false) }

    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        resumeTick++
        viewModel.refreshSystemRoles()
        viewModel.syncDeviceData()
        if (pendingBatteryOptOnboarding) {
            pendingBatteryOptOnboarding = false
            if (!LockscreenDialerHelper.isIgnoringBatteryOptimizations(context)) {
                LockscreenDialerHelper.openBatteryOptimizationSettings(context)
            }
        }
    }

    val initialPermissionsPrompted by viewModel.initialPermissionsPrompted.collectAsStateWithLifecycle()
    val firstInstallPermissions = remember {
        buildList {
            add(Manifest.permission.READ_PHONE_STATE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                add(Manifest.permission.READ_PHONE_NUMBERS)
            }
            add(Manifest.permission.CALL_PHONE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                add(Manifest.permission.ANSWER_PHONE_CALLS)
            }
            add(Manifest.permission.READ_CALL_LOG)
            add(Manifest.permission.WRITE_CALL_LOG)
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.WRITE_CONTACTS)
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    var currentPermIndex by rememberSaveable { mutableIntStateOf(-1) }
    val permissionQueue = remember { Channel<String>(Channel.BUFFERED) }
    val singlePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        resumeTick++
        if (granted) {
            viewModel.refreshSystemRoles()
            val prevPerm = firstInstallPermissions.getOrNull(currentPermIndex)
            if (prevPerm == Manifest.permission.READ_PHONE_STATE ||
                prevPerm == Manifest.permission.READ_PHONE_NUMBERS
            ) {
                viewModel.autoRegisterSimNumbers()
            }
            if (prevPerm == Manifest.permission.READ_CONTACTS || prevPerm == Manifest.permission.READ_CALL_LOG) {
                viewModel.syncDeviceData()
            }
        }
        var nextIdx = -1
        for (i in (currentPermIndex + 1) until firstInstallPermissions.size) {
            if (ContextCompat.checkSelfPermission(context, firstInstallPermissions[i]) != PackageManager.PERMISSION_GRANTED) {
                nextIdx = i
                break
            }
        }
        if (nextIdx != -1) {
            currentPermIndex = nextIdx
            permissionQueue.trySend(firstInstallPermissions[nextIdx])
        } else {
            viewModel.markInitialPermissionsPrompted()
            viewModel.syncDeviceData()
            val dialerIntent = TelecomCallBridge.buildDefaultDialerIntent(context)
            if (dialerIntent != null) {
                pendingBatteryOptOnboarding = true
                roleLauncher.launch(dialerIntent)
            } else if (!LockscreenDialerHelper.isIgnoringBatteryOptimizations(context)) {
                LockscreenDialerHelper.openBatteryOptimizationSettings(context)
            }
        }
    }

    LaunchedEffect(permissionQueue) {
        for (perm in permissionQueue) {
            singlePermLauncher.launch(perm)
        }
    }

    LaunchedEffect(initialPermissionsPrompted) {
        if (initialPermissionsPrompted == false && !viewModel.firstInstallPermissionFlowStarted) {
            viewModel.firstInstallPermissionFlowStarted = true
            delay(220L)
            var firstMissingIdx = -1
            for (i in firstInstallPermissions.indices) {
                if (ContextCompat.checkSelfPermission(context, firstInstallPermissions[i]) != PackageManager.PERMISSION_GRANTED) {
                    firstMissingIdx = i
                    break
                }
            }
            if (firstMissingIdx != -1) {
                currentPermIndex = firstMissingIdx
                permissionQueue.trySend(firstInstallPermissions[firstMissingIdx])
            } else {
                viewModel.markInitialPermissionsPrompted()
                viewModel.syncDeviceData()
                val dialerIntent = TelecomCallBridge.buildDefaultDialerIntent(context)
                if (dialerIntent != null) {
                    pendingBatteryOptOnboarding = true
                    roleLauncher.launch(dialerIntent)
                } else if (!LockscreenDialerHelper.isIgnoringBatteryOptimizations(context)) {
                    LockscreenDialerHelper.openBatteryOptimizationSettings(context)
                }
            }
        }
    }

    var isInCallMinimized by remember(activeCall?.phoneNumber) { mutableStateOf(false) }

    LaunchedEffect(activeCall?.isTranslatorScreenOpen) {
        if (activeCall?.isTranslatorScreenOpen == true) {
            isInCallMinimized = false
        }
    }

    val view = LocalView.current
    val isDarkOverlayVisible =
        (activeCall != null && !isInCallMinimized) ||
            (isStandaloneTranslatorOpen && activeCall == null) ||
            (incomingCall != null && settings.callerIdDisplayMode == CallerIdDisplayMode.FULLSCREEN)
    if (!view.isInEditMode) {
        DisposableEffect(view, isDarkOverlayVisible) {
            var ctx = view.context
            while (ctx is ContextWrapper && ctx !is Activity) {
                ctx = ctx.baseContext
            }
            (ctx as? Activity)?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !isDarkOverlayVisible
            }
            onDispose { }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = DialerRoutes.MAIN,
            enterTransition = {
                slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(140)) +
                    fadeIn(tween(110))
            },
            exitTransition = {
                slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(120)) +
                    fadeOut(tween(100))
            },
            popEnterTransition = {
                slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(140)) +
                    fadeIn(tween(110))
            },
            popExitTransition = {
                slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(120)) +
                    fadeOut(tween(100))
            }
        ) {
            composable(DialerRoutes.MAIN) {
                val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
                val recentsFilter by viewModel.recentsFilter.collectAsStateWithLifecycle()
                val isDialpadVisible by viewModel.isDialpadVisible.collectAsStateWithLifecycle()
                val dialedDigits by viewModel.dialedDigits.collectAsStateWithLifecycle()
                val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
                val isSearchActive by viewModel.isSearchActive.collectAsStateWithLifecycle()
                val isVoiceSearching by viewModel.isVoiceSearching.collectAsStateWithLifecycle()

                BackHandler(
                    enabled = activeCall == null &&
                        incomingCall == null &&
                        !isStandaloneTranslatorOpen &&
                        !isSearchActive &&
                        selectedTab != MainTab.SPEED_DIAL
                ) {
                    if (selectedTab == MainTab.CONTACTS) {
                        viewModel.selectTab(MainTab.RECENTS)
                    } else {
                        (context as? Activity)?.moveTaskToBack(true)
                    }
                }
                val recentsLogs by viewModel.recentsLogsUiState.collectAsStateWithLifecycle()
                val callLogs = if (selectedTab == MainTab.RECENTS) {
                    viewModel.callLogs.collectAsStateWithLifecycle().value
                } else {
                    emptyList()
                }
                val t9MatchedContacts by viewModel.t9MatchedContacts.collectAsStateWithLifecycle()
                val contacts = if (selectedTab == MainTab.SPEED_DIAL) {
                    viewModel.contacts.collectAsStateWithLifecycle().value
                } else {
                    emptyList()
                }
                val contactsUiState = if (selectedTab == MainTab.CONTACTS) {
                    viewModel.contactsTabUiState.collectAsStateWithLifecycle().value
                } else {
                    ContactsTabUiState()
                }
                val recordings = if (selectedTab == MainTab.SPEED_DIAL) {
                    viewModel.recordings.collectAsStateWithLifecycle().value
                } else {
                    emptyList()
                }
                val playingRecordingPath = if (selectedTab == MainTab.SPEED_DIAL) {
                    viewModel.playingRecordingPath.collectAsStateWithLifecycle().value
                } else {
                    null
                }
                val unknownAnalysisState = if (selectedTab == MainTab.RECENTS) {
                    viewModel.unknownAnalysisState.collectAsStateWithLifecycle().value
                } else {
                    UnknownIdAnalysisState.Idle
                }
                val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
                val postCallUnknownPopup by viewModel.postCallUnknownPopup.collectAsStateWithLifecycle()
                val isDefaultDialer by viewModel.isDefaultDialerState.collectAsStateWithLifecycle()
                val isCallScreeningActive by viewModel.isCallScreeningState.collectAsStateWithLifecycle()
                val activeSimCount by viewModel.activeSimCountState.collectAsStateWithLifecycle()
                val identifiedCallers by viewModel.identifiedCallers.collectAsStateWithLifecycle()

                val hasContactsPerm by viewModel.hasContactsPermState.collectAsStateWithLifecycle()
                val hasCallLogPerm by viewModel.hasCallLogPermState.collectAsStateWithLifecycle()

                MainDialerScreen(
                    selectedTab = selectedTab,
                    recentsFilter = recentsFilter,
                    isDialpadVisible = isDialpadVisible,
                    dialedDigits = dialedDigits,
                    searchQuery = searchQuery,
                    isSearchActive = isSearchActive,
                    isVoiceSearching = isVoiceSearching,
                    settings = settings,
                    callLogs = callLogs,
                    recentsLogs = recentsLogs,
                    t9MatchedContacts = t9MatchedContacts,
                    contacts = contacts,
                    contactsUiState = contactsUiState,
                    recordings = recordings,
                    playingRecordingPath = playingRecordingPath,
                    hasContactsPerm = hasContactsPerm,
                    hasCallLogPerm = hasCallLogPerm,
                    isDefaultDialer = isDefaultDialer,
                    isCallScreeningActive = isCallScreeningActive,
                    statusBanner = statusBanner,
                    postCallUnknownNumber = postCallUnknownPopup,
                    unknownAnalysisState = unknownAnalysisState,
                    identifiedCallers = identifiedCallers,
                    activeSimCount = activeSimCount,
                    registeredSimNumbers = registeredSimNumbers,
                    onSelectTab = viewModel::selectTab,
                    onSelectRecentsFilter = viewModel::setRecentsFilter,
                    onToggleDialpad = viewModel::toggleDialpad,
                    onShowDialpad = viewModel::showDialpad,
                    onToggleSearch = viewModel::setSearchActive,
                    onUpdateSearchQuery = viewModel::updateSearchQuery,
                    onStartVoiceSearch = viewModel::startVoiceSearch,
                    onOpenSettings = { navController.navigate(DialerRoutes.SETTINGS) },
                    onOpenAccessibilityNoise = { navController.navigate(DialerRoutes.ACCESSIBILITY) },
                    onOpenSpeedDialSettings = { navController.navigate(DialerRoutes.SPEED_DIAL) },
                    onOpenTranslator = viewModel::openCallTranslator,
                    onDigitClick = viewModel::appendDialDigit,
                    onDigitLongClick = { digit -> viewModel.dialSpeedDialDigit(digit) },
                    onVoicemailLongClick = viewModel::dialVoicemail,
                    onBackspaceClick = viewModel::backspaceDialDigit,
                    onBackspaceLongClick = viewModel::clearDialDigits,
                    onPlaceCall = { name, number, simSlot, isVideo ->
                        viewModel.startOutgoingCall(name, number, simSlot, isVideo)
                    },
                    onSendSms = viewModel::sendSms,
                    onWhatsAppCall = viewModel::openWhatsAppCall,
                    onOpenContactInfo = { contact ->
                        viewModel.openContactInfo(contact)
                        navController.navigate(DialerRoutes.CONTACT_INFO) {
                            launchSingleTop = true
                        }
                    },
                    onOpenCreateContact = { prefill ->
                        viewModel.prepareEditContact(null, prefill)
                        navController.navigate(DialerRoutes.EDIT_CONTACT)
                    },
                    onDeleteCallLog = viewModel::deleteCallLog,
                    onBlockNumber = viewModel::addBlockedNumber,
                    onSyncDevice = {
                        resumeTick++
                        viewModel.syncDeviceData()
                    },
                    onAnalyzeUnknownNumber = viewModel::analyzeUnknownNumber,
                    onResetUnknownAnalysis = viewModel::resetUnknownAnalysis,
                    onTogglePlayRecording = viewModel::togglePlayRecording,
                    onDeleteRecording = viewModel::deleteRecording,
                    onClearStatusBanner = viewModel::clearStatusBanner,
                    onDismissPostCallPopup = viewModel::dismissPostCallPopup
                )
            }

            composable(DialerRoutes.CONTACT_INFO) {
                val activeContactForInfo by viewModel.activeContactForInfo.collectAsStateWithLifecycle()
                val activeContactDetails by viewModel.activeContactDetails.collectAsStateWithLifecycle()
                val callLogs by viewModel.callLogs.collectAsStateWithLifecycle()
                val activeSimCount by viewModel.activeSimCountState.collectAsStateWithLifecycle()
                val infoContact = activeContactForInfo
                if (infoContact == null) {
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        navController.popBackStack()
                    }
                } else {
                    ContactInfoScreen(
                        contact = infoContact,
                        details = activeContactDetails,
                        callLogs = callLogs,
                        defaultSimSlot = settings.defaultSimSlot,
                        activeSimCount = activeSimCount,
                        whatsappEnhancement = settings.whatsappEnhancement,
                        onBack = { navController.popBackStack() },
                        onCall = { number, simSlot, isVideo ->
                            viewModel.startOutgoingCall(infoContact.name, number, simSlot, isVideo)
                        },
                        onMessage = viewModel::sendSms,
                        onEmail = { email ->
                            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { context.startActivity(intent) }.onFailure {
                                viewModel.showStatusMessage("Email app unavailable")
                            }
                        },
                        onWhatsApp = viewModel::openWhatsAppCall,
                        onEditClick = {
                            viewModel.prepareEditContact(infoContact)
                            navController.navigate(DialerRoutes.EDIT_CONTACT)
                        },
                        onToggleFavorite = { viewModel.toggleContactFavorite(infoContact) },
                        onToggleWhitelist = { viewModel.toggleContactWhitelist(infoContact) },
                        onToggleVoicemail = { enabled -> viewModel.updateContactVoicemail(infoContact, enabled) },
                        onSelectCallingSim = { slot -> viewModel.updateContactPreferredSim(infoContact, slot) },
                        onSelectRingtone = { title -> viewModel.updateContactRingtone(infoContact, title) },
                        onSaveReminder = { note -> viewModel.updateContactReminder(infoContact, note) },
                        onShare = { viewModel.shareContact(infoContact.name, infoContact.phoneNumber) },
                        onMoveToAccount = { account -> viewModel.updateContactAccount(infoContact, account) },
                        onBlock = {
                            viewModel.addBlockedNumber(infoContact.phoneNumber, "Blocked from Contact Info")
                        },
                        onDelete = {
                            viewModel.deleteContact(infoContact.id)
                            navController.popBackStack()
                        },
                        onShowMessage = viewModel::showStatusMessage,
                        onLocalCall = { name, number ->
                            viewModel.startLocalCall(name, number)
                        },
                        registeredPeers = viewModel.registeredLocalPeers.collectAsStateWithLifecycle().value,
                        selfPhoneNumber = registeredSimNumbers.joinToString(" · ") { it.phoneNumber }
                            .ifBlank { settings.myPhoneNumber },
                        onRefreshRegisteredDevices = viewModel::refreshLocalRegisteredPeers,
                        onSaveSelfPhoneNumber = viewModel::registerSelfLocalCallNumber
                    )
                }
            }

            composable(DialerRoutes.EDIT_CONTACT) {
                val editingContactTarget by viewModel.editingContactTarget.collectAsStateWithLifecycle()
                val activeContactDetails by viewModel.activeContactDetails.collectAsStateWithLifecycle()
                val editPrefillNumber by viewModel.editPrefillNumber.collectAsStateWithLifecycle()

                EditContactScreen(
                    existingContact = editingContactTarget,
                    initialDetails = activeContactDetails,
                    prefillNumber = editPrefillNumber,
                    onClose = { navController.popBackStack() },
                    onSave = { first, surname, company, phones, email, birthday, address, notes, tag, photo, fav, cardTheme, acc ->
                        viewModel.saveEditedContact(
                            firstName = first,
                            surname = surname,
                            company = company,
                            phones = phones,
                            email = email,
                            birthday = birthday,
                            address = address,
                            notes = notes,
                            tagLabel = tag,
                            photoUri = photo,
                            isFavorite = fav,
                            callingCardTheme = cardTheme,
                            accountName = acc
                        ) {
                            navController.popBackStack()
                        }
                    },
                    onDelete = editingContactTarget?.let { target ->
                        {
                            viewModel.deleteContact(target.id)
                            navController.popBackStack(DialerRoutes.MAIN, inclusive = false)
                        }
                    },
                    onOpenSystemEditor = { name, number ->
                        val existing = editingContactTarget
                        if (existing != null) {
                            viewModel.openSystemEditContact(existing)
                        } else {
                            viewModel.openSystemAddContact(name, number)
                        }
                    }
                )
            }

            composable(DialerRoutes.SETTINGS) {
                val recordings by viewModel.recordings.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) {
                    viewModel.refreshRecordings()
                }
                SettingsScreen(
                    settings = settings,
                    onBack = { navController.popBackStack() },
                    onToggleSetting = viewModel::updateSettingBoolean,
                    onNavigateDialerCustomize = { navController.navigate(DialerRoutes.DIALER_CUSTOMIZE) },
                    onNavigateBlocked = { navController.navigate(DialerRoutes.BLOCKED) },
                    onNavigateUnknownId = { navController.navigate(DialerRoutes.UNKNOWN_ID) },
                    onNavigateSimNetwork = { navController.navigate(DialerRoutes.SIM_NETWORK) },
                    onNavigateSounds = { navController.navigate(DialerRoutes.SOUNDS) },
                    onNavigateCallerIdDisplay = { navController.navigate(DialerRoutes.CALLER_ID) },
                    onNavigateAdvanced = { navController.navigate(DialerRoutes.ADVANCED) },
                    onNavigateCarrierFeatures = { navController.navigate(DialerRoutes.CARRIER) },
                    onNavigateAbout = { navController.navigate(DialerRoutes.ABOUT) },
                    onNavigateAiFeatures = { navController.navigate(DialerRoutes.AI_FEATURES) },
                    onNavigateRecordedCalls = { navController.navigate(DialerRoutes.RECORDED_CALLS) },
                    recordedCallsCount = recordings.size,
                    registeredSimNumbers = registeredSimNumbers
                )
            }

            composable(DialerRoutes.RECORDED_CALLS) {
                val recordings by viewModel.recordings.collectAsStateWithLifecycle()
                val playbackState by viewModel.recordingPlaybackState.collectAsStateWithLifecycle()
                RecordedCallsScreen(
                    settings = settings,
                    recordings = recordings,
                    playbackState = playbackState,
                    onBack = { navController.popBackStack() },
                    onRefresh = viewModel::refreshRecordings,
                    onToggleAutoRecord = { enabled ->
                        viewModel.updateSettingBoolean("auto_record_calls", enabled)
                    },
                    onTogglePlayPause = viewModel::togglePlayPauseRecording,
                    onStopPlayback = viewModel::stopRecordingPlayback,
                    onSeekPlayback = viewModel::seekRecordingPlayback,
                    onShareRecording = viewModel::shareRecording,
                    onDeleteRecording = viewModel::deleteRecording
                )
            }

            composable(DialerRoutes.DIALER_CUSTOMIZE) {
                DialerCustomizeScreen(
                    settings = settings,
                    onBack = { navController.popBackStack() },
                    onSavePoster = viewModel::saveContactPosterSettings
                )
            }

            composable(DialerRoutes.BLOCKED) {
                val blockedNumbers by viewModel.blockedNumbers.collectAsStateWithLifecycle()
                val blockedHistory by viewModel.blockedHistory.collectAsStateWithLifecycle()
                val contacts by viewModel.contacts.collectAsStateWithLifecycle()

                BlockedScreen(
                    settings = settings,
                    blockedNumbers = blockedNumbers,
                    blockedHistory = blockedHistory,
                    contacts = contacts,
                    onBack = { navController.popBackStack() },
                    onToggleSetting = viewModel::updateSettingBoolean,
                    onAddBlockedNumber = viewModel::addBlockedNumber,
                    onRemoveBlockedNumber = viewModel::removeBlockedNumber,
                    onToggleWhitelistContact = viewModel::toggleContactWhitelist
                )
            }

            composable(DialerRoutes.UNKNOWN_ID) {
                val unknownRecentNumbers by viewModel.unknownRecentNumbers.collectAsStateWithLifecycle()
                val unknownAnalysisState by viewModel.unknownAnalysisState.collectAsStateWithLifecycle()

                UnknownIdentificationScreen(
                    settings = settings,
                    unknownRecentNumbers = unknownRecentNumbers,
                    unknownAnalysisState = unknownAnalysisState,
                    onBack = { navController.popBackStack() },
                    onToggleSetting = viewModel::updateSettingBoolean,
                    onSelectAutoUpdateMode = viewModel::updateAutoUpdateDataMode,
                    onRunAiCheck = viewModel::analyzeUnknownNumber,
                    onScanLatestUnknown = viewModel::scanLatestUnknownFromLogs,
                    onBlockNumber = viewModel::addBlockedNumber,
                    onSaveContact = { name, number -> viewModel.addContact(name, number, "Business") },
                    onRefreshPublicDb = viewModel::refreshPublicSpamDatabase
                )
            }

            composable(DialerRoutes.SIM_NETWORK) {
                SimNetworkSettingsScreen(
                    settings = settings,
                    onBack = { navController.popBackStack() },
                    onSelectDefaultSim = viewModel::updateDefaultSimSlot,
                    onToggleSetting = viewModel::updateSettingBoolean,
                    onSaveSelfPhoneNumber = viewModel::registerSelfLocalCallNumber,
                    registeredSimNumbers = registeredSimNumbers,
                    onRefreshRegisteredSims = viewModel::autoRegisterSimNumbers
                )
            }

            composable(DialerRoutes.SOUNDS) {
                SoundsVibrationScreen(
                    settings = settings,
                    onBack = { navController.popBackStack() },
                    onToggleSetting = viewModel::updateSettingBoolean
                )
            }

            composable(DialerRoutes.CALLER_ID) {
                val isDefaultDialer by viewModel.isDefaultDialerState.collectAsStateWithLifecycle()
                var canUseFsi by remember {
                    mutableStateOf(LockscreenDialerHelper.canUseFullScreenIntentCompat(context))
                }
                var hasNotifPerm by remember {
                    mutableStateOf(LockscreenDialerHelper.hasPostNotificationsPermission(context))
                }
                var isChannelHealthy by remember {
                    mutableStateOf(com.example.telecom.CallNotificationHelper.isIncomingChannelHealthy(context))
                }
                var canDrawOverlays by remember {
                    mutableStateOf(LockscreenDialerHelper.canDrawOverlaysCompat(context))
                }
                var isIgnoringBatteryOpt by remember {
                    mutableStateOf(LockscreenDialerHelper.isIgnoringBatteryOptimizations(context))
                }
                val isTranssion = remember { LockscreenDialerHelper.isTranssionInfinixDevice() }
                val callerIdLifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(callerIdLifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            canUseFsi = LockscreenDialerHelper.canUseFullScreenIntentCompat(context)
                            hasNotifPerm = LockscreenDialerHelper.hasPostNotificationsPermission(context)
                            isChannelHealthy = com.example.telecom.CallNotificationHelper.isIncomingChannelHealthy(context)
                            canDrawOverlays = LockscreenDialerHelper.canDrawOverlaysCompat(context)
                            isIgnoringBatteryOpt = LockscreenDialerHelper.isIgnoringBatteryOptimizations(context)
                            viewModel.refreshSystemRoles()
                        }
                    }
                    callerIdLifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { callerIdLifecycleOwner.lifecycle.removeObserver(observer) }
                }

                CallerIdDisplayScreen(
                    settings = settings,
                    isDefaultDialer = isDefaultDialer,
                    onBack = { navController.popBackStack() },
                    onSelectMode = viewModel::updateCallerIdMode,
                    onRequestDefaultDialer = {
                        TelecomCallBridge.buildDefaultDialerIntent(context)?.let { intent ->
                            roleLauncher.launch(intent)
                        }
                    },
                    canUseFullScreenIntent = canUseFsi,
                    hasNotificationsPermission = hasNotifPerm,
                    isIncomingChannelHealthy = isChannelHealthy,
                    canDrawOverlays = canDrawOverlays,
                    isIgnoringBatteryOpt = isIgnoringBatteryOpt,
                    isTranssionDevice = isTranssion,
                    onOpenFullScreenSettings = {
                        LockscreenDialerHelper.openFullScreenIntentSettings(context)
                    },
                    onOpenOverlaySettings = {
                        LockscreenDialerHelper.openOverlayPermissionSettings(context)
                    },
                    onOpenBatterySettings = {
                        LockscreenDialerHelper.openBatteryOptimizationSettings(context)
                    },
                    onOpenLockscreenPermissions = {
                        LockscreenDialerHelper.openLockscreenAppPermissions(context)
                    },
                    onOpenAutostartSettings = {
                        LockscreenDialerHelper.openTranssionAutostartSettings(context)
                    }
                )
            }

            composable(DialerRoutes.ADVANCED) {
                AdvancedSettingsScreen(
                    settings = settings,
                    onBack = { navController.popBackStack() },
                    onToggleSetting = viewModel::updateSettingBoolean,
                    onNavigateSpeedDial = { navController.navigate(DialerRoutes.SPEED_DIAL) },
                    onNavigateAccessibility = { navController.navigate(DialerRoutes.ACCESSIBILITY) }
                )
            }

            composable(DialerRoutes.CARRIER) {
                CarrierFeaturesScreen(
                    settings = settings,
                    onBack = { navController.popBackStack() },
                    onToggleSetting = viewModel::updateSettingBoolean,
                    onSelectVideoResolution = viewModel::updateVideoCallResolution,
                    onSelectVideoFps = viewModel::updateVideoCallFps
                )
            }

            composable(DialerRoutes.SPEED_DIAL) {
                val contacts by viewModel.contacts.collectAsStateWithLifecycle()

                SpeedDialSettingsScreen(
                    contacts = contacts,
                    onBack = { navController.popBackStack() },
                    onAssignSpeedDial = viewModel::assignSpeedDial
                )
            }

            composable(DialerRoutes.ACCESSIBILITY) {
                val noiseTelemetry by viewModel.noiseTelemetry.collectAsStateWithLifecycle()
                val noiseAiAdviceState by viewModel.noiseAiAdviceState.collectAsStateWithLifecycle()

                AccessibilityScreen(
                    settings = settings,
                    noiseTelemetry = noiseTelemetry,
                    noiseAiAdviceState = noiseAiAdviceState,
                    onBack = { navController.popBackStack() },
                    onToggleSetting = viewModel::updateSettingBoolean,
                    onSelectTtyMode = viewModel::updateTtyMode,
                    onSelectNoiseLevel = viewModel::setNoiseSuppressionLevel,
                    onToggleLoopbackMonitor = viewModel::setNoiseLoopbackMonitor,
                    onToggleLiveNoiseMonitor = viewModel::toggleLiveNoiseMonitor,
                    onStopLiveNoiseMonitor = viewModel::stopLiveNoiseMonitor,
                    onAnalyzeAmbientNoiseWithAi = viewModel::analyzeAmbientNoiseWithAi
                )
            }

            composable(DialerRoutes.AI_FEATURES) {
                val callSummaries by viewModel.callSummaries.collectAsStateWithLifecycle()
                val isGeneratingSummary by viewModel.isGeneratingSummary.collectAsStateWithLifecycle()
                val isDefaultDialer by viewModel.isDefaultDialerState.collectAsStateWithLifecycle()

                AiFeaturesScreen(
                    settings = settings,
                    callSummaries = callSummaries,
                    isGeneratingSummary = isGeneratingSummary,
                    isDefaultDialer = isDefaultDialer,
                    onBack = { navController.popBackStack() },
                    onToggleSetting = viewModel::updateSettingBoolean,
                    onSelectAutoAnswerConfig = viewModel::updateAutoAnswerConfig,
                    onSelectNoiseLevel = viewModel::setNoiseSuppressionLevel,
                    onSelectVoicePreset = viewModel::updateVoiceExtrasPreset,
                    onOpenLiveTranslator = {
                        navController.popBackStack(DialerRoutes.MAIN, inclusive = false)
                        viewModel.openCallTranslator()
                    },
                    onOpenNoiseLab = { navController.navigate(DialerRoutes.ACCESSIBILITY) },
                    onOpenWhatsAppHelper = { viewModel.openWhatsAppCall("") },
                    onGenerateSampleSummary = viewModel::generateSummaryForLatestCall,
                    onGenerateManualSummary = viewModel::generateManualCallSummary,
                    onSaveSummaryNote = viewModel::saveCallSummaryNote,
                    onDeleteSummary = viewModel::deleteCallSummary
                )
            }

            composable(DialerRoutes.ABOUT) {
                AboutScreen(onBack = { navController.popBackStack() })
            }
        }

        // Return-to-call floating pill when user switches out to Contacts/Dialpad mid-call
        val currentCall = activeCall
        var lastRenderedCall by remember { mutableStateOf(currentCall) }
        if (currentCall != null) {
            lastRenderedCall = currentCall
        }

        AnimatedVisibility(
            visible = currentCall != null && isInCallMinimized,
            enter = slideInVertically(tween(240)) { -it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(200)) { -it } + fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            lastRenderedCall?.let { pillCall ->
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = DialerGreen,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(top = 8.dp)
                        .clickable { isInCallMinimized = false }
                        .testTag("return_to_call_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Call,
                            contentDescription = "Return to call",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        val mins = pillCall.durationSeconds / 60
                        val secs = pillCall.durationSeconds % 60
                        Text(
                            text = "Return to ${pillCall.contactName} · %02d:%02d".format(mins, secs),
                            color = Color.White,
                            style = androidx.compose.ui.text.TextStyle(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum"
                            )
                        )
                    }
                }
            }
        }

        // Standalone Live Conversation Translator (from Speed Dial & AI Hub)
        AnimatedVisibility(
            visible = isStandaloneTranslatorOpen && currentCall == null,
            enter = slideInVertically(tween(150)) { it / 6 } + fadeIn(tween(120)),
            exit = slideOutVertically(tween(130)) { it / 6 } + fadeOut(tween(110))
        ) {
            val translatorState by viewModel.translatorState.collectAsStateWithLifecycle()
            StandaloneTranslatorScreen(
                settings = settings,
                translatorState = translatorState,
                onBack = viewModel::collapseCallTranslator,
                onStopTranslating = viewModel::stopCallTranslator,
                onSwapLanguages = viewModel::swapTranslatorLanguages,
                onSelectOtherLanguage = viewModel::setOtherPersonLanguage,
                onSelectMyLanguage = viewModel::setMyLanguage,
                onToggleSpeakAloud = viewModel::toggleTranslatorSpeakAloud,
                onSelectSpeakerMode = viewModel::setTranslatorSpeakerMode,
                onTranslateUtterance = viewModel::translateCallUtterance,
                onStartVoiceCapture = viewModel::startSpeechTranslation,
                onStopVoiceCapture = viewModel::stopSpeechTranslation
            )
        }

        // Full-screen Active Call / Real-Time Call Translator overlay
        AnimatedVisibility(
            visible = currentCall != null && !isInCallMinimized,
            enter = slideInVertically(tween(160)) { it / 5 } + fadeIn(tween(130)),
            exit = slideOutVertically(tween(140)) { it / 5 } + fadeOut(tween(120))
        ) {
            val translatorState by viewModel.translatorState.collectAsStateWithLifecycle()
            val noiseTelemetry by viewModel.noiseTelemetry.collectAsStateWithLifecycle()
            val remoteVideoFrame by viewModel.remoteVideoFrame.collectAsStateWithLifecycle()
            lastRenderedCall?.let { safeCall ->
                InCallScreen(
                    callState = safeCall,
                    settings = settings,
                    translatorState = translatorState,
                    noiseTelemetry = noiseTelemetry,
                    remoteVideoFrame = remoteVideoFrame,
                    onEndCall = viewModel::endActiveCall,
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
                    onMinimizeCall = { isInCallMinimized = true },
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
                    onUpdateSyncIdentity = viewModel::updateTranslationSyncIdentity,
                    onOpenContactsDuringCall = {
                        isInCallMinimized = true
                        viewModel.selectTab(MainTab.CONTACTS)
                        navController.popBackStack(DialerRoutes.MAIN, inclusive = false)
                    }
                )
            }
        }

        // Incoming Call Pop-up Window or Fullscreen Caller ID overlay (composed only during an active incoming call)
        if (incomingCall != null) {
            IncomingCallOverlay(
                incomingCall = incomingCall,
                settings = settings,
                displayMode = settings.callerIdDisplayMode,
                fingerprintAnswerEnabled = settings.answerUsingFingerprint,
                fingerprintRecordEnabled = settings.recordUsingFingerprint,
                onAnswer = { viewModel.answerIncomingCall(recordCall = false) },
                onAnswerWithSpeaker = { viewModel.answerIncomingCall(recordCall = false, startOnSpeaker = true) },
                onAnswerWithRecord = { viewModel.answerIncomingCall(recordCall = true) },
                onDecline = viewModel::declineIncomingCall,
                onSilenceRinger = viewModel::silenceIncomingRinger,
                onSendQuickReply = viewModel::sendQuickSmsAndDecline,
                onSetCallReminder = viewModel::scheduleCallReminderAndDecline,
                onBlockAndDecline = viewModel::blockAndDeclineIncomingCall,
                onCancelAutoAnswer = viewModel::cancelAutoAnswer
            )
        }

        localCallSetupPrompt?.let { prompt ->
            val firstRegistered = registeredSimNumbers.firstOrNull()?.phoneNumber.orEmpty()
            val initialSelfNumber = prompt.selfPhoneNumber.ifBlank {
                firstRegistered.ifBlank {
                    settings.myPhoneNumber.ifBlank { LocalPeerIdentity.getSelfPhoneNumber(context) }
                }
            }
            var enteredSelfNumber by remember(prompt.contactName, prompt.phoneNumber, initialSelfNumber) {
                mutableStateOf(initialSelfNumber)
            }
            val selfNumberValid = LocalPeerIdentity.hashPhoneDigits(enteredSelfNumber).isNotEmpty() ||
                registeredSimNumbers.isNotEmpty()
            val targetHash = remember(prompt.phoneNumber) {
                LocalPeerIdentity.hashPhoneDigits(prompt.phoneNumber)
            }

            AlertDialog(
                onDismissRequest = viewModel::dismissLocalCallSetupPrompt,
                containerColor = Color.White,
                title = {
                    Text(
                        text = if (prompt.requiresNumberSetup && registeredSimNumbers.isEmpty()) {
                            "Number Verification (${prompt.contactName})"
                        } else {
                            "Local Call (${prompt.contactName})"
                        },
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp
                    )
                },
                text = {
                    androidx.compose.foundation.layout.Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = prompt.message,
                            fontSize = 13.5.sp,
                            color = Color(0xFF3E403A)
                        )
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFFEEF7F1),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Dialing Number",
                                    fontSize = 12.sp,
                                    color = Color(0xFF476252)
                                )
                                Text(
                                    text = prompt.phoneNumber.ifBlank { "Not set" },
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = DialerGreenDark
                                )
                            }
                        }
                        if (registeredSimNumbers.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFFF3F8F4),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                androidx.compose.foundation.layout.Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "This device's registered SIM(s)",
                                        fontSize = 11.5.sp,
                                        color = Color(0xFF476252)
                                    )
                                    Text(
                                        text = registeredSimNumbers.joinToString(" · ") { sim ->
                                            if (sim.isManualFallback) sim.phoneNumber else "SIM ${sim.slot}: ${sim.phoneNumber}"
                                        },
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = DialerGreenDark
                                    )
                                }
                            }
                        }
                        if (prompt.requiresNumberSetup && registeredSimNumbers.isEmpty() && initialSelfNumber.isBlank()) {
                            OutlinedTextField(
                                value = enteredSelfNumber,
                                onValueChange = { enteredSelfNumber = it.take(24) },
                                label = { Text("Your Phone Number (for this device)") },
                                placeholder = { Text("e.g. +91 9876543210") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("local_call_self_number_input")
                            )
                        }
                        if (prompt.nearbyWifiDevices.isNotEmpty()) {
                            Text(
                                text = "Nearby Wi-Fi phones",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFF6B6E64)
                            )
                            prompt.nearbyWifiDevices.take(5).forEach { peer ->
                                val matchesContactNumber = targetHash.isNotEmpty() && peer.phoneHash == targetHash
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (matchesContactNumber) Color(0xFFEAF7EE) else Color(0xFFF3F6FA),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("local_wifi_peer_${peer.peerId}")
                                        .let { base ->
                                            if (matchesContactNumber) {
                                                base.clickable {
                                                    viewModel.dismissLocalCallSetupPrompt()
                                                    viewModel.startLocalCall(prompt.contactName, prompt.phoneNumber)
                                                }
                                            } else base
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = peer.displayName,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = Color(0xFF1C1C17),
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = if (matchesContactNumber) "Number Matched" else "Different number",
                                            fontSize = 12.sp,
                                            fontWeight = if (matchesContactNumber) FontWeight.Bold else FontWeight.Normal,
                                            color = if (matchesContactNumber) DialerGreenDark else Color(0xFF6B6E64)
                                        )
                                    }
                                }
                            }
                        }
                        if (prompt.pairedDevices.isNotEmpty()) {
                            Text(
                                text = "Paired Bluetooth phones",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFF6B6E64)
                            )
                            prompt.pairedDevices.take(4).forEach { peer ->
                                val addr = peer.bluetoothAddress ?: return@forEach
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0xFFF3F1E5),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clickable {
                                            viewModel.startBluetoothPeerLocalCall(
                                                prompt.contactName,
                                                prompt.phoneNumber,
                                                addr
                                            )
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${peer.displayName} (Link to number & Call via BT)",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = Color(0xFF1C1C17)
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    when {
                        !prompt.micPermissionGranted || !prompt.bluetoothPermissionGranted -> {
                            Button(
                                onClick = {
                                    val perms = buildList {
                                        if (!prompt.micPermissionGranted) add(Manifest.permission.RECORD_AUDIO)
                                        if (!prompt.bluetoothPermissionGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                            add(Manifest.permission.BLUETOOTH_CONNECT)
                                        }
                                    }.toTypedArray()
                                    if (perms.isNotEmpty()) localCallPermLauncher.launch(perms)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = DialerGreen)
                            ) {
                                Text("Grant & Call")
                            }
                        }
                        !prompt.bluetoothEnabled && !prompt.wifiConnected -> {
                            Button(
                                onClick = {
                                    runCatching {
                                        btEnableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                                    }.onFailure {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            )
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = DialerGreen)
                            ) {
                                Text("Turn on Bluetooth")
                            }
                        }
                        prompt.wifiConnected && selfNumberValid -> {
                            Button(
                                onClick = {
                                    viewModel.registerSelfLocalCallNumber(enteredSelfNumber)
                                    viewModel.dismissLocalCallSetupPrompt()
                                    if (targetHash.isNotEmpty()) {
                                        viewModel.startLocalCall(prompt.contactName, prompt.phoneNumber)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = DialerGreen),
                                modifier = Modifier.testTag("local_call_save_number_and_retry_btn")
                            ) {
                                Text(if (targetHash.isNotEmpty()) "Save & Call" else "Save Number")
                            }
                        }
                        prompt.wifiConnected -> {
                            Button(
                                onClick = {
                                    viewModel.dismissLocalCallSetupPrompt()
                                    if (targetHash.isNotEmpty()) {
                                        viewModel.startLocalCall(prompt.contactName, prompt.phoneNumber)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = DialerGreen)
                            ) {
                                Text("Retry Wi-Fi")
                            }
                        }
                        else -> {
                            Button(
                                onClick = {
                                    viewModel.dismissLocalCallSetupPrompt()
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = DialerGreen)
                            ) {
                                Text("Pair in Bluetooth")
                            }
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissLocalCallSetupPrompt) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

