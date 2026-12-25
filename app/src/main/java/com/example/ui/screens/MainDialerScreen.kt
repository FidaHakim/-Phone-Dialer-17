package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListPrefetchScope
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState
import androidx.compose.foundation.lazy.layout.NestedPrefetchScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneForwarded
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.sufer.callservice.R
import com.example.ai.CallerRiskAnalysis
import com.example.data.local.CallDirection
import com.example.data.local.CallLogEntity
import com.example.data.local.ContactEntity
import com.example.data.preferences.DialerSettingsState
import com.example.telecom.TelecomCallBridge
import com.example.ui.ContactsListItem
import com.example.ui.ContactsTabUiState
import com.example.ui.MainTab
import com.example.ui.RecentsFilter
import com.example.ui.RecentsLogUiModel
import com.example.ui.UnknownIdAnalysisState
import com.example.ui.components.ContactAvatar
import com.example.ui.components.ContactPhotoCache
import com.example.ui.components.DialpadSection
import com.example.ui.components.FloatingDialerBottomDock
import com.example.ui.components.FloatingHeaderUtilityPill
import com.example.ui.components.GoogleSearchPillBar
import com.example.ui.components.LocalListScrollingCheck
import com.example.ui.theme.CallMissedRed
import com.example.ui.theme.DialerBackground
import com.example.ui.theme.DialerDivider
import com.example.ui.theme.DialerGreen
import com.example.ui.theme.DialerGreenContainer
import com.example.ui.theme.DialerGreenDark
import com.example.ui.theme.DialerSurfaceVariant
import com.example.ui.theme.DialerTextPrimary
import com.example.ui.theme.DialerTextSecondary
import com.example.ui.theme.DialerTextTertiary
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ExpandedTrayShape = RoundedCornerShape(16.dp)
private val ExpandedTrayBorder = BorderStroke(0.5.dp, Color(0x14000000))
private val ContactsSearchShape = RoundedCornerShape(10.dp)
private val ContactsSearchBg = Color(0xFFF5F6F8)
private val ContactsSearchTextStyle = TextStyle(
    color = Color(0xFF141619),
    fontSize = 15.sp
)
private val ContactRowNameStyle = TextStyle(
    color = Color(0xFF141619),
    fontSize = 16.sp,
    fontWeight = FontWeight.Normal
)
private val ContactSectionHeaderStyle = TextStyle(
    color = Color(0xFF141619),
    fontSize = 14.sp,
    fontWeight = FontWeight.Normal
)
private val CallerRiskBadgeShape = RoundedCornerShape(6.dp)
private val CallLogDateTextStyle = TextStyle(
    fontSize = 12.sp,
    fontFeatureSettings = "tnum"
)
private val FraudPillColor = CallMissedRed
private val FraudPillBg = CallMissedRed.copy(alpha = 0.12f)
private val SpamPillColor = Color(0xFFD97706)
private val SpamPillBg = Color(0xFFD97706).copy(alpha = 0.12f)
private val SafePillColor = DialerGreenDark
private val SafePillBg = DialerGreenDark.copy(alpha = 0.12f)
private val ContactsSectionHeaderModifier = Modifier
    .fillMaxWidth()
    .padding(start = 20.dp, end = 34.dp, top = 10.dp, bottom = 6.dp)
private val CallLogInfoBtnModifier = Modifier.size(48.dp)
private val CallLogHandsetModifier = Modifier.size(18.dp)
private val CallLogInfoIconModifier = Modifier.size(21.dp)
private val CallLogGap14 = Modifier.width(14.dp)
private val CallLogGap10 = Modifier.width(10.dp)
private val CallLogSubtitleGap = Modifier.height(2.dp)
private val ContactRowModifierBase = Modifier
    .fillMaxWidth()
    .height(60.dp)
private val ContactAvatarGap = Modifier.width(16.dp)

