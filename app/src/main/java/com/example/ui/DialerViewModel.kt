package com.example.ui

import android.Manifest
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.telecom.CallAudioState
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.MainActivity
import com.example.ai.CallSummaryRepository
import com.example.ai.CallSummaryRequest
import com.example.ai.CallTranslationEngine
import com.example.ai.CallerRiskAnalysis
import com.example.ai.FreePublicAiSummaryRepository
import com.example.ai.NoiseProfileAdvice
import com.example.ai.PublicCallerIdClient
import com.example.audio.CallAudioRecorder
import com.example.audio.CallVoiceHelper
import com.example.audio.DialerFeedbackHelper
import com.example.audio.NoiseReductionEngine
import com.example.audio.NoiseReductionTelemetry
import com.example.audio.NoiseSuppressionLevel
import com.example.audio.RecordingPlaybackState
import com.example.audio.RecordingStartResult
import androidx.compose.runtime.Immutable
import com.example.data.cache.InstantLaunchCache
import com.example.data.local.BlockedHistoryEntity
import com.example.data.local.BlockedNumberEntity
import com.example.data.local.CallDirection
import com.example.data.local.CallLogEntity
import com.example.data.local.CallSummaryEntity
import com.example.data.local.ContactEntity
import com.example.data.local.DialerDatabase
import com.example.data.preferences.DialerSettingsState
import com.example.data.preferences.DialerSettingsStore
import com.example.data.preferences.VoiceExtrasPreset
import com.example.data.repository.ContactPhoneEntry
import com.example.data.repository.ContactRichDetails
import com.example.data.repository.DialerRepository
import com.example.data.repository.PhoneNumberCanonicalizer
import com.example.localcall.LocalCallClient
import com.example.localcall.LocalCallDirection
import com.example.localcall.LocalCallIpc
import com.example.localcall.LocalCallPhase
import com.example.localcall.LocalCallSetupPrompt
import com.example.localcall.LocalCallTransport
import com.example.localcall.LocalPeerDevice
import com.example.localcall.LocalPeerIdentity
import com.example.telecom.TelecomCallBridge
import com.example.telecom.TelecomCallStatus
import com.example.telecom.isAlive
import com.example.ui.components.T9Matcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val TAG = "DialerViewModel"

@Immutable
sealed interface ContactsListItem {
    val stableKey: String

    @Immutable
    data class SectionHeader(
        override val stableKey: String,
        val label: String
    ) : ContactsListItem

    @Immutable
    data class ContactRow(
        override val stableKey: String,
        val contact: ContactEntity,
        val isSymbolName: Boolean,
        val colorIndex: Int,
        val avatarInitial: String = contact.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    ) : ContactsListItem
}

@Immutable
data class ContactsTabUiState(
    val totalCount: Int = 0,
    val favorites: List<ContactEntity> = emptyList(),
    val whitelisted: List<ContactEntity> = emptyList(),
    val listItems: List<ContactsListItem> = emptyList(),
    val railLabels: List<String> = emptyList(),
    val railStartIndexMap: Map<String, Int> = emptyMap()
)

@Immutable
data class RecentsLogUiModel(
    val log: CallLogEntity,
    val compactDate: String,
    val normalizedPhone: String,
    val displayTitle: String = if (log.repeatCount > 1) "${log.contactName} (${log.repeatCount})" else log.contactName,
    val subtitleLabel: String = log.label.ifBlank { "Unknown" },
    val isMissed: Boolean = log.direction == CallDirection.MISSED.name
)

enum class MainTab {
    RECENTS,
    CONTACTS,
    SPEED_DIAL
}

enum class RecentsFilter {
    ALL,
    MISSED
}

enum class CallPhase {
    CALLING,
    CONNECTED
}

enum class TranslatorSpeaker {
    AUTO,
    OTHER_PERSON,
    ME
}

@Immutable
data class TranslationMessage(
    val id: Long,
    val speaker: TranslatorSpeaker,
    val originalText: String,
    val translatedText: String,
    val isSystemInfo: Boolean = false,
    val isFromRemotePeer: Boolean = false
)

@Immutable
data class TranslatorUiState(
    val messages: List<TranslationMessage> = listOf(
        TranslationMessage(
            id = 1L,
            speaker = TranslatorSpeaker.OTHER_PERSON,
            originalText = "",
            translatedText = "Live Call Translator ready. Start speaking — words are detected and translated automatically.",
            isSystemInfo = true
        )
    ),
    val isTranslating: Boolean = false,
    val activeSpeaker: TranslatorSpeaker = TranslatorSpeaker.AUTO,
    val streamingText: String = "",
    val isListeningMic: Boolean = false,
    val partialSpeechText: String = "",
    val livePartialTranslation: String = "",
    val detectedSpeakerLabel: String? = null,
    val engineMode: String = "Online + On-Device",
    val errorMessage: String? = null,
    val syncStatusLabel: String = "",
    val remoteLiveCaption: String? = null,
    val remoteLiveCaptionOriginal: String? = null
)

@Immutable
data class ActiveCallState(
    val contactName: String,
    val phoneNumber: String,
    val photoUri: String? = null,
    val simSlot: Int,
    val isHd: Boolean = true,
    val phase: CallPhase = CallPhase.CALLING,
    val durationSeconds: Int = 0,
    val isMuted: Boolean = false,
    val isOnHold: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isBluetooth: Boolean = false,
    val isWiredHeadset: Boolean = false,
    val audioRoute: Int = CallAudioState.ROUTE_EARPIECE,
    val supportedAudioRoutes: Int = CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER,
    val isRecording: Boolean = false,
    val recordingSeconds: Int = 0,
    val isDialpadOpen: Boolean = false,
    val dtmfDigits: String = "",
    val isTranslatorScreenOpen: Boolean = false,
    val isTranslatorActive: Boolean = false,
    val hasSecondCall: Boolean = false,
    val secondaryCallName: String? = null,
    val isConference: Boolean = false,
    val conferenceParticipantCount: Int = 0,
    val hasWaitingCall: Boolean = false,
    val waitingCallName: String? = null,
    val waitingCallNumber: String? = null,
    val canMergeCalls: Boolean = false,
    val canHold: Boolean = true,
    val isVideoCall: Boolean = false,
    val isLocalCall: Boolean = false,
    val isLocalVideoEnabled: Boolean = false,
    val isRemoteVideoEnabled: Boolean = false,
    val isFrontCamera: Boolean = true,
    val countryName: String? = null,
    val operatorName: String? = null
)

@Immutable
data class IncomingCallState(
    val callerName: String,
    val phoneNumber: String,
    val photoUri: String? = null,
    val tagLabel: String?,
    val simSlot: Int = 1,
    val isSpamOrFraud: Boolean = false,
    val locationAndCarrier: String? = null,
    val isSilenced: Boolean = false,
    val autoAnswerSecondsRemaining: Int? = null
)

sealed interface UnknownIdAnalysisState {
    data object Idle : UnknownIdAnalysisState
    data object Loading : UnknownIdAnalysisState
    data class Success(val analysis: CallerRiskAnalysis) : UnknownIdAnalysisState
    data class Error(val message: String) : UnknownIdAnalysisState
}

sealed interface NoiseAiAdviceState {
    data object Idle : NoiseAiAdviceState
    data object Loading : NoiseAiAdviceState
    data class Success(val advice: NoiseProfileAdvice) : NoiseAiAdviceState
    data class Error(val message: String) : NoiseAiAdviceState
}

class DialerViewModel(application: Application) : AndroidViewModel(application) {

