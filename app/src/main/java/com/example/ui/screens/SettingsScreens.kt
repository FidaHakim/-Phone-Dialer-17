package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sufer.callservice.BuildConfig
import com.sufer.callservice.R
import com.example.data.local.ContactEntity
import com.example.data.preferences.DialerSettingsState
import com.example.ui.components.GreenSwitch
import com.example.ui.components.SettingsTopBar
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.alpha
import com.example.localcall.DeviceVideoCapability
import com.example.localcall.VideoCapabilityProbe
import com.example.localcall.VideoFpsPreset
import com.example.localcall.VideoResolutionPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.example.ui.theme.DialerDivider
import com.example.ui.theme.DialerGreen
import com.example.ui.theme.DialerGreenContainer
import com.example.ui.theme.DialerGreenDark
import com.example.ui.theme.DialerSurfaceVariant
import com.example.ui.theme.DialerTextPrimary
import com.example.ui.theme.DialerTextSecondary

@Composable
fun SettingsScreen(
    settings: DialerSettingsState,
    onBack: () -> Unit,
    onToggleSetting: (String, Boolean) -> Unit,
    onNavigateBlocked: () -> Unit,
    onNavigateUnknownId: () -> Unit,
    onNavigateSimNetwork: () -> Unit,
    onNavigateSounds: () -> Unit,
    onNavigateDialerCustomize: () -> Unit,
    onNavigateCallerIdDisplay: () -> Unit,
    onNavigateAdvanced: () -> Unit,
    onNavigateCarrierFeatures: () -> Unit,
    onNavigateAbout: () -> Unit = {},
    onNavigateAiFeatures: () -> Unit = {},
    onNavigateRecordedCalls: () -> Unit = {},
    recordedCallsCount: Int = 0,
    registeredSimNumbers: List<com.example.localcall.RegisteredSimNumber> = emptyList()
) {
    val context = LocalContext.current
    val autoRecordMicLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onToggleSetting("auto_record_calls", true)
        } else {
            Toast.makeText(context, "Microphone permission is needed for call recording", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            SettingsTopBar(
                title = stringResource(R.string.settings_title),
                onBack = onBack
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .testTag("settings_list"),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item(key = "set_flash", contentType = "toggle") {
                SettingsToggleRow(
                    title = "Flash for Calls",
                    subtitle = "Remind you through the light when the screen is off.",
                    checked = settings.flashForCalls,
                    testTag = "switch_flash_for_calls",
                    onCheckedChange = { onToggleSetting("flash_for_calls", it) }
                )
            }
            item(key = "set_autorecord", contentType = "toggle") {
                SettingsToggleRow(
                    title = "Auto-record Calls",
                    subtitle = null,
                    checked = settings.autoRecordCalls,
                    testTag = "switch_auto_record_calls",
                    onCheckedChange = { enable ->
                        val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
                            context,
                            android.Manifest.permission.RECORD_AUDIO
                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                        if (enable && !hasMic) {
                            autoRecordMicLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                        } else {
                            onToggleSetting("auto_record_calls", enable)
                        }
                    }
                )
            }
            item(key = "nav_recorded_calls", contentType = "nav") {
                val recSubtitle = if (recordedCallsCount > 0) {
                    val label = if (recordedCallsCount == 1) "saved recording" else "saved recordings"
                    "$recordedCallsCount $label · Play, share or delete"
                } else {
                    "View, play and manage call recordings"
                }
                SettingsNavigationRow(
                    title = stringResource(R.string.recorded_calls_title),
                    subtitle = recSubtitle,
                    trailingValue = if (recordedCallsCount > 0) recordedCallsCount.toString() else null,
                    testTag = "nav_settings_recorded_calls",
                    onClick = onNavigateRecordedCalls
                )
            }
            item(key = "set_whatsapp", contentType = "toggle") {
                SettingsToggleRow(
                    title = "WhatsApp Enhancement",
                    subtitle = "When it is turned on, a WhatsApp icon will be shown on the dial pad.",
                    checked = settings.whatsappEnhancement,
                    testTag = "switch_whatsapp_enhancement",
                    onCheckedChange = { onToggleSetting("whatsapp_enhancement", it) }
                )
            }

            item(key = "div_1", contentType = "divider") {
                HorizontalDivider(
                    color = DialerDivider,
                    thickness = 0.7.dp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }

            item(key = "nav_ai", contentType = "nav") {
                SettingsNavigationRow(
                    title = stringResource(R.string.ai_features_title),
                    subtitle = stringResource(R.string.ai_features_subtitle),
                    testTag = "nav_settings_ai_features",
                    onClick = onNavigateAiFeatures
                )
            }

            item(key = "div_2", contentType = "divider") {
                HorizontalDivider(
                    color = DialerDivider,
                    thickness = 0.7.dp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }

            item(key = "nav_blocked", contentType = "nav") {
                SettingsNavigationRow(
                    title = "Blocked",
                    testTag = "nav_settings_blocked",
                    onClick = onNavigateBlocked
                )
            }
            item(key = "nav_unknown", contentType = "nav") {
                SettingsNavigationRow(
                    title = "Unknown Numbers Identification",
                    testTag = "nav_settings_unknown_id",
                    onClick = onNavigateUnknownId
                )
            }
            item(key = "nav_sim", contentType = "nav") {
                val simSubtitle = if (registeredSimNumbers.isNotEmpty()) {
                    "Registered: " + registeredSimNumbers.joinToString(" · ") { it.phoneNumber }
                } else {
                    null
                }
                val simTrailing = when {
                    registeredSimNumbers.size >= 2 -> "${registeredSimNumbers.size} SIMs"
                    registeredSimNumbers.size == 1 -> "Registered"
                    else -> null
                }
                SettingsNavigationRow(
                    title = "SIM & Network Settings",
                    subtitle = simSubtitle,
                    trailingValue = simTrailing,
                    testTag = "nav_settings_sim_network",
                    onClick = onNavigateSimNetwork
                )
            }
            item(key = "nav_sounds", contentType = "nav") {
                SettingsNavigationRow(
                    title = "Sounds & Vibration",
                    testTag = "nav_settings_sounds",
                    onClick = onNavigateSounds
                )
            }
            item(key = "nav_customize", contentType = "nav") {
                SettingsNavigationRow(
                    title = "Dialer Customize",
                    subtitle = "Contact Poster, colors, photo & blur",
                    trailingValue = if (settings.posterMode == "poster") "Poster" else "Avatar",
                    testTag = "nav_settings_dialer_customize",
                    onClick = onNavigateDialerCustomize
                )
            }
            item(key = "nav_caller_id", contentType = "nav") {
                SettingsNavigationRow(
                    title = "Caller ID Display",
                    testTag = "nav_settings_caller_id",
                    onClick = onNavigateCallerIdDisplay
                )
            }

            item(key = "div_3", contentType = "divider") {
                HorizontalDivider(
                    color = DialerDivider,
                    thickness = 0.7.dp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }

            item(key = "nav_advanced", contentType = "nav") {
                SettingsNavigationRow(
                    title = "Advanced Settings",
                    testTag = "nav_settings_advanced",
                    onClick = onNavigateAdvanced
                )
            }
            item(key = "nav_carrier", contentType = "nav") {
                SettingsNavigationRow(
                    title = "Carrier Features",
                    testTag = "nav_settings_carrier",
                    onClick = onNavigateCarrierFeatures
                )
            }

            item(key = "div_4", contentType = "divider") {
                HorizontalDivider(
                    color = DialerDivider,
                    thickness = 0.7.dp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }

            item(key = "nav_about", contentType = "nav") {
                SettingsNavigationRow(
                    title = stringResource(R.string.about_title),
                    testTag = "nav_settings_about",
                    onClick = onNavigateAbout
                )
            }
        }
    }
}

@Composable
fun SettingsToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    testTag: String = "",
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Normal,
                color = if (enabled) DialerTextPrimary else DialerTextSecondary
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = DialerTextSecondary
                )
            }
        }
        Spacer(modifier = Modifier.width(14.dp))
        GreenSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            testTag = testTag
        )
    }
}