@OptIn(ExperimentalFoundationApi::class)
private class LookaheadLazyListPrefetchStrategy(
    private val lookaheadCount: Int = 3
) : LazyListPrefetchStrategy {
    private val activeHandles = HashMap<Int, LazyLayoutPrefetchState.PrefetchHandle>(lookaheadCount * 2 + 2)
    private var lastWasScrollingForward = true
    private var lastStartIndex = -1
    private var lastEndIndex = -1

    override fun LazyListPrefetchScope.onScroll(delta: Float, layoutInfo: LazyListLayoutInfo) {
        val visible = layoutInfo.visibleItemsInfo
        if (visible.isEmpty() || layoutInfo.totalItemsCount <= 0) return
        val scrollingForward = delta < 0f
        lastWasScrollingForward = scrollingForward
        scheduleRange(visible, layoutInfo.totalItemsCount, scrollingForward)
    }

    override fun LazyListPrefetchScope.onVisibleItemsUpdated(layoutInfo: LazyListLayoutInfo) {
        val visible = layoutInfo.visibleItemsInfo
        if (visible.isEmpty() || layoutInfo.totalItemsCount <= 0) {
            cancelAll()
            return
        }
        scheduleRange(visible, layoutInfo.totalItemsCount, lastWasScrollingForward)
    }

    override fun NestedPrefetchScope.onNestedPrefetch(firstVisibleItemIndex: Int) {
        val count = lookaheadCount.coerceAtMost(2)
        for (i in 0 until count) {
            schedulePrefetch(firstVisibleItemIndex + i)
        }
    }

    private fun LazyListPrefetchScope.scheduleRange(
        visible: List<androidx.compose.foundation.lazy.LazyListItemInfo>,
        totalCount: Int,
        scrollingForward: Boolean
    ) {
        val startIndex: Int
        val endIndex: Int
        if (scrollingForward) {
            val lastVisible = visible.last().index
            startIndex = (lastVisible + 1).coerceAtMost(totalCount)
            endIndex = (lastVisible + lookaheadCount).coerceAtMost(totalCount - 1)
        } else {
            val firstVisible = visible.first().index
            startIndex = (firstVisible - lookaheadCount).coerceAtLeast(0)
            endIndex = (firstVisible - 1).coerceAtLeast(-1)
        }

        if (startIndex == lastStartIndex && endIndex == lastEndIndex) {
            return
        }
        lastStartIndex = startIndex
        lastEndIndex = endIndex

        val iterator = activeHandles.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key !in startIndex..endIndex) {
                entry.value.cancel()
                iterator.remove()
            }
        }

        if (startIndex <= endIndex) {
            for (idx in startIndex..endIndex) {
                if (!activeHandles.containsKey(idx)) {
                    activeHandles[idx] = schedulePrefetch(idx)
                }
            }
        }
    }

    private fun cancelAll() {
        for (handle in activeHandles.values) {
            handle.cancel()
        }
        activeHandles.clear()
        lastStartIndex = -1
        lastEndIndex = -1
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun rememberLookaheadLazyListState(lookaheadCount: Int = 5): LazyListState {
    val context = LocalContext.current
    val effectiveCount = remember(context, lookaheadCount) {
        if (ContactPhotoCache.isLowEndRamDevice(context)) lookaheadCount.coerceAtMost(3) else lookaheadCount
    }
    val strategy = remember(effectiveCount) { LookaheadLazyListPrefetchStrategy(effectiveCount) }
    return rememberLazyListState(prefetchStrategy = strategy)
}

private data class PendingCallRequest(
    val name: String,
    val number: String,
    val simSlot: Int,
    val isVideo: Boolean
)

@Composable
fun MainDialerScreen(
    selectedTab: MainTab,
    recentsFilter: RecentsFilter,
    isDialpadVisible: Boolean,
    dialedDigits: String,
    searchQuery: String,
    isSearchActive: Boolean,
    isVoiceSearching: Boolean,
    settings: DialerSettingsState,
    callLogs: List<CallLogEntity>,
    recentsLogs: List<RecentsLogUiModel>,
    t9MatchedContacts: List<ContactEntity>,
    contacts: List<ContactEntity>,
    contactsUiState: ContactsTabUiState,
    recordings: List<File>,
    playingRecordingPath: String?,
    hasContactsPerm: Boolean,
    hasCallLogPerm: Boolean,
    isDefaultDialer: Boolean,
    isCallScreeningActive: Boolean,
    statusBanner: String?,
    postCallUnknownNumber: String?,
    unknownAnalysisState: UnknownIdAnalysisState,
    identifiedCallers: Map<String, CallerRiskAnalysis> = emptyMap(),
    activeSimCount: Int = 1,
    registeredSimNumbers: List<com.example.localcall.RegisteredSimNumber> = emptyList(),
    onSelectTab: (MainTab) -> Unit,
    onSelectRecentsFilter: (RecentsFilter) -> Unit,
    onToggleDialpad: () -> Unit,
    onShowDialpad: () -> Unit,
    onToggleSearch: (Boolean) -> Unit,
    onUpdateSearchQuery: (String) -> Unit,
    onStartVoiceSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccessibilityNoise: () -> Unit,
    onOpenSpeedDialSettings: () -> Unit,
    onOpenTranslator: () -> Unit,
    onDigitClick: (String) -> Unit,
    onDigitLongClick: (Int) -> Unit,
    onVoicemailLongClick: () -> Unit,
    onBackspaceClick: () -> Unit,
    onBackspaceLongClick: () -> Unit,
    onPlaceCall: (name: String, number: String, simSlot: Int, isVideo: Boolean) -> Unit,
    onSendSms: (String) -> Unit,
    onWhatsAppCall: (String) -> Unit,
    onOpenContactInfo: (ContactEntity) -> Unit,
    onOpenCreateContact: (String) -> Unit,
    onDeleteCallLog: (CallLogEntity) -> Unit,
    onBlockNumber: (String, String) -> Unit,
    onSyncDevice: () -> Unit,
    onAnalyzeUnknownNumber: (String, String) -> Unit,
    onResetUnknownAnalysis: () -> Unit,
    onTogglePlayRecording: (File) -> Unit,
    onDeleteRecording: (File) -> Unit,
    onClearStatusBanner: () -> Unit,
    onDismissPostCallPopup: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val recentsListState = rememberLookaheadLazyListState(lookaheadCount = 5)
    val contactsListState = rememberLookaheadLazyListState(lookaheadCount = 5)
    var selectedCallLogForInfo by remember { mutableStateOf<CallLogEntity?>(null) }
    var pendingCall by remember { mutableStateOf<PendingCallRequest?>(null) }

    LaunchedEffect(statusBanner) {
        if (!statusBanner.isNullOrBlank()) {
            snackbarHostState.showSnackbar(statusBanner)
            onClearStatusBanner()
        }
    }

    val context = LocalContext.current
    val syncPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.any { it }) {
            onSyncDevice()
        }
    }

    val voiceSearchPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onStartVoiceSearch()
        }
    }

    val defaultDialerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        onSyncDevice()
    }

    val callPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        val req = pendingCall
        pendingCall = null
        if (req != null) {
            onPlaceCall(req.name, req.number, req.simSlot, req.isVideo)
        }
    }

    val currentDialedDigits by rememberUpdatedState(dialedDigits)
    val currentDefaultSimSlot by rememberUpdatedState(settings.defaultSimSlot)
    val currentHasContactsPerm by rememberUpdatedState(hasContactsPerm)
    val currentHasCallLogPerm by rememberUpdatedState(hasCallLogPerm)
    val currentSelectedTab by rememberUpdatedState(selectedTab)

    val placeRealCallWithPermission: (String, String, Int, Boolean) -> Unit = remember(context, onPlaceCall) {
        { name, number, simSlot, isVideo ->
            val cleaned = number.trim()
            if (cleaned.isEmpty()) {
                onPlaceCall(name, cleaned, simSlot, isVideo)
            } else {
                val hasCall = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CALL_PHONE
                ) == PackageManager.PERMISSION_GRANTED
                if (hasCall) {
                    onPlaceCall(name, cleaned, simSlot, isVideo)
                } else {
                    pendingCall = PendingCallRequest(name, cleaned, simSlot, isVideo)
                    callPermissionLauncher.launch(Manifest.permission.CALL_PHONE)
                }
            }
        }
    }

    val requestVoiceSearch: () -> Unit = remember(context, onStartVoiceSearch) {
        {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                onStartVoiceSearch()
            } else {
                voiceSearchPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val requestDevicePermissions: () -> Unit = remember {
        {
            syncPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.READ_CALL_LOG,
                    Manifest.permission.CALL_PHONE,
                    Manifest.permission.READ_PHONE_STATE
                )
            )
        }
    }

    val requestDefaultDialerCallback: () -> Unit = remember(context) {
        {
            TelecomCallBridge.buildDefaultDialerIntent(context)?.let {
                defaultDialerLauncher.launch(it)
            }
        }
    }
    val onCallItemCallback: (CallLogEntity) -> Unit = remember(placeRealCallWithPermission) {
        { log -> placeRealCallWithPermission(log.contactName, log.phoneNumber, log.simSlot, false) }
    }
    val onVideoCallItemCallback: (CallLogEntity) -> Unit = remember(placeRealCallWithPermission) {
        { log -> placeRealCallWithPermission(log.contactName, log.phoneNumber, log.simSlot, true) }
    }
    val onCallMatchedContactCallback: (ContactEntity) -> Unit = remember(placeRealCallWithPermission) {
        { contact ->
            placeRealCallWithPermission(
                contact.name,
                contact.phoneNumber,
                if (contact.preferredSimSlot in 1..2) contact.preferredSimSlot else currentDefaultSimSlot.coerceIn(1, 2),
                false
            )
        }
    }
    val onInfoClickCallback: (CallLogEntity) -> Unit = remember(onResetUnknownAnalysis) {
        { log ->
            onResetUnknownAnalysis()
            selectedCallLogForInfo = log
        }
    }
    val onDialpadDigitLongClick: (String) -> Unit = remember(onDigitLongClick) {
        { key ->
            val digit = key.toIntOrNull()
            if (digit != null && digit in 2..9) {
                onDigitLongClick(digit)
            }
        }
    }
    val onDialpadAddContact: () -> Unit = remember(onOpenCreateContact) {
        { onOpenCreateContact(currentDialedDigits) }
    }
    val onDialpadVideoCall: () -> Unit = remember(placeRealCallWithPermission) {
        { placeRealCallWithPermission("", currentDialedDigits, currentDefaultSimSlot.coerceIn(1, 2), true) }
    }
    val onDialpadSimCall: (Int) -> Unit = remember(placeRealCallWithPermission) {
        { slot -> placeRealCallWithPermission("", currentDialedDigits, slot, false) }
    }
    val onDialpadWhatsAppCall: () -> Unit = remember(onWhatsAppCall) {
        { onWhatsAppCall(currentDialedDigits) }
    }
    val onOpenSpeedDialHubCallback: () -> Unit = remember(onSelectTab) {
        { onSelectTab(MainTab.SPEED_DIAL) }
    }
    val onContactsSyncClick: () -> Unit = remember(onSyncDevice, requestDevicePermissions) {
        {
            if (currentHasContactsPerm || currentHasCallLogPerm) {
                onSyncDevice()
            } else {
                requestDevicePermissions()
            }
        }
    }
    val onContactsCreateCallback: () -> Unit = remember(onOpenCreateContact) {
        { onOpenCreateContact("") }
    }

    val pagerState = rememberPagerState(
        initialPage = if (selectedTab == MainTab.CONTACTS) 1 else 0,
        pageCount = { 2 }
    )

    var pagerBeyondViewportCount by remember {
        mutableIntStateOf(if (selectedTab == MainTab.CONTACTS) 1 else 0)
    }

    LaunchedEffect(Unit) {
        if (pagerBeyondViewportCount == 0) {
            withFrameNanos { }
            delay(600L)
            pagerBeyondViewportCount = 1
        }
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab == MainTab.CONTACTS && pagerBeyondViewportCount == 0) {
            pagerBeyondViewportCount = 1
        }
        val targetPage = when (selectedTab) {
            MainTab.RECENTS -> 0
            MainTab.CONTACTS -> 1
            MainTab.SPEED_DIAL -> pagerState.currentPage
        }
        if (pagerState.currentPage != targetPage) {
            pagerState.animateScrollToPage(
                page = targetPage,
                animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing)
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = false,
            beyondViewportPageCount = pagerBeyondViewportCount,
            key = { it },
            modifier = Modifier.fillMaxSize()
        ) { page ->
            if (page == 0) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(DialerBackground)
                        .statusBarsPadding()
                ) {
                    RecentsTabContent(
                        recentsFilter = recentsFilter,
                        isDialpadVisible = isDialpadVisible,
                        searchQuery = searchQuery,
                        isSearchActive = isSearchActive,
                        isVoiceSearching = isVoiceSearching,
                        hasCallLogPerm = hasCallLogPerm,
                        isDefaultDialer = isDefaultDialer,
                        isCallScreeningActive = isCallScreeningActive,
                        recentsLogs = recentsLogs,
                        matchedContacts = t9MatchedContacts,
                        identifiedCallers = identifiedCallers,
                        onSelectRecentsFilter = onSelectRecentsFilter,
                        onToggleSearch = onToggleSearch,
                        onUpdateSearchQuery = onUpdateSearchQuery,
                        onVoiceSearchClick = requestVoiceSearch,
                        onOpenSettings = onOpenSettings,
                        onGrantPermissions = requestDevicePermissions,
                        onRequestDefaultDialer = requestDefaultDialerCallback,
                        onCallItem = onCallItemCallback,
                        onVideoCallItem = onVideoCallItemCallback,
                        onSendSms = onSendSms,
                        onCallMatchedContact = onCallMatchedContactCallback,
                        listState = recentsListState,
                        onInfoClick = onInfoClickCallback,
                        modifier = Modifier.fillMaxSize()
                    )

                    // White rounded-top dialpad overlay anchored at bottom (behind the floating dock)
                    AnimatedVisibility(
                        visible = isDialpadVisible,
                        enter = slideInVertically(tween(110)) { it / 2 } + fadeIn(tween(90)),
                        exit = slideOutVertically(tween(100)) { it / 2 } + fadeOut(tween(80)),
                        modifier = Modifier.align(Alignment.BottomCenter)
                    ) {
                        DialpadSection(
                            dialedDigits = dialedDigits,
                            defaultSimSlot = settings.defaultSimSlot,
                            activeSimCount = activeSimCount,
                            whatsappEnhancement = settings.whatsappEnhancement,
                            onDigitClick = onDigitClick,
                            onDigitLongClick = onDialpadDigitLongClick,
                            onVoicemailLongClick = onVoicemailLongClick,
                            onBackspaceClick = onBackspaceClick,
                            onBackspaceLongClick = onBackspaceLongClick,
                            onAddContactClick = onDialpadAddContact,
                            onVideoCallClick = onDialpadVideoCall,
                            onSimCallClick = onDialpadSimCall,
                            onWhatsAppCallClick = onDialpadWhatsAppCall,
                            onToggleDialpad = onToggleDialpad
                        )
                    }
                }
            } else {
                GoogleContactsTabContent(
                    contactsUiState = contactsUiState,
                    searchQuery = searchQuery,
                    hasContactsPerm = hasContactsPerm,
                    registeredSimNumbers = registeredSimNumbers,
                    onUpdateSearchQuery = onUpdateSearchQuery,
                    onOpenSettings = onOpenSettings,
                    onOpenTranslator = onOpenTranslator,
                    onOpenSpeedDialHub = onOpenSpeedDialHubCallback,
                    onGrantContactsPermission = requestDevicePermissions,
                    onSyncClick = onContactsSyncClick,
                    onCreateContactClick = onContactsCreateCallback,
                    onCallContact = onCallMatchedContactCallback,
                    listState = contactsListState,
                    onOpenContactDetails = onOpenContactInfo,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (selectedTab == MainTab.SPEED_DIAL) {
            BackHandler { onSelectTab(MainTab.CONTACTS) }
            SpeedDialHubContent(
                contacts = contacts,
                recordings = recordings,
                playingRecordingPath = playingRecordingPath,
                isDefaultDialer = isDefaultDialer,
                isCallScreeningActive = isCallScreeningActive,
                settings = settings,
                onBackToContacts = { onSelectTab(MainTab.CONTACTS) },
                onOpenSettings = onOpenSettings,
                onRequestDefaultDialer = {
                    TelecomCallBridge.buildDefaultDialerIntent(context)?.let {
                        defaultDialerLauncher.launch(it)
                    }
                },
                onRequestCallScreening = {
                    TelecomCallBridge.buildCallScreeningIntent(context)?.let {
                        defaultDialerLauncher.launch(it)
                    }
                },
                onDialSpeedSlot = { digit -> onDigitLongClick(digit) },
                onOpenLiveTranslator = onOpenTranslator,
                onOpenNoiseLab = onOpenAccessibilityNoise,
                onOpenSpeedDialSettings = onOpenSpeedDialSettings,
                onTogglePlayRecording = onTogglePlayRecording,
                onDeleteRecording = onDeleteRecording,
                modifier = Modifier
                    .fillMaxSize()
                    .background(DialerBackground)
                    .statusBarsPadding()
            )
        }

        // Floating Bottom Navigation Pill + Floating 9-Dot Dialpad Circle (XOS 16 Image 1)
        val onDockDialpadClick: () -> Unit = remember(onSelectTab, onShowDialpad, onToggleDialpad) {
            {
                if (currentSelectedTab != MainTab.RECENTS) {
                    onSelectTab(MainTab.RECENTS)
                    onShowDialpad()
                } else {
                    onToggleDialpad()
                }
            }
        }
        FloatingDialerBottomDock(
            selectedTab = selectedTab,
            isDialpadVisible = isDialpadVisible,
            onSelectTab = onSelectTab,
            onDialpadButtonClick = onDockDialpadClick,
            modifier = Modifier.align(Alignment.BottomCenter)
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 92.dp)
        )
    }

    selectedCallLogForInfo?.let { log ->
        val callerLogs = remember(log, callLogs, recentsLogs) {
            val pool = if (callLogs.isNotEmpty()) callLogs else recentsLogs.map { it.log }
            val matched = pool
                .filter { phoneNumbersMatchForInfo(it.phoneNumber, log.phoneNumber) }
                .sortedByDescending { it.timestampMillis }
            if (matched.isEmpty()) listOf(log) else matched
        }
        CallInfoDialog(
            callLog = log,
            callerLogs = callerLogs,
            unknownAnalysisState = unknownAnalysisState,
            onDismiss = { selectedCallLogForInfo = null },
            onCall = {
                selectedCallLogForInfo = null
                placeRealCallWithPermission(log.contactName, log.phoneNumber, log.simSlot, false)
            },
            onCallEntry = { entry ->
                selectedCallLogForInfo = null
                placeRealCallWithPermission(entry.contactName, entry.phoneNumber, entry.simSlot, false)
            },
            onDeleteEntry = { entry ->
                onDeleteCallLog(entry)
                if (callerLogs.size <= 1) {
                    selectedCallLogForInfo = null
                }
            },
            onAnalyzeAi = {
                onAnalyzeUnknownNumber(log.phoneNumber, "Caller label: ${log.contactName}, ${log.label}")
            },
            onSaveContact = {
                selectedCallLogForInfo = null
                onOpenCreateContact(log.phoneNumber)
            },
            onBlock = {
                onBlockNumber(log.phoneNumber, "Blocked from Recents")
                selectedCallLogForInfo = null
            },
            onDelete = {
                callerLogs.forEach { onDeleteCallLog(it) }
                selectedCallLogForInfo = null
            }
        )
    }

    postCallUnknownNumber?.let { unknownNum ->
        AlertDialog(
            onDismissRequest = onDismissPostCallPopup,
            containerColor = Color.White,
            title = {
                Text(
                    text = "Unknown Number Reminder",
                    style = MaterialTheme.typography.titleLarge,
                    color = DialerTextPrimary
                )
            },
            text = {
                Text(
                    text = "You just finished a call with $unknownNum. Would you like to save this contact or block it?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DialerTextSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDismissPostCallPopup()
                        onOpenCreateContact(unknownNum)
                    }
                ) {
                    Text("Save Contact", color = DialerGreen)
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            onBlockNumber(unknownNum, "Post-call tag")
                            onDismissPostCallPopup()
                        }
                    ) {
                        Text("Block", color = CallMissedRed)
                    }
                    TextButton(onClick = onDismissPostCallPopup) {
                        Text("Dismiss", color = DialerTextSecondary)
                    }
                }
            }
        )
    }
}