    private val databaseDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DialerDatabase.getInstance(getApplication())
    }
    private val database: DialerDatabase get() = databaseDelegate.value

    private val repositoryDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DialerRepository(getApplication(), database.dialerDao())
    }
    private val repository: DialerRepository get() = repositoryDelegate.value

    private val settingsStoreDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DialerSettingsStore(getApplication())
    }
    private val settingsStore: DialerSettingsStore get() = settingsStoreDelegate.value

    private val translationEngineDelegate = lazy(LazyThreadSafetyMode.NONE) { CallTranslationEngine(application) }
    private val translationEngine: CallTranslationEngine get() = translationEngineDelegate.value
    private val noiseEngineDelegate = lazy(LazyThreadSafetyMode.NONE) { NoiseReductionEngine(application) }
    val noiseEngine: NoiseReductionEngine get() = noiseEngineDelegate.value
    private val audioRecorderDelegate = lazy(LazyThreadSafetyMode.NONE) { CallAudioRecorder(application) }
    private val audioRecorder: CallAudioRecorder get() = audioRecorderDelegate.value
    private val feedbackHelperDelegate = lazy(LazyThreadSafetyMode.NONE) { DialerFeedbackHelper(application) }
    private val feedbackHelper: DialerFeedbackHelper get() = feedbackHelperDelegate.value
    private val voiceHelperDelegate = lazy(LazyThreadSafetyMode.NONE) { CallVoiceHelper(application) }
    private val voiceHelper: CallVoiceHelper get() = voiceHelperDelegate.value
    private val callSummaryRepositoryDelegate = lazy(LazyThreadSafetyMode.NONE) { FreePublicAiSummaryRepository(application) }
    private val callSummaryRepository: CallSummaryRepository get() = callSummaryRepositoryDelegate.value

    private val localCallClientDelegate = lazy(LazyThreadSafetyMode.NONE) {
        LocalCallClient(application).also { client ->
            client.onLocalStatusMessage = { msg ->
                _statusBanner.value = msg
                if (msg.startsWith("Saved recording", ignoreCase = true)) {
                    refreshRecordings()
                }
            }
        }
    }
    private val localCallClient: LocalCallClient get() = localCallClientDelegate.value
    private val _localCallSetupPrompt = MutableStateFlow<LocalCallSetupPrompt?>(null)
    val localCallSetupPrompt: StateFlow<LocalCallSetupPrompt?> = _localCallSetupPrompt.asStateFlow()
    private val _registeredLocalPeers = MutableStateFlow<List<LocalPeerDevice>>(emptyList())
    val registeredLocalPeers: StateFlow<List<LocalPeerDevice>> = _registeredLocalPeers.asStateFlow()
    private val _registeredSimNumbers = MutableStateFlow<List<com.example.localcall.RegisteredSimNumber>>(
        InstantLaunchCache.cachedSimNumbers
    )
    val registeredSimNumbers: StateFlow<List<com.example.localcall.RegisteredSimNumber>> =
        _registeredSimNumbers.asStateFlow()
    private val _remoteVideoFrame = MutableStateFlow<ImageBitmap?>(null)
    val remoteVideoFrame: StateFlow<ImageBitmap?> = _remoteVideoFrame.asStateFlow()
    @Volatile
    private var localCallStreamsStarted: Boolean = false
    @Volatile
    private var lastMappedFromLocalCall: Boolean = false
    @Volatile
    private var localCallMicYielded: Boolean = false
    @Volatile
    private var lastCallConnectedAtMs: Long = 0L

    private val _settings = MutableStateFlow(InstantLaunchCache.cachedSettings ?: DialerSettingsState())
    val settings: StateFlow<DialerSettingsState> = _settings.asStateFlow()

    private val _initialPermissionsPrompted = MutableStateFlow<Boolean?>(
        InstantLaunchCache.cachedSettings?.initialPermissionsPrompted
    )
    val initialPermissionsPrompted: StateFlow<Boolean?> = _initialPermissionsPrompted.asStateFlow()

    var firstInstallPermissionFlowStarted: Boolean = false

    fun markInitialPermissionsPrompted() {
        ensureDataStreamsStarted()
        _initialPermissionsPrompted.value = true
        viewModelScope.launch {
            settingsStore.setInitialPermissionsPrompted(true)
        }
    }

    private val _callLogs = MutableStateFlow<List<CallLogEntity>>(InstantLaunchCache.cachedRecents)
    val callLogs: StateFlow<List<CallLogEntity>> = _callLogs.asStateFlow()

    private val _contacts = MutableStateFlow<List<ContactEntity>>(emptyList())
    val contacts: StateFlow<List<ContactEntity>> = _contacts.asStateFlow()

    private val _blockedNumbers = MutableStateFlow<List<BlockedNumberEntity>>(emptyList())
    val blockedNumbers: StateFlow<List<BlockedNumberEntity>> = _blockedNumbers.asStateFlow()

    val blockedHistory: StateFlow<List<BlockedHistoryEntity>> by lazy(LazyThreadSafetyMode.NONE) {
        repository.blockedHistory
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    }

    val callSummaries: StateFlow<List<CallSummaryEntity>> by lazy(LazyThreadSafetyMode.NONE) {
        repository.callSummaries
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    }

    private val _isGeneratingSummary = MutableStateFlow(false)
    val isGeneratingSummary: StateFlow<Boolean> = _isGeneratingSummary.asStateFlow()

    private val _hasContactsPermState = MutableStateFlow(true)
    val hasContactsPermState: StateFlow<Boolean> = _hasContactsPermState.asStateFlow()

    private val _hasCallLogPermState = MutableStateFlow(true)
    val hasCallLogPermState: StateFlow<Boolean> = _hasCallLogPermState.asStateFlow()

    @Volatile
    private var dataStreamsStarted: Boolean = false
    private val streamStartLock = Any()

    private fun ensureDataStreamsStarted() {
        if (dataStreamsStarted) return
        synchronized(streamStartLock) {
            if (dataStreamsStarted) return
            dataStreamsStarted = true
        }
        viewModelScope.launch(Dispatchers.IO) {
            launch {
                settingsStore.settingsFlow.collect { s ->
                    InstantLaunchCache.cachedSettings = s
                    _settings.value = s
                    _initialPermissionsPrompted.value = s.initialPermissionsPrompted
                    TelecomCallBridge.setProximitySensorEnabled(s.proximitySensorEnabled)
                    val isFullscreenCallerId =
                        s.callerIdDisplayMode == com.example.data.preferences.CallerIdDisplayMode.FULLSCREEN
                    TelecomCallBridge.setFullscreenCallerIdPreferred(isFullscreenCallerId)
                    if (localCallClientDelegate.isInitialized()) {
                        localCallClient.updateFullscreenCallerId(isFullscreenCallerId)
                        localCallClient.updateNoiseConfig(
                            enabled = s.aiNoiseReduction,
                            level = s.aiNoiseLevel,
                            preset = s.aiVoiceExtrasPreset
                        )
                    }
                    if (noiseEngineDelegate.isInitialized()) {
                        noiseEngine.setVoicePreset(s.aiVoiceExtrasPreset)
                        noiseEngine.setSuppressionLevel(s.aiNoiseLevel)
                        noiseEngine.setNoiseReductionEnabled(s.aiNoiseReduction)
                    }
                }
            }
            launch {
                val cachedSims = InstantLaunchCache.cachedSimNumbers.ifEmpty {
                    LocalPeerIdentity.getRegisteredSimNumbers(getApplication()).also {
                        if (it.isNotEmpty()) InstantLaunchCache.cachedSimNumbers = it
                    }
                }
                if (cachedSims.isNotEmpty() && _registeredSimNumbers.value.isEmpty()) {
                    _registeredSimNumbers.value = cachedSims
                }
            }
            launch {
                repository.callLogs.collect { logs ->
                    _callLogs.value = logs
                    InstantLaunchCache.saveRecentsSnapshot(getApplication(), logs)
                }
            }
            launch {
                repository.contacts.collect { _contacts.value = it }
            }
            launch {
                repository.blockedNumbers.collect { _blockedNumbers.value = it }
            }
        }
    }

    val noiseTelemetry: StateFlow<NoiseReductionTelemetry> get() = noiseEngine.telemetry

    private val _selectedTab = MutableStateFlow(MainTab.RECENTS)
    val selectedTab: StateFlow<MainTab> = _selectedTab.asStateFlow()

    private val _recentsFilter = MutableStateFlow(RecentsFilter.ALL)
    val recentsFilter: StateFlow<RecentsFilter> = _recentsFilter.asStateFlow()

    private val _isDialpadVisible = MutableStateFlow(true)
    val isDialpadVisible: StateFlow<Boolean> = _isDialpadVisible.asStateFlow()

    private val _dialedDigits = MutableStateFlow("")
    val dialedDigits: StateFlow<String> = _dialedDigits.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _isSearchActive = MutableStateFlow(false)
    val isSearchActive: StateFlow<Boolean> = _isSearchActive.asStateFlow()

    private val _isVoiceSearching = MutableStateFlow(false)
    val isVoiceSearching: StateFlow<Boolean> = _isVoiceSearching.asStateFlow()

    private val _activeCall = MutableStateFlow<ActiveCallState?>(null)
    val activeCall: StateFlow<ActiveCallState?> = _activeCall.asStateFlow()

    private val _incomingCall = MutableStateFlow<IncomingCallState?>(null)
    val incomingCall: StateFlow<IncomingCallState?> = _incomingCall.asStateFlow()

    private val _isStandaloneTranslatorOpen = MutableStateFlow(false)
    val isStandaloneTranslatorOpen: StateFlow<Boolean> = _isStandaloneTranslatorOpen.asStateFlow()

    private val _translatorState = MutableStateFlow(TranslatorUiState())
    val translatorState: StateFlow<TranslatorUiState> = _translatorState.asStateFlow()

    private val _unknownAnalysisState = MutableStateFlow<UnknownIdAnalysisState>(UnknownIdAnalysisState.Idle)
    val unknownAnalysisState: StateFlow<UnknownIdAnalysisState> = _unknownAnalysisState.asStateFlow()

    private val _noiseAiAdviceState = MutableStateFlow<NoiseAiAdviceState>(NoiseAiAdviceState.Idle)
    val noiseAiAdviceState: StateFlow<NoiseAiAdviceState> = _noiseAiAdviceState.asStateFlow()

    private val _recordings = MutableStateFlow<List<File>>(emptyList())
    val recordings: StateFlow<List<File>> = _recordings.asStateFlow()

    private val _playingRecordingPath = MutableStateFlow<String?>(null)
    val playingRecordingPath: StateFlow<String?> = _playingRecordingPath.asStateFlow()

    private val _recordingPlaybackState = MutableStateFlow(RecordingPlaybackState())
    val recordingPlaybackState: StateFlow<RecordingPlaybackState> = _recordingPlaybackState.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _postCallUnknownPopup = MutableStateFlow<String?>(null)
    val postCallUnknownPopup: StateFlow<String?> = _postCallUnknownPopup.asStateFlow()

    private val _isDefaultDialerState = MutableStateFlow(true)
    val isDefaultDialerState: StateFlow<Boolean> = _isDefaultDialerState.asStateFlow()

    private val _isCallScreeningState = MutableStateFlow(true)
    val isCallScreeningState: StateFlow<Boolean> = _isCallScreeningState.asStateFlow()

    private val _activeSimCountState = MutableStateFlow(1)
    val activeSimCountState: StateFlow<Int> = _activeSimCountState.asStateFlow()

    private val _identifiedCallers = MutableStateFlow<Map<String, CallerRiskAnalysis>>(emptyMap())
    val identifiedCallers: StateFlow<Map<String, CallerRiskAnalysis>> = _identifiedCallers.asStateFlow()

    private val _selectedContactId = MutableStateFlow<Long?>(null)
    private val _activeContactForInfo = MutableStateFlow<ContactEntity?>(null)
    val activeContactForInfo: StateFlow<ContactEntity?> = _activeContactForInfo.asStateFlow()
    private var contactInfoObserverJob: Job? = null

    private val _activeContactDetails = MutableStateFlow(ContactRichDetails())
    val activeContactDetails: StateFlow<ContactRichDetails> = _activeContactDetails.asStateFlow()

    private val _editingContactTarget = MutableStateFlow<ContactEntity?>(null)
    val editingContactTarget: StateFlow<ContactEntity?> = _editingContactTarget.asStateFlow()

    private val _editPrefillNumber = MutableStateFlow("")
    val editPrefillNumber: StateFlow<String> = _editPrefillNumber.asStateFlow()

    private val deduplicatedContactsFlow = contacts
        .map { PhoneNumberCanonicalizer.deduplicateContacts(it) }
        .flowOn(Dispatchers.Default)

    val contactsTabUiState: StateFlow<ContactsTabUiState> = combine(deduplicatedContactsFlow, _searchQuery) { list, query ->
        val trimmed = query.trim()
        val filtered = if (trimmed.isEmpty()) {
            list
        } else {
            list.filter {
                it.name.contains(trimmed, ignoreCase = true) ||
                    it.phoneNumber.contains(trimmed, ignoreCase = true)
            }
        }
        val favorites = list.filter { it.isFavorite }
        val whitelisted = list.filter { it.isWhitelisted }

        fun sectionForName(name: String): String {
            val ch = name.trim().firstOrNull() ?: return "..."
            val up = ch.uppercaseChar()
            return when {
                up in 'A'..'Z' -> up.toString()
                ch.isLetter() -> ch.toString()
                else -> "..."
            }
        }

        fun sortBucket(section: String): Int = when {
            section == "..." -> 0
            section.length == 1 && section[0] in 'A'..'Z' -> 1
            else -> 2
        }

        class SortableContact(
            val contact: ContactEntity,
            val section: String,
            val bucket: Int,
            val lowerName: String,
            val isSymbolName: Boolean,
            val avatarInitial: String
        )

        val defaultLocale = Locale.getDefault()
        val sortable = ArrayList<SortableContact>(filtered.size)
        for (c in filtered) {
            val trimmedName = c.name.trim()
            val firstChar = trimmedName.firstOrNull()
            val sec = sectionForName(trimmedName)
            val isSymbol = firstChar == null || !firstChar.isLetter()
            sortable.add(
                SortableContact(
                    contact = c,
                    section = sec,
                    bucket = sortBucket(sec),
                    lowerName = trimmedName.lowercase(defaultLocale),
                    isSymbolName = isSymbol,
                    avatarInitial = if (isSymbol || firstChar == null) "" else firstChar.uppercaseChar().toString()
                )
            )
        }

        sortable.sortWith { a, b ->
            val bucketCmp = a.bucket.compareTo(b.bucket)
            if (bucketCmp != 0) return@sortWith bucketCmp
            val secCmp = a.section.compareTo(b.section)
            if (secCmp != 0) return@sortWith secCmp
            a.lowerName.compareTo(b.lowerName)
        }

        val itemsList = ArrayList<ContactsListItem>(sortable.size + 28)
        val railLabels = ArrayList<String>(28)
        val indexMap = LinkedHashMap<String, Int>(28)
        var lastSection: String? = null

        for (entry in sortable) {
            val c = entry.contact
            val section = entry.section
            if (section != lastSection) {
                lastSection = section
                if (!indexMap.containsKey(section)) {
                    indexMap[section] = itemsList.size
                    railLabels.add(section)
                }
                itemsList.add(
                    ContactsListItem.SectionHeader(
                        stableKey = "sec_$section",
                        label = section
                    )
                )
            }
            val colorIdx = kotlin.math.abs(c.name.hashCode())
            itemsList.add(
                ContactsListItem.ContactRow(
                    stableKey = "contact_${c.id}",
                    contact = c,
                    isSymbolName = entry.isSymbolName,
                    colorIndex = colorIdx,
                    avatarInitial = entry.avatarInitial
                )
            )
        }

        ContactsTabUiState(
            totalCount = list.size,
            favorites = favorites,
            whitelisted = whitelisted,
            listItems = itemsList,
            railLabels = railLabels,
            railStartIndexMap = indexMap
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ContactsTabUiState())

    private val recentsTimeFmt = ThreadLocal.withInitial { SimpleDateFormat("h:mm a", Locale.getDefault()) }
    private val recentsDateFmt = ThreadLocal.withInitial { SimpleDateFormat("M/d", Locale.getDefault()) }

    private data class IndexedRecentLog(
        val uiModel: RecentsLogUiModel,
        val t9NameDigits: String
    )

    private data class IndexedContact(
        val contact: ContactEntity,
        val phoneDigits: String,
        val t9NameDigits: String
    )

    private val baseRecentsLogsFlow = combine(
        callLogs,
        _recentsFilter,
        deduplicatedContactsFlow
    ) { logs, filter, savedContacts ->
        if (logs.isEmpty()) return@combine emptyList()
        val consolidated = PhoneNumberCanonicalizer.consolidateCallLogs(
            logs = logs,
            contacts = savedContacts,
            missedOnly = (filter == RecentsFilter.MISSED)
        )
        if (consolidated.isEmpty()) return@combine emptyList()

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayStartMs = cal.timeInMillis
        val todayEndMs = todayStartMs + 86_400_000L
        val timeFmt = recentsTimeFmt.get() ?: SimpleDateFormat("h:mm a", Locale.getDefault())
        val dateFmt = recentsDateFmt.get() ?: SimpleDateFormat("M/d", Locale.getDefault())
        val reusableDate = Date()

        val out = ArrayList<IndexedRecentLog>(consolidated.size)
        for (group in consolidated) {
            val item = group.representative
            val compact = if (item.timestampMillis > 0L) {
                reusableDate.time = item.timestampMillis
                if (item.timestampMillis in todayStartMs until todayEndMs) {
                    timeFmt.format(reusableDate)
                } else {
                    dateFmt.format(reusableDate)
                }
            } else {
                item.formattedTime
            }
            val isMissed = item.direction == CallDirection.MISSED.name
            val displayTitle = if (group.totalCount > 1) {
                "${group.resolvedName} (${group.totalCount})"
            } else {
                group.resolvedName
            }
            out.add(
                IndexedRecentLog(
                    uiModel = RecentsLogUiModel(
                        log = item,
                        compactDate = compact,
                        normalizedPhone = group.normalizedDigits,
                        displayTitle = displayTitle,
                        subtitleLabel = item.label.ifBlank { "Unknown" },
                        isMissed = isMissed
                    ),
                    t9NameDigits = T9Matcher.toT9Digits(group.resolvedName)
                )
            )
        }
        out
    }.flowOn(Dispatchers.Default)

    @OptIn(FlowPreview::class)
    private val activeFilterQueryFlow = combine(_dialedDigits, _searchQuery) { digits, query ->
        if (digits.isNotBlank()) digits else query
    }
        .distinctUntilChanged()
        .debounce { q -> if (q.isEmpty()) 0L else 35L }

    val recentsLogsUiState: StateFlow<List<RecentsLogUiModel>> = combine(
        baseRecentsLogsFlow,
        activeFilterQueryFlow
    ) { indexedLogs, activeFilterQuery ->
        if (indexedLogs.isEmpty()) return@combine emptyList()
        if (activeFilterQuery.isBlank()) {
            return@combine indexedLogs.map { it.uiModel }
        }
        val queryDigits = activeFilterQuery.filter { it in '0'..'9' }
        val out = ArrayList<RecentsLogUiModel>(indexedLogs.size.coerceAtMost(64))
        for (entry in indexedLogs) {
            val item = entry.uiModel.log
            val matchesQuery = item.contactName.contains(activeFilterQuery, ignoreCase = true) ||
                (queryDigits.isNotEmpty() && entry.uiModel.normalizedPhone.contains(queryDigits)) ||
                item.phoneNumber.contains(activeFilterQuery, ignoreCase = true) ||
                (queryDigits.isNotEmpty() && entry.t9NameDigits.contains(queryDigits))
            if (matchesQuery) {
                out.add(entry.uiModel)
            }
        }
        out
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val unknownRecentNumbers: StateFlow<List<String>> = combine(callLogs, deduplicatedContactsFlow) { logs, saved ->
        val contactIndex = PhoneNumberCanonicalizer.buildContactPhoneIndex(saved)
        val seenBuckets = HashMap<String, MutableList<String>>(32)
        val result = ArrayList<String>(32)
        for (log in logs) {
            val num = log.phoneNumber.trim()
            if (PhoneNumberCanonicalizer.digitsOnly(num).isEmpty()) continue
            if (PhoneNumberCanonicalizer.findMatchingContact(num, contactIndex) != null) continue
            val bucket = PhoneNumberCanonicalizer.bucketKey(num)
            val seen = seenBuckets.getOrPut(bucket) { ArrayList(2) }
            if (seen.none { PhoneNumberCanonicalizer.numbersMatch(it, num) }) {
                seen.add(num)
                result.add(num)
            }
        }
        result
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val indexedContactsFlow = deduplicatedContactsFlow
        .map { list ->
            list.map { c ->
                IndexedContact(
                    contact = c,
                    phoneDigits = PhoneNumberCanonicalizer.digitsOnly(c.phoneNumber),
                    t9NameDigits = T9Matcher.toT9Digits(c.name)
                )
            }
        }
        .flowOn(Dispatchers.Default)
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), replay = 1)

    @OptIn(FlowPreview::class)
    private val debouncedDialDigitsFlow = _dialedDigits
        .map { it.filter { ch -> ch in '0'..'9' } }
        .distinctUntilChanged()
        .debounce { clean -> if (clean.isEmpty()) 0L else 30L }

    @OptIn(ExperimentalCoroutinesApi::class)
    val t9MatchedContacts: StateFlow<List<ContactEntity>> = debouncedDialDigitsFlow
        .flatMapLatest { clean ->
            if (clean.isEmpty()) {
                flowOf(emptyList())
            } else {
                indexedContactsFlow.map { indexedList ->
                    val matches = ArrayList<ContactEntity>(16)
                    for (entry in indexedList) {
                        if (entry.phoneDigits.contains(clean) || entry.t9NameDigits.contains(clean)) {
                            matches.add(entry.contact)
                            if (matches.size >= 30) break
                        }
                    }
                    matches
                }
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var callTimerJob: Job? = null
    private var incomingLookupJob: Job? = null
    private var autoAnswerJob: Job? = null
    private var intentSeededIncomingWatchdogJob: Job? = null
    private val _localCallSessionSyncEpoch = MutableStateFlow(0)
    val localCallSessionSyncEpoch: StateFlow<Int> = _localCallSessionSyncEpoch.asStateFlow()
    private var translationJob: Job? = null
    private var partialTranslationJob: Job? = null
    private var continuousRestartJob: Job? = null
    private var continuousListeningActive: Boolean = false
    @Volatile
    private var postLaunchStarted: Boolean = false
    @Volatile
    private var queuedPartialSource: String = ""
    @Volatile
    private var queuedPartialSpeaker: TranslatorSpeaker = TranslatorSpeaker.AUTO
    private var lastPartialSource: String = ""
    private var lastPartialTranslated: String = ""
    private var lastPartialDetectedSpeaker: TranslatorSpeaker = TranslatorSpeaker.OTHER_PERSON
    private var pendingRecordOnAnswer: Boolean = false
    private var pendingSpeakerOnAnswer: Boolean = false
    private var pausedNoiseForTranslator: Boolean = false
    private val liveTranslationSyncDelegate = lazy(LazyThreadSafetyMode.NONE) {
        com.example.ai.LiveTranslationSyncBridge()
    }
    private val liveTranslationSync: com.example.ai.LiveTranslationSyncBridge get() = liveTranslationSyncDelegate.value
    private var lastSyncedCarrierNumber: String = ""
    private var carrierTranslationSyncStarted: Boolean = false

    init {
        // Start Room + DataStore background IO collectors immediately without blocking main thread
        ensureDataStreamsStarted()
        // Observe ONLY real Android Telecom InCallService call lifecycle on launch
        viewModelScope.launch {
            TelecomCallBridge.snapshot.collect { snap ->
                if (snap == null) {
                    if (localCallClientDelegate.isInitialized() && localCallClient.session.value != null) {
                        return@collect
                    }
                    autoAnswerJob?.cancel()
                    autoAnswerJob = null
                    if (feedbackHelperDelegate.isInitialized()) {
                        feedbackHelper.stopFlashForIncomingCall()
                    }
                    _incomingCall.value = null
                    _activeCall.value?.let { finalizeCarrierCallSession(it) }
                    return@collect
                }
                if (localCallClientDelegate.isInitialized() && localCallClient.session.value != null) {
                    localCallClient.endLocalCall()
                }
                ensureDataStreamsStarted()

                val matchedContact = contacts.value.firstOrNull {
                    numbersMatch(it.phoneNumber, snap.phoneNumber)
                }
                val resolvedName = matchedContact?.name ?: snap.callerDisplayName

                when (snap.status) {
                    TelecomCallStatus.RINGING -> {
                        val s = settings.value
                        val normNum = normalizeNumber(snap.phoneNumber)
                        val cachedAnalysis = _identifiedCallers.value[normNum]
                        val fastLookup = if (matchedContact == null && s.intelligentIdentification) {
                            PublicCallerIdClient.lookupFastLocal(getApplication(), snap.phoneNumber)
                        } else {
                            null
                        }
                        val initialTag = when {
                            matchedContact != null -> matchedContact.tagLabel
                            cachedAnalysis != null -> {
                                if (cachedAnalysis.isLikelyFraud) "Fraud Risk · ${cachedAnalysis.category}"
                                else if (cachedAnalysis.isLikelySpam) "Spammer · ${cachedAnalysis.category}"
                                else cachedAnalysis.category
                            }
                            fastLookup?.matchedAiRobocallBlacklist == true -> "Robocall / AI Spam"
                            fastLookup?.matchedCommunitySpamBlacklist == true -> "Spammer · Public DB"
                            fastLookup?.metadata?.isHighRiskLineType == true -> "${fastLookup.metadata.lineType} · Unknown"
                            s.intelligentIdentification -> "Identifying..."
                            else -> null
                        }
                        val initialSpamOrFraud = (cachedAnalysis?.isLikelySpam == true || cachedAnalysis?.isLikelyFraud == true) ||
                            (fastLookup?.isInAnyPublicSpamList == true)
                        val initialName = cachedAnalysis?.callerName?.takeIf {
                            it.isNotBlank() && !it.equals("Unknown Caller", ignoreCase = true)
                        } ?: resolvedName

                        val prevIncoming = _incomingCall.value
                        val sameIncomingCaller = prevIncoming != null && normalizeNumber(prevIncoming.phoneNumber) == normNum
                        _incomingCall.value = IncomingCallState(
                            callerName = initialName,
                            phoneNumber = snap.phoneNumber,
                            photoUri = matchedContact?.photoUri,
                            tagLabel = initialTag,
                            simSlot = snap.simSlot.coerceIn(1, 2),
                            isSpamOrFraud = initialSpamOrFraud,
                            locationAndCarrier = cachedAnalysis?.locationAndCarrier?.ifBlank { null }
                                ?: fastLookup?.metadata?.summaryLocationAndCarrier(),
                            isSilenced = if (sameIncomingCaller && prevIncoming != null) prevIncoming.isSilenced else false,
                            autoAnswerSecondsRemaining = if (sameIncomingCaller && prevIncoming != null) prevIncoming.autoAnswerSecondsRemaining else null
                        )
                        if (s.intelligentIdentification && matchedContact == null && cachedAnalysis == null && snap.phoneNumber.isNotBlank()) {
                            identifyIncomingCallerAsync(snap.phoneNumber, resolvedName)
                        }
                        if (s.flashForCalls && _incomingCall.value?.isSilenced != true) {
                            feedbackHelper.startFlashForIncomingCall()
                        }
                        val autoAnswerAllowed = when (s.aiAutoAnswerMode) {
                            "Contacts Only" -> matchedContact != null
                            "Trusted Only" -> matchedContact?.isWhitelisted == true || matchedContact?.isFavorite == true
                            else -> true
                        }
                        if (s.aiAutoAnswerEnabled && !initialSpamOrFraud && autoAnswerAllowed) {
                            if (!sameIncomingCaller && autoAnswerJob?.isActive != true) {
                                startAutoAnswerCountdown(snap.phoneNumber, s.aiAutoAnswerDelaySeconds)
                            }
                        } else {
                            autoAnswerJob?.cancel()
                            autoAnswerJob = null
                            _incomingCall.value = _incomingCall.value?.copy(autoAnswerSecondsRemaining = null)
                        }
                    }

                    TelecomCallStatus.DIALING -> {
                        autoAnswerJob?.cancel()
                        autoAnswerJob = null
                        _incomingCall.value = null
                        val existing = _activeCall.value
                        _activeCall.value = ActiveCallState(
                            contactName = resolvedName,
                            phoneNumber = snap.phoneNumber,
                            photoUri = matchedContact?.photoUri,
                            simSlot = snap.simSlot.coerceIn(1, 2),
                            isHd = settings.value.volteHdVoiceEnabled,
                            phase = CallPhase.CALLING,
                            isMuted = snap.isMuted,
                            isSpeakerOn = snap.isSpeaker,
                            isBluetooth = snap.isBluetooth,
                            isWiredHeadset = snap.isWiredHeadset,
                            audioRoute = snap.audioRoute,
                            supportedAudioRoutes = snap.supportedAudioRoutes,
                            isRecording = existing?.isRecording ?: false,
                            recordingSeconds = existing?.recordingSeconds ?: 0,
                            isDialpadOpen = existing?.isDialpadOpen ?: false,
                            dtmfDigits = existing?.dtmfDigits.orEmpty(),
                            isTranslatorScreenOpen = existing?.isTranslatorScreenOpen ?: false,
                            isTranslatorActive = existing?.isTranslatorActive ?: false,
                            hasSecondCall = snap.hasSecondCall,
                            secondaryCallName = snap.secondaryCallName,
                            isConference = snap.isConference,
                            conferenceParticipantCount = snap.conferenceParticipantCount,
                            hasWaitingCall = snap.hasWaitingCall,
                            waitingCallName = snap.waitingCallName,
                            waitingCallNumber = snap.waitingCallNumber,
                            canMergeCalls = snap.canMergeCalls,
                            canHold = snap.canHold,
                            isVideoCall = snap.isVideoCall,
                            countryName = snap.countryName,
                            operatorName = snap.operatorName
                        )
                    }

                    TelecomCallStatus.ACTIVE, TelecomCallStatus.HOLDING -> {
                        autoAnswerJob?.cancel()
                        autoAnswerJob = null
                        feedbackHelper.stopFlashForIncomingCall()
                        _incomingCall.value = null
                        val existing = _activeCall.value
                        val wasConnected = existing?.phase == CallPhase.CONNECTED
                        val elapsedSecs = if (snap.connectTimeMillis > 0L) {
                            ((System.currentTimeMillis() - snap.connectTimeMillis) / 1000L)
                                .toInt()
                                .coerceAtLeast(0)
                        } else {
                            existing?.durationSeconds ?: 0
                        }
                        _activeCall.value = (existing ?: ActiveCallState(
                            contactName = resolvedName,
                            phoneNumber = snap.phoneNumber,
                            photoUri = matchedContact?.photoUri,
                            simSlot = snap.simSlot.coerceIn(1, 2)
                        )).copy(
                            contactName = resolvedName,
                            phoneNumber = snap.phoneNumber,
                            photoUri = matchedContact?.photoUri,
                            simSlot = snap.simSlot.coerceIn(1, 2),
                            phase = CallPhase.CONNECTED,
                            durationSeconds = elapsedSecs,
                            isOnHold = snap.status == TelecomCallStatus.HOLDING,
                            isMuted = snap.isMuted,
                            isSpeakerOn = snap.isSpeaker,
                            isBluetooth = snap.isBluetooth,
                            isWiredHeadset = snap.isWiredHeadset,
                            audioRoute = snap.audioRoute,
                            supportedAudioRoutes = snap.supportedAudioRoutes,
                            hasSecondCall = snap.hasSecondCall,
                            secondaryCallName = snap.secondaryCallName,
                            isConference = snap.isConference,
                            conferenceParticipantCount = snap.conferenceParticipantCount,
                            hasWaitingCall = snap.hasWaitingCall,
                            waitingCallName = snap.waitingCallName,
                            waitingCallNumber = snap.waitingCallNumber,
                            canMergeCalls = snap.canMergeCalls,
                            canHold = snap.canHold,
                            isVideoCall = snap.isVideoCall,
                            isLocalCall = false,
                            isLocalVideoEnabled = false,
                            isRemoteVideoEnabled = false,
                            countryName = snap.countryName,
                            operatorName = snap.operatorName
                        )
                        if (!wasConnected) {
                            lastCallConnectedAtMs = System.currentTimeMillis()
                            feedbackHelper.stopAllIncomingAlerts()
                            onCallConnectedSideEffects()
                        }
                        ensureCarrierTranslationSyncFor(snap.phoneNumber)
                    }

                    TelecomCallStatus.DISCONNECTED -> {
                        autoAnswerJob?.cancel()
                        autoAnswerJob = null
                        feedbackHelper.stopFlashForIncomingCall()
                        _incomingCall.value = null
                        _activeCall.value?.let { finalizeCarrierCallSession(it) }
                    }

                    TelecomCallStatus.NONE -> Unit
                }
            }
        }
    }

    fun onFirstFrameRendered() {
        if (postLaunchStarted) return
        postLaunchStarted = true
        ensureDataStreamsStarted()
        viewModelScope.launch(Dispatchers.IO) {
            refreshPermissionStatesSync()
            refreshSystemRolesSync()
            delay(120L)
            if (_hasContactsPermState.value || _hasCallLogPermState.value) {
                repository.syncDeviceContactsAndLogs()
            }
            delay(250L)
            if (settings.value.dialpadTouchTones) {
                feedbackHelper.warmUpToneGeneratorAsync()
            }
            ensureLocalCallEngineStarted()
        }
    }

    private fun ensureLocalCallEngineStarted() {
        val client = localCallClient
        val s = settings.value
        client.updateFlashForCalls(s.flashForCalls)
        client.updateFullscreenCallerId(s.callerIdDisplayMode == com.example.data.preferences.CallerIdDisplayMode.FULLSCREEN)
        client.updateNoiseConfig(
            enabled = s.aiNoiseReduction,
            level = s.aiNoiseLevel,
            preset = s.aiVoiceExtrasPreset
        )
        val autoRegistered = autoRegisterSimNumbersSync()
        val selfNumbers = autoRegistered.map { it.phoneNumber }.ifEmpty {
            listOfNotNull(
                settings.value.myPhoneNumber.takeIf { it.isNotBlank() },
                LocalPeerIdentity.getSelfPhoneNumber(getApplication()).takeIf { it.isNotBlank() }
            )
        }
        if (selfNumbers.isNotEmpty()) {
            client.setSelfPhoneNumbers(selfNumbers)
        }
        client.startPassiveListeners(keepBackgroundAlive = s.localCallBackgroundService)
        if (localCallStreamsStarted) return
        localCallStreamsStarted = true
        viewModelScope.launch {
            launch {
                client.setupPrompt.collect { prompt ->
                    _localCallSetupPrompt.value = prompt
                }
            }
            launch {
                client.registeredPeers.collect { peers ->
                    _registeredLocalPeers.value = peers
                }
            }
            launch {
                client.remoteVideoFrame.collect { frame ->
                    _remoteVideoFrame.value = frame
                }
            }
            launch {
                client.remoteTranslations.collect { packet ->
                    handleRemoteTranslationPacket(packet)
                }
            }
            launch {
                client.sessionSyncEpoch.collect { epoch ->
                    _localCallSessionSyncEpoch.value = epoch
                }
            }
            launch {
                client.session.collect { localSession ->
                    if (TelecomCallBridge.snapshot.value.isAlive()) return@collect
                    if (localSession == null) {
                        intentSeededIncomingWatchdogJob?.cancel()
                        intentSeededIncomingWatchdogJob = null
                        pendingSpeakerOnAnswer = false
                        _remoteVideoFrame.value = null
                        if (lastMappedFromLocalCall) {
                            lastMappedFromLocalCall = false
                            _incomingCall.value = null
                            _activeCall.value?.let { finalizeEndedLocalCallSession(it) }
                        } else if (_incomingCall.value != null) {
                            _incomingCall.value = null
                        }
                        return@collect
                    }
                    intentSeededIncomingWatchdogJob?.cancel()
                    intentSeededIncomingWatchdogJob = null
                    lastMappedFromLocalCall = true
                    val matched = contacts.value.firstOrNull {
                        numbersMatch(it.phoneNumber, localSession.phoneNumber) ||
                            it.name.equals(localSession.peerName, ignoreCase = true)
                    }
                    if (localSession.direction == LocalCallDirection.INCOMING && localSession.phase == LocalCallPhase.RINGING) {
                        _activeCall.value = null
                        _incomingCall.value = IncomingCallState(
                            callerName = matched?.name ?: localSession.peerName,
                            phoneNumber = localSession.phoneNumber,
                            photoUri = matched?.photoUri,
                            tagLabel = when {
                                localSession.isVideoCall && localSession.transport == LocalCallTransport.WIFI_LAN -> "Local Video · Wi-Fi"
                                localSession.isVideoCall -> "Local Video · Bluetooth"
                                localSession.transport == LocalCallTransport.WIFI_LAN -> "Local Call · Wi-Fi"
                                else -> "Local Call · Bluetooth"
                            },
                            simSlot = 1,
                            locationAndCarrier = localSession.statusDetail
                        )
                    } else {
                        _incomingCall.value = null
                        val existing = _activeCall.value
                        val wasConnected = existing?.phase == CallPhase.CONNECTED && existing.isLocalCall
                        if (localSession.phase == LocalCallPhase.CONNECTED) {
                            if (!wasConnected) {
                                lastCallConnectedAtMs = System.currentTimeMillis()
                                _translatorState.value = _translatorState.value.copy(
                                    syncStatusLabel = "Synced · Local Call"
                                )
                                if (feedbackHelperDelegate.isInitialized()) {
                                    feedbackHelper.stopAllIncomingAlerts()
                                }
                                if (noiseEngineDelegate.isInitialized() && noiseEngine.telemetry.value.isActive) {
                                    noiseEngine.setCleanPcmConsumer(null)
                                    noiseEngine.stop()
                                }
                                val shouldRecordLocal = settings.value.autoRecordCalls || pendingRecordOnAnswer
                                pendingRecordOnAnswer = false
                                if (shouldRecordLocal && !localSession.isRecording) {
                                    client.setRecordingEnabled(true)
                                }
                            }
                            if (pendingSpeakerOnAnswer) {
                                pendingSpeakerOnAnswer = false
                                if (!localSession.isSpeakerOn) {
                                    client.toggleSpeaker()
                                }
                            }
                        }
                        val nextBase = existing ?: ActiveCallState(
                            contactName = matched?.name ?: localSession.peerName,
                            phoneNumber = localSession.phoneNumber.ifBlank { "Local peer" },
                            photoUri = matched?.photoUri,
                            simSlot = 1
                        )
                        _activeCall.value = nextBase.copy(
                            contactName = matched?.name ?: localSession.peerName,
                            phoneNumber = localSession.phoneNumber.ifBlank { "Local peer" },
                            photoUri = matched?.photoUri,
                            simSlot = 1,
                            isHd = true,
                            phase = if (localSession.phase == LocalCallPhase.CONNECTED) CallPhase.CONNECTED else CallPhase.CALLING,
                            durationSeconds = localSession.durationSeconds,
                            isMuted = localSession.isMuted,
                            isSpeakerOn = localSession.isSpeakerOn,
                            isBluetooth = localSession.transport == LocalCallTransport.BLUETOOTH,
                            audioRoute = if (localSession.isSpeakerOn) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_EARPIECE,
                            supportedAudioRoutes = CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER,
                            canHold = false,
                            isRecording = localSession.isRecording,
                            recordingSeconds = localSession.recordingSeconds,
                            isVideoCall = localSession.isVideoCall,
                            isLocalCall = true,
                            isLocalVideoEnabled = localSession.isLocalVideoEnabled,
                            isRemoteVideoEnabled = localSession.isRemoteVideoEnabled,
                            isFrontCamera = localSession.isFrontCamera,
                            operatorName = if (localSession.transport == LocalCallTransport.WIFI_LAN) {
                                if (localSession.isVideoCall) "Wi-Fi Video" else "Wi-Fi Local"
                            } else {
                                if (localSession.isVideoCall) "Bluetooth Video" else "Bluetooth Local"
                            },
                            countryName = localSession.statusDetail
                        )
                    }
                }
            }
        }
    }

    fun ensureCallSessionUiReady() {
        ensureDataStreamsStarted()
        ensureLocalCallEngineStarted()
    }

    fun startLocalCall(
        contactName: String,
        phoneNumber: String,
        isVideo: Boolean = false
    ) {
        ensureDataStreamsStarted()
        ensureLocalCallEngineStarted()
        localCallClient.startAutomaticLocalCall(
            contactName = contactName,
            phoneNumber = phoneNumber,
            keepBackgroundAlive = settings.value.localCallBackgroundService,
            isVideo = isVideo
        )
    }

    fun registerSelfLocalCallNumber(phoneNumber: String): Boolean {
        val clean = phoneNumber.trim()
        if (LocalPeerIdentity.hashPhoneDigits(clean).isEmpty()) {
            _statusBanner.value = "Enter a valid phone number (at least 7 digits)"
            return false
        }
        LocalPeerIdentity.saveSelfPhoneNumber(getApplication(), clean)
        val merged = LocalPeerIdentity.autoRegisterDeviceSimNumbers(getApplication(), manualOverride = clean)
        _registeredSimNumbers.value = merged
        val allNumbers = merged.map { it.phoneNumber }.ifEmpty { listOf(clean) }
        ensureLocalCallEngineStarted()
        localCallClient.setSelfPhoneNumbers(allNumbers)
        localCallClient.refreshRegisteredPeers()
        viewModelScope.launch {
            settingsStore.updateTranslationSyncIdentity(clean, settings.value.translationPairCode)
        }
        _statusBanner.value = if (merged.size > 1) {
            "Saved & registered ${merged.size} numbers for Local Calls"
        } else {
            "Saved your Local Call number"
        }
        return true
    }

    fun autoRegisterSimNumbers() {
        viewModelScope.launch(Dispatchers.IO) {
            autoRegisterSimNumbersSync()
        }
    }

    private fun autoRegisterSimNumbersSync(): List<com.example.localcall.RegisteredSimNumber> {
        val app = getApplication<Application>()
        val manualFallback = _settings.value.myPhoneNumber.trim()
        val registered = LocalPeerIdentity.autoRegisterDeviceSimNumbers(app, manualOverride = manualFallback)
        if (registered.isNotEmpty()) {
            _registeredSimNumbers.value = registered
            val allNums = registered.map { it.phoneNumber }
            if (localCallClientDelegate.isInitialized()) {
                localCallClient.setSelfPhoneNumbers(allNums)
            }
            val primarySim = registered.firstOrNull { !it.isManualFallback }?.phoneNumber
                ?: registered.firstOrNull()?.phoneNumber.orEmpty()
            if (manualFallback.isBlank() && primarySim.isNotBlank()) {
                viewModelScope.launch {
                    settingsStore.updateTranslationSyncIdentity(primarySim, _settings.value.translationPairCode)
                }
            }
        }
        return registered
    }

    fun refreshLocalRegisteredPeers() {
        ensureDataStreamsStarted()
        ensureLocalCallEngineStarted()
        localCallClient.refreshRegisteredPeers()
    }

    fun bindBluetoothDeviceToContact(
        phoneNumber: String,
        contactName: String,
        bluetoothAddress: String,
        deviceName: String
    ) {
        LocalPeerIdentity.bindContactBluetoothAddress(
            context = getApplication(),
            phoneNumber = phoneNumber,
            contactName = contactName,
            btAddress = bluetoothAddress,
            deviceName = deviceName
        )
        if (localCallClientDelegate.isInitialized()) {
            localCallClient.bindContactDevice(phoneNumber, contactName, bluetoothAddress, deviceName)
        }
    }

    fun startBluetoothPeerLocalCall(
        contactName: String,
        phoneNumber: String,
        bluetoothAddress: String,
        isVideo: Boolean = false
    ) {
        ensureDataStreamsStarted()
        ensureLocalCallEngineStarted()
        localCallClient.startBluetoothCallToDevice(contactName, phoneNumber, bluetoothAddress, isVideo = isVideo)
    }

    fun answerIncomingLocalCallFromNotification() {
        ensureDataStreamsStarted()
        ensureLocalCallEngineStarted()
        localCallClient.answerIncomingLocalCall()
    }

    fun isLocalCallServiceConnected(): Boolean =
        localCallClientDelegate.isInitialized() && localCallClient.isServiceConnected()

    fun hasActiveOrRingingLocalSession(): Boolean =
        localCallClientDelegate.isInitialized() && localCallClient.session.value != null

    fun openIncomingLocalCallFromIntent(
        peerName: String,
        phoneNumber: String,
        transportName: String,
        isVideo: Boolean = false
    ) {
        ensureDataStreamsStarted()
        ensureLocalCallEngineStarted()
        if (TelecomCallBridge.snapshot.value.isAlive()) return
        if (localCallClient.isServiceConnected() && localCallClient.session.value == null) {
            intentSeededIncomingWatchdogJob?.cancel()
            intentSeededIncomingWatchdogJob = null
            if (lastMappedFromLocalCall) {
                lastMappedFromLocalCall = false
                _incomingCall.value = null
            }
            return
        }
        if (_incomingCall.value == null && _activeCall.value == null && peerName.isNotBlank()) {
            val isWifi = transportName == LocalCallTransport.WIFI_LAN.name
            val label = when {
                isVideo && isWifi -> "Local Video · Wi-Fi"
                isVideo -> "Local Video · Bluetooth"
                isWifi -> "Local Call · Wi-Fi"
                else -> "Local Call · Bluetooth"
            }
            _incomingCall.value = IncomingCallState(
                callerName = peerName,
                phoneNumber = phoneNumber.ifBlank { "Local peer" },
                tagLabel = label,
                simSlot = 1,
                locationAndCarrier = label
            )
            lastMappedFromLocalCall = true
            startIntentSeededLocalCallWatchdog(initialEpoch = localCallClient.sessionSyncEpoch.value)
        }
    }

    private fun startIntentSeededLocalCallWatchdog(initialEpoch: Int) {
        intentSeededIncomingWatchdogJob?.cancel()
        intentSeededIncomingWatchdogJob = viewModelScope.launch {
            val deadlineMs = System.currentTimeMillis() + 2_200L
            while (isActive && System.currentTimeMillis() < deadlineMs) {
                val localSession = localCallClient.session.value
                if (localSession != null || TelecomCallBridge.snapshot.value.isAlive()) {
                    return@launch
                }
                if (localCallClient.sessionSyncEpoch.value > initialEpoch && localSession == null) {
                    break
                }
                delay(80L)
            }
            if (localCallClient.session.value == null && !TelecomCallBridge.snapshot.value.isAlive()) {
                lastMappedFromLocalCall = false
                _incomingCall.value = null
            }
        }
    }

    fun dismissLocalCallSetupPrompt() {
        if (localCallClientDelegate.isInitialized()) {
            localCallClient.dismissSetupPrompt()
        }
        _localCallSetupPrompt.value = null
    }

    fun refreshSystemRoles() {
        ensureDataStreamsStarted()
        if (localCallClientDelegate.isInitialized()) {
            localCallClient.startPassiveListeners(keepBackgroundAlive = settings.value.localCallBackgroundService)
        }
        viewModelScope.launch(Dispatchers.IO) {
            refreshPermissionStatesSync()
            refreshSystemRolesSync()
        }
    }

    private fun refreshPermissionStatesSync() {
        runCatching {
            val app = getApplication<Application>()
            _hasContactsPermState.value = ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.READ_CONTACTS
            ) == PackageManager.PERMISSION_GRANTED
            _hasCallLogPermState.value = ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.READ_CALL_LOG
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun refreshSystemRolesSync() {
        runCatching {
            val app = getApplication<Application>()
            _isDefaultDialerState.value = TelecomCallBridge.isDefaultDialer(app)
            _isCallScreeningState.value = TelecomCallBridge.isCallScreeningActive(app)
            _activeSimCountState.value = TelecomCallBridge.getActiveSimCount(app)
            autoRegisterSimNumbersSync()
        }
    }

    fun hasContactsPermission(): Boolean = ContextCompat.checkSelfPermission(
        getApplication(),
        Manifest.permission.READ_CONTACTS
    ) == PackageManager.PERMISSION_GRANTED

    fun hasCallLogPermission(): Boolean = ContextCompat.checkSelfPermission(
        getApplication(),
        Manifest.permission.READ_CALL_LOG
    ) == PackageManager.PERMISSION_GRANTED

    fun hasCallPermission(): Boolean = ContextCompat.checkSelfPermission(
        getApplication(),
        Manifest.permission.CALL_PHONE
    ) == PackageManager.PERMISSION_GRANTED
    fun isDefaultDialer(): Boolean = TelecomCallBridge.isDefaultDialer(getApplication())
    fun isCallScreeningActive(): Boolean = TelecomCallBridge.isCallScreeningActive(getApplication())

    fun selectTab(tab: MainTab) {
        ensureDataStreamsStarted()
        if (_selectedTab.value != tab) {
            _isSearchActive.value = false
            _searchQuery.value = ""
        }
        _selectedTab.value = tab
        if (tab == MainTab.SPEED_DIAL && _recordings.value.isEmpty()) {
            refreshRecordings()
        }
    }

    fun setRecentsFilter(filter: RecentsFilter) {
        _recentsFilter.value = filter
    }

    fun toggleDialpad() {
        _isDialpadVisible.value = !_isDialpadVisible.value
    }

    fun showDialpad() {
        _isDialpadVisible.value = true
    }

    fun hideDialpad() {
        _isDialpadVisible.value = false
    }

    fun setSearchActive(active: Boolean) {
        _isSearchActive.value = active
        if (active) {
            _isDialpadVisible.value = false
        } else {
            _searchQuery.value = ""
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun startVoiceSearch() {
        if (ContextCompat.checkSelfPermission(
                getApplication(),
                Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            _statusBanner.value = "Microphone permission is needed for voice search"
            return
        }
        val stoppedNoise = if (noiseEngineDelegate.isInitialized() && noiseEngine.telemetry.value.isActive) {
            noiseEngine.stop()
            true
        } else {
            false
        }
        _isVoiceSearching.value = true
        viewModelScope.launch {
            if (stoppedNoise) delay(200L)
            voiceHelper.startListening(
                languageName = null,
                continuousMode = false,
                onPartial = { partial -> _searchQuery.value = partial },
                onResult = { result ->
                    _isVoiceSearching.value = false
                    _isSearchActive.value = true
                    _isDialpadVisible.value = false
                    _searchQuery.value = result
                },
                onSilenceRetry = {
                    _isVoiceSearching.value = false
                    _statusBanner.value = "Didn't catch that. Tap mic to try again."
                },
                onFatalError = { err ->
                    _isVoiceSearching.value = false
                    _statusBanner.value = err
                }
            )
        }
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun showStatusMessage(message: String) {
        _statusBanner.value = message
    }

    fun dismissPostCallPopup() {
        _postCallUnknownPopup.value = null
    }

    fun appendDialDigit(digit: String) {
        val currentSettings = settings.value
        feedbackHelper.playDtmfDigit(
            digit = digit,
            playTone = currentSettings.dialpadTouchTones,
            vibrate = currentSettings.vibrateOnDialpadTap
        )
        _dialedDigits.value += digit
    }

    fun backspaceDialDigit() {
        val current = _dialedDigits.value
        if (current.isNotEmpty()) {
            _dialedDigits.value = current.dropLast(1)
        }
    }

    fun clearDialDigits() {
        _dialedDigits.value = ""
    }

    fun setDialDigits(digits: String) {
        _dialedDigits.value = digits
        _isDialpadVisible.value = true
        _selectedTab.value = MainTab.RECENTS
    }

    fun dialVoicemail() {
        val app = getApplication<Application>()
        val vmNumber = TelecomCallBridge.getVoicemailNumber(app)
        if (!vmNumber.isNullOrBlank()) {
            startOutgoingCall("Voicemail", vmNumber, settings.value.defaultSimSlot, false)
            return
        }
        val uri = Uri.fromParts("voicemail", "", null)
        val intent = Intent(
            if (hasCallPermission()) Intent.ACTION_CALL else Intent.ACTION_DIAL,
            uri
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            app.startActivity(intent)
        } catch (_: Exception) {
            _statusBanner.value = "Voicemail is not configured on this SIM"
        }
    }

    fun dialSpeedDialDigit(digit: Int, simSlot: Int = settings.value.defaultSimSlot.coerceIn(1, 2)) {
        val contact = contacts.value.firstOrNull { it.speedDialDigit == digit }
        if (contact != null) {
            startOutgoingCall(contact.name, contact.phoneNumber, simSlot)
        } else {
            _statusBanner.value = "Speed dial $digit is unassigned. Configure it in Settings > Speed Dial."
        }
    }

    fun syncDeviceData() {
        ensureDataStreamsStarted()
        viewModelScope.launch(Dispatchers.IO) {
            refreshPermissionStatesSync()
            refreshSystemRolesSync()
            val (cCount, lCount) = repository.syncDeviceContactsAndLogs()
            if (cCount > 0 || lCount > 0) {
                _statusBanner.value = "Synced $cCount contacts and $lCount call logs"
            }
        }
    }

    /**
     * Places a 100% real Android phone call via TelecomManager (if Default Dialer)
     * or via system ACTION_CALL / ACTION_DIAL. Never creates fake/simulated calls.
     */
    fun startOutgoingCall(
        contactName: String,
        phoneNumber: String,
        simSlot: Int = 1,
        isVideo: Boolean = false
    ) {
        val cleaned = phoneNumber.trim()
        if (cleaned.isEmpty()) {
            val lastNumber = callLogs.value.firstOrNull()?.phoneNumber
            if (!lastNumber.isNullOrBlank()) {
                _dialedDigits.value = lastNumber
            }
            return
        }

        val app = getApplication<Application>()
        val callGranted = hasCallPermission()

        // 1. Default Phone App + CALL_PHONE -> TelecomManager.placeCall (opens our real DialerInCallService UI)
        if (TelecomCallBridge.isDefaultDialer(app) && callGranted) {
            if (TelecomCallBridge.placeCarrierCall(app, cleaned, simSlot, isVideo)) {
                _dialedDigits.value = ""
                return
            }
        }

        // 2. Otherwise launch real system carrier call (ACTION_CALL if granted, else ACTION_DIAL)
        val uri = Uri.fromParts("tel", cleaned, null)
        val intent = Intent(
            if (callGranted) Intent.ACTION_CALL else Intent.ACTION_DIAL,
            uri
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            app.startActivity(intent)
            _dialedDigits.value = ""
        } catch (e: Exception) {
            Log.e(TAG, "Unable to place real call", e)
            _statusBanner.value = "No telephony calling service available on this device"
        }
    }

    private fun onCallConnectedSideEffects() {
        val s = settings.value
        val shouldRecord = s.autoRecordCalls || pendingRecordOnAnswer
        val shouldSpeaker = pendingSpeakerOnAnswer
        pendingRecordOnAnswer = false
        pendingSpeakerOnAnswer = false
        if (shouldSpeaker) {
            TelecomCallBridge.setSpeaker(true)
            _activeCall.value = _activeCall.value?.copy(
                isSpeakerOn = true,
                audioRoute = CallAudioState.ROUTE_SPEAKER
            )
        }
        if (s.vibrateOnAnswerEnd) {
            feedbackHelper.vibrateShort(45L)
        }
        // Keep Android Telecom's full-duplex cellular call path completely unobstructed:
        // stop any standalone Noise Lab AudioRecord so both parties hear each other clearly.
        if (noiseEngineDelegate.isInitialized() && noiseEngine.telemetry.value.isActive) {
            noiseEngine.setCleanPcmConsumer(null)
            noiseEngine.stop()
        }
        noiseEngine.setNoiseReductionEnabled(s.aiNoiseReduction)
        noiseEngine.setVoicePreset(s.aiVoiceExtrasPreset)
        if (shouldRecord) {
            val label = _activeCall.value?.contactName ?: "call"
            viewModelScope.launch(Dispatchers.IO) {
                val result = audioRecorder.startRecordingDetailed(
                    contactLabel = label,
                    applyPureVoice = s.aiNoiseReduction,
                    suppressionLevel = s.aiNoiseLevel,
                    voicePreset = s.aiVoiceExtrasPreset
                )
                val recordingNow = result == RecordingStartResult.STARTED ||
                    result == RecordingStartResult.STARTED_FALLBACK_MIC
                if (recordingNow) {
                    _activeCall.value = _activeCall.value?.copy(isRecording = true, recordingSeconds = 0)
                    if (result == RecordingStartResult.STARTED_FALLBACK_MIC) {
                        _statusBanner.value = "Recording started (microphone mode)"
                    }
                } else if (result == RecordingStartResult.PERMISSION_DENIED) {
                    _statusBanner.value = "Grant microphone permission to record calls"
                } else if (result == RecordingStartResult.SOURCE_UNAVAILABLE) {
                    _statusBanner.value = "Call recording unavailable on this device audio route"
                }
            }
        }

        callTimerJob?.cancel()
        callTimerJob = viewModelScope.launch {
            while (isActive && _activeCall.value != null) {
                delay(1000L)
                val cur = _activeCall.value ?: break
                if (!cur.isOnHold) {
                    val nextSec = cur.durationSeconds + 1
                    val nextRec = if (cur.isRecording) cur.recordingSeconds + 1 else cur.recordingSeconds
                    _activeCall.value = cur.copy(
                        durationSeconds = nextSec,
                        recordingSeconds = nextRec
                    )
                    if (settings.value.callTimeReminder && nextSec > 0 && nextSec % 60 == 45) {
                        feedbackHelper.vibrateShort(70L)
                    }
                }
            }
        }
    }

    fun endActiveCall() {
        if (localCallClientDelegate.isInitialized() && localCallClient.session.value != null) {
            localCallClient.endLocalCall()
            return
        }
        TelecomCallBridge.disconnectCall()
    }

    private fun finalizeEndedLocalCallSession(call: ActiveCallState) {
        callTimerJob?.cancel()
        callTimerJob = null
        translationJob?.cancel()
        translationJob = null
        pausedNoiseForTranslator = false
        stopSpeechTranslation()
        _remoteVideoFrame.value = null
        if (liveTranslationSyncDelegate.isInitialized()) {
            liveTranslationSync.stop()
        }
        lastSyncedCarrierNumber = ""
        _translatorState.value = _translatorState.value.copy(
            syncStatusLabel = "",
            remoteLiveCaption = null,
            remoteLiveCaptionOriginal = null
        )
        if (noiseEngineDelegate.isInitialized()) {
            noiseEngine.setCleanPcmConsumer(null)
            noiseEngine.stop()
        }
        if (audioRecorderDelegate.isInitialized()) {
            viewModelScope.launch(Dispatchers.IO) {
                audioRecorder.stopRecording()
                delay(180L)
                _recordings.value = audioRecorder.listRecordings()
            }
        } else {
            refreshRecordings()
        }
        if (settings.value.vibrateOnAnswerEnd) {
            feedbackHelper.vibrateShort(55L)
        }
        _activeCall.value = null
    }

    private fun finalizeCarrierCallSession(call: ActiveCallState) {
        val transcriptLines = _translatorState.value.messages
            .filter { !it.isSystemInfo && it.translatedText.isNotBlank() }
            .map { "${it.originalText} → ${it.translatedText}" }
        callTimerJob?.cancel()
        callTimerJob = null
        translationJob?.cancel()
        translationJob = null
        pausedNoiseForTranslator = false
        stopSpeechTranslation()
        if (liveTranslationSyncDelegate.isInitialized()) {
            liveTranslationSync.stop()
        }
        lastSyncedCarrierNumber = ""
        _translatorState.value = _translatorState.value.copy(
            syncStatusLabel = "",
            remoteLiveCaption = null,
            remoteLiveCaptionOriginal = null
        )
        if (noiseEngineDelegate.isInitialized()) {
            noiseEngine.setCleanPcmConsumer(null)
            noiseEngine.stop()
        }
        val s = settings.value
        if (s.vibrateOnAnswerEnd) {
            feedbackHelper.vibrateShort(55L)
        }

        val shouldStopRec = audioRecorderDelegate.isInitialized()
        _activeCall.value = null
        viewModelScope.launch {
            val savedFile = if (shouldStopRec) {
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    audioRecorder.stopRecording()?.also {
                        _recordings.value = CallAudioRecorder.listRecordings(getApplication())
                    }
                }
            } else {
                null
            }
            // Re-sync real CallLog.Calls written by Android Telecom
            if (repository.hasCallLogPermission()) {
                delay(450L)
                repository.syncDeviceContactsAndLogs()
            }
            if (savedFile != null) {
                _statusBanner.value = if (audioRecorder.hasCapturedAudibleSignal) {
                    "Call recording saved (${savedFile.name})"
                } else {
                    "Saved recording (low/blocked line audio — speakerphone may help)"
                }
            }
            if (s.aiCallSummariesEnabled && (call.durationSeconds >= 3 || transcriptLines.isNotEmpty() || savedFile != null)) {
                runCatching {
                    val result = callSummaryRepository.generateCallSummary(
                        CallSummaryRequest(
                            contactName = call.contactName,
                            phoneNumber = call.phoneNumber,
                            direction = if (call.phase == CallPhase.CONNECTED) "CALL" else "ATTEMPT",
                            durationSeconds = call.durationSeconds,
                            transcriptLines = transcriptLines,
                            recordingFileName = savedFile?.name.orEmpty()
                        )
                    )
                    repository.insertCallSummary(
                        CallSummaryEntity(
                            contactName = call.contactName,
                            phoneNumber = call.phoneNumber,
                            direction = if (call.phase == CallPhase.CONNECTED) CallDirection.OUTGOING.name else CallDirection.MISSED.name,
                            durationSeconds = call.durationSeconds,
                            headline = result.headline,
                            highlights = result.highlights.joinToString("\n"),
                            actionItems = result.actionItems.joinToString("\n"),
                            recordingFileName = savedFile?.name.orEmpty(),
                            providerLabel = result.providerName
                        )
                    )
                }
            }
            if (s.popupReminder && s.intelligentIdentification && call.contactName == call.phoneNumber) {
                _postCallUnknownPopup.value = call.phoneNumber
            }
        }
    }

    fun toggleMute() {
        if (localCallClientDelegate.isInitialized() && localCallClient.session.value != null) {
            localCallClient.toggleMute()
            return
        }
        val cur = _activeCall.value ?: return
        val next = !cur.isMuted
        TelecomCallBridge.setMuted(next)
        _activeCall.value = cur.copy(isMuted = next)
    }

    fun toggleHold() {
        if (localCallClientDelegate.isInitialized() && localCallClient.session.value != null) return
        val cur = _activeCall.value ?: return
        if (cur.hasSecondCall) {
            TelecomCallBridge.swapCalls()
        } else {
            val next = !cur.isOnHold
            TelecomCallBridge.setHold(next)
            _activeCall.value = cur.copy(isOnHold = next)
        }
    }

    fun mergeCalls() {
        TelecomCallBridge.mergeCalls()
    }

    fun requestVideoUpgrade() {
        if (localCallClientDelegate.isInitialized() && localCallClient.session.value != null) {
            localCallClient.toggleLocalVideo()
            return
        }
        TelecomCallBridge.requestVideoUpgrade()
    }

    fun switchLocalCamera() {
        if (localCallClientDelegate.isInitialized() && localCallClient.session.value != null) {
            localCallClient.switchLocalCamera()
        }
    }

    fun sendLocalVideoFrame(jpegBytes: ByteArray) {
        if (localCallClientDelegate.isInitialized() && localCallClient.session.value != null) {
            localCallClient.sendLocalVideoFrame(jpegBytes)
        }
    }

    fun toggleSpeaker() {
        if (localCallClientDelegate.isInitialized() && localCallClient.session.value != null) {
            localCallClient.toggleSpeaker()
            return
        }
        val cur = _activeCall.value ?: return
        val next = !cur.isSpeakerOn
        TelecomCallBridge.setSpeaker(next)
        _activeCall.value = cur.copy(isSpeakerOn = next)
    }

    fun setAudioRoute(route: Int) {
        if (localCallClientDelegate.isInitialized() && localCallClient.session.value != null) {
            val cur = localCallClient.session.value ?: return
            val wantSpeaker = route == CallAudioState.ROUTE_SPEAKER
            if (cur.isSpeakerOn != wantSpeaker) {
                localCallClient.toggleSpeaker()
            }
            return
        }
        TelecomCallBridge.setAudioRoute(route)
    }

    fun toggleRecording() {
        val cur = _activeCall.value ?: return
        if (cur.isLocalCall && localCallClientDelegate.isInitialized() && localCallClient.session.value != null) {
            localCallClient.toggleRecording()
            return
        }
        if (cur.isRecording) {
            if (noiseEngineDelegate.isInitialized()) {
                noiseEngine.setCleanPcmConsumer(null)
            }
            _activeCall.value = cur.copy(isRecording = false)
            viewModelScope.launch(Dispatchers.IO) {
                val saved = audioRecorder.stopRecording()
                if (saved != null) {
                    _recordings.value = audioRecorder.listRecordings()
                    _statusBanner.value = if (audioRecorder.hasCapturedAudibleSignal) {
                        "Saved recording: ${saved.name}"
                    } else {
                        "Saved recording (device may restrict two-way call audio)"
                    }
                }
            }
        } else {
            if (continuousListeningActive) {
                stopSpeechTranslation()
                _statusBanner.value = "Paused live translation mic to record call"
            }
            val s = settings.value
            viewModelScope.launch(Dispatchers.IO) {
                val result = audioRecorder.startRecordingDetailed(
                    contactLabel = cur.contactName,
                    applyPureVoice = s.aiNoiseReduction,
                    suppressionLevel = s.aiNoiseLevel,
                    voicePreset = s.aiVoiceExtrasPreset
                )
                when (result) {
                    RecordingStartResult.STARTED -> {
                        _activeCall.value = _activeCall.value?.copy(isRecording = true, recordingSeconds = 0)
                        _statusBanner.value = "Recording call"
                    }
                    RecordingStartResult.STARTED_FALLBACK_MIC -> {
                        _activeCall.value = _activeCall.value?.copy(isRecording = true, recordingSeconds = 0)
                        _statusBanner.value = "Recording call (mic capture mode)"
                    }
                    RecordingStartResult.ALREADY_RECORDING -> {
                        _activeCall.value = _activeCall.value?.copy(isRecording = true)
                    }
                    RecordingStartResult.PERMISSION_DENIED -> {
                        _statusBanner.value = "Grant microphone permission to record call audio"
                        _activeCall.value = _activeCall.value?.copy(isRecording = false)
                    }
                    RecordingStartResult.SOURCE_UNAVAILABLE -> {
                        _statusBanner.value = "Call recording audio source unavailable on this device"
                        _activeCall.value = _activeCall.value?.copy(isRecording = false)
                    }
                }
            }
        }
    }

    fun toggleInCallDialpad() {
        _activeCall.value = _activeCall.value?.let {
            it.copy(isDialpadOpen = !it.isDialpadOpen)
        }
    }

    fun appendInCallDtmf(digit: String) {
        feedbackHelper.playDtmfDigit(
            digit = digit,
            playTone = settings.value.dialpadTouchTones,
            vibrate = settings.value.vibrateOnDialpadTap
        )
        if (digit.length == 1) {
            TelecomCallBridge.playDtmf(digit[0])
        }
        _activeCall.value = _activeCall.value?.let {
            it.copy(dtmfDigits = it.dtmfDigits + digit)
        }
    }

    fun openCallTranslator() {
        if (!settings.value.aiCallTranslationEnabled) {
            updateSettingBoolean("ai_call_translation", true)
        }
        voiceHelper.warmUp()
        viewModelScope.launch(Dispatchers.IO) {
            com.example.ai.OfflineDictionaryTranslator.warmUp(getApplication())
            translationEngine.warmUp(getApplication())
        }
        _translatorState.value = _translatorState.value.copy(errorMessage = null)
        val cur = _activeCall.value
        if (cur != null) {
            if (cur.isLocalCall) {
                _translatorState.value = _translatorState.value.copy(
                    syncStatusLabel = "Synced · Local Call"
                )
            } else {
                ensureCarrierTranslationSyncFor(cur.phoneNumber)
            }
            _activeCall.value = cur.copy(isTranslatorScreenOpen = true, isTranslatorActive = true)
        } else {
            _isStandaloneTranslatorOpen.value = true
        }
    }

    fun updateTranslationSyncIdentity(myPhoneNumber: String, pairCode: String) {
        viewModelScope.launch {
            settingsStore.updateTranslationSyncIdentity(myPhoneNumber, pairCode)
            val resolvedSelfPhone = myPhoneNumber.ifBlank {
                com.example.ai.LiveTranslationSyncBridge.resolveLocalSimNumber(getApplication())
            }
            if (resolvedSelfPhone.isNotBlank()) {
                com.example.localcall.LocalPeerIdentity.saveSelfPhoneNumber(getApplication(), resolvedSelfPhone)
                if (localCallClientDelegate.isInitialized()) {
                    localCallClient.setSelfPhoneNumber(resolvedSelfPhone)
                }
            }
            val cur = _activeCall.value
            if (cur != null && !cur.isLocalCall) {
                ensureCarrierTranslationSyncCollectors()
                lastSyncedCarrierNumber = ""
                liveTranslationSync.start(
                    myNumber = resolvedSelfPhone,
                    peerNumber = cur.phoneNumber,
                    pairCode = pairCode
                )
            }
        }
    }

    private fun ensureCarrierTranslationSyncCollectors() {
        if (carrierTranslationSyncStarted) return
        carrierTranslationSyncStarted = true
        viewModelScope.launch {
            launch {
                liveTranslationSync.incomingTranslations.collect { packet ->
                    handleRemoteTranslationPacket(packet)
                }
            }
            launch {
                liveTranslationSync.statusLabel.collect { label ->
                    val isLocal = _activeCall.value?.isLocalCall == true
                    if (!isLocal) {
                        _translatorState.value = _translatorState.value.copy(syncStatusLabel = label)
                    }
                }
            }
        }
    }

    private fun ensureCarrierTranslationSyncFor(peerNumber: String) {
        if (peerNumber.isBlank() || peerNumber.equals("Unknown", ignoreCase = true)) return
        val s = settings.value
        val myNum = s.myPhoneNumber.ifBlank {
            com.example.ai.LiveTranslationSyncBridge.resolveLocalSimNumber(getApplication())
        }
        val key = "$myNum|$peerNumber|${s.translationPairCode}"
        if (liveTranslationSyncDelegate.isInitialized() && lastSyncedCarrierNumber == key && liveTranslationSync.isActive()) return
        ensureCarrierTranslationSyncCollectors()
        lastSyncedCarrierNumber = key
        liveTranslationSync.start(
            myNumber = myNum,
            peerNumber = peerNumber,
            pairCode = s.translationPairCode
        )
    }

    private fun broadcastTranslationToPeer(
        originalText: String,
        translatedText: String,
        sourceLang: String,
        targetLang: String
    ) {
        val call = _activeCall.value ?: return
        val packet = com.example.localcall.RemoteTranslationPacket(
            senderId = liveTranslationSync.localSenderId,
            sourceLang = sourceLang,
            targetLang = targetLang,
            originalText = originalText,
            translatedText = translatedText,
            isPartial = false,
            timestampMs = System.currentTimeMillis()
        )
        if (call.isLocalCall) {
            if (localCallClientDelegate.isInitialized()) {
                localCallClient.sendTranslationPacket(packet)
            }
        } else {
            ensureCarrierTranslationSyncFor(call.phoneNumber)
            liveTranslationSync.publish(packet)
        }
    }

    private fun handleRemoteTranslationPacket(packet: com.example.localcall.RemoteTranslationPacket) {
        if (_activeCall.value == null) return
        val s = settings.value
        val msgId = packet.timestampMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        val displayInitial = packet.translatedText.ifBlank { packet.originalText }
        if (displayInitial.isBlank()) return
        val existingList = _translatorState.value.messages
        if (existingList.any { it.isFromRemotePeer && it.id == msgId && it.originalText == packet.originalText }) {
            return
        }
        val newMsg = TranslationMessage(
            id = msgId,
            speaker = TranslatorSpeaker.OTHER_PERSON,
            originalText = packet.originalText,
            translatedText = displayInitial,
            isFromRemotePeer = true
        )
        _translatorState.value = _translatorState.value.copy(
            messages = existingList + newMsg,
            remoteLiveCaption = displayInitial,
            remoteLiveCaptionOriginal = packet.originalText.takeIf { it.isNotBlank() && it != displayInitial },
            detectedSpeakerLabel = "Caller (${packet.sourceLang.ifBlank { s.translatorOtherLanguage }} → ${s.translatorMyLanguage})"
        )

        val targetMatchesMine = packet.targetLang.isNotBlank() &&
            packet.targetLang.equals(s.translatorMyLanguage, ignoreCase = true)

        if (!targetMatchesMine && packet.originalText.isNotBlank()) {
            viewModelScope.launch {
                val srcLang = packet.sourceLang.ifBlank { s.translatorOtherLanguage }
                var reTranslated = displayInitial
                runCatching {
                    translationEngine.translateUtteranceStream(
                        utterance = packet.originalText,
                        sourceLanguage = srcLang,
                        targetLanguage = s.translatorMyLanguage,
                        speakerLabel = "Caller",
                        allowOnlineApi = true
                    ).collect { chunk ->
                        if (chunk.translatedText.isNotBlank()) {
                            reTranslated = chunk.translatedText
                        }
                    }
                }
                _translatorState.value = _translatorState.value.copy(
                    messages = _translatorState.value.messages.map { item ->
                        if (item.id == msgId && item.isFromRemotePeer) {
                            item.copy(translatedText = reTranslated)
                        } else item
                    },
                    remoteLiveCaption = reTranslated
                )
                if (settings.value.translatorSpeakAloud && reTranslated.isNotBlank()) {
                    voiceHelper.speak(
                        text = reTranslated,
                        languageName = s.translatorMyLanguage,
                        inCall = (_activeCall.value != null)
                    )
                }
            }
        } else if (settings.value.translatorSpeakAloud && displayInitial.isNotBlank()) {
            voiceHelper.speak(
                text = displayInitial,
                languageName = s.translatorMyLanguage,
                inCall = (_activeCall.value != null)
            )
        }
    }

    fun collapseCallTranslator() {
        stopSpeechTranslation()
        _activeCall.value = _activeCall.value?.let {
            it.copy(isTranslatorScreenOpen = false)
        }
        _isStandaloneTranslatorOpen.value = false
    }

    fun stopCallTranslator() {
        translationJob?.cancel()
        stopSpeechTranslation()
        _translatorState.value = _translatorState.value.copy(
            isTranslating = false,
            streamingText = ""
        )
        _activeCall.value = _activeCall.value?.let {
            it.copy(isTranslatorScreenOpen = false, isTranslatorActive = false)
        }
        _isStandaloneTranslatorOpen.value = false
    }

    fun swapTranslatorLanguages() {
        viewModelScope.launch {
            val s = settings.value
            settingsStore.updateTranslatorLanguages(
                otherPersonLang = s.translatorMyLanguage,
                myLang = s.translatorOtherLanguage
            )
        }
    }

    fun setOtherPersonLanguage(language: String) {
        viewModelScope.launch {
            settingsStore.updateTranslatorLanguages(
                otherPersonLang = language,
                myLang = settings.value.translatorMyLanguage
            )
        }
    }

    fun setMyLanguage(language: String) {
        viewModelScope.launch {
            settingsStore.updateTranslatorLanguages(
                otherPersonLang = settings.value.translatorOtherLanguage,
                myLang = language
            )
        }
    }

    fun toggleTranslatorSpeakAloud() {
        viewModelScope.launch {
            settingsStore.updateBoolean("translator_speak_aloud", !settings.value.translatorSpeakAloud)
        }
    }

    fun setTranslatorSpeakerMode(speaker: TranslatorSpeaker) {
        _translatorState.value = _translatorState.value.copy(
            activeSpeaker = speaker,
            errorMessage = null
        )
        if (continuousListeningActive) {
            continuousRestartJob?.cancel()
            beginListeningSession(speaker)
        }
    }

    fun translateCallUtterance(utterance: String, speaker: TranslatorSpeaker) {
        val text = utterance.trim()
        if (text.isEmpty()) return

        translationJob?.cancel()
        translationJob = viewModelScope.launch {
            executeTranslationAndAppend(text, speaker)
        }
    }

    private suspend fun executeTranslationAndAppend(
        text: String,
        speaker: TranslatorSpeaker,
        onCompleted: (() -> Unit)? = null
    ) {
        val s = settings.value
        var resolvedSpeaker = if (speaker == TranslatorSpeaker.ME) {
            TranslatorSpeaker.ME
        } else {
            TranslatorSpeaker.OTHER_PERSON
        }
        val fixedSourceLang = if (speaker == TranslatorSpeaker.ME) {
            s.translatorMyLanguage
        } else {
            s.translatorOtherLanguage
        }
        val fixedTargetLang = if (speaker == TranslatorSpeaker.ME) {
            s.translatorOtherLanguage
        } else {
            s.translatorMyLanguage
        }

        _translatorState.value = _translatorState.value.copy(
            isTranslating = true,
            streamingText = "",
            errorMessage = null
        )
        try {
            var finalTranslation = ""
            if (speaker == TranslatorSpeaker.AUTO) {
                translationEngine.translateLiveAutoStream(
                    utterance = text,
                    otherPersonLang = s.translatorOtherLanguage,
                    myLang = s.translatorMyLanguage,
                    allowOnlineApi = true
                ).collect { chunk ->
                    resolvedSpeaker = if (chunk.detectedFromOtherPerson) {
                        TranslatorSpeaker.OTHER_PERSON
                    } else {
                        TranslatorSpeaker.ME
                    }
                    finalTranslation = chunk.translatedText
                    _translatorState.value = _translatorState.value.copy(
                        streamingText = chunk.translatedText,
                        engineMode = chunk.engineMode,
                        detectedSpeakerLabel = if (resolvedSpeaker == TranslatorSpeaker.ME) {
                            "Me (${s.translatorMyLanguage} → ${s.translatorOtherLanguage})"
                        } else {
                            "Other Person (${s.translatorOtherLanguage} → ${s.translatorMyLanguage})"
                        }
                    )
                }
            } else {
                val speakerLabel = if (speaker == TranslatorSpeaker.OTHER_PERSON) "Other Person" else "Me"
                translationEngine.translateUtteranceStream(
                    utterance = text,
                    sourceLanguage = fixedSourceLang,
                    targetLanguage = fixedTargetLang,
                    speakerLabel = speakerLabel,
                    allowOnlineApi = true
                ).collect { partial ->
                    finalTranslation = partial.translatedText
                    _translatorState.value = _translatorState.value.copy(
                        streamingText = partial.translatedText,
                        engineMode = partial.engineMode
                    )
                }
            }

            if (finalTranslation.isNotBlank()) {
                val newMsg = TranslationMessage(
                    id = System.currentTimeMillis(),
                    speaker = resolvedSpeaker,
                    originalText = text,
                    translatedText = finalTranslation
                )
                _translatorState.value = _translatorState.value.copy(
                    messages = _translatorState.value.messages + newMsg,
                    isTranslating = false,
                    streamingText = "",
                    livePartialTranslation = ""
                )
                val ttsTargetLang = if (resolvedSpeaker == TranslatorSpeaker.ME) {
                    s.translatorOtherLanguage
                } else {
                    s.translatorMyLanguage
                }
                val sentSourceLang = if (resolvedSpeaker == TranslatorSpeaker.ME) {
                    s.translatorMyLanguage
                } else {
                    s.translatorOtherLanguage
                }
                if (resolvedSpeaker == TranslatorSpeaker.ME) {
                    broadcastTranslationToPeer(
                        originalText = text,
                        translatedText = finalTranslation,
                        sourceLang = sentSourceLang,
                        targetLang = ttsTargetLang
                    )
                }
                if (settings.value.translatorSpeakAloud) {
                    voiceHelper.speak(
                        text = finalTranslation,
                        languageName = ttsTargetLang,
                        inCall = (_activeCall.value != null)
                    ) {
                        onCompleted?.invoke()
                    }
                } else {
                    onCompleted?.invoke()
                }
            } else {
                _translatorState.value = _translatorState.value.copy(
                    isTranslating = false,
                    streamingText = ""
                )
                onCompleted?.invoke()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Call translation failed", e)
            _translatorState.value = _translatorState.value.copy(
                isTranslating = false,
                streamingText = "",
                livePartialTranslation = "",
                errorMessage = formatAiError(e, "Translation error.")
            )
            onCompleted?.invoke()
        }
    }

    private fun normalizeSpeechCompare(text: String): String {
        return text.trim()
            .trimEnd('.', '?', '!', '।', ',', ':', ';', '؟', '¿', '¡', '？', '！', '。', '、')
            .replace(Regex("\\s+"), " ")
            .lowercase()
    }

    private fun scheduleLivePartialTranslation(partial: String, speaker: TranslatorSpeaker) {
        val clean = partial.trim()
        if (clean.length < 2) return
        if (normalizeSpeechCompare(clean) == normalizeSpeechCompare(lastPartialSource) &&
            lastPartialTranslated.isNotBlank()
        ) {
            return
        }

        queuedPartialSource = clean
        queuedPartialSpeaker = speaker
        if (partialTranslationJob?.isActive == true) {
            // Do not cancel in-flight translation stream; loop below drains latest queued words immediately.
            return
        }

        partialTranslationJob = viewModelScope.launch {
            while (isActive) {
                val targetSource = queuedPartialSource.trim()
                val targetSpeaker = queuedPartialSpeaker
                if (targetSource.length < 2 ||
                    (normalizeSpeechCompare(targetSource) == normalizeSpeechCompare(lastPartialSource) &&
                        lastPartialTranslated.isNotBlank())
                ) {
                    break
                }

                val s = settings.value
                var streamedTranslation = ""
                try {
                    if (targetSpeaker == TranslatorSpeaker.AUTO) {
                        translationEngine.translateLiveAutoStream(
                            utterance = targetSource,
                            otherPersonLang = s.translatorOtherLanguage,
                            myLang = s.translatorMyLanguage,
                            allowOnlineApi = false
                        ).collect { chunk ->
                            val detected = if (chunk.detectedFromOtherPerson) {
                                TranslatorSpeaker.OTHER_PERSON
                            } else {
                                TranslatorSpeaker.ME
                            }
                            streamedTranslation = chunk.translatedText
                            lastPartialDetectedSpeaker = detected
                            lastPartialTranslated = chunk.translatedText
                            _translatorState.value = _translatorState.value.copy(
                                livePartialTranslation = chunk.translatedText,
                                engineMode = chunk.engineMode,
                                detectedSpeakerLabel = if (detected == TranslatorSpeaker.ME) {
                                    "Me (${s.translatorMyLanguage} → ${s.translatorOtherLanguage})"
                                } else {
                                    "Other Person (${s.translatorOtherLanguage} → ${s.translatorMyLanguage})"
                                }
                            )
                        }
                    } else {
                        val srcLang = if (targetSpeaker == TranslatorSpeaker.ME) s.translatorMyLanguage else s.translatorOtherLanguage
                        val dstLang = if (targetSpeaker == TranslatorSpeaker.ME) s.translatorOtherLanguage else s.translatorMyLanguage
                        val speakerLabel = if (targetSpeaker == TranslatorSpeaker.OTHER_PERSON) "Other Person" else "Me"
                        lastPartialDetectedSpeaker = targetSpeaker
                        translationEngine.translateUtteranceStream(
                            utterance = targetSource,
                            sourceLanguage = srcLang,
                            targetLanguage = dstLang,
                            speakerLabel = speakerLabel,
                            allowOnlineApi = false
                        ).collect { partialTx ->
                            streamedTranslation = partialTx.translatedText
                            lastPartialTranslated = partialTx.translatedText
                            _translatorState.value = _translatorState.value.copy(
                                livePartialTranslation = partialTx.translatedText,
                                engineMode = partialTx.engineMode
                            )
                        }
                    }
                    if (streamedTranslation.isNotBlank()) {
                        lastPartialSource = targetSource
                    } else {
                        break
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Non-fatal during live partial preview; finalized utterance handles explicit errors
                    break
                }
            }
        }
    }

    private fun releaseConflictingMicForSpeech(forceYieldLocalCallMic: Boolean) {
        if (noiseEngineDelegate.isInitialized() && noiseEngine.telemetry.value.isActive) {
            pausedNoiseForTranslator = false
            noiseEngine.setCleanPcmConsumer(null)
            noiseEngine.stop()
        }
        if (audioRecorderDelegate.isInitialized() && audioRecorder.isRecording) {
            audioRecorder.stopRecording()?.let { refreshRecordings() }
            _activeCall.value = _activeCall.value?.copy(isRecording = false)
        }
        if (forceYieldLocalCallMic &&
            localCallClientDelegate.isInitialized() &&
            localCallClient.session.value != null &&
            !localCallMicYielded
        ) {
            localCallMicYielded = true
            localCallClient.setMicYieldedForTranslator(true)
        }
    }

    fun startSpeechTranslation(speaker: TranslatorSpeaker) {
        var releasedMicHardware = false
        if (noiseEngineDelegate.isInitialized() && noiseEngine.telemetry.value.isActive) {
            pausedNoiseForTranslator = false
            noiseEngine.setCleanPcmConsumer(null)
            noiseEngine.stop()
            releasedMicHardware = true
        }
        if (audioRecorderDelegate.isInitialized() && audioRecorder.isRecording) {
            audioRecorder.stopRecording()?.let { refreshRecordings() }
            _activeCall.value = _activeCall.value?.copy(isRecording = false)
            releasedMicHardware = true
        }
        val inLocalCall = localCallClientDelegate.isInitialized() && localCallClient.session.value != null
        if (inLocalCall && !localCallMicYielded) {
            localCallMicYielded = true
            localCallClient.setMicYieldedForTranslator(true)
            releasedMicHardware = true
        }
        if (_activeCall.value?.isMuted == true) {
            _statusBanner.value = "Call microphone is muted — unmute to capture live speech"
        }
        continuousListeningActive = true
        continuousRestartJob?.cancel()
        _translatorState.value = _translatorState.value.copy(
            isListeningMic = true,
            activeSpeaker = speaker,
            partialSpeechText = "",
            livePartialTranslation = "",
            errorMessage = null
        )

        val msSinceConnect = System.currentTimeMillis() - lastCallConnectedAtMs
        val answerSettleRemaining = if (_activeCall.value != null &&
            lastCallConnectedAtMs > 0L &&
            msSinceConnect in 0L..850L
        ) {
            850L - msSinceConnect
        } else {
            0L
        }
        val initialDelayMs = maxOf(if (releasedMicHardware) 240L else 0L, answerSettleRemaining)
        if (initialDelayMs > 0L) {
            scheduleContinuousRestart(speaker, delayMs = initialDelayMs)
        } else {
            beginListeningSession(speaker)
        }
    }

    private fun beginListeningSession(speaker: TranslatorSpeaker) {
        if (!continuousListeningActive) return
        val s = settings.value
        val listenLanguage = when (speaker) {
            TranslatorSpeaker.OTHER_PERSON -> s.translatorOtherLanguage
            TranslatorSpeaker.ME -> s.translatorMyLanguage
            TranslatorSpeaker.AUTO -> null
        }
        val autoLanguages = if (speaker == TranslatorSpeaker.AUTO) {
            listOf(s.translatorOtherLanguage, s.translatorMyLanguage)
        } else {
            emptyList()
        }
        queuedPartialSource = ""
        lastPartialSource = ""
        lastPartialTranslated = ""
        partialTranslationJob?.cancel()

        _translatorState.value = _translatorState.value.copy(
            isListeningMic = true,
            partialSpeechText = "",
            livePartialTranslation = ""
        )

        val inActiveCall = (_activeCall.value != null)
        voiceHelper.startListening(
            languageName = listenLanguage,
            allowedAutoLanguages = autoLanguages,
            continuousMode = true,
            inCall = inActiveCall,
            onRecoverAudioConflict = {
                releaseConflictingMicForSpeech(forceYieldLocalCallMic = true)
            },
            onPartial = { partial ->
                _translatorState.value = _translatorState.value.copy(
                    partialSpeechText = partial,
                    errorMessage = null
                )
                scheduleLivePartialTranslation(partial, speaker)
            },
            onResult = { recognized ->
                val clean = recognized.trim()
                val cachedSource = lastPartialSource
                val cachedTx = lastPartialTranslated
                val cachedSpeaker = lastPartialDetectedSpeaker
                partialTranslationJob?.cancel()
                queuedPartialSource = ""
                lastPartialSource = ""
                lastPartialTranslated = ""

                _translatorState.value = _translatorState.value.copy(
                    partialSpeechText = ""
                )

                val scheduleRestartIfActive: (Boolean) -> Unit = { postTts ->
                    if (continuousListeningActive) {
                        scheduleContinuousRestart(
                            speaker,
                            delayMs = voiceHelper.recommendedRestartDelayMs(postTts = postTts)
                        )
                    } else {
                        _translatorState.value = _translatorState.value.copy(isListeningMic = false)
                    }
                }

                if (clean.isNotEmpty() &&
                    !com.example.ai.PublicOnlineTranslator.isNetworkConnected(getApplication()) &&
                    normalizeSpeechCompare(clean) == normalizeSpeechCompare(cachedSource) &&
                    cachedTx.isNotBlank()
                ) {
                    val newMsg = TranslationMessage(
                        id = System.currentTimeMillis(),
                        speaker = cachedSpeaker,
                        originalText = clean,
                        translatedText = cachedTx
                    )
                    _translatorState.value = _translatorState.value.copy(
                        messages = _translatorState.value.messages + newMsg,
                        livePartialTranslation = ""
                    )
                    val targetLang = if (cachedSpeaker == TranslatorSpeaker.ME) {
                        s.translatorOtherLanguage
                    } else {
                        s.translatorMyLanguage
                    }
                    val srcLang = if (cachedSpeaker == TranslatorSpeaker.ME) {
                        s.translatorMyLanguage
                    } else {
                        s.translatorOtherLanguage
                    }
                    if (cachedSpeaker == TranslatorSpeaker.ME) {
                        broadcastTranslationToPeer(
                            originalText = clean,
                            translatedText = cachedTx,
                            sourceLang = srcLang,
                            targetLang = targetLang
                        )
                    }
                    if (s.translatorSpeakAloud) {
                        voiceHelper.speak(
                            text = cachedTx,
                            languageName = targetLang,
                            inCall = (_activeCall.value != null)
                        ) {
                            scheduleRestartIfActive(true)
                        }
                    } else {
                        scheduleRestartIfActive(false)
                    }
                } else if (clean.isNotEmpty()) {
                    translationJob?.cancel()
                    translationJob = viewModelScope.launch {
                        executeTranslationAndAppend(clean, speaker) {
                            scheduleRestartIfActive(s.translatorSpeakAloud)
                        }
                    }
                } else {
                    scheduleRestartIfActive(false)
                }
            },
            onSilenceRetry = {
                partialTranslationJob?.cancel()
                queuedPartialSource = ""
                lastPartialSource = ""
                lastPartialTranslated = ""
                _translatorState.value = _translatorState.value.copy(
                    partialSpeechText = "",
                    livePartialTranslation = ""
                )
                if (continuousListeningActive) {
                    scheduleContinuousRestart(
                        speaker,
                        delayMs = voiceHelper.recommendedRestartDelayMs(postTts = false)
                    )
                } else {
                    _translatorState.value = _translatorState.value.copy(isListeningMic = false)
                }
            },
            onFatalError = { err ->
                continuousListeningActive = false
                partialTranslationJob?.cancel()
                queuedPartialSource = ""
                if (localCallMicYielded && localCallClientDelegate.isInitialized()) {
                    localCallMicYielded = false
                    localCallClient.setMicYieldedForTranslator(false)
                }
                _translatorState.value = _translatorState.value.copy(
                    isListeningMic = false,
                    partialSpeechText = "",
                    livePartialTranslation = "",
                    errorMessage = err
                )
            }
        )
    }

    private fun scheduleContinuousRestart(speaker: TranslatorSpeaker, delayMs: Long) {
        continuousRestartJob?.cancel()
        continuousRestartJob = viewModelScope.launch {
            if (delayMs > 0L) delay(delayMs)
            val activeMode = _translatorState.value.activeSpeaker
            if (continuousListeningActive) {
                beginListeningSession(activeMode.takeIf { it == speaker } ?: activeMode)
            }
        }
    }

    fun stopSpeechTranslation() {
        continuousListeningActive = false
        continuousRestartJob?.cancel()
        partialTranslationJob?.cancel()
        queuedPartialSource = ""
        lastPartialSource = ""
        lastPartialTranslated = ""
        pausedNoiseForTranslator = false
        voiceHelper.stopListening()
        if (localCallMicYielded && localCallClientDelegate.isInitialized()) {
            localCallMicYielded = false
            localCallClient.setMicYieldedForTranslator(false)
        }
        _translatorState.value = _translatorState.value.copy(
            isListeningMic = false,
            partialSpeechText = "",
            livePartialTranslation = ""
        )
    }

    private fun startAutoAnswerCountdown(phoneNumber: String, delaySeconds: Int) {
        autoAnswerJob?.cancel()
        val normTarget = normalizeNumber(phoneNumber)
        autoAnswerJob = viewModelScope.launch {
            val totalSecs = delaySeconds.coerceIn(2, 15)
            for (remaining in totalSecs downTo 1) {
                val cur = _incomingCall.value
                if (cur == null || normalizeNumber(cur.phoneNumber) != normTarget || cur.isSpamOrFraud) {
                    return@launch
                }
                _incomingCall.value = cur.copy(autoAnswerSecondsRemaining = remaining)
                delay(1000L)
            }
            val finalState = _incomingCall.value
            if (finalState != null &&
                normalizeNumber(finalState.phoneNumber) == normTarget &&
                !finalState.isSpamOrFraud &&
                settings.value.aiAutoAnswerEnabled
            ) {
                answerIncomingCall(recordCall = false)
            }
        }
    }

    fun cancelAutoAnswer() {
        autoAnswerJob?.cancel()
        autoAnswerJob = null
        _incomingCall.value = _incomingCall.value?.copy(autoAnswerSecondsRemaining = null)
    }

    fun answerIncomingCall(recordCall: Boolean = false, startOnSpeaker: Boolean = false) {
        autoAnswerJob?.cancel()
        autoAnswerJob = null
        pendingRecordOnAnswer = recordCall
        pendingSpeakerOnAnswer = startOnSpeaker
        feedbackHelper.stopAllIncomingAlerts()
        if (localCallClientDelegate.isInitialized() && localCallClient.session.value != null) {
            localCallClient.answerIncomingLocalCall()
            return
        }
        TelecomCallBridge.answerCall()
    }

    fun declineIncomingCall() {
        autoAnswerJob?.cancel()
        autoAnswerJob = null
        pendingRecordOnAnswer = false
        pendingSpeakerOnAnswer = false
        feedbackHelper.stopAllIncomingAlerts()
        if (localCallClientDelegate.isInitialized() && localCallClient.session.value != null) {
            localCallClient.declineIncomingLocalCall()
            return
        }
        TelecomCallBridge.disconnectCall()
    }

    fun blockAndDeclineIncomingCall(phoneNumber: String) {
        val clean = phoneNumber.trim()
        if (clean.isNotEmpty()) {
            addBlockedNumber(clean, "Blocked from call")
        }
        declineIncomingCall()
    }

    fun silenceIncomingRinger() {
        feedbackHelper.stopAllIncomingAlerts()
        if (localCallClientDelegate.isInitialized() && localCallClient.session.value != null) {
            localCallClient.silenceIncomingRinger()
        }
        TelecomCallBridge.silenceRinger(getApplication())
        _incomingCall.value = _incomingCall.value?.copy(isSilenced = true)
    }

    fun holdAndAnswerWaitingCall() {
        TelecomCallBridge.holdAndAnswerWaitingCall()
    }

    fun endAndAnswerWaitingCall() {
        TelecomCallBridge.endAndAnswerWaitingCall()
    }

    fun declineWaitingCall() {
        TelecomCallBridge.declineWaitingCall()
    }

    fun copyPhoneNumberToClipboard(phoneNumber: String) {
        val clean = phoneNumber.trim()
        if (clean.isEmpty()) return
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Phone number", clean))
        _statusBanner.value = "Copied $clean"
    }

    fun sendQuickSmsAndDecline(phoneNumber: String, message: String) {
        declineIncomingCall()
        val cleaned = phoneNumber.trim()
        if (cleaned.isEmpty()) return
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(cleaned)}")).apply {
            putExtra("sms_body", message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            getApplication<Application>().startActivity(intent)
        } catch (_: Exception) {
            _statusBanner.value = "Messaging app unavailable"
        }
    }

    fun scheduleCallReminderAndDecline(callerName: String, phoneNumber: String, delayMinutes: Int) {
        declineIncomingCall()
        val app = getApplication<Application>()
        com.example.telecom.CallReminderReceiver.schedule(
            context = app,
            callerName = callerName,
            phoneNumber = phoneNumber,
            delayMinutes = delayMinutes
        )
        if (phoneNumber.isNotBlank()) {
            val matched = contacts.value.firstOrNull { numbersMatch(it.phoneNumber, phoneNumber) }
            if (matched != null) {
                ensureDataStreamsStarted()
                viewModelScope.launch {
                    repository.updateContact(
                        matched.copy(tagLabel = "Call back in ${delayMinutes}m")
                    )
                }
            }
        }
        val label = if (delayMinutes >= 60) "${delayMinutes / 60}h" else "${delayMinutes}m"
        _statusBanner.value = "Callback reminder set for $callerName in $label"
    }

    private fun identifyIncomingCallerAsync(phoneNumber: String, fallbackName: String) {
        incomingLookupJob?.cancel()
        incomingLookupJob = viewModelScope.launch {
            try {
                val app = getApplication<Application>()

                val publicLookup = PublicCallerIdClient.lookupPublicApis(app, phoneNumber)
                val analysis = translationEngine.analyzeUnknownCaller(
                    phoneNumber = phoneNumber,
                    contextNote = "Live incoming carrier call",
                    publicLookup = publicLookup
                )
                val norm = normalizeNumber(phoneNumber)
                if (norm.isNotEmpty()) {
                    recordIdentifiedCaller(norm, analysis)
                }
                val current = _incomingCall.value
                if (current != null && normalizeNumber(current.phoneNumber) == norm) {
                    val updatedName = if (!analysis.callerName.equals("Unknown Caller", ignoreCase = true) &&
                        analysis.callerName.isNotBlank()
                    ) {
                        analysis.callerName
                    } else {
                        fallbackName
                    }
                    val badge = when {
                        analysis.isLikelyFraud -> "Fraud Risk · ${analysis.riskScore}%"
                        analysis.isLikelySpam -> "Spammer · ${analysis.riskScore}%"
                        else -> analysis.category
                    }
                    _incomingCall.value = current.copy(
                        callerName = updatedName,
                        tagLabel = badge,
                        isSpamOrFraud = analysis.isLikelySpam || analysis.isLikelyFraud,
                        locationAndCarrier = analysis.locationAndCarrier.ifBlank { current.locationAndCarrier }
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "Incoming live caller lookup skipped: ${e.message}")
                val current = _incomingCall.value
                if (current != null && current.tagLabel == "Identifying...") {
                    _incomingCall.value = current.copy(tagLabel = "Unknown Caller")
                }
            }
        }
    }

    private fun recordIdentifiedCaller(norm: String, analysis: CallerRiskAnalysis) {
        val current = _identifiedCallers.value
        val updated = LinkedHashMap<String, CallerRiskAnalysis>(current.size + 1)
        updated.putAll(current)
        updated[norm] = analysis
        while (updated.size > 120) {
            val oldestKey = updated.keys.firstOrNull() ?: break
            updated.remove(oldestKey)
        }
        _identifiedCallers.value = updated
    }

    fun analyzeUnknownNumber(phoneNumber: String, note: String = "") {
        val trimmed = phoneNumber.trim()
        if (trimmed.isEmpty()) {
            _unknownAnalysisState.value = UnknownIdAnalysisState.Error("Enter a phone number to identify.")
            return
        }
        viewModelScope.launch {
            _unknownAnalysisState.value = UnknownIdAnalysisState.Loading
            try {
                val app = getApplication<Application>()
                val norm = normalizeNumber(trimmed)
                val matchedContact = contacts.value.firstOrNull {
                    numbersMatch(it.phoneNumber, trimmed)
                }
                val isUserBlocked = blockedNumbers.value.any {
                    numbersMatch(it.phoneNumber, trimmed)
                }
                val contextWithLocal = buildString {
                    if (note.isNotBlank()) append(note).append(". ")
                    if (matchedContact != null) append("Saved in device contacts as '${matchedContact.name}'. ")
                    if (isUserBlocked) append("Flagged in user's local Blocklist. ")
                }.trim()


                val publicLookup = PublicCallerIdClient.lookupPublicApis(app, trimmed)
                val result = translationEngine.analyzeUnknownCaller(
                    phoneNumber = trimmed,
                    contextNote = contextWithLocal,
                    publicLookup = publicLookup
                )
                if (norm.isNotEmpty()) {
                    recordIdentifiedCaller(norm, result)
                }
                _unknownAnalysisState.value = UnknownIdAnalysisState.Success(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Unknown caller analysis failed", e)
                _unknownAnalysisState.value = UnknownIdAnalysisState.Error(
                    formatAiError(e, "Failed to analyze number.")
                )
            }
        }
    }

    fun refreshPublicSpamDatabase() {
        viewModelScope.launch {
            try {
                val count = PublicCallerIdClient.refreshPublicSpamFeeds(getApplication())
                _statusBanner.value = if (count > 0) {
                    "Updated caller ID & spam database ($count entries)"
                } else {
                    "Public Caller ID feeds ready"
                }
            } catch (_: Exception) {
                _statusBanner.value = "Unable to refresh public spam lists offline"
            }
        }
    }

    fun scanLatestUnknownFromLogs() {
        val contactIndex = PhoneNumberCanonicalizer.buildContactPhoneIndex(contacts.value)
        val unknownLog = callLogs.value.firstOrNull {
            PhoneNumberCanonicalizer.digitsOnly(it.phoneNumber).isNotEmpty() &&
                PhoneNumberCanonicalizer.findMatchingContact(it.phoneNumber, contactIndex) == null
        }
        if (unknownLog == null) {
            _unknownAnalysisState.value = UnknownIdAnalysisState.Error(
                "No unsaved unknown numbers found in recent call history."
            )
            return
        }
        analyzeUnknownNumber(unknownLog.phoneNumber, "Recent ${unknownLog.direction.lowercase()} call at ${unknownLog.formattedTime}")
    }

    fun resetUnknownAnalysis() {
        _unknownAnalysisState.value = UnknownIdAnalysisState.Idle
    }

    fun analyzeAmbientNoiseWithAi() {
        val wavBytes = noiseTelemetry.value.lastSampleWavBytes
        if (wavBytes == null || wavBytes.size < 4096) {
            _noiseAiAdviceState.value = NoiseAiAdviceState.Error(
                "Tap 'Test Live Noise Reduction' for 2 seconds first so we can capture a real microphone sample."
            )
            return
        }
        viewModelScope.launch {
            _noiseAiAdviceState.value = NoiseAiAdviceState.Loading
            try {

                val advice = translationEngine.analyzeAmbientNoiseSample(wavBytes)
                val matchedLevel = when {
                    advice.recommendedLevel.contains("Ultra", ignoreCase = true) -> NoiseSuppressionLevel.ULTRA
                    advice.recommendedLevel.contains("Balanced", ignoreCase = true) -> NoiseSuppressionLevel.BALANCED
                    else -> NoiseSuppressionLevel.STRONG
                }
                setNoiseSuppressionLevel(matchedLevel)
                _noiseAiAdviceState.value = NoiseAiAdviceState.Success(advice)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Ambient noise AI profiling failed", e)
                _noiseAiAdviceState.value = NoiseAiAdviceState.Error(
                    formatAiError(e, "AI noise profiling failed.")
                )
            }
        }
    }

    fun toggleLiveNoiseMonitor(enableNoiseReduction: Boolean) {
        if (noiseEngine.telemetry.value.isActive) {
            noiseEngine.stop()
        } else {
            if (_activeCall.value != null) {
                _statusBanner.value = "End the active call before running the live mic DSP tester"
                return
            }
            noiseEngine.setSuppressionLevel(settings.value.aiNoiseLevel)
            noiseEngine.start(enableNoiseReduction)
        }
    }

    fun stopLiveNoiseMonitor() {
        noiseEngine.stop()
    }

    fun setNoiseSuppressionLevel(level: NoiseSuppressionLevel) {
        noiseEngine.setSuppressionLevel(level)
        getApplication<Application>()
            .getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(LocalCallIpc.PREF_AI_NOISE_LEVEL, level.name)
            .apply()
        if (localCallClientDelegate.isInitialized()) {
            val s = settings.value
            localCallClient.updateNoiseConfig(s.aiNoiseReduction, level, s.aiVoiceExtrasPreset)
        }
        viewModelScope.launch {
            settingsStore.updateNoiseLevel(level)
        }
    }

    fun setNoiseLoopbackMonitor(enabled: Boolean) {
        noiseEngine.setLoopbackMonitor(enabled)
    }

    fun updateSettingBoolean(keyName: String, value: Boolean) {
        ensureDataStreamsStarted()
        viewModelScope.launch {
            settingsStore.updateBoolean(keyName, value)
            if (keyName == "proximity_sensor_enabled") {
                TelecomCallBridge.setProximitySensorEnabled(value)
            }
            if (keyName == "flash_for_calls") {
                getApplication<Application>()
                    .getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(LocalCallIpc.PREF_FLASH_ENABLED, value)
                    .apply()
                if (localCallClientDelegate.isInitialized()) {
                    localCallClient.updateFlashForCalls(value)
                }
            }
            if (keyName == "local_call_background_service") {
                getApplication<Application>()
                    .getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(LocalCallIpc.PREF_BG_ENABLED, value)
                    .apply()
                if (localCallClientDelegate.isInitialized()) {
                    localCallClient.setKeepBackgroundAlive(value)
                }
            }
            if (keyName == "ai_noise_reduction") {
                noiseEngine.setNoiseReductionEnabled(value)
                getApplication<Application>()
                    .getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(LocalCallIpc.PREF_AI_NOISE_ENABLED, value)
                    .apply()
                if (localCallClientDelegate.isInitialized()) {
                    val s = settings.value
                    localCallClient.updateNoiseConfig(value, s.aiNoiseLevel, s.aiVoiceExtrasPreset)
                }
                // Never run a background AudioRecord during cellular calls unless user explicitly started live Noise Lab.
                if (_activeCall.value != null && noiseEngineDelegate.isInitialized() && noiseEngine.telemetry.value.isActive) {
                    noiseEngine.setCleanPcmConsumer(null)
                    noiseEngine.stop()
                }
            }
        }
    }

    fun saveContactPosterSettings(
        mode: String,
        source: String,
        libraryIndex: Int,
        colorIndex: Int,
        gradientIndex: Int,
        photoUri: String,
        blurEnabled: Boolean
    ) {
        ensureDataStreamsStarted()
        viewModelScope.launch {
            settingsStore.updateContactPosterSettings(
                mode = mode,
                source = source,
                libraryIndex = libraryIndex,
                colorIndex = colorIndex,
                gradientIndex = gradientIndex,
                photoUri = photoUri,
                blurEnabled = blurEnabled
            )
            _statusBanner.value = "Contact Poster saved"
        }
    }

    fun updateCallerIdMode(mode: com.example.data.preferences.CallerIdDisplayMode) {
        ensureDataStreamsStarted()
        val isFullscreen = mode == com.example.data.preferences.CallerIdDisplayMode.FULLSCREEN
        TelecomCallBridge.setFullscreenCallerIdPreferred(isFullscreen)
        getApplication<Application>()
            .getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(LocalCallIpc.PREF_FULLSCREEN_CALLER_ID, isFullscreen)
            .apply()
        if (localCallClientDelegate.isInitialized()) {
            localCallClient.updateFullscreenCallerId(isFullscreen)
        }
        viewModelScope.launch {
            settingsStore.updateCallerIdMode(mode)
        }
    }

    fun updateAutoUpdateDataMode(mode: String) {
        ensureDataStreamsStarted()
        viewModelScope.launch {
            settingsStore.updateAutoUpdateDataMode(mode)
        }
    }

    fun updateTtyMode(mode: String) {
        ensureDataStreamsStarted()
        viewModelScope.launch {
            settingsStore.updateTtyMode(mode)
        }
    }

    fun updateAutoAnswerConfig(delaySeconds: Int, mode: String) {
        ensureDataStreamsStarted()
        viewModelScope.launch {
            settingsStore.updateAutoAnswerConfig(delaySeconds, mode)
        }
    }

    fun updateVoiceExtrasPreset(preset: VoiceExtrasPreset) {
        ensureDataStreamsStarted()
        noiseEngine.setVoicePreset(preset)
        getApplication<Application>()
            .getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(LocalCallIpc.PREF_AI_VOICE_PRESET, preset.name)
            .apply()
        if (localCallClientDelegate.isInitialized()) {
            val s = settings.value
            localCallClient.updateNoiseConfig(s.aiNoiseReduction, s.aiNoiseLevel, preset)
        }
        viewModelScope.launch {
            settingsStore.updateVoiceExtrasPreset(preset)
        }
    }

    fun updateVideoCallResolution(resolutionKey: String) {
        ensureDataStreamsStarted()
        viewModelScope.launch {
            settingsStore.updateVideoCallResolution(resolutionKey)
        }
    }

    fun updateVideoCallFps(fps: Int) {
        ensureDataStreamsStarted()
        viewModelScope.launch {
            settingsStore.updateVideoCallFps(fps)
        }
    }

    fun generateSummaryForLatestCall() {
        ensureDataStreamsStarted()
        val latest = callLogs.value.firstOrNull()
        val latestRec = recordings.value.firstOrNull()
        val contactName = latest?.contactName?.ifBlank { latest.phoneNumber } ?: "Recent Contact"
        val phoneNumber = latest?.phoneNumber.orEmpty()
        val direction = latest?.direction ?: CallDirection.OUTGOING.name
        val duration = latest?.durationSeconds ?: 48
        val transcriptLines = _translatorState.value.messages
            .filter { !it.isSystemInfo && it.translatedText.isNotBlank() }
            .map { "${it.originalText} → ${it.translatedText}" }

        viewModelScope.launch {
            _isGeneratingSummary.value = true
            try {
                val result = callSummaryRepository.generateCallSummary(
                    CallSummaryRequest(
                        contactName = contactName,
                        phoneNumber = phoneNumber,
                        direction = direction,
                        durationSeconds = duration,
                        transcriptLines = transcriptLines,
                        recordingFileName = latestRec?.name.orEmpty()
                    )
                )
                repository.insertCallSummary(
                    CallSummaryEntity(
                        contactName = contactName,
                        phoneNumber = phoneNumber,
                        direction = direction,
                        durationSeconds = duration,
                        headline = result.headline,
                        highlights = result.highlights.joinToString("\n"),
                        actionItems = result.actionItems.joinToString("\n"),
                        recordingFileName = latestRec?.name.orEmpty(),
                        providerLabel = result.providerName
                    )
                )
                _statusBanner.value = "Call recap saved (${result.providerName})"
            } finally {
                _isGeneratingSummary.value = false
            }
        }
    }

    fun generateManualCallSummary(contactName: String, phoneNumber: String, note: String) {
        ensureDataStreamsStarted()
        val cleanName = contactName.trim().ifBlank { "Manual Call Note" }
        val cleanPhone = phoneNumber.trim()
        val cleanNote = note.trim()
        viewModelScope.launch {
            _isGeneratingSummary.value = true
            try {
                val result = callSummaryRepository.generateCallSummary(
                    CallSummaryRequest(
                        contactName = cleanName,
                        phoneNumber = cleanPhone,
                        direction = CallDirection.OUTGOING.name,
                        durationSeconds = 0,
                        initialNote = cleanNote
                    )
                )
                repository.insertCallSummary(
                    CallSummaryEntity(
                        contactName = cleanName,
                        phoneNumber = cleanPhone,
                        direction = CallDirection.OUTGOING.name,
                        durationSeconds = 0,
                        headline = result.headline,
                        highlights = result.highlights.joinToString("\n"),
                        actionItems = result.actionItems.joinToString("\n"),
                        userNote = cleanNote,
                        providerLabel = result.providerName
                    )
                )
                _statusBanner.value = "Call note & recap saved (${result.providerName})"
            } finally {
                _isGeneratingSummary.value = false
            }
        }
    }

    fun saveCallSummaryNote(summaryId: Long, note: String) {
        ensureDataStreamsStarted()
        viewModelScope.launch {
            repository.updateCallSummaryNote(summaryId, note.trim())
            _statusBanner.value = "Call summary note updated"
        }
    }

    fun deleteCallSummary(summaryId: Long) {
        ensureDataStreamsStarted()
        viewModelScope.launch {
            repository.deleteCallSummary(summaryId)
        }
    }

    fun updateDefaultSimSlot(slot: Int) {
        ensureDataStreamsStarted()
        viewModelScope.launch {
            settingsStore.updateDefaultSimSlot(slot)
        }
    }

    fun addContact(name: String, number: String, label: String = "Mobile") {
        if (name.isBlank() || number.isBlank()) return
        viewModelScope.launch {
            repository.addContact(name, number, label)
            _statusBanner.value = "Saved $name"
        }
    }

    fun openSystemAddContact(prefillName: String = "", prefillNumber: String = "") {
        val intent = Intent(ContactsContract.Intents.Insert.ACTION).apply {
            type = ContactsContract.RawContacts.CONTENT_TYPE
            if (prefillName.isNotBlank()) putExtra(ContactsContract.Intents.Insert.NAME, prefillName)
            if (prefillNumber.isNotBlank()) putExtra(ContactsContract.Intents.Insert.PHONE, prefillNumber)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            getApplication<Application>().startActivity(intent)
        } catch (_: Exception) {
            _statusBanner.value = "System Contacts editor unavailable"
        }
    }

    fun openSystemEditContact(contact: ContactEntity) {
        val app = getApplication<Application>()
        if (contact.deviceContactId != null && !contact.deviceLookupKey.isNullOrBlank()) {
            val lookupUri = ContactsContract.Contacts.getLookupUri(
                contact.deviceContactId,
                contact.deviceLookupKey
            )
            val editIntent = Intent(Intent.ACTION_EDIT).apply {
                setDataAndType(lookupUri, ContactsContract.Contacts.CONTENT_ITEM_TYPE)
                putExtra("finishActivityOnSaveCompleted", true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                app.startActivity(editIntent)
                return
            } catch (_: Exception) {
            }
        }
        openSystemAddContact(contact.name, contact.phoneNumber)
    }

    fun sendSms(number: String) {
        val cleaned = number.trim()
        if (cleaned.isEmpty()) return
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(cleaned)}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            getApplication<Application>().startActivity(intent)
        } catch (_: Exception) {
            _statusBanner.value = "Messaging app unavailable"
        }
    }

    fun shareContact(name: String, number: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "$name: $number")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "Share contact").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            getApplication<Application>().startActivity(chooser)
        } catch (_: Exception) {
        }
    }

    fun openContactInfo(contact: ContactEntity) {
        ensureDataStreamsStarted()
        refreshLocalRegisteredPeers()
        _selectedContactId.value = contact.id
        _activeContactForInfo.value = contact
        _activeContactDetails.value = ContactRichDetails(
            firstName = contact.name.substringBefore(" "),
            surname = contact.name.substringAfter(" ", ""),
            company = contact.company,
            phones = listOf(ContactPhoneEntry(contact.phoneNumber, contact.label)),
            email = contact.email,
            birthday = contact.birthday,
            address = contact.address,
            notes = contact.notes,
            accountName = contact.accountName.ifBlank { "Device storage" },
            carrierName = ""
        )
        contactInfoObserverJob?.cancel()
        contactInfoObserverJob = viewModelScope.launch {
            launch {
                contacts.collect { list ->
                    val currentId = _selectedContactId.value ?: return@collect
                    list.firstOrNull { it.id == currentId }?.let { latest ->
                        _activeContactForInfo.value = latest
                    }
                }
            }
            _activeContactDetails.value = repository.loadContactRichDetails(contact)
        }
    }

    fun prepareEditContact(contact: ContactEntity?, prefillNumber: String = "") {
        _editingContactTarget.value = contact
        _editPrefillNumber.value = prefillNumber
        if (contact != null) {
            _selectedContactId.value = contact.id
            _activeContactForInfo.value = contact
            viewModelScope.launch {
                _activeContactDetails.value = repository.loadContactRichDetails(contact)
            }
        } else {
            _activeContactDetails.value = ContactRichDetails(
                phones = if (prefillNumber.isNotBlank()) listOf(ContactPhoneEntry(prefillNumber, "Mobile")) else listOf(ContactPhoneEntry("", "Mobile")),
                accountName = "Device storage"
            )
        }
    }

    fun saveEditedContact(
        firstName: String,
        surname: String,
        company: String,
        phones: List<ContactPhoneEntry>,
        email: String,
        birthday: String,
        address: String,
        notes: String,
        tagLabel: String?,
        photoUri: String?,
        isFavorite: Boolean,
        callingCardTheme: Int,
        accountName: String,
        onSaved: (Long) -> Unit = {}
    ) {
        val target = _editingContactTarget.value
        viewModelScope.launch {
            val savedId = repository.saveFullContact(
                existing = target,
                firstName = firstName,
                surname = surname,
                company = company,
                phones = phones,
                email = email,
                birthday = birthday,
                address = address,
                notes = notes,
                tagLabel = tagLabel,
                photoUri = photoUri,
                isFavorite = isFavorite,
                callingCardTheme = callingCardTheme,
                accountName = accountName
            )
            _selectedContactId.value = savedId
            repository.getContactById(savedId)?.let { saved ->
                _activeContactDetails.value = repository.loadContactRichDetails(saved)
            }
            _statusBanner.value = "Contact saved"
            onSaved(savedId)
        }
    }

    fun toggleContactWhitelist(contact: ContactEntity) {
        viewModelScope.launch {
            repository.updateContact(contact.copy(isWhitelisted = !contact.isWhitelisted))
        }
    }

    fun toggleContactFavorite(contact: ContactEntity) {
        viewModelScope.launch {
            repository.updateContact(contact.copy(isFavorite = !contact.isFavorite))
        }
    }

    fun updateContactPreferredSim(contact: ContactEntity, simSlot: Int) {
        viewModelScope.launch {
            repository.updateContact(contact.copy(preferredSimSlot = simSlot))
            _statusBanner.value = when (simSlot) {
                1 -> "Calling SIM set to SIM 1"
                2 -> "Calling SIM set to SIM 2"
                else -> "Calling SIM set to default"
            }
        }
    }

    fun updateContactVoicemail(contact: ContactEntity, sendToVoicemail: Boolean) {
        viewModelScope.launch {
            repository.updateContact(contact.copy(sendToVoicemail = sendToVoicemail))
        }
    }

    fun updateContactRingtone(contact: ContactEntity, ringtoneName: String) {
        viewModelScope.launch {
            repository.updateContact(contact.copy(ringtoneName = ringtoneName))
            _statusBanner.value = "Ringtone updated"
        }
    }

    fun updateContactReminder(contact: ContactEntity, reminderNote: String) {
        viewModelScope.launch {
            repository.updateContact(contact.copy(tagLabel = reminderNote.trim().ifBlank { null }))
            _statusBanner.value = if (reminderNote.isBlank()) "Reminder cleared" else "Reminder saved"
        }
    }

    fun updateContactAccount(contact: ContactEntity, accountName: String) {
        val clean = accountName.trim().ifBlank { "Device storage" }
        viewModelScope.launch {
            repository.updateContact(contact.copy(accountName = clean))
            if (_selectedContactId.value == contact.id) {
                _activeContactDetails.value = _activeContactDetails.value.copy(accountName = clean)
            }
            _statusBanner.value = "Moved to $clean"
        }
    }

    fun deleteContact(id: Long) {
        viewModelScope.launch {
            if (_selectedContactId.value == id) {
                _selectedContactId.value = null
                _activeContactForInfo.value = null
                contactInfoObserverJob?.cancel()
                contactInfoObserverJob = null
            }
            repository.deleteContact(id)
        }
    }

    fun assignSpeedDial(digit: Int, contact: ContactEntity?) {
        viewModelScope.launch {
            repository.assignSpeedDial(digit, contact)
        }
    }

    fun addBlockedNumber(number: String, label: String = "Blacklist") {
        viewModelScope.launch {
            repository.addBlockedNumber(number, label)
            _statusBanner.value = "Blocked $number"
        }
    }

    fun removeBlockedNumber(id: Long) {
        viewModelScope.launch {
            repository.removeBlockedNumber(id)
        }
    }

    fun deleteCallLog(log: CallLogEntity) {
        viewModelScope.launch {
            repository.deleteCallLog(log)
        }
    }

    fun clearAllCallLogs() {
        viewModelScope.launch {
            repository.clearCallLogs()
        }
    }

    private var playbackCollectorStarted = false

    private fun ensurePlaybackCollector() {
        if (playbackCollectorStarted) return
        playbackCollectorStarted = true
        viewModelScope.launch {
            audioRecorder.playbackState.collect { st ->
                _recordingPlaybackState.value = st
                _playingRecordingPath.value = if (st.isPlaying) st.filePath else null
            }
        }
    }

    fun refreshRecordings() {
        viewModelScope.launch(Dispatchers.IO) {
            _recordings.value = CallAudioRecorder.listRecordings(getApplication())
        }
    }

    fun togglePlayRecording(file: File) {
        ensurePlaybackCollector()
        if (_playingRecordingPath.value == file.absolutePath) {
            audioRecorder.stopPlayback()
            _playingRecordingPath.value = null
        } else {
            _playingRecordingPath.value = file.absolutePath
            audioRecorder.playRecording(file) {
                _playingRecordingPath.value = null
            }
        }
    }

    fun togglePlayPauseRecording(file: File) {
        ensurePlaybackCollector()
        audioRecorder.pauseOrResumePlayback(file) {
            _playingRecordingPath.value = null
        }
    }

    fun seekRecordingPlayback(positionMs: Int) {
        if (!audioRecorderDelegate.isInitialized()) return
        audioRecorder.seekPlayback(positionMs)
    }

    fun stopRecordingPlayback() {
        if (audioRecorderDelegate.isInitialized()) {
            audioRecorder.stopPlayback()
        }
        _playingRecordingPath.value = null
        _recordingPlaybackState.value = RecordingPlaybackState()
    }

    fun shareRecording(file: File) {
        val ok = audioRecorder.shareRecording(getApplication(), file)
        if (!ok) {
            _statusBanner.value = "Unable to share this recording"
        }
    }

    fun deleteRecording(file: File) {
        if (_recordingPlaybackState.value.filePath == file.absolutePath ||
            _playingRecordingPath.value == file.absolutePath
        ) {
            stopRecordingPlayback()
        }
        viewModelScope.launch(Dispatchers.IO) {
            if (file.exists()) {
                file.delete()
            }
            _recordings.value = CallAudioRecorder.listRecordings(getApplication())
        }
    }

    fun openWhatsAppCall(number: String) {
        val cleaned = number.filter { it.isDigit() || it == '+' }.ifBlank {
            callLogs.value.firstOrNull()?.phoneNumber.orEmpty()
        }
        val app = getApplication<Application>()
        val uri = if (cleaned.isNotBlank()) {
            Uri.parse("https://wa.me/${cleaned.removePrefix("+")}")
        } else {
            Uri.parse("https://wa.me/")
        }
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            app.startActivity(intent)
        } catch (_: Exception) {
            _statusBanner.value = "WhatsApp is not installed on this device"
        }
    }

    private fun formatAiError(e: Exception, fallback: String): String {
        val raw = e.localizedMessage.orEmpty()
        return raw.ifBlank { fallback }
    }

    private fun normalizeNumber(raw: String): String = PhoneNumberCanonicalizer.digitsOnly(raw)

    private fun numbersMatch(a: String, b: String): Boolean = PhoneNumberCanonicalizer.numbersMatch(a, b)

    override fun onCleared() {
        super.onCleared()
        if (noiseEngineDelegate.isInitialized()) {
            noiseEngine.stop()
        }
        if (audioRecorderDelegate.isInitialized()) {
            audioRecorder.stopRecording()
            audioRecorder.stopPlayback()
        }
        if (feedbackHelperDelegate.isInitialized()) {
            feedbackHelper.release()
        }
        if (voiceHelperDelegate.isInitialized()) {
            voiceHelper.release()
        }
        if (liveTranslationSyncDelegate.isInitialized()) {
            liveTranslationSync.stop()
        }
        if (localCallClientDelegate.isInitialized()) {
            localCallClient.unbindKeepingServiceAlive()
        }
    }
}