@Composable
fun SettingsNavigationRow(
    title: String,
    subtitle: String? = null,
    trailingValue: String? = null,
    testTag: String = "",
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Normal,
                color = DialerTextPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = DialerTextSecondary
                )
            }
        }
        if (!trailingValue.isNullOrBlank()) {
            Text(
                text = trailingValue,
                fontSize = 13.sp,
                color = DialerTextSecondary,
                modifier = Modifier.padding(end = 4.dp)
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = DialerTextSecondary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
fun SimNetworkSettingsScreen(
    settings: DialerSettingsState,
    onBack: () -> Unit,
    onSelectDefaultSim: (Int) -> Unit,
    onToggleSetting: (String, Boolean) -> Unit,
    onSaveSelfPhoneNumber: ((String) -> Unit)? = null,
    registeredSimNumbers: List<com.example.localcall.RegisteredSimNumber> = emptyList(),
    onRefreshRegisteredSims: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val simSlots = remember { com.example.telecom.TelecomCallBridge.getSimLabels(context) }
    var refreshTick by remember { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        onRefreshRegisteredSims?.invoke()
    }
    val displayedRegisteredSims = remember(registeredSimNumbers, refreshTick, settings.myPhoneNumber) {
        registeredSimNumbers.ifEmpty {
            com.example.localcall.LocalPeerIdentity.autoRegisterDeviceSimNumbers(
                context = context,
                manualOverride = settings.myPhoneNumber
            )
        }
    }
    val simPermLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) {
        com.example.localcall.LocalPeerIdentity.autoRegisterDeviceSimNumbers(context, settings.myPhoneNumber)
        refreshTick++
        onRefreshRegisteredSims?.invoke()
    }
    val initialSelfPhone = remember(settings.myPhoneNumber, displayedRegisteredSims) {
        val manual = settings.myPhoneNumber.trim()
        val alreadyAutoSim = manual.isNotBlank() && displayedRegisteredSims.any {
            !it.isManualFallback &&
                com.example.localcall.LocalPeerIdentity.normalizePhoneDigits(it.phoneNumber) ==
                com.example.localcall.LocalPeerIdentity.normalizePhoneDigits(manual)
        }
        if (alreadyAutoSim) "" else manual
    }
    var selfNumberInput by remember(initialSelfPhone) { mutableStateOf(initialSelfPhone) }
    val isSelfNumberValid = com.example.localcall.LocalPeerIdentity.hashPhoneDigits(selfNumberInput).isNotEmpty()

    Scaffold(
        containerColor = Color.White,
        topBar = {
            SettingsTopBar(
                title = stringResource(R.string.sim_network_title),
                onBack = onBack
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item(key = "sim_header") {
                Text(
                    text = "Default Calling SIM",
                    fontSize = 13.sp,
                    color = DialerTextSecondary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
            items(simSlots, key = { it.first }, contentType = { "sim_slot" }) { (slot, label) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectDefaultSim(slot) }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    RadioButton(
                        selected = settings.defaultSimSlot == slot,
                        onClick = { onSelectDefaultSim(slot) },
                        colors = RadioButtonDefaults.colors(selectedColor = DialerGreen)
                    )
                }
            }
            item(key = "sim_div") {
                HorizontalDivider(color = DialerDivider, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
            item(key = "sim_volte") {
                SettingsToggleRow(
                    title = "HD Voice (VoLTE)",
                    subtitle = "Enable high-definition wideband audio badge during calls.",
                    checked = settings.volteHdVoiceEnabled,
                    onCheckedChange = { onToggleSetting("volte_hd_voice", it) }
                )
            }
            item(key = "sim_local_id_div") {
                HorizontalDivider(color = DialerDivider, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
            item(key = "sim_registered_list") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                        .testTag("sim_registered_numbers_card"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Registered SIM Numbers",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = DialerTextPrimary
                            )
                            Text(
                                text = "Automatically registered from your active SIMs so contacts can direct-call this phone without manual setup.",
                                fontSize = 12.5.sp,
                                color = DialerTextSecondary
                            )
                        }
                        androidx.compose.material3.TextButton(
                            onClick = {
                                val perms = buildList {
                                    add(android.Manifest.permission.READ_PHONE_STATE)
                                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                        add(android.Manifest.permission.READ_PHONE_NUMBERS)
                                    }
                                }.toTypedArray()
                                simPermLauncher.launch(perms)
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("sim_auto_detect_btn")
                        ) {
                            Text("Sync SIMs", color = DialerGreenDark, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    if (displayedRegisteredSims.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFFF6F8F6),
                            border = BorderStroke(1.dp, DialerDivider),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "No SIM number auto-detected yet",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = DialerTextPrimary
                                )
                                Text(
                                    text = "Tap Sync SIMs to read SIM 1 & SIM 2 automatically, or enter a number below if your carrier hides SIM MSISDN.",
                                    fontSize = 12.5.sp,
                                    color = DialerTextSecondary
                                )
                            }
                        }
                    } else {
                        displayedRegisteredSims.forEach { sim ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = DialerGreenContainer.copy(alpha = 0.45f),
                                border = BorderStroke(1.dp, DialerGreen.copy(alpha = 0.25f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("sim_registered_number_${sim.slot}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(DialerGreen)
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (sim.isManualFallback) "SAVED" else "SIM ${sim.slot}",
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = sim.phoneNumber,
                                            fontSize = 15.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = DialerTextPrimary
                                        )
                                        Text(
                                            text = if (sim.isManualFallback) {
                                                "${sim.carrierName} · Saved for direct calls"
                                            } else {
                                                "${sim.carrierName} · Auto-registered"
                                            },
                                            fontSize = 12.sp,
                                            color = DialerTextSecondary
                                        )
                                    }
                                    Text(
                                        text = "Active",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = DialerGreenDark
                                    )
                                }
                            }
                        }
                    }
                }
            }
            item(key = "sim_local_call_number") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Backup / Manual Number",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = DialerTextPrimary
                    )
                    Text(
                        text = "Optional if your SIM card does not store its own number on the chip.",
                        fontSize = 12.5.sp,
                        color = DialerTextSecondary
                    )
                    androidx.compose.material3.OutlinedTextField(
                        value = selfNumberInput,
                        onValueChange = { selfNumberInput = it.take(24) },
                        label = { Text("My Phone Number") },
                        placeholder = { Text("e.g. +91 9876543210") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sim_settings_self_number_input")
                    )
                    androidx.compose.material3.Button(
                        onClick = {
                            if (isSelfNumberValid) {
                                com.example.localcall.LocalPeerIdentity.saveSelfPhoneNumber(context, selfNumberInput.trim())
                                refreshTick++
                                onSaveSelfPhoneNumber?.invoke(selfNumberInput.trim())
                            }
                        },
                        enabled = isSelfNumberValid,
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = DialerGreen),
                        modifier = Modifier.testTag("sim_settings_save_number_btn")
                    ) {
                        Text("Save Number for Local Calls")
                    }
                }
            }
        }
    }
}