@Composable
private fun RecentsTabContent(
    recentsFilter: RecentsFilter,
    isDialpadVisible: Boolean,
    searchQuery: String,
    isSearchActive: Boolean,
    isVoiceSearching: Boolean,
    hasCallLogPerm: Boolean,
    isDefaultDialer: Boolean,
    isCallScreeningActive: Boolean,
    recentsLogs: List<RecentsLogUiModel>,
    matchedContacts: List<ContactEntity>,
    identifiedCallers: Map<String, CallerRiskAnalysis>,
    onSelectRecentsFilter: (RecentsFilter) -> Unit,
    onToggleSearch: (Boolean) -> Unit,
    onUpdateSearchQuery: (String) -> Unit,
    onVoiceSearchClick: () -> Unit,
    onOpenSettings: () -> Unit,
    onGrantPermissions: () -> Unit,
    onRequestDefaultDialer: () -> Unit,
    onCallItem: (CallLogEntity) -> Unit,
    onVideoCallItem: (CallLogEntity) -> Unit,
    onSendSms: (String) -> Unit,
    onCallMatchedContact: (ContactEntity) -> Unit,
    onInfoClick: (CallLogEntity) -> Unit,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = isSearchActive) {
        onToggleSearch(false)
    }
    var expandedLogId by remember { mutableStateOf<Long?>(null) }
    val onToggleExpandLog: (Long) -> Unit = remember {
        { id -> expandedLogId = if (expandedLogId == id) null else id }
    }
    LaunchedEffect(recentsFilter, searchQuery) {
        expandedLogId = null
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (isSearchActive) {
            Spacer(modifier = Modifier.height(6.dp))
            GoogleSearchPillBar(
                query = searchQuery,
                placeholder = "Search contacts & recents",
                isVoiceActive = isVoiceSearching,
                onQueryChange = onUpdateSearchQuery,
                onVoiceSearchClick = onVoiceSearchClick,
                onSettingsClick = onOpenSettings,
                onBackClick = { onToggleSearch(false) },
                testTag = "recents_search_input"
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.tab_recents),
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = DialerTextPrimary,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.End
            ) {
                FloatingHeaderUtilityPill(
                    showNotificationDot = !isDefaultDialer || !isCallScreeningActive,
                    onSearchClick = { onToggleSearch(true) },
                    onSettingsClick = onOpenSettings
                )
            }
            Text(
                text = stringResource(R.string.tab_recents),
                fontSize = 32.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = (-0.4).sp,
                color = DialerTextPrimary,
                modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 2.dp, bottom = 14.dp)
            )
        }

        // Centered 2-column All / Missed Calls tabs with short green underline
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center
            ) {
                RecentsFilterTabItem(
                    label = stringResource(R.string.filter_all),
                    selected = recentsFilter == RecentsFilter.ALL,
                    tag = "filter_all_tab",
                    onClick = { onSelectRecentsFilter(RecentsFilter.ALL) }
                )
            }
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center
            ) {
                RecentsFilterTabItem(
                    label = stringResource(R.string.filter_missed_calls),
                    selected = recentsFilter == RecentsFilter.MISSED,
                    tag = "filter_missed_tab",
                    onClick = { onSelectRecentsFilter(RecentsFilter.MISSED) }
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        val listBottomPadding = if (isDialpadVisible) 380.dp else 104.dp

        CompositionLocalProvider(LocalListScrollingCheck provides { listState.isScrollInProgress }) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .testTag("recents_list"),
                contentPadding = PaddingValues(top = 4.dp, bottom = listBottomPadding)
            ) {
            if (matchedContacts.isNotEmpty()) {
                items(
                    items = matchedContacts,
                    key = { "match_${it.id}" },
                    contentType = { "t9_match" }
                ) { contact ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onCallMatchedContact(contact) }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ContactAvatar(
                            name = contact.name,
                            photoUri = contact.photoUri,
                            size = 38.dp,
                            fontSizeSp = 15
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = contact.name,
                                style = MaterialTheme.typography.bodyLarge,
                                color = DialerTextPrimary
                            )
                            Text(
                                text = contact.phoneNumber,
                                style = MaterialTheme.typography.bodySmall,
                                color = DialerTextSecondary
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.Call,
                            contentDescription = "Call ${contact.name}",
                            tint = DialerGreen,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (recentsLogs.isEmpty() && matchedContacts.isEmpty()) {
                item(key = "recents_empty") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.History,
                            contentDescription = null,
                            tint = DialerTextTertiary,
                            modifier = Modifier.size(34.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (recentsFilter == RecentsFilter.MISSED) {
                                "No missed calls"
                            } else {
                                "No recent calls yet"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = DialerTextSecondary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (!hasCallLogPerm) {
                                "Tap below to sync your device call log"
                            } else {
                                "Dial a number below or tap a contact to call"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = DialerTextTertiary,
                            textAlign = TextAlign.Center
                        )
                        if (!hasCallLogPerm) {
                            Spacer(modifier = Modifier.height(10.dp))
                            TextButton(onClick = onGrantPermissions) {
                                Text(
                                    text = "Sync Call Log",
                                    color = DialerGreenDark,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            } else {
                items(
                    items = recentsLogs,
                    key = { it.log.id },
                    contentType = { "call_log_row" }
                ) { rowModel ->
                    val item = rowModel.log
                    val isExpanded = expandedLogId == item.id
                    val identifiedInfo = identifiedCallers[rowModel.normalizedPhone]
                    RecentsLogListItem(
                        rowModel = rowModel,
                        identifiedInfo = identifiedInfo,
                        isExpanded = isExpanded,
                        onToggleExpand = onToggleExpandLog,
                        onInfoClick = onInfoClick,
                        onCallItem = onCallItem,
                        onSendSms = onSendSms,
                        onVideoCallItem = onVideoCallItem
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun RecentsLogListItem(
    rowModel: RecentsLogUiModel,
    identifiedInfo: CallerRiskAnalysis?,
    isExpanded: Boolean,
    onToggleExpand: (Long) -> Unit,
    onInfoClick: (CallLogEntity) -> Unit,
    onCallItem: (CallLogEntity) -> Unit,
    onSendSms: (String) -> Unit,
    onVideoCallItem: (CallLogEntity) -> Unit
) {
    val item = rowModel.log
    val rowOnToggle = remember(item.id, onToggleExpand) { { onToggleExpand(item.id) } }
    val rowOnInfoClick = remember(item, onInfoClick) { { onInfoClick(item) } }

    Column(modifier = Modifier.fillMaxWidth()) {
        CallLogRow(
            rowModel = rowModel,
            identifiedInfo = identifiedInfo,
            onClick = rowOnToggle,
            onLongClick = rowOnInfoClick,
            onInfoClick = rowOnInfoClick
        )
        if (isExpanded) {
            Surface(
                shape = ExpandedTrayShape,
                color = Color.White,
                border = ExpandedTrayBorder,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    InlineCallTrayAction(
                        icon = Icons.Filled.Call,
                        label = "Call",
                        onClick = { onCallItem(item) }
                    )
                    InlineCallTrayAction(
                        icon = Icons.AutoMirrored.Filled.Message,
                        label = "Message",
                        onClick = { onSendSms(item.phoneNumber) }
                    )
                    InlineCallTrayAction(
                        icon = Icons.Outlined.Videocam,
                        label = "Video",
                        onClick = { onVideoCallItem(item) }
                    )
                    InlineCallTrayAction(
                        icon = Icons.Outlined.Info,
                        label = "Details",
                        onClick = rowOnInfoClick
                    )
                }
            }
        }
    }
}

@Composable
private fun InlineCallTrayAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = DialerTextPrimary, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.height(2.dp))
        Text(label, fontSize = 11.sp, color = DialerTextSecondary)
    }
}

@Composable
private fun RecentsFilterTabItem(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    val labelColor = if (selected) DialerTextPrimary else DialerTextSecondary
    val indicatorColor = if (selected) DialerGreen else Color.Transparent

    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = labelColor
        )
        Spacer(modifier = Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .width(if (selected) 26.dp else 0.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(indicatorColor)
        )
    }
}

@Composable
private fun CallDirectionHandsetIcon(
    direction: String,
    tint: Color,
    modifier: Modifier = Modifier.size(18.dp)
) {
    val icon = when (direction) {
        CallDirection.MISSED.name -> Icons.AutoMirrored.Filled.CallMissed
        CallDirection.INCOMING.name -> Icons.AutoMirrored.Filled.CallReceived
        else -> Icons.AutoMirrored.Filled.CallMade
    }
    Icon(
        imageVector = icon,
        contentDescription = direction,
        tint = tint,
        modifier = modifier
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CallLogRow(
    rowModel: RecentsLogUiModel,
    identifiedInfo: CallerRiskAnalysis? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onInfoClick: () -> Unit
) {
    val item = rowModel.log
    val isMissed = rowModel.isMissed
    val isFlaggedRisk = identifiedInfo != null && (identifiedInfo.isLikelyFraud || identifiedInfo.isLikelySpam)
    val titleColor = if (isMissed || isFlaggedRisk) CallMissedRed else DialerTextPrimary
    val displayTitle = if (identifiedInfo != null &&
        !identifiedInfo.callerName.equals("Unknown Caller", ignoreCase = true) &&
        (item.contactName == item.phoneNumber || item.contactName.equals("Unknown", ignoreCase = true))
    ) {
        if (item.repeatCount > 1) "${identifiedInfo.callerName} (${item.repeatCount})" else identifiedInfo.callerName
    } else {
        rowModel.displayTitle
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)
            .testTag("call_log_row_${item.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CallDirectionHandsetIcon(
            direction = item.direction,
            tint = if (isMissed) CallMissedRed else DialerTextTertiary,
            modifier = CallLogHandsetModifier
        )
        Spacer(modifier = CallLogGap14)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = displayTitle,
                fontWeight = FontWeight.Normal,
                fontSize = 16.sp,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = CallLogSubtitleGap)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = rowModel.subtitleLabel,
                    fontSize = 13.sp,
                    color = DialerTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (identifiedInfo != null) {
                    val pillColor = when {
                        identifiedInfo.isLikelyFraud -> FraudPillColor
                        identifiedInfo.isLikelySpam -> SpamPillColor
                        else -> SafePillColor
                    }
                    val pillBg = when {
                        identifiedInfo.isLikelyFraud -> FraudPillBg
                        identifiedInfo.isLikelySpam -> SpamPillBg
                        else -> SafePillBg
                    }
                    Box(
                        modifier = Modifier
                            .background(pillBg, CallerRiskBadgeShape)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = when {
                                identifiedInfo.isLikelyFraud -> "Fraud"
                                identifiedInfo.isLikelySpam -> "Spam"
                                else -> identifiedInfo.category
                            },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = pillColor,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        Spacer(modifier = CallLogGap10)
        Text(
            text = rowModel.compactDate,
            style = CallLogDateTextStyle,
            color = DialerTextSecondary
        )
        IconButton(
            onClick = onInfoClick,
            modifier = CallLogInfoBtnModifier.testTag("call_log_info_${item.id}")
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = "Call details",
                tint = DialerTextPrimary,
                modifier = CallLogInfoIconModifier
            )
        }
    }
}

@Composable
private fun GoogleContactsTabContent(
    contactsUiState: ContactsTabUiState,
    searchQuery: String,
    hasContactsPerm: Boolean,
    registeredSimNumbers: List<com.example.localcall.RegisteredSimNumber> = emptyList(),
    onUpdateSearchQuery: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenTranslator: () -> Unit,
    onOpenSpeedDialHub: () -> Unit,
    onGrantContactsPermission: () -> Unit,
    onSyncClick: () -> Unit,
    onCreateContactClick: () -> Unit,
    onCallContact: (ContactEntity) -> Unit,
    onOpenContactDetails: (ContactEntity) -> Unit,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var showProfileDialog by remember { mutableStateOf(false) }
    var showGroupsDialog by remember { mutableStateOf(false) }

    var scrollJumpJob by remember { mutableStateOf<Job?>(null) }
    val staticTopOffset = (if (!hasContactsPerm) 1 else 0) + 2

    val isLowEnd = remember(context) { ContactPhotoCache.isLowEndRamDevice(context) }

    // Warm circular avatar thumbnails strictly after scrolling settles so 2 GB RAM / eMMC devices stay smooth
    LaunchedEffect(listState, contactsUiState.listItems, staticTopOffset, isLowEnd) {
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val visible = layoutInfo.visibleItemsInfo
            val first = if (visible.isNotEmpty()) visible.first().index else listState.firstVisibleItemIndex
            val last = if (visible.isNotEmpty()) visible.last().index else (first + 10)
            Triple(first, last, listState.isScrollInProgress)
        }
            .distinctUntilChanged()
            .conflate()
            .collectLatest { (firstVisible, lastVisible, isScrolling) ->
                val items = contactsUiState.listItems
                if (items.isEmpty()) return@collectLatest
                if (isScrolling) {
                    delay(if (isLowEnd) 220L else 130L)
                    if (listState.isScrollInProgress) return@collectLatest
                }
                val startIdx = (firstVisible - staticTopOffset - if (isLowEnd) 1 else 2).coerceAtLeast(0)
                val endIdx = (lastVisible - staticTopOffset + if (isLowEnd) 3 else 6).coerceAtMost(items.lastIndex)
                val maxBatch = if (isLowEnd) 6 else 14
                if (startIdx <= endIdx) {
                    var urisToWarm: ArrayList<String>? = null
                    for (idx in startIdx..endIdx) {
                        val row = items[idx] as? ContactsListItem.ContactRow ?: continue
                        val uri = row.contact.photoUri
                        if (!uri.isNullOrBlank() &&
                            ContactPhotoCache.getCached(uri) == null &&
                            !ContactPhotoCache.isKnownMissing(uri)
                        ) {
                            if (urisToWarm == null) urisToWarm = ArrayList(maxBatch)
                            urisToWarm.add(uri)
                            if (urisToWarm.size >= maxBatch) break
                        }
                    }
                    if (!urisToWarm.isNullOrEmpty()) {
                        ContactPhotoCache.prefetchPhotos(
                            context = context,
                            uris = urisToWarm,
                            shouldPause = { listState.isScrollInProgress }
                        )
                    }
                }
            }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.White)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Minimal single top-right Settings icon matching XOS screenshot
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, end = 8.dp),
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("contacts_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = "Settings",
                        tint = Color(0xFF141619),
                        modifier = Modifier.size(23.dp)
                    )
                }
            }

            Text(
                text = stringResource(R.string.tab_contacts),
                fontSize = 32.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = (-0.4).sp,
                color = Color(0xFF111315),
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp)
            )

            // Lightweight flat rounded-rect search input matching XOS screenshot
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(44.dp)
                    .clip(ContactsSearchShape)
                    .background(ContactsSearchBg)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = Color(0xFF9AA0A6),
                    modifier = Modifier.size(19.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search through ${contactsUiState.totalCount} contact(s)",
                            color = Color(0xFF9AA0A6),
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = onUpdateSearchQuery,
                        singleLine = true,
                        textStyle = ContactsSearchTextStyle,
                        cursorBrush = SolidColor(DialerGreen),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("contacts_search_input")
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { onUpdateSearchQuery("") },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Clear search",
                            tint = Color(0xFF8F96A3),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                CompositionLocalProvider(LocalListScrollingCheck provides { listState.isScrollInProgress }) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .clipToBounds()
                            .testTag("contacts_list"),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 158.dp)
                    ) {
                    if (!hasContactsPerm) {
                        item(key = "sync_contacts_prompt", contentType = "sync_prompt") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onGrantContactsPermission)
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(DialerGreenContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Sync,
                                        contentDescription = null,
                                        tint = DialerGreen,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(16.dp))
                                Text(
                                    text = "Sync Device Contacts",
                                    fontSize = 15.sp,
                                    color = Color(0xFF141619)
                                )
                            }
                        }
                    }

                    item(key = "my_profile_row", contentType = "static_action_row") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showProfileDialog = true }
                                .padding(horizontal = 20.dp, vertical = 10.dp)
                                .testTag("contacts_my_profile"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(if (registeredSimNumbers.isNotEmpty()) DialerGreenContainer else Color(0xFFD5D7DC)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Person,
                                    contentDescription = "My Profile",
                                    tint = if (registeredSimNumbers.isNotEmpty()) DialerGreenDark else Color.White,
                                    modifier = Modifier.size(25.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "My Profile",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Normal,
                                    color = Color(0xFF141619)
                                )
                                if (registeredSimNumbers.isNotEmpty()) {
                                    Text(
                                        text = "Registered: " + registeredSimNumbers.joinToString(" · ") { sim ->
                                            if (sim.isManualFallback) sim.phoneNumber else "SIM ${sim.slot}: ${sim.phoneNumber}"
                                        },
                                        fontSize = 12.5.sp,
                                        color = DialerGreenDark,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag("contacts_my_profile_registered_numbers")
                                    )
                                }
                            }
                        }
                    }

                    item(key = "my_groups_row", contentType = "static_action_row") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showGroupsDialog = true }
                                .padding(horizontal = 20.dp, vertical = 10.dp)
                                .testTag("contacts_my_groups"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFD5D7DC)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Group,
                                    contentDescription = "My Groups",
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Text(
                                text = "My Groups",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Normal,
                                color = Color(0xFF141619)
                            )
                        }
                    }

                    if (contactsUiState.listItems.isEmpty()) {
                        item(key = "empty_contacts", contentType = "empty_state") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 36.dp, horizontal = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "No contacts found",
                                    fontSize = 15.sp,
                                    color = Color(0xFF6B7280)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                TextButton(onClick = onCreateContactClick) {
                                    Text("Create new contact", color = DialerGreen)
                                }
                            }
                        }
                    } else {
                        items(
                            items = contactsUiState.listItems,
                            key = { it.stableKey },
                            contentType = { item ->
                                when (item) {
                                    is ContactsListItem.SectionHeader -> "section_header"
                                    is ContactsListItem.ContactRow -> "contact_row"
                                }
                            }
                        ) { entry ->
                            when (entry) {
                                is ContactsListItem.SectionHeader -> {
                                    ContactsSectionHeaderRow(label = entry.label)
                                }

                                is ContactsListItem.ContactRow -> {
                                    ContactsListEntryRow(
                                        entry = entry,
                                        onOpenContactDetails = onOpenContactDetails
                                    )
                                }
                            }
                        }
                    }
                }
                }

                if (contactsUiState.railLabels.isNotEmpty()) {
                    CompactAlphabetFastScroller(
                        railLabels = contactsUiState.railLabels,
                        railStartIndexMap = contactsUiState.railStartIndexMap,
                        headerOffset = staticTopOffset,
                        onJumpToIndex = { targetIndex ->
                            scrollJumpJob?.cancel()
                            scrollJumpJob = coroutineScope.launch { listState.scrollToItem(targetIndex) }
                        },
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 20.dp, bottom = 84.dp)
                .size(54.dp)
                .clip(CircleShape)
                .background(Color.White)
                .border(0.5.dp, Color(0x18000000), CircleShape)
                .clickable(onClick = onCreateContactClick)
                .testTag("fab_add_contact"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = "Add Contact",
                tint = Color(0xFF141619),
                modifier = Modifier.size(26.dp)
            )
        }
    }

    if (showProfileDialog) {
        AlertDialog(
            onDismissRequest = { showProfileDialog = false },
            containerColor = Color.White,
            title = {
                Text("My Profile & Quick Tools", fontWeight = FontWeight.Medium)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (registeredSimNumbers.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = DialerGreenContainer.copy(alpha = 0.45f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("my_profile_registered_sims_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Registered Device Number(s)",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = DialerGreenDark
                                )
                                registeredSimNumbers.forEach { sim ->
                                    Text(
                                        text = if (sim.isManualFallback) {
                                            "${sim.phoneNumber} (${sim.carrierName})"
                                        } else {
                                            "SIM ${sim.slot} · ${sim.carrierName}: ${sim.phoneNumber}"
                                        },
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Color(0xFF141619)
                                    )
                                }
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFF5F6F8),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showProfileDialog = false
                                onOpenSpeedDialHub()
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Speed, contentDescription = null, tint = DialerGreenDark)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("Speed Dial, Noise DSP & Recordings", color = Color(0xFF141619))
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFF5F6F8),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showProfileDialog = false
                                onOpenTranslator()
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Translate, contentDescription = null, tint = DialerGreenDark)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("Live Voice Translator", color = DialerTextPrimary)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFF5F6F8),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showProfileDialog = false
                                onSyncClick()
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Sync, contentDescription = null, tint = DialerGreenDark)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("Refresh Device Contacts", color = Color(0xFF141619))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showProfileDialog = false }) {
                    Text("Close", color = DialerGreenDark)
                }
            }
        )
    }

    if (showGroupsDialog) {
        AlertDialog(
            onDismissRequest = { showGroupsDialog = false },
            containerColor = Color.White,
            title = {
                Text("My Groups (${contactsUiState.favorites.size} Starred)", fontWeight = FontWeight.Medium)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (contactsUiState.favorites.isEmpty() && contactsUiState.whitelisted.isEmpty()) {
                        Text(
                            text = "No contacts in Favorites or VIP Whitelist yet. Open any contact to star them.",
                            fontSize = 13.sp,
                            color = DialerTextSecondary
                        )
                    } else {
                        if (contactsUiState.favorites.isNotEmpty()) {
                            Text("Favorites", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = DialerGreenDark)
                            contactsUiState.favorites.take(6).forEach { fav ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            showGroupsDialog = false
                                            onOpenContactDetails(fav)
                                        }
                                        .padding(vertical = 6.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.Star, contentDescription = null, tint = Color(0xFFF9A800), modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(fav.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    IconButton(
                                        onClick = {
                                            showGroupsDialog = false
                                            onCallContact(fav)
                                        },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Filled.Call, contentDescription = "Call", tint = DialerGreen, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                        if (contactsUiState.whitelisted.isNotEmpty()) {
                            HorizontalDivider(color = DialerDivider)
                            Text("VIP Whitelist (${contactsUiState.whitelisted.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = DialerTextSecondary)
                            contactsUiState.whitelisted.take(4).forEach { vip ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            showGroupsDialog = false
                                            onOpenContactDetails(vip)
                                        }
                                        .padding(vertical = 6.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(vip.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showGroupsDialog = false }) {
                    Text("Close", color = DialerGreenDark)
                }
            }
        )
    }
}

@Composable
private fun ContactsSectionHeaderRow(label: String) {
    Text(
        text = label,
        style = ContactSectionHeaderStyle,
        modifier = ContactsSectionHeaderModifier
    )
}

@Composable
private fun ContactsListEntryRow(
    entry: ContactsListItem.ContactRow,
    onOpenContactDetails: (ContactEntity) -> Unit
) {
    val currentContact by rememberUpdatedState(entry.contact)
    val onRowClick = remember(onOpenContactDetails) {
        { onOpenContactDetails(currentContact) }
    }
    Row(
        modifier = ContactRowModifierBase
            .clickable(onClick = onRowClick)
            .padding(start = 20.dp, end = 34.dp)
            .testTag("contact_row_${entry.contact.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ContactAvatar(
            name = entry.contact.name,
            photoUri = entry.contact.photoUri,
            size = 42.dp,
            fontSizeSp = 18,
            showPersonGlyphIfSymbol = entry.isSymbolName,
            colorIndex = entry.colorIndex,
            precomputedInitial = entry.avatarInitial
        )
        Spacer(modifier = ContactAvatarGap)
        Text(
            text = entry.contact.name,
            style = ContactRowNameStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun CompactAlphabetFastScroller(
    railLabels: List<String>,
    railStartIndexMap: Map<String, Int>,
    headerOffset: Int,
    onJumpToIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var activeScrubLabel by remember { mutableStateOf<String?>(null) }
    var railHeightPx by remember { mutableIntStateOf(1) }

    BoxWithConstraints(
        modifier = modifier.padding(top = 6.dp, end = 6.dp, bottom = 148.dp)
    ) {
        val count = railLabels.size.coerceAtLeast(1)
        val perItemDp = maxHeight / count
        val itemSpacing = when {
            perItemDp >= 18.dp -> 4.dp
            perItemDp >= 15.dp -> 2.dp
            perItemDp >= 13.dp -> 1.dp
            else -> 0.dp
        }
        val fontSize = if (perItemDp < 13.dp) 9.sp else 10.sp
        val lineHeight = if (perItemDp < 13.dp) 10.sp else 12.sp

        Column(
            modifier = Modifier
                .width(24.dp)
                .onSizeChanged { railHeightPx = it.height.coerceAtLeast(1) }
                .pointerInput(railLabels, railStartIndexMap, headerOffset) {
                    detectTapGestures { offset ->
                        if (railLabels.isEmpty()) return@detectTapGestures
                        val idx = ((offset.y / railHeightPx) * railLabels.size)
                            .toInt()
                            .coerceIn(0, railLabels.lastIndex)
                        val lbl = railLabels[idx]
                        railStartIndexMap[lbl]?.let { onJumpToIndex(it + headerOffset) }
                    }
                }
                .pointerInput(railLabels, railStartIndexMap, headerOffset) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            if (railLabels.isEmpty()) return@detectVerticalDragGestures
                            val idx = ((offset.y / railHeightPx) * railLabels.size)
                                .toInt()
                                .coerceIn(0, railLabels.lastIndex)
                            val lbl = railLabels[idx]
                            activeScrubLabel = lbl
                            railStartIndexMap[lbl]?.let { onJumpToIndex(it + headerOffset) }
                        },
                        onVerticalDrag = { change, _ ->
                            if (railLabels.isEmpty()) return@detectVerticalDragGestures
                            val idx = ((change.position.y / railHeightPx) * railLabels.size)
                                .toInt()
                                .coerceIn(0, railLabels.lastIndex)
                            val lbl = railLabels[idx]
                            if (activeScrubLabel != lbl) {
                                activeScrubLabel = lbl
                                railStartIndexMap[lbl]?.let { onJumpToIndex(it + headerOffset) }
                            }
                        },
                        onDragEnd = { activeScrubLabel = null },
                        onDragCancel = { activeScrubLabel = null }
                    )
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(itemSpacing)
        ) {
            railLabels.forEachIndexed { idx, lbl ->
                val isFirstDots = idx == 0 && lbl == "..."
                val isActive = activeScrubLabel == lbl
                Text(
                    text = lbl,
                    fontSize = fontSize,
                    lineHeight = lineHeight,
                    fontWeight = if (isActive || isFirstDots) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isActive || isFirstDots) DialerGreen else Color(0xFF20242A)
                )
            }
        }

        activeScrubLabel?.let { lbl ->
            Surface(
                shape = CircleShape,
                color = DialerGreen,
                shadowElevation = 2.dp,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 28.dp)
                    .size(50.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = lbl,
                        color = Color.White,
                        fontSize = if (lbl == "...") 16.sp else 21.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedDialHubContent(
    contacts: List<ContactEntity>,
    recordings: List<File>,
    playingRecordingPath: String?,
    isDefaultDialer: Boolean,
    isCallScreeningActive: Boolean,
    settings: DialerSettingsState,
    onBackToContacts: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestDefaultDialer: () -> Unit,
    onRequestCallScreening: () -> Unit,
    onDialSpeedSlot: (Int) -> Unit,
    onOpenLiveTranslator: () -> Unit,
    onOpenNoiseLab: () -> Unit,
    onOpenSpeedDialSettings: () -> Unit,
    onTogglePlayRecording: (File) -> Unit,
    onDeleteRecording: (File) -> Unit,
    modifier: Modifier = Modifier
) {
    val assignedSpeedDials = remember(contacts) {
        contacts.filter { it.speedDialDigit != null }.sortedBy { it.speedDialDigit }
    }
    val speedListState = rememberLookaheadLazyListState(lookaheadCount = 3)
    LazyColumn(
        state = speedListState,
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "sd_header", contentType = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.tab_speed_dial),
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = DialerTextPrimary,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onBackToContacts) {
                    Text("Contacts", color = DialerGreenDark)
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = "Settings",
                        tint = DialerTextPrimary
                    )
                }
            }
        }

        if (!isDefaultDialer) {
            item(key = "sd_default_dialer", contentType = "banner") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onRequestDefaultDialer)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.PhoneForwarded, contentDescription = null, tint = DialerGreenDark)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Set as Default Phone App",
                                fontWeight = FontWeight.SemiBold,
                                color = DialerTextPrimary
                            )
                            Text(
                                text = "Handle live cellular calls, Caller ID, Voice Translator, and Recording directly",
                                fontSize = 12.sp,
                                color = DialerTextSecondary
                            )
                        }
                    }
                }
            }
        }

        if (!isCallScreeningActive) {
            item(key = "sd_call_screening", contentType = "banner") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onRequestCallScreening)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Shield, contentDescription = null, tint = DialerGreenDark)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Enable System Call Screening",
                                fontWeight = FontWeight.SemiBold,
                                color = DialerTextPrimary
                            )
                            Text(
                                text = "Automatically reject blacklisted & hidden spam numbers at OS level",
                                fontSize = 12.sp,
                                color = DialerTextSecondary
                            )
                        }
                    }
                }
            }
        }

        item(key = "sd_live_translator", contentType = "feature_card") {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = DialerGreenContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenLiveTranslator)
                    .testTag("ulife_start_ai_call")
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(DialerGreen),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Translate,
                            contentDescription = null,
                            tint = Color.White
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Real-Time Voice Translator",
                            style = MaterialTheme.typography.titleMedium,
                            color = DialerTextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Live bilingual speech translation (${settings.translatorOtherLanguage} ⇄ ${settings.translatorMyLanguage})",
                            style = MaterialTheme.typography.bodySmall,
                            color = DialerTextSecondary
                        )
                    }
                }
            }
        }

        item(key = "sd_noise_lab", contentType = "feature_card") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenNoiseLab)
                    .testTag("ulife_noise_lab")
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.GraphicEq,
                        contentDescription = null,
                        tint = DialerGreenDark,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Pure Voice Noise Isolation",
                            style = MaterialTheme.typography.titleMedium,
                            fontSize = 15.sp,
                            color = DialerTextPrimary
                        )
                        Text(
                            text = if (settings.aiNoiseReduction) {
                                "Active · ${settings.aiNoiseLevel.label} Spectral Filter"
                            } else {
                                "Off · Tap to configure & test live mic filtering"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = DialerTextSecondary
                        )
                    }
                }
            }
        }

        if (recordings.isNotEmpty()) {
            item(key = "sd_recordings_header", contentType = "section_header") {
                Text(
                    text = "Call Recordings (${recordings.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = DialerTextPrimary
                )
            }
            items(
                items = recordings,
                key = { it.absolutePath },
                contentType = { "recording_row" }
            ) { file ->
                val isPlaying = playingRecordingPath == file.absolutePath
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onTogglePlayRecording(file) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "Stop" else "Play",
                            tint = DialerGreenDark
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = file.name,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${(file.length() / 1024).coerceAtLeast(1)} KB · WAV Audio",
                                fontSize = 12.sp,
                                color = DialerTextSecondary
                            )
                        }
                        IconButton(onClick = { onDeleteRecording(file) }) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "Delete recording",
                                tint = DialerTextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }

        item(key = "sd_slots_header", contentType = "section_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Speed Dial (2–9)",
                    style = MaterialTheme.typography.titleMedium,
                    color = DialerTextPrimary,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onOpenSpeedDialSettings) {
                    Text("Configure", color = DialerGreen)
                }
            }
        }

        items(
            items = assignedSpeedDials,
            key = { "sd_${it.id}" },
            contentType = { "speed_dial_row" }
        ) { contact ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color.White,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { contact.speedDialDigit?.let(onDialSpeedSlot) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(DialerGreenContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = contact.speedDialDigit.toString(),
                            color = DialerGreenDark,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(contact.name, color = DialerTextPrimary, fontWeight = FontWeight.Medium)
                        Text(contact.phoneNumber, fontSize = 12.sp, color = DialerTextSecondary)
                    }
                    Icon(
                        imageVector = Icons.Filled.Call,
                        contentDescription = "Dial ${contact.name}",
                        tint = DialerGreen,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

private fun phoneNumbersMatchForInfo(a: String, b: String): Boolean {
    val da = a.filter(Char::isDigit)
    val db = b.filter(Char::isDigit)
    if (da.isEmpty() || db.isEmpty()) return a.trim() == b.trim()
    if (da == db) return true
    val minLen = minOf(da.length, db.length)
    if (minLen < 7) return false
    val suffixLen = minOf(10, minLen)
    return da.takeLast(suffixLen) == db.takeLast(suffixLen)
}

private val callInfoTimeFmt = ThreadLocal.withInitial {
    SimpleDateFormat("MMM d, h:mm a", Locale.getDefault())
}

private fun formatCallInfoTimestamp(timestampMillis: Long, fallback: String): String {
    if (timestampMillis <= 0L) return fallback
    val fmt = callInfoTimeFmt.get() ?: SimpleDateFormat("MMM d, h:mm a", Locale.getDefault())
    return fmt.format(Date(timestampMillis))
}

private fun formatCallInfoDuration(durationSeconds: Int): String {
    if (durationSeconds <= 0) return "0s"
    val hours = durationSeconds / 3600
    val mins = (durationSeconds % 3600) / 60
    val secs = durationSeconds % 60
    return when {
        hours > 0 -> "${hours}h ${mins}m ${secs}s"
        mins > 0 -> "${mins}m ${secs}s"
        else -> "${secs}s"
    }
}

@Composable
private fun CallInfoDialog(
    callLog: CallLogEntity,
    callerLogs: List<CallLogEntity>,
    unknownAnalysisState: UnknownIdAnalysisState,
    onDismiss: () -> Unit,
    onCall: () -> Unit,
    onCallEntry: (CallLogEntity) -> Unit,
    onDeleteEntry: (CallLogEntity) -> Unit,
    onAnalyzeAi: () -> Unit,
    onSaveContact: () -> Unit,
    onBlock: () -> Unit,
    onDelete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = {
            Column {
                Text(
                    text = callLog.contactName,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${callLog.phoneNumber} · ${callerLogs.size} call${if (callerLogs.size == 1) "" else "s"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = DialerTextSecondary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = DialerSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Call Log",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = DialerTextPrimary
                            )
                            Text(
                                text = "${callerLogs.size} total",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = DialerGreenDark
                            )
                        }

                        val historyListHeight = (callerLogs.size.coerceIn(1, 3) * 58).dp
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(historyListHeight)
                                .testTag("call_info_history_list"),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(
                                items = callerLogs,
                                key = { it.id },
                                contentType = { "call_info_row" }
                            ) { entry ->
                                val isMissed = entry.direction == CallDirection.MISSED.name
                                val dirLabel = when (entry.direction) {
                                    CallDirection.INCOMING.name -> "Incoming"
                                    CallDirection.OUTGOING.name -> "Outgoing"
                                    CallDirection.MISSED.name -> "Missed"
                                    else -> entry.direction.lowercase().replaceFirstChar { it.uppercase() }
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White)
                                        .clickable { onCallEntry(entry) }
                                        .padding(horizontal = 10.dp, vertical = 7.dp)
                                        .testTag("call_info_entry_${entry.id}"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CallDirectionHandsetIcon(
                                        direction = entry.direction,
                                        tint = if (isMissed) CallMissedRed else DialerGreenDark,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "$dirLabel · SIM ${entry.simSlot}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (isMissed) CallMissedRed else DialerTextPrimary
                                        )
                                        Text(
                                            text = formatCallInfoTimestamp(entry.timestampMillis, entry.formattedTime),
                                            style = TextStyle(fontSize = 11.sp, fontFeatureSettings = "tnum"),
                                            color = DialerTextSecondary
                                        )
                                    }
                                    Text(
                                        text = if (isMissed) "Missed" else formatCallInfoDuration(entry.durationSeconds),
                                        style = TextStyle(
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = if (isMissed) CallMissedRed else DialerTextSecondary
                                    )
                                    IconButton(
                                        onClick = { onDeleteEntry(entry) },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteOutline,
                                            contentDescription = "Delete call log entry",
                                            tint = DialerTextTertiary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                when (unknownAnalysisState) {
                    UnknownIdAnalysisState.Idle -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = DialerGreenContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onAnalyzeAi)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = null,
                                    tint = DialerGreenDark,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Look Up Caller ID",
                                    color = DialerGreenDark,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }

                    UnknownIdAnalysisState.Loading -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = DialerGreen,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Checking public Caller ID APIs...", fontSize = 13.sp)
                        }
                    }

                    is UnknownIdAnalysisState.Success -> {
                        val analysis = unknownAnalysisState.analysis
                        val badgeColor = when {
                            analysis.isLikelyFraud -> CallMissedRed
                            analysis.isLikelySpam -> Color(0xFFD97706)
                            else -> DialerGreenDark
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = DialerSurfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = analysis.callerName,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = DialerTextPrimary
                                )
                                Text(
                                    text = "${analysis.verdict} · ${analysis.category} (${analysis.riskScore}% risk)",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp,
                                    color = badgeColor
                                )
                                if (analysis.locationAndCarrier.isNotBlank()) {
                                    Text(
                                        text = analysis.locationAndCarrier,
                                        fontSize = 11.sp,
                                        color = DialerTextSecondary
                                    )
                                }
                                Text(
                                    text = analysis.confidenceNote,
                                    fontSize = 12.sp,
                                    color = DialerTextSecondary
                                )
                                if (analysis.sourcesChecked.isNotEmpty()) {
                                    Text(
                                        text = "Sources: ${analysis.sourcesChecked.joinToString(" · ")}",
                                        fontSize = 10.sp,
                                        color = DialerTextTertiary
                                    )
                                }
                            }
                        }
                    }

                    is UnknownIdAnalysisState.Error -> {
                        Text(
                            text = unknownAnalysisState.message,
                            fontSize = 12.sp,
                            color = CallMissedRed
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = onSaveContact) {
                        Text("Save", color = DialerTextPrimary)
                    }
                    TextButton(onClick = onBlock) {
                        Icon(
                            Icons.Filled.Block,
                            contentDescription = null,
                            tint = CallMissedRed,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Block", color = CallMissedRed)
                    }
                    TextButton(onClick = onDelete) {
                        Icon(
                            Icons.Filled.DeleteOutline,
                            contentDescription = null,
                            tint = DialerTextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Delete", color = DialerTextSecondary)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onCall,
                colors = ButtonDefaults.buttonColors(containerColor = DialerGreen)
            ) {
                Text("Call")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = DialerTextSecondary)
            }
        }
    )
}
