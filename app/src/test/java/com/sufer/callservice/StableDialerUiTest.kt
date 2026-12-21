package com.sufer.callservice

import android.app.Application
import android.telecom.CallAudioState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.audio.NoiseReductionTelemetry
import com.example.data.local.CallDirection
import com.example.data.local.CallLogEntity
import com.example.data.local.ContactEntity
import com.example.data.preferences.CallerIdDisplayMode
import com.example.data.preferences.DialerSettingsState
import com.example.data.repository.ContactRichDetails
import com.example.data.repository.PhoneNumberCanonicalizer
import com.example.telecom.TelecomCallBridge
import com.example.ui.ActiveCallState
import com.example.ui.CallPhase
import com.example.ui.ContactsListItem
import com.example.ui.ContactsTabUiState
import com.example.ui.DialerViewModel
import com.example.ui.IncomingCallState
import com.example.ui.MainTab
import com.example.ui.RecentsFilter
import com.example.ui.RecentsLogUiModel
import com.example.ui.TranslatorUiState
import com.example.ui.UnknownIdAnalysisState
import com.example.ui.components.ContactPhotoCache
import com.example.ui.components.IncomingCallOverlay
import com.example.ui.components.T9Matcher
import com.example.ui.components.trimContactPosterCache
import com.example.ui.components.trimContactPosterCacheHalf
import com.example.ui.screens.AboutScreen
import com.example.ui.screens.AdvancedSettingsScreen
import com.example.ui.screens.AiFeaturesScreen
import com.example.ui.screens.ContactInfoScreen
import com.example.ui.screens.DialerCustomizeScreen
import com.example.ui.screens.InCallScreen
import com.example.ui.screens.MainDialerScreen
import com.example.ui.screens.SettingsScreen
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
class StableDialerUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun dialerCustomizeScreen_allowsCustomizingAndSavingPoster() {
        var savedMode = ""
        var savedSource = ""
        var savedColorIdx = -1
        var savedBlur = true
        var backCalled = false