@Composable
fun SoundsVibrationScreen(
    settings: DialerSettingsState,
    onBack: () -> Unit,
    onToggleSetting: (String, Boolean) -> Unit
) {
    Scaffold(
        containerColor = Color.White,
        topBar = {
            SettingsTopBar(
                title = stringResource(R.string.sounds_vibration_title),
                onBack = onBack
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
        ) {
            SettingsToggleRow(
                title = "Dialpad Touch Tones",
                subtitle = "Play DTMF tones when tapping dialpad digits.",
                checked = settings.dialpadTouchTones,
                onCheckedChange = { onToggleSetting("dialpad_touch_tones", it) }
            )
            SettingsToggleRow(
                title = "Vibrate on Dialpad Tap",
                subtitle = "Short haptic feedback when pressing keypad buttons.",
                checked = settings.vibrateOnDialpadTap,
                onCheckedChange = { onToggleSetting("vibrate_dialpad", it) }
            )
            SettingsToggleRow(
                title = "Vibrate on Answered/Ended Calls",
                subtitle = "Vibrate briefly when an outgoing call connects or disconnects.",
                checked = settings.vibrateOnAnswerEnd,
                onCheckedChange = { onToggleSetting("vibrate_answer_end", it) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CarrierFeaturesScreen(
    settings: DialerSettingsState,
    onBack: () -> Unit,
    onToggleSetting: (String, Boolean) -> Unit,
    onSelectVideoResolution: (String) -> Unit = {},
    onSelectVideoFps: (Int) -> Unit = {}
) {
    val context = LocalContext.current
    val videoCapability by produceState(
        initialValue = DeviceVideoCapability.DEFAULT_FALLBACK,
        key1 = context
    ) {
        value = withContext(Dispatchers.IO) {
            VideoCapabilityProbe.probe(context)
        }
    }
    val selectedResolution = remember(settings.videoCallResolution) {
        VideoResolutionPreset.fromKey(settings.videoCallResolution)
    }
    val selectedFps = remember(settings.videoCallFps) {
        VideoFpsPreset.fromFps(settings.videoCallFps)
    }
    var showResolutionDialog by remember { mutableStateOf(false) }
    var showFpsDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            SettingsTopBar(
                title = stringResource(R.string.carrier_features_title),
                onBack = onBack
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            item {
                SettingsToggleRow(
                    title = "Call Waiting",
                    subtitle = "Notify you of incoming calls while already on a call.",
                    checked = settings.callWaitingEnabled,
                    testTag = "switch_call_waiting",
                    onCheckedChange = { onToggleSetting("call_waiting", it) }
                )
            }
            item {
                SettingsToggleRow(
                    title = "HD Audio Codec",
                    subtitle = "Prefer wideband AMR-WB voice clarity.",
                    checked = settings.volteHdVoiceEnabled,
                    testTag = "switch_volte_hd_voice",
                    onCheckedChange = { onToggleSetting("volte_hd_voice", it) }
                )
            }
            item {
                HorizontalDivider(
                    color = DialerDivider,
                    thickness = 0.7.dp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Videocam,
                            contentDescription = null,
                            tint = DialerGreenDark,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Video Call Quality",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = DialerGreenDark
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = DialerSurfaceVariant,
                        border = BorderStroke(1.dp, DialerDivider),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("carrier_video_capability_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Outlined.HighQuality,
                                    contentDescription = null,
                                    tint = DialerGreenDark,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Camera hardware max: ${videoCapability.maxSummaryLabel()}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = DialerTextPrimary
                                )
                            }
                            Text(
                                text = "Rear camera: ${videoCapability.back.maxLongEdge}×${videoCapability.back.maxShortEdge} @ ${videoCapability.back.maxFps} fps · Front camera: ${videoCapability.front.maxLongEdge}×${videoCapability.front.maxShortEdge} @ ${videoCapability.front.maxFps} fps",
                                fontSize = 11.sp,
                                color = DialerTextSecondary,
                                lineHeight = 15.sp
                            )
                            Text(
                                text = if (videoCapability.supports4K && videoCapability.supports120Fps) {
                                    "4K Ultra HD and 120 fps capture supported on this device."
                                } else if (videoCapability.supports4K) {
                                    "4K Ultra HD supported · Max hardware frame rate: ${videoCapability.maxFps} fps."
                                } else {
                                    "Options above your camera's hardware limit are locked to keep video smooth."
                                },
                                fontSize = 11.sp,
                                color = DialerGreenDark,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }
            }
            item {
                val resSubtitle = if (selectedResolution == VideoResolutionPreset.AUTO) {
                    "Smart HD on Wi-Fi · adapts automatically on Bluetooth"
                } else if (videoCapability.supportsPreset(selectedResolution)) {
                    "${selectedResolution.label} (${selectedResolution.longEdgePx}×${selectedResolution.shortEdgePx})"
                } else {
                    "Hardware max: ${videoCapability.highestSupportedPreset().label}"
                }
                SettingsNavigationRow(
                    title = "Video Call Resolution",
                    subtitle = resSubtitle,
                    trailingValue = selectedResolution.shortLabel,
                    testTag = "nav_video_call_resolution",
                    onClick = { showResolutionDialog = true }
                )
            }
            item {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VideoResolutionPreset.entries.forEach { preset ->
                        val supported = videoCapability.supportsPreset(preset)
                        val selected = selectedResolution == preset
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = when {
                                selected -> DialerGreen
                                supported -> Color.White
                                else -> DialerSurfaceVariant
                            },
                            border = BorderStroke(
                                1.dp,
                                when {
                                    selected -> DialerGreen
                                    supported -> DialerDivider
                                    else -> DialerDivider.copy(alpha = 0.6f)
                                }
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = supported) {
                                    onSelectVideoResolution(preset.key)
                                }
                                .alpha(if (supported) 1f else 0.45f)
                                .testTag("chip_video_res_${preset.key.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Text(
                                    text = if (supported) preset.shortLabel else "${preset.shortLabel} (N/A)",
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) Color.White else DialerTextPrimary
                                )
                            }
                        }
                    }
                }
            }
            item {
                val fpsSubtitle = if (selectedFps == VideoFpsPreset.AUTO) {
                    "Balanced 30 fps for low heat and steady latency"
                } else {
                    "Targets up to ${selectedFps.fps} fps when supported by active camera"
                }
                SettingsNavigationRow(
                    title = "Video Frame Rate",
                    subtitle = fpsSubtitle,
                    trailingValue = selectedFps.shortLabel,
                    testTag = "nav_video_call_fps",
                    onClick = { showFpsDialog = true }
                )
            }
            item {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VideoFpsPreset.entries.forEach { preset ->
                        val supported = videoCapability.supportsFps(preset)
                        val selected = selectedFps == preset
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = when {
                                selected -> DialerGreen
                                supported -> Color.White
                                else -> DialerSurfaceVariant
                            },
                            border = BorderStroke(
                                1.dp,
                                when {
                                    selected -> DialerGreen
                                    supported -> DialerDivider
                                    else -> DialerDivider.copy(alpha = 0.6f)
                                }
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = supported) {
                                    onSelectVideoFps(preset.fps)
                                }
                                .alpha(if (supported) 1f else 0.45f)
                                .testTag("chip_video_fps_${preset.fps}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Text(
                                    text = if (supported) preset.shortLabel else "${preset.shortLabel} (N/A)",
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) Color.White else DialerTextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showResolutionDialog) {
        AlertDialog(
            onDismissRequest = { showResolutionDialog = false },
            containerColor = Color.White,
            title = { Text("Video Call Resolution", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    VideoResolutionPreset.entries.forEach { preset ->
                        val supported = videoCapability.supportsPreset(preset)
                        val selected = selectedResolution == preset
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = supported) {
                                    onSelectVideoResolution(preset.key)
                                    showResolutionDialog = false
                                }
                                .alpha(if (supported) 1f else 0.45f)
                                .padding(horizontal = 4.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                enabled = supported,
                                onClick = {
                                    if (supported) {
                                        onSelectVideoResolution(preset.key)
                                        showResolutionDialog = false
                                    }
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = DialerGreen)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = preset.label,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = DialerTextPrimary
                                )
                                Text(
                                    text = when {
                                        !supported -> "Not supported by camera hardware"
                                        preset == VideoResolutionPreset.AUTO -> "Adapts up to 720p HD for minimal latency"
                                        preset == VideoResolutionPreset.UHD_4K -> "3840×2160 Ultra HD on supported Wi-Fi calls"
                                        else -> "${preset.longEdgePx}×${preset.shortEdgePx} target capture"
                                    },
                                    fontSize = 11.sp,
                                    color = DialerTextSecondary
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showResolutionDialog = false }) {
                    Text("Close", color = DialerGreen)
                }
            }
        )
    }

    if (showFpsDialog) {
        AlertDialog(
            onDismissRequest = { showFpsDialog = false },
            containerColor = Color.White,
            title = { Text("Video Frame Rate (FPS)", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    VideoFpsPreset.entries.forEach { preset ->
                        val supported = videoCapability.supportsFps(preset)
                        val selected = selectedFps == preset
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = supported) {
                                    onSelectVideoFps(preset.fps)
                                    showFpsDialog = false
                                }
                                .alpha(if (supported) 1f else 0.45f)
                                .padding(horizontal = 4.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                enabled = supported,
                                onClick = {
                                    if (supported) {
                                        onSelectVideoFps(preset.fps)
                                        showFpsDialog = false
                                    }
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = DialerGreen)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = preset.label,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = DialerTextPrimary
                                )
                                Text(
                                    text = when {
                                        !supported -> "Not supported by camera sensor (${videoCapability.maxFps} fps max)"
                                        preset == VideoFpsPreset.AUTO -> "Recommended 30 fps for sharp Wi-Fi streaming"
                                        preset == VideoFpsPreset.FPS_120 -> "Ultra-smooth 120 fps motion on supported hardware"
                                        else -> "Target ${preset.fps} frames per second"
                                    },
                                    fontSize = 11.sp,
                                    color = DialerTextSecondary
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFpsDialog = false }) {
                    Text("Close", color = DialerGreen)
                }
            }
        )
    }
}

@Composable
fun SpeedDialSettingsScreen(
    contacts: List<ContactEntity>,
    onBack: () -> Unit,
    onAssignSpeedDial: (Int, ContactEntity?) -> Unit
) {
    var selectingDigit by remember { mutableStateOf<Int?>(null) }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            SettingsTopBar(
                title = stringResource(R.string.speed_dial_title),
                onBack = onBack
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    text = "Long-press digits 2–9 on the dialpad to call assigned contacts instantly.",
                    style = MaterialTheme.typography.bodySmall,
                    color = DialerTextSecondary,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }

            items(
                items = (2..9).toList(),
                key = { it },
                contentType = { "speed_dial_slot" }
            ) { digit ->
                val assigned = contacts.firstOrNull { it.speedDialDigit == digit }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DialerDivider),
                    color = Color.White,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectingDigit = digit }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(DialerGreenContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = digit.toString(),
                                color = DialerGreenDark,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = assigned?.name ?: "Unassigned",
                                color = if (assigned != null) DialerTextPrimary else DialerTextSecondary,
                                fontWeight = FontWeight.Medium
                            )
                            if (assigned != null) {
                                Text(
                                    text = assigned.phoneNumber,
                                    fontSize = 12.sp,
                                    color = DialerTextSecondary
                                )
                            }
                        }
                        Text(
                            text = if (assigned != null) "Change" else "Add",
                            color = DialerGreen,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }

    selectingDigit?.let { digit ->
        AlertDialog(
            onDismissRequest = { selectingDigit = null },
            containerColor = Color.White,
            title = { Text("Assign Speed Dial $digit") },
            text = {
                LazyColumn(modifier = Modifier.height(260.dp)) {
                    item {
                        TextButton(
                            onClick = {
                                onAssignSpeedDial(digit, null)
                                selectingDigit = null
                            }
                        ) {
                            Text("Clear assignment", color = DialerTextSecondary)
                        }
                    }
                    items(contacts, key = { it.id }) { contact ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onAssignSpeedDial(digit, contact)
                                    selectingDigit = null
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(contact.name, fontWeight = FontWeight.Medium)
                                Text(contact.phoneNumber, fontSize = 12.sp, color = DialerTextSecondary)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectingDigit = null }) {
                    Text("Close", color = DialerGreen)
                }
            }
        )
    }
}

@Composable
fun AboutScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val developerName = stringResource(R.string.developer_name)
    val youtubeUrl = stringResource(R.string.youtube_channel_url)
    var showLicensesDialog by remember { mutableStateOf(false) }

    val openYoutube: () -> Unit = {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(youtubeUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, "Unable to open browser", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            SettingsTopBar(
                title = stringResource(R.string.about_title),
                onBack = onBack
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                            .testTag("about_build_version")
                    ) {
                        Text(
                            text = "Build version",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Normal,
                            color = DialerTextPrimary
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "V${BuildConfig.VERSION_NAME}",
                            fontSize = 13.sp,
                            color = DialerTextSecondary
                        )
                    }
                }

                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                            .testTag("about_developer_name")
                    ) {
                        Text(
                            text = stringResource(R.string.developer_label),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Normal,
                            color = DialerTextPrimary
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = developerName,
                            fontSize = 13.sp,
                            color = DialerTextSecondary
                        )
                    }
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clickable(onClick = openYoutube)
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                            .testTag("about_youtube_button"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.youtube_channel_title),
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Normal,
                                color = DialerTextPrimary
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = youtubeUrl,
                                fontSize = 13.sp,
                                color = DialerTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Open YouTube",
                            tint = DialerTextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clickable { showLicensesDialog = true }
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                            .testTag("about_open_source_licenses"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Open source licenses",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Normal,
                                color = DialerTextPrimary
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = "License details for open source software",
                                fontSize = 13.sp,
                                color = DialerTextSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = DialerTextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }

    if (showLicensesDialog) {
        val openSourceLibraries = remember {
            listOf(
                "AndroidX & Jetpack Compose" to "Apache License 2.0",
                "Material Components for Android" to "Apache License 2.0",
                "Room Persistence Library" to "Apache License 2.0",
                "Kotlin Coroutines" to "Apache License 2.0",
                "OkHttp" to "Apache License 2.0",
                "libphonenumber" to "Apache License 2.0"
            )
        }
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            containerColor = Color.White,
            title = { Text("Open source licenses", fontWeight = FontWeight.SemiBold) },
            text = {
                LazyColumn(
                    modifier = Modifier.height(240.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(
                        items = openSourceLibraries,
                        key = { it.first },
                        contentType = { "license_row" }
                    ) { (lib, license) ->
                        Column {
                            Text(
                                text = lib,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = DialerTextPrimary
                            )
                            Text(
                                text = license,
                                fontSize = 12.sp,
                                color = DialerTextSecondary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLicensesDialog = false }) {
                    Text("Close", color = DialerGreen)
                }
            }
        )
    }
}