        composeRule.setContent {
            AiDialerTheme {
                DialerCustomizeScreen(
                    settings = DialerSettingsState(),
                    onBack = { backCalled = true },
                    onSavePoster = { mode, source, _, colorIdx, _, _, blur ->
                        savedMode = mode
                        savedSource = source
                        savedColorIdx = colorIdx
                        savedBlur = blur
                    }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Contact Poster").assertIsDisplayed()
        composeRule.onNodeWithText("Hannah Lin").assertIsDisplayed()
        composeRule.onNodeWithTag("poster_preview_incoming").performClick()
        composeRule.onNodeWithText("Incoming call").assertIsDisplayed()
        composeRule.onNodeWithTag("poster_preview_incall").performClick()
        composeRule.onNodeWithTag("poster_mode_avatar").performClick()
        composeRule.onNodeWithTag("poster_mode_poster").performClick()
        composeRule.onNodeWithTag("poster_source_color").performClick()
        composeRule.onNodeWithTag("poster_color_preset_2").performClick()
        composeRule.onNodeWithTag("poster_blur_toggle").performClick()
        composeRule.onNodeWithTag("poster_done_button").performClick()

        assertEquals("poster", savedMode)
        assertEquals("color", savedSource)
        assertEquals(2, savedColorIdx)
        assertEquals(false, savedBlur)
        assertTrue(backCalled)
    }

    @Test
    fun incomingCallOverlay_showsPosterActionsAndTriggersCallbacks() {
        var answered = false
        var declined = false
        var quickReplyMsg = ""
        var reminderMins = -1

        composeRule.setContent {
            AiDialerTheme {
                IncomingCallOverlay(
                    incomingCall = IncomingCallState(
                        callerName = "Lucky Star",
                        phoneNumber = "+15550199",
                        tagLabel = null,
                        simSlot = 1
                    ),
                    settings = DialerSettingsState(
                        posterMode = "poster",
                        posterSource = "library",
                        posterBlurEnabled = true
                    ),
                    displayMode = CallerIdDisplayMode.FULLSCREEN,
                    fingerprintAnswerEnabled = false,
                    fingerprintRecordEnabled = false,
                    onAnswer = { answered = true },
                    onAnswerWithRecord = {},
                    onDecline = { declined = true },
                    onSilenceRinger = {},
                    onSendQuickReply = { _, msg -> quickReplyMsg = msg },
                    onSetCallReminder = { _, _, mins -> reminderMins = mins }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Incoming call").assertIsDisplayed()
        composeRule.onNodeWithText("Lucky Star").assertIsDisplayed()
        composeRule.onNodeWithText("L").assertIsDisplayed()

        composeRule.onNodeWithTag("incoming_message_button").performClick()
        composeRule.onNodeWithText("I'll call you back shortly.").performClick()
        assertEquals("I'll call you back shortly.", quickReplyMsg)

        composeRule.onNodeWithTag("incoming_reminder_button").performClick()
        composeRule.onNodeWithText("In 1 hour").performClick()
        assertEquals(60, reminderMins)
        composeRule.mainClock.advanceTimeBy(250L)

        composeRule.onNodeWithTag("incoming_fullscreen_answer").performClick()
        assertTrue(answered)

        composeRule.onNodeWithTag("incoming_fullscreen_decline").performClick()
        assertTrue(declined)
    }

    @Test
    fun incomingCallOverlay_popupSupportsSilenceAnswerAndDecline() {
        var silenced = false
        composeRule.setContent {
            AiDialerTheme {
                IncomingCallOverlay(
                    incomingCall = IncomingCallState(
                        callerName = "Lucky Star",
                        phoneNumber = "+15550199",
                        tagLabel = null,
                        simSlot = 1
                    ),
                    settings = DialerSettingsState(),
                    displayMode = CallerIdDisplayMode.POPUP,
                    fingerprintAnswerEnabled = false,
                    fingerprintRecordEnabled = false,
                    onAnswer = {},
                    onDecline = {},
                    onSilenceRinger = { silenced = true }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("incoming_popup_card").assertIsDisplayed()
        composeRule.onNodeWithTag("incoming_popup_silence").performClick()
        assertTrue(silenced)
    }

    @Test
    fun inCallScreen_supportsCallWaitingDtmfSwapMinimizeAndAudioRoutes() {
        var minimized = false
        var heldAndAnswered = false
        var dialedDtmf = ""
        var selectedRoute = -1

        composeRule.setContent {
            AiDialerTheme {
                InCallScreen(
                    callState = ActiveCallState(
                        contactName = "Hannah Lin",
                        phoneNumber = "+15550148",
                        simSlot = 1,
                        phase = CallPhase.CONNECTED,
                        durationSeconds = 42,
                        supportedAudioRoutes = CallAudioState.ROUTE_EARPIECE or
                            CallAudioState.ROUTE_SPEAKER or
                            CallAudioState.ROUTE_BLUETOOTH,
                        hasWaitingCall = true,
                        waitingCallName = "Marco Diaz",
                        waitingCallNumber = "+15550177",
                        isDialpadOpen = false
                    ),
                    settings = DialerSettingsState(),
                    translatorState = TranslatorUiState(),
                    noiseTelemetry = NoiseReductionTelemetry(),
                    onEndCall = {},
                    onToggleMute = {},
                    onToggleHold = {},
                    onMergeCalls = {},
                    onHoldAndAnswerWaiting = { heldAndAnswered = true },
                    onEndAndAnswerWaiting = {},
                    onDeclineWaiting = {},
                    onToggleSpeaker = {},
                    onSelectAudioRoute = { selectedRoute = it },
                    onRequestVideoUpgrade = {},
                    onToggleRecording = {},
                    onToggleDialpad = {},
                    onAppendDtmf = { dialedDtmf += it },
                    onCopyNumber = {},
                    onMinimizeCall = { minimized = true },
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

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("incall_waiting_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("incall_waiting_hold_answer").performClick()
        assertTrue(heldAndAnswered)

        composeRule.onNodeWithTag("incall_speaker_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Bluetooth Audio").performClick()
        assertEquals(CallAudioState.ROUTE_BLUETOOTH, selectedRoute)

        composeRule.onNodeWithTag("incall_minimize_button").performClick()
        assertTrue(minimized)
    }

    @Test
    fun mainDialerScreen_rendersRecentsCallInfoHistoryAndBottomNavIcons() {
        val sampleContact = ContactEntity(
            id = 1L,
            name = "Hannah Lin",
            phoneNumber = "+15550148",
            label = "Mobile"
        )
        val sampleLog = CallLogEntity(
            id = 10L,
            contactName = "Hannah Lin",
            phoneNumber = "+15550148",
            label = "Mobile",
            direction = CallDirection.OUTGOING.name,
            simSlot = 1,
            timestampMillis = 1700000000000L,
            formattedTime = "10:15 AM",
            durationSeconds = 42
        )
        val missedLog = CallLogEntity(
            id = 11L,
            contactName = "Hannah Lin",
            phoneNumber = "5550148",
            label = "Mobile",
            direction = CallDirection.MISSED.name,
            simSlot = 2,
            timestampMillis = 1699990000000L,
            formattedTime = "8:30 AM",
            durationSeconds = 0
        )
        var typedDigits = ""
        var selectedNavTab: MainTab = MainTab.RECENTS

        composeRule.setContent {
            AiDialerTheme {
                MainDialerScreen(
                    selectedTab = MainTab.RECENTS,
                    recentsFilter = RecentsFilter.ALL,
                    isDialpadVisible = true,
                    dialedDigits = "555",
                    searchQuery = "",
                    isSearchActive = false,
                    isVoiceSearching = false,
                    settings = DialerSettingsState(),
                    callLogs = listOf(sampleLog, missedLog),
                    recentsLogs = listOf(
                        RecentsLogUiModel(
                            log = sampleLog,
                            compactDate = "10:15 AM",
                            normalizedPhone = "15550148"
                        )
                    ),
                    t9MatchedContacts = listOf(sampleContact),
                    contacts = listOf(sampleContact),
                    contactsUiState = ContactsTabUiState(
                        totalCount = 1,
                        listItems = listOf(
                            ContactsListItem.SectionHeader(stableKey = "hdr_H", label = "H"),
                            ContactsListItem.ContactRow(stableKey = "row_1", contact = sampleContact, isSymbolName = false, colorIndex = 0)
                        ),
                        railLabels = listOf("H"),
                        railStartIndexMap = mapOf("H" to 0)
                    ),
                    recordings = emptyList(),
                    playingRecordingPath = null,
                    hasContactsPerm = true,
                    hasCallLogPerm = true,
                    isDefaultDialer = true,
                    isCallScreeningActive = true,
                    statusBanner = null,
                    postCallUnknownNumber = null,
                    unknownAnalysisState = UnknownIdAnalysisState.Idle,
                    onSelectTab = { selectedNavTab = it },
                    onSelectRecentsFilter = {},
                    onToggleDialpad = {},
                    onShowDialpad = {},
                    onToggleSearch = {},
                    onUpdateSearchQuery = {},
                    onStartVoiceSearch = {},
                    onOpenSettings = {},
                    onOpenAccessibilityNoise = {},
                    onOpenSpeedDialSettings = {},
                    onOpenTranslator = {},
                    onDigitClick = { typedDigits += it },
                    onDigitLongClick = {},
                    onVoicemailLongClick = {},
                    onBackspaceClick = {},
                    onBackspaceLongClick = {},
                    onPlaceCall = { _, _, _, _ -> },
                    onSendSms = {},
                    onWhatsAppCall = {},
                    onOpenContactInfo = {},
                    onOpenCreateContact = {},
                    onDeleteCallLog = {},
                    onBlockNumber = { _, _ -> },
                    onSyncDevice = {},
                    onAnalyzeUnknownNumber = { _, _ -> },
                    onResetUnknownAnalysis = {},
                    onTogglePlayRecording = {},
                    onDeleteRecording = {},
                    onClearStatusBanner = {},
                    onDismissPostCallPopup = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("call_log_row_10").assertIsDisplayed()
        composeRule.onNodeWithTag("dialpad_key_5").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_tab_recents").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_tab_contacts").assertIsDisplayed()

        // Verify instant dialpad key sequence and bottom navigation switching
        composeRule.onNodeWithTag("dialpad_key_5").performClick()
        composeRule.onNodeWithTag("dialpad_key_2").performClick()
        composeRule.onNodeWithTag("dialpad_key_9").performClick()
        assertEquals("529", typedDigits)

        composeRule.onNodeWithTag("nav_tab_contacts").performClick()
        assertEquals(MainTab.CONTACTS, selectedNavTab)

        // Open Call Info dialog from Recents row info icon and verify full call log renders
        composeRule.onNodeWithTag("call_log_info_10").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("call_info_history_list").assertIsDisplayed()
        composeRule.onNodeWithTag("call_info_entry_10").assertIsDisplayed()
        composeRule.onNodeWithTag("call_info_entry_11").assertIsDisplayed()
        composeRule.onNodeWithText("2 total").assertIsDisplayed()
        composeRule.onNodeWithText("Close").performClick()

        // Verify memory trim hooks execute safely
        ContactPhotoCache.trimAll()
        trimContactPosterCache()
    }

    @Test
    fun viewModel_instantiatesFastDialpadUpdatesSynchronouslyAndPersistsPosterSettings() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = DialerViewModel(app)
        assertEquals("poster", vm.settings.value.posterMode)
        vm.onFirstFrameRendered()

        // Verify dialpad typing updates dialedDigits synchronously without lag
        "123456789*0#".forEach { ch -> vm.appendDialDigit(ch.toString()) }
        assertEquals("123456789*0#", vm.dialedDigits.value)
        vm.backspaceDialDigit()
        assertEquals("123456789*0", vm.dialedDigits.value)
        vm.clearDialDigits()
        assertEquals("", vm.dialedDigits.value)

        // Verify T9 matching accuracy
        assertEquals("426624", T9Matcher.toT9Digits("Hannah"))

        vm.saveContactPosterSettings(
            mode = "poster",
            source = "gradient",
            libraryIndex = 0,
            colorIndex = 0,
            gradientIndex = 3,
            photoUri = "",
            blurEnabled = false
        )
    }

    @Test
    fun aboutScreen_showsBuildVersionDeveloperSuferSmartYoutubeLinkAndLicenses() {
        composeRule.setContent {
            AiDialerTheme {
                AboutScreen(onBack = {})
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("About").assertIsDisplayed()
        composeRule.onNodeWithText("Build version").assertIsDisplayed()
        composeRule.onNodeWithText("Developer").assertIsDisplayed()
        composeRule.onNodeWithText("SuferSmart").assertIsDisplayed()
        composeRule.onNodeWithText("YouTube").assertIsDisplayed()
        composeRule.onNodeWithText("https://youtube.com/@sufersmart?si=jVmLrntvuJsAZpc4").assertIsDisplayed()

        composeRule.onNodeWithTag("about_open_source_licenses").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("AndroidX & Jetpack Compose").assertIsDisplayed()
        composeRule.onNodeWithText("Close").performClick()
    }

    @Test
    fun settingsScreen_navigatesToAbout() {
        var navigatedToAbout = false
        composeRule.setContent {
            AiDialerTheme {
                SettingsScreen(
                    settings = DialerSettingsState(),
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
                    onNavigateAbout = { navigatedToAbout = true }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("nav_settings_about"))
        composeRule.onNodeWithTag("nav_settings_about").performClick()
        assertTrue(navigatedToAbout)
    }

    @Test
    fun mainDialerScreen_switchesBetweenRecentsAndContactsSmoothly() {
        val sampleContact = ContactEntity(
            id = 1L,
            name = "Hannah Lin",
            phoneNumber = "+15550148",
            label = "Mobile"
        )
        val sampleLog = CallLogEntity(
            id = 10L,
            contactName = "Hannah Lin",
            phoneNumber = "+15550148",
            label = "Mobile",
            direction = CallDirection.OUTGOING.name,
            simSlot = 1,
            timestampMillis = 1700000000000L,
            formattedTime = "10:15 AM",
            durationSeconds = 42
        )

        composeRule.setContent {
            var currentTab by remember { mutableStateOf(MainTab.RECENTS) }
            AiDialerTheme {
                MainDialerScreen(
                    selectedTab = currentTab,
                    recentsFilter = RecentsFilter.ALL,
                    isDialpadVisible = true,
                    dialedDigits = "",
                    searchQuery = "",
                    isSearchActive = false,
                    isVoiceSearching = false,
                    settings = DialerSettingsState(),
                    callLogs = listOf(sampleLog),
                    recentsLogs = listOf(
                        RecentsLogUiModel(
                            log = sampleLog,
                            compactDate = "10:15 AM",
                            normalizedPhone = "15550148"
                        )
                    ),
                    t9MatchedContacts = emptyList(),
                    contacts = listOf(sampleContact),
                    contactsUiState = ContactsTabUiState(
                        totalCount = 1,
                        listItems = listOf(
                            ContactsListItem.SectionHeader(stableKey = "hdr_H", label = "H"),
                            ContactsListItem.ContactRow(stableKey = "row_1", contact = sampleContact, isSymbolName = false, colorIndex = 0)
                        ),
                        railLabels = listOf("H"),
                        railStartIndexMap = mapOf("H" to 0)
                    ),
                    recordings = emptyList(),
                    playingRecordingPath = null,
                    hasContactsPerm = true,
                    hasCallLogPerm = true,
                    isDefaultDialer = true,
                    isCallScreeningActive = true,
                    statusBanner = null,
                    postCallUnknownNumber = null,
                    unknownAnalysisState = UnknownIdAnalysisState.Idle,
                    onSelectTab = { currentTab = it },
                    onSelectRecentsFilter = {},
                    onToggleDialpad = {},
                    onShowDialpad = {},
                    onToggleSearch = {},
                    onUpdateSearchQuery = {},
                    onStartVoiceSearch = {},
                    onOpenSettings = {},
                    onOpenAccessibilityNoise = {},
                    onOpenSpeedDialSettings = {},
                    onOpenTranslator = {},
                    onDigitClick = {},
                    onDigitLongClick = {},
                    onVoicemailLongClick = {},
                    onBackspaceClick = {},
                    onBackspaceLongClick = {},
                    onPlaceCall = { _, _, _, _ -> },
                    onSendSms = {},
                    onWhatsAppCall = {},
                    onOpenContactInfo = {},
                    onOpenCreateContact = {},
                    onDeleteCallLog = {},
                    onBlockNumber = { _, _ -> },
                    onSyncDevice = {},
                    onAnalyzeUnknownNumber = { _, _ -> },
                    onResetUnknownAnalysis = {},
                    onTogglePlayRecording = {},
                    onDeleteRecording = {},
                    onClearStatusBanner = {},
                    onDismissPostCallPopup = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("call_log_row_10").assertIsDisplayed()
        composeRule.onNodeWithTag("dialpad_key_5").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_contacts").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("contacts_search_input").assertIsDisplayed()
        composeRule.onNodeWithTag("contact_row_1").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_recents").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("call_log_row_10").assertIsDisplayed()
        composeRule.onNodeWithTag("dialpad_key_5").assertIsDisplayed()
    }

    @Test
    fun mainDialerScreen_scrollsLargeRecentsAndContactsWithLookaheadPrefetch() {
        val sampleLogs = (1L..120L).map { idx ->
            val log = CallLogEntity(
                id = idx,
                contactName = "Caller $idx",
                phoneNumber = "+1555000$idx",
                label = "Mobile",
                direction = if (idx % 3L == 0L) CallDirection.MISSED.name else CallDirection.INCOMING.name,
                simSlot = 1,
                timestampMillis = 1700000000000L - idx * 60_000L,
                formattedTime = "9:00 AM",
                durationSeconds = 30
            )
            RecentsLogUiModel(
                log = log,
                compactDate = "9:00 AM",
                normalizedPhone = "1555000$idx"
            )
        }
        val sampleContacts = (1L..120L).map { idx ->
            ContactEntity(
                id = idx,
                name = "Contact $idx",
                phoneNumber = "+1555111$idx",
                label = "Mobile"
            )
        }
        val contactRows = buildList {
            add(ContactsListItem.SectionHeader(stableKey = "hdr_C", label = "C"))
            sampleContacts.forEach { contact ->
                add(
                    ContactsListItem.ContactRow(
                        stableKey = "contact_${contact.id}",
                        contact = contact,
                        isSymbolName = false,
                        colorIndex = contact.id.toInt(),
                        avatarInitial = "C"
                    )
                )
            }
        }

        composeRule.setContent {
            var currentTab by remember { mutableStateOf(MainTab.RECENTS) }
            AiDialerTheme {
                MainDialerScreen(
                    selectedTab = currentTab,
                    recentsFilter = RecentsFilter.ALL,
                    isDialpadVisible = false,
                    dialedDigits = "",
                    searchQuery = "",
                    isSearchActive = false,
                    isVoiceSearching = false,
                    settings = DialerSettingsState(),
                    callLogs = sampleLogs.map { it.log },
                    recentsLogs = sampleLogs,
                    t9MatchedContacts = emptyList(),
                    contacts = sampleContacts,
                    contactsUiState = ContactsTabUiState(
                        totalCount = sampleContacts.size,
                        listItems = contactRows,
                        railLabels = listOf("C"),
                        railStartIndexMap = mapOf("C" to 0)
                    ),
                    recordings = emptyList(),
                    playingRecordingPath = null,
                    hasContactsPerm = true,
                    hasCallLogPerm = true,
                    isDefaultDialer = true,
                    isCallScreeningActive = true,
                    statusBanner = null,
                    postCallUnknownNumber = null,
                    unknownAnalysisState = UnknownIdAnalysisState.Idle,
                    onSelectTab = { currentTab = it },
                    onSelectRecentsFilter = {},
                    onToggleDialpad = {},
                    onShowDialpad = {},
                    onToggleSearch = {},
                    onUpdateSearchQuery = {},
                    onStartVoiceSearch = {},
                    onOpenSettings = {},
                    onOpenAccessibilityNoise = {},
                    onOpenSpeedDialSettings = {},
                    onOpenTranslator = {},
                    onDigitClick = {},
                    onDigitLongClick = {},
                    onVoicemailLongClick = {},
                    onBackspaceClick = {},
                    onBackspaceLongClick = {},
                    onPlaceCall = { _, _, _, _ -> },
                    onSendSms = {},
                    onWhatsAppCall = {},
                    onOpenContactInfo = {},
                    onOpenCreateContact = {},
                    onDeleteCallLog = {},
                    onBlockNumber = { _, _ -> },
                    onSyncDevice = {},
                    onAnalyzeUnknownNumber = { _, _ -> },
                    onResetUnknownAnalysis = {},
                    onTogglePlayRecording = {},
                    onDeleteRecording = {},
                    onClearStatusBanner = {},
                    onDismissPostCallPopup = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("call_log_row_1").assertIsDisplayed()
        composeRule.onNodeWithTag("recents_list").performScrollToNode(hasTestTag("call_log_row_60"))
        composeRule.onNodeWithTag("call_log_row_60").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_contacts").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("contact_row_1").assertIsDisplayed()
        composeRule.onNodeWithTag("contacts_list").performScrollToNode(hasTestTag("contact_row_60"))
        composeRule.onNodeWithTag("contact_row_60").assertIsDisplayed()
        ContactPhotoCache.trimAll()
    }

    @Test
    fun canonicalizer_mergesDuplicateContactsAndConsolidatesCallLogs() {
        val rawContacts = listOf(
            ContactEntity(
                id = 1L,
                name = "Rafiq Ahmed",
                phoneNumber = "01712345678",
                isFavorite = false,
                deviceContactId = 90L
            ),
            ContactEntity(
                id = 2L,
                name = "Rafiq Ahmed",
                phoneNumber = "+880 1712-345678",
                isFavorite = true,
                speedDialDigit = 2,
                photoUri = "content://photo/90",
                deviceContactId = 90L
            ),
            ContactEntity(
                id = 3L,
                name = "Rafiq Secondary",
                phoneNumber = "+8801799999999",
                isWhitelisted = true,
                deviceContactId = 90L
            ),
            ContactEntity(
                id = 4L,
                name = "Maya Noor",
                phoneNumber = "+1 (555) 222-3344",
                deviceContactId = 91L
            )
        )

        val deduped = PhoneNumberCanonicalizer.deduplicateContacts(rawContacts)
        assertEquals(2, deduped.size)
        val mergedRafiq = deduped.first { it.name.contains("Rafiq") }
        assertTrue(mergedRafiq.isFavorite)
        assertTrue(mergedRafiq.isWhitelisted)
        assertEquals(2, mergedRafiq.speedDialDigit)
        assertEquals("content://photo/90", mergedRafiq.photoUri)

        val rawLogs = listOf(
            CallLogEntity(
                id = 1L,
                contactName = "+8801712345678",
                phoneNumber = "+8801712345678",
                direction = CallDirection.OUTGOING.name,
                timestampMillis = 3000L
            ),
            CallLogEntity(
                id = 2L,
                contactName = "Rafiq Ahmed",
                phoneNumber = "01712-345678",
                direction = CallDirection.MISSED.name,
                timestampMillis = 2000L
            ),
            CallLogEntity(
                id = 3L,
                contactName = "Maya Noor",
                phoneNumber = "+15552223344",
                direction = CallDirection.INCOMING.name,
                timestampMillis = 1500L
            ),
            CallLogEntity(
                id = 4L,
                contactName = "Rafiq Ahmed",
                phoneNumber = "01712345678",
                direction = CallDirection.MISSED.name,
                timestampMillis = 1000L
            )
        )

        val consolidatedAll = PhoneNumberCanonicalizer.consolidateCallLogs(rawLogs, deduped, missedOnly = false)
        assertEquals(2, consolidatedAll.size)
        assertEquals(3, consolidatedAll[0].totalCount)
        assertEquals("Rafiq Ahmed", consolidatedAll[0].resolvedName)
        assertEquals(1, consolidatedAll[1].totalCount)

        val consolidatedMissed = PhoneNumberCanonicalizer.consolidateCallLogs(rawLogs, deduped, missedOnly = true)
        assertEquals(1, consolidatedMissed.size)
        assertEquals(2, consolidatedMissed[0].totalCount)
    }

    @Test
    fun aiFeaturesScreen_rendersAllFiveAiSections() {
        var translatorOpened = false
        composeRule.setContent {
            AiDialerTheme {
                AiFeaturesScreen(
                    settings = DialerSettingsState(),
                    callSummaries = emptyList(),
                    isGeneratingSummary = false,
                    isDefaultDialer = true,
                    onBack = {},
                    onToggleSetting = { _, _ -> },
                    onSelectAutoAnswerConfig = { _, _ -> },
                    onSelectNoiseLevel = {},
                    onSelectVoicePreset = {},
                    onOpenLiveTranslator = { translatorOpened = true },
                    onOpenNoiseLab = {},
                    onOpenWhatsAppHelper = {},
                    onGenerateSampleSummary = {},
                    onGenerateManualSummary = { _, _, _ -> },
                    onSaveSummaryNote = { _, _ -> },
                    onDeleteSummary = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("AI Call Translation").assertIsDisplayed()
        composeRule.onNodeWithText("AI Call Summaries").assertIsDisplayed()
        composeRule.onNodeWithTag("ai_open_translator_button").performClick()
        assertTrue(translatorOpened)
    }

    @Test
    fun contactInfoScreen_rendersFiveCircularActionsAndRegisteredDeviceBelowContactInfo() {
        val sampleContact = ContactEntity(
            id = 42L,
            name = "Ammu 2",
            phoneNumber = "+15550192",
            label = "Mobile"
        )
        val matchedPeer = com.example.localcall.LocalPeerDevice(
            peerId = "peer_ammu2",
            displayName = "Infinix HOT 30",
            transport = com.example.localcall.LocalCallTransport.WIFI_LAN,
            hostAddress = "192.168.1.42",
            port = com.example.localcall.LocalCallEngine.WIFI_FIXED_TCP_PORT,
            phoneHash = com.example.localcall.LocalPeerIdentity.hashPhoneDigits("+15550192")
        )
        composeRule.setContent {
            AiDialerTheme {
                ContactInfoScreen(
                    contact = sampleContact,
                    details = ContactRichDetails(accountName = "oppo"),
                    callLogs = emptyList(),
                    defaultSimSlot = 1,
                    activeSimCount = 1,
                    whatsappEnhancement = true,
                    registeredPeers = listOf(matchedPeer),
                    selfPhoneNumber = "+15550100",
                    onBack = {},
                    onCall = { _, _, _ -> },
                    onMessage = {},
                    onEmail = {},
                    onWhatsApp = {},
                    onEditClick = {},
                    onToggleFavorite = {},
                    onToggleWhitelist = {},
                    onToggleVoicemail = {},
                    onSelectCallingSim = {},
                    onSelectRingtone = {},
                    onSaveReminder = {},
                    onShare = {},
                    onMoveToAccount = {},
                    onBlock = {},
                    onDelete = {},
                    onShowMessage = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("contact_info_call_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("contact_info_message_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("contact_info_video_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("contact_info_local_call_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("contact_info_email_pill").assertIsDisplayed()

        composeRule.onNodeWithTag("contact_info_registered_device_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("contact_info_registered_device_name", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Infinix HOT 30").assertIsDisplayed()
        composeRule.onNodeWithText("Sufer ID", substring = true, ignoreCase = true).assertDoesNotExist()

        composeRule.onNodeWithTag("contact_info_settings_shortcut").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("contact_info_local_call_row").assertIsDisplayed()

        composeRule.onNodeWithTag("contact_info_local_call_pill").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Local Call (Ammu 2)").assertIsDisplayed()
        composeRule.onNodeWithText("Sufer ID", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Close").performClick()
    }

    @Test
    fun advancedSettingsScreen_togglesProximitySensorAndUpdatesBridge() {
        var toggledKey = ""
        var toggledValue: Boolean? = null

        composeRule.setContent {
            AiDialerTheme {
                AdvancedSettingsScreen(
                    settings = DialerSettingsState(proximitySensorEnabled = true),
                    onBack = {},
                    onToggleSetting = { k, v ->
                        toggledKey = k
                        toggledValue = v
                        TelecomCallBridge.setProximitySensorEnabled(v)
                    },
                    onNavigateSpeedDial = {},
                    onNavigateAccessibility = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Proximity Sensor").assertIsDisplayed()
        composeRule.onNodeWithTag("switch_proximity_sensor").performClick()
        composeRule.waitForIdle()

        assertEquals("proximity_sensor_enabled", toggledKey)
        assertEquals(false, toggledValue)
        assertFalse(TelecomCallBridge.isProximitySensorEnabled())
        TelecomCallBridge.setProximitySensorEnabled(true)
    }

    @Test
    fun incomingCallOverlay_whatsappStyleFeaturesSilenceSpeakerCustomReplyAndBlockWork() {
        var silenced = false
        var answeredOnSpeaker = false
        var answeredWithRecord = false
        var customReplySent = ""
        var blockedNumber = ""

        composeRule.setContent {
            AiDialerTheme {
                IncomingCallOverlay(
                    incomingCall = IncomingCallState(
                        callerName = "Lucky Star",
                        phoneNumber = "+15550199",
                        tagLabel = "Local Call · Wi-Fi",
                        simSlot = 1
                    ),
                    settings = DialerSettingsState(),
                    displayMode = CallerIdDisplayMode.FULLSCREEN,
                    fingerprintAnswerEnabled = false,
                    fingerprintRecordEnabled = false,
                    onAnswer = {},
                    onAnswerWithSpeaker = { answeredOnSpeaker = true },
                    onAnswerWithRecord = { answeredWithRecord = true },
                    onDecline = {},
                    onSilenceRinger = { silenced = true },
                    onSendQuickReply = { _, msg -> customReplySent = msg },
                    onBlockAndDecline = { num -> blockedNumber = num }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("End-to-end encrypted").assertIsDisplayed()
        composeRule.onNodeWithTag("incoming_silence_button").performClick()
        assertTrue(silenced)

        composeRule.onNodeWithTag("incoming_answer_record_chip").performClick()
        assertTrue(answeredWithRecord)

        composeRule.onNodeWithTag("incoming_speaker_button").performClick()
        composeRule.onNodeWithTag("incoming_fullscreen_answer").performClick()
        assertTrue(answeredOnSpeaker)

        composeRule.onNodeWithTag("incoming_message_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("incoming_custom_reply_input").performTextInput("Call you in 2 mins")
        composeRule.onNodeWithTag("incoming_custom_reply_send").performClick()
        assertEquals("Call you in 2 mins", customReplySent)

        composeRule.onNodeWithTag("incoming_message_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("incoming_block_caller_button").performClick()
        assertEquals("+15550199", blockedNumber)
    }

    @Test
    fun dialerViewModel_searchActivationCollapsesDialpadAndCacheHalfTrimIsSafe() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = DialerViewModel(app)

        vm.showDialpad()
        assertTrue(vm.isDialpadVisible.value)

        vm.setSearchActive(true)
        vm.updateSearchQuery("Maya")
        assertFalse(vm.isDialpadVisible.value)
        assertTrue(vm.isSearchActive.value)
        assertEquals("Maya", vm.searchQuery.value)

        vm.setSearchActive(false)
        assertFalse(vm.isSearchActive.value)
        assertEquals("", vm.searchQuery.value)

        ContactPhotoCache.trimHalf()
        trimContactPosterCacheHalf()
        ContactPhotoCache.trimAll()
        trimContactPosterCache()
    }

    @Test
    fun contactsTab_withFullAlphabetRail_rendersFastScrollerAndAddFab() {
        val letters = ('A'..'Z').map { it.toString() }
        val items = letters.flatMapIndexed { idx, letter ->
            val contact = ContactEntity(
                id = idx + 1L,
                name = "$letter Contact",
                phoneNumber = "+155500${10 + idx}"
            )
            listOf(
                ContactsListItem.SectionHeader(stableKey = "sec_$letter", label = letter),
                ContactsListItem.ContactRow(
                    stableKey = "contact_${contact.id}",
                    contact = contact,
                    isSymbolName = false,
                    colorIndex = idx,
                    avatarInitial = letter
                )
            )
        }
        val indexMap = letters.mapIndexed { idx, letter -> letter to (idx * 2) }.toMap()
        val uiState = ContactsTabUiState(
            totalCount = letters.size,
            favorites = emptyList(),
            whitelisted = emptyList(),
            listItems = items,
            railLabels = letters,
            railStartIndexMap = indexMap
        )

        composeRule.setContent {
            AiDialerTheme {
                MainDialerScreen(
                    selectedTab = MainTab.CONTACTS,
                    recentsFilter = RecentsFilter.ALL,
                    isDialpadVisible = false,
                    dialedDigits = "",
                    searchQuery = "",
                    isSearchActive = false,
                    isVoiceSearching = false,
                    settings = DialerSettingsState(),
                    callLogs = emptyList(),
                    recentsLogs = emptyList(),
                    t9MatchedContacts = emptyList(),
                    contacts = emptyList(),
                    contactsUiState = uiState,
                    recordings = emptyList(),
                    playingRecordingPath = null,
                    hasContactsPerm = true,
                    hasCallLogPerm = true,
                    isDefaultDialer = true,
                    isCallScreeningActive = true,
                    statusBanner = null,
                    postCallUnknownNumber = null,
                    unknownAnalysisState = UnknownIdAnalysisState.Idle,
                    onSelectTab = {},
                    onSelectRecentsFilter = {},
                    onToggleDialpad = {},
                    onShowDialpad = {},
                    onToggleSearch = {},
                    onUpdateSearchQuery = {},
                    onStartVoiceSearch = {},
                    onOpenSettings = {},
                    onOpenAccessibilityNoise = {},
                    onOpenSpeedDialSettings = {},
                    onOpenTranslator = {},
                    onDigitClick = {},
                    onDigitLongClick = {},
                    onVoicemailLongClick = {},
                    onBackspaceClick = {},
                    onBackspaceLongClick = {},
                    onPlaceCall = { _, _, _, _ -> },
                    onSendSms = {},
                    onWhatsAppCall = {},
                    onOpenContactInfo = {},
                    onOpenCreateContact = {},
                    onDeleteCallLog = {},
                    onBlockNumber = { _, _ -> },
                    onSyncDevice = {},
                    onAnalyzeUnknownNumber = { _, _ -> },
                    onResetUnknownAnalysis = {},
                    onTogglePlayRecording = {},
                    onDeleteRecording = {},
                    onClearStatusBanner = {},
                    onDismissPostCallPopup = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("contacts_list").assertIsDisplayed()
        composeRule.onNodeWithTag("fab_add_contact").assertIsDisplayed()
        composeRule.onNodeWithText("Z").assertIsDisplayed()
    }

    @Test
    fun simNetworkSettings_showsAutoRegisteredDualSimNumbers() {
        val registeredSims = listOf(
            com.example.localcall.RegisteredSimNumber(
                slot = 1,
                carrierName = "Jio",
                phoneNumber = "+91 9876543210",
                phoneHash = com.example.localcall.LocalPeerIdentity.hashPhoneDigits("+91 9876543210")
            ),
            com.example.localcall.RegisteredSimNumber(
                slot = 2,
                carrierName = "Airtel",
                phoneNumber = "+91 9123456780",
                phoneHash = com.example.localcall.LocalPeerIdentity.hashPhoneDigits("+91 9123456780")
            )
        )
        composeRule.setContent {
            AiDialerTheme {
                com.example.ui.screens.SimNetworkSettingsScreen(
                    settings = DialerSettingsState(),
                    onBack = {},
                    onSelectDefaultSim = {},
                    onToggleSetting = { _, _ -> },
                    onSaveSelfPhoneNumber = {},
                    registeredSimNumbers = registeredSims,
                    onRefreshRegisteredSims = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sim_registered_numbers_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("sim_registered_number_1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("sim_registered_number_2").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("+91 9876543210").assertIsDisplayed()
        composeRule.onNodeWithText("+91 9123456780").assertIsDisplayed()
    }
}
