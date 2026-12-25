package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.sufer.callservice.R
import com.example.audio.NoiseReductionTelemetry
import com.example.audio.NoiseSuppressionLevel
import com.example.data.local.BlockedHistoryEntity
import com.example.data.local.BlockedNumberEntity
import com.example.data.local.ContactEntity
import com.example.data.preferences.CallerIdDisplayMode
import com.example.data.preferences.DialerSettingsState
import com.example.telecom.LockscreenDialerHelper
import com.example.ui.NoiseAiAdviceState
import com.example.ui.UnknownIdAnalysisState
import com.example.ui.components.SettingsTopBar
import com.example.ui.theme.CallAcceptGreen
import com.example.ui.theme.CallEndRed
import com.example.ui.theme.CallMissedRed
import com.example.ui.theme.DialerDivider
import com.example.ui.theme.DialerGreen
import com.example.ui.theme.DialerGreenContainer
import com.example.ui.theme.DialerGreenDark
import com.example.ui.theme.DialerSurfaceVariant
import com.example.ui.theme.DialerTextPrimary
import com.example.ui.theme.DialerTextSecondary
import com.example.ui.theme.DialerTextTertiary

@Composable
fun BlockedScreen(
    settings: DialerSettingsState,
    blockedNumbers: List<BlockedNumberEntity>,
    blockedHistory: List<BlockedHistoryEntity>,
    contacts: List<ContactEntity>,
    onBack: () -> Unit,
    onToggleSetting: (String, Boolean) -> Unit,
    onAddBlockedNumber: (String, String) -> Unit,
    onRemoveBlockedNumber: (Long) -> Unit,
    onToggleWhitelistContact: (ContactEntity) -> Unit
) {
    var showBlacklistDialog by remember { mutableStateOf(false) }
    var showWhitelistDialog by remember { mutableStateOf(false) }
    var historyFilterType by remember { mutableStateOf<String?>(null) }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            SettingsTopBar(
                title = stringResource(R.string.blocked_title),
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
            item {
                Text(
                    text = "Filter rules",
                    fontSize = 13.sp,
                    color = DialerTextSecondary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
            item {
                SettingsToggleRow(
                    title = "Block Numbers Not in Contacts",
                    checked = settings.blockNotInContacts,
                    testTag = "switch_block_not_in_contacts",
                    onCheckedChange = { onToggleSetting("block_not_in_contacts", it) }
                )
            }
            item {
                SettingsToggleRow(
                    title = "Block Unknown/Hidden Numbers",
                    checked = settings.blockUnknownHidden,
                    testTag = "switch_block_unknown_hidden",
                    onCheckedChange = { onToggleSetting("block_unknown_hidden", it) }
                )
            }
            item {
                SettingsNavigationRow(
                    title = "Blacklist",
                    subtitle = "${blockedNumbers.size} numbers",
                    testTag = "nav_blacklist",
                    onClick = { showBlacklistDialog = true }
                )
            }

            item {
                HorizontalDivider(
                    color = DialerDivider,
                    thickness = 0.7.dp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }

            item {
                Text(
                    text = "Whitelist",
                    fontSize = 13.sp,
                    color = DialerTextSecondary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
            item {
                SettingsNavigationRow(
                    title = "Family and Friends/Private Numbers",
                    subtitle = "Only allow calls/SMS from family, friends or private numbers",
                    testTag = "nav_whitelist",
                    onClick = { showWhitelistDialog = true }
                )
            }

            item {
                HorizontalDivider(
                    color = DialerDivider,
                    thickness = 0.7.dp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }

            item {
                Text(
                    text = "Blocked history",
                    fontSize = 13.sp,
                    color = DialerTextSecondary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
            item {
                SettingsNavigationRow(
                    title = "Blocked Calls",
                    testTag = "nav_blocked_calls",
                    onClick = { historyFilterType = "CALL" }
                )
            }
            item {
                SettingsNavigationRow(
                    title = "Blocked SMS",
                    testTag = "nav_blocked_sms",
                    onClick = { historyFilterType = "SMS" }
                )
            }
        }
    }

    if (showBlacklistDialog) {
        var newNumber by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBlacklistDialog = false },
            containerColor = Color.White,
            title = { Text("Blacklist (${blockedNumbers.size})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newNumber,
                            onValueChange = { newNumber = it },
                            placeholder = { Text("Add phone number") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                if (newNumber.isNotBlank()) {
                                    onAddBlockedNumber(newNumber, "Manual")
                                    newNumber = ""
                                }
                            }
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = "Add", tint = DialerGreen)
                        }
                    }
                    LazyColumn(modifier = Modifier.height(200.dp)) {
                        items(blockedNumbers, key = { it.id }, contentType = { "blocked_row" }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.phoneNumber, fontWeight = FontWeight.Medium)
                                    Text(item.label, fontSize = 12.sp, color = DialerTextSecondary)
                                }
                                IconButton(onClick = { onRemoveBlockedNumber(item.id) }) {
                                    Icon(
                                        Icons.Filled.DeleteOutline,
                                        contentDescription = "Remove",
                                        tint = CallMissedRed
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBlacklistDialog = false }) {
                    Text("Done", color = DialerGreen)
                }
            }
        )
    }

    if (showWhitelistDialog) {
        AlertDialog(
            onDismissRequest = { showWhitelistDialog = false },
            containerColor = Color.White,
            title = { Text("Whitelist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsToggleRow(
                        title = "Whitelist-Only Mode",
                        subtitle = "Block all callers not checked below",
                        checked = settings.whitelistOnlyMode,
                        onCheckedChange = { onToggleSetting("whitelist_only_mode", it) }
                    )
                    LazyColumn(modifier = Modifier.height(200.dp)) {
                        items(contacts, key = { it.id }, contentType = { "whitelist_row" }) { contact ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleWhitelistContact(contact) }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = contact.isWhitelisted,
                                    onCheckedChange = { onToggleWhitelistContact(contact) },
                                    colors = CheckboxDefaults.colors(checkedColor = DialerGreen)
                                )
                                Column {
                                    Text(contact.name, fontWeight = FontWeight.Medium)
                                    Text(contact.phoneNumber, fontSize = 12.sp, color = DialerTextSecondary)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showWhitelistDialog = false }) {
                    Text("Done", color = DialerGreen)
                }
            }
        )
    }

    historyFilterType?.let { type ->
        val filtered = blockedHistory.filter { it.type == type }
        AlertDialog(
            onDismissRequest = { historyFilterType = null },
            containerColor = Color.White,
            title = { Text(if (type == "CALL") "Blocked Calls" else "Blocked SMS") },
            text = {
                if (filtered.isEmpty()) {
                    Text(
                        text = if (type == "CALL") "No blocked calls recorded." else "No blocked SMS recorded.",
                        color = DialerTextSecondary
                    )
                } else {
                    LazyColumn(modifier = Modifier.height(200.dp)) {
                        items(filtered, key = { it.id }, contentType = { "history_row" }) { entry ->
                            Column(modifier = Modifier.padding(vertical = 6.dp)) {
                                Text(entry.phoneNumber, fontWeight = FontWeight.Medium)
                                Text(entry.reason, fontSize = 12.sp, color = DialerTextSecondary)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { historyFilterType = null }) {
                    Text("Close", color = DialerGreen)
                }
            }
        )
    }
}

@Composable
fun UnknownIdentificationScreen(
    settings: DialerSettingsState,
    unknownRecentNumbers: List<String>,
    unknownAnalysisState: UnknownIdAnalysisState,
    onBack: () -> Unit,
    onToggleSetting: (String, Boolean) -> Unit,
    onSelectAutoUpdateMode: (String) -> Unit,
    onRunAiCheck: (String, String) -> Unit,
    onScanLatestUnknown: () -> Unit,
    onBlockNumber: (String, String) -> Unit = { _, _ -> },
    onSaveContact: (String, String) -> Unit = { _, _ -> },
    onRefreshPublicDb: () -> Unit = {}
) {
    var showAutoUpdateDialog by remember { mutableStateOf(false) }
    var showInfoTitle by remember { mutableStateOf<String?>(null) }
    var lookupNumber by remember { mutableStateOf(unknownRecentNumbers.firstOrNull().orEmpty()) }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            SettingsTopBar(
                title = stringResource(R.string.unknown_id_title),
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
            // Wireframe Preview Card matching Screenshots 7 & 8
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 22.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.2.dp, Color(0xFF3E434B)),
                        color = Color.White,
                        modifier = Modifier.size(width = 112.dp, height = 186.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 10.dp, vertical = 22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "Caller ID",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = DialerTextPrimary
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Surface(
                                    color = DialerSurfaceVariant,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "AI Screened",
                                        fontSize = 9.sp,
                                        color = DialerTextSecondary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Live Check",
                                    fontSize = 9.sp,
                                    color = DialerTextTertiary
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CallEnd,
                                    contentDescription = null,
                                    tint = CallEndRed,
                                    modifier = Modifier.size(11.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(DialerSurfaceVariant)
                                )
                                Icon(
                                    imageVector = Icons.Filled.Call,
                                    contentDescription = null,
                                    tint = CallAcceptGreen,
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                        }
                    }
                }
            }

            item {
                SettingsToggleRow(
                    title = "Intelligent Identification",
                    subtitle = "Identify caller name, spammer, or fraud risk via public lookup & on-device scoring.",
                    checked = settings.intelligentIdentification,
                    testTag = "switch_intelligent_id",
                    onCheckedChange = { onToggleSetting("intelligent_id", it) }
                )
            }
            item {
                SettingsToggleRow(
                    title = "Pop-up Reminder",
                    subtitle = "Prompt to save or block an unsaved number after a call ends.",
                    checked = settings.popupReminder,
                    testTag = "switch_popup_reminder",
                    onCheckedChange = { onToggleSetting("popup_reminder", it) }
                )
            }
            item {
                SettingsNavigationRow(
                    title = "Auto-update Data",
                    subtitle = "Sync free public robocall & CallShield spam feeds",
                    trailingValue = settings.autoUpdateDataMode,
                    testTag = "nav_auto_update_data",
                    onClick = { showAutoUpdateDialog = true }
                )
            }
            item {
                SettingsNavigationRow(
                    title = "Update Public Spam Database Now",
                    subtitle = "Download latest free community spam & robocall blocklists",
                    testTag = "nav_refresh_public_spam",
                    onClick = onRefreshPublicDb
                )
            }
            item {
                SettingsNavigationRow(
                    title = "Scan Recent Unknown Calls",
                    subtitle = when (unknownAnalysisState) {
                        UnknownIdAnalysisState.Loading -> "Checking public Caller ID APIs & local rules..."
                        is UnknownIdAnalysisState.Success -> {
                            val a = unknownAnalysisState.analysis
                            "${a.callerName} · ${a.verdict} (${a.riskScore}% risk)"
                        }
                        is UnknownIdAnalysisState.Error -> unknownAnalysisState.message
                        UnknownIdAnalysisState.Idle -> "Identify the latest unsaved number from your call log"
                    },
                    testTag = "nav_update_now",
                    onClick = onScanLatestUnknown
                )
            }

            // Real Public API Number Lookup Panel
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = DialerSurfaceVariant,
                    border = BorderStroke(1.dp, DialerDivider),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Caller ID & Spam Lookup",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = DialerTextPrimary
                        )
                        Text(
                            text = "Checks Wikidata, Wikipedia, DuckDuckGo, libphonenumber, and community spam/robocall feeds + on-device risk scoring (no API key required).",
                            fontSize = 12.sp,
                            color = DialerTextSecondary
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = lookupNumber,
                                onValueChange = { lookupNumber = it },
                                placeholder = { Text("Enter phone number (e.g. +18005550199)") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("caller_lookup_input")
                            )
                            Button(
                                onClick = {
                                    onRunAiCheck(lookupNumber, "Manual public API caller lookup")
                                },
                                enabled = lookupNumber.isNotBlank() && unknownAnalysisState != UnknownIdAnalysisState.Loading,
                                colors = ButtonDefaults.buttonColors(containerColor = DialerGreen),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.testTag("caller_lookup_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = "Lookup",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        if (unknownRecentNumbers.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(unknownRecentNumbers.take(5), key = { it }, contentType = { "recent_num_chip" }) { num ->
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = Color.White,
                                        border = BorderStroke(1.dp, DialerDivider),
                                        modifier = Modifier.clickable {
                                            lookupNumber = num
                                            onRunAiCheck(num, "Recent call log unknown number")
                                        }
                                    ) {
                                        Text(
                                            text = num,
                                            fontSize = 12.sp,
                                            color = DialerTextPrimary,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }

                        when (unknownAnalysisState) {
                            UnknownIdAnalysisState.Loading -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(top = 4.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = DialerGreen,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Checking public Caller ID APIs & spam feeds...",
                                        fontSize = 12.sp,
                                        color = DialerTextSecondary
                                    )
                                }
                            }

                            is UnknownIdAnalysisState.Success -> {
                                val analysis = unknownAnalysisState.analysis
                                val isDanger = analysis.isLikelyFraud || analysis.isLikelySpam
                                val badgeColor = when {
                                    analysis.isLikelyFraud -> CallMissedRed
                                    analysis.isLikelySpam -> Color(0xFFD97706)
                                    else -> DialerGreenDark
                                }
                                val badgeBg = when {
                                    analysis.isLikelyFraud -> CallMissedRed.copy(alpha = 0.12f)
                                    analysis.isLikelySpam -> Color(0xFFD97706).copy(alpha = 0.14f)
                                    else -> DialerGreenContainer
                                }

                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = Color.White,
                                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.35f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("caller_lookup_result_card")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = if (isDanger) Icons.Filled.Warning else Icons.Filled.Shield,
                                                contentDescription = null,
                                                tint = badgeColor,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = analysis.callerName,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 15.sp,
                                                    color = DialerTextPrimary
                                                )
                                                if (analysis.locationAndCarrier.isNotBlank()) {
                                                    Text(
                                                        text = analysis.locationAndCarrier,
                                                        fontSize = 11.sp,
                                                        color = DialerTextSecondary
                                                    )
                                                }
                                            }
                                            Surface(
                                                color = badgeBg,
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Text(
                                                    text = "${analysis.verdict} · ${analysis.riskScore}%",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = badgeColor,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                        }

                                        Text(
                                            text = "Category: ${analysis.category}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = badgeColor
                                        )
                                        Text(
                                            text = analysis.confidenceNote,
                                            fontSize = 12.sp,
                                            color = DialerTextSecondary
                                        )
                                        if (analysis.sourcesChecked.isNotEmpty()) {
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                items(analysis.sourcesChecked, key = { it }, contentType = { "source_chip" }) { src ->
                                                    Surface(
                                                        shape = RoundedCornerShape(8.dp),
                                                        color = DialerSurfaceVariant
                                                    ) {
                                                        Text(
                                                            text = src,
                                                            fontSize = 10.sp,
                                                            color = DialerTextSecondary,
                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        if (lookupNumber.isNotBlank()) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                if (!analysis.callerName.equals("Unknown Caller", ignoreCase = true) && !isDanger) {
                                                    OutlinedButton(
                                                        onClick = { onSaveContact(analysis.callerName, lookupNumber) },
                                                        modifier = Modifier.weight(1f),
                                                        shape = RoundedCornerShape(10.dp)
                                                    ) {
                                                        Text("Save Contact", fontSize = 12.sp, color = DialerGreenDark)
                                                    }
                                                }
                                                OutlinedButton(
                                                    onClick = { onBlockNumber(lookupNumber, analysis.verdict) },
                                                    modifier = Modifier.weight(1f),
                                                    shape = RoundedCornerShape(10.dp),
                                                    border = BorderStroke(1.dp, CallMissedRed.copy(alpha = 0.5f))
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Block,
                                                        contentDescription = null,
                                                        tint = CallMissedRed,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(
                                                        text = if (analysis.isLikelyFraud) "Block Fraud" else "Block Number",
                                                        fontSize = 12.sp,
                                                        color = CallMissedRed
                                                    )
                                                }
                                            }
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

                            UnknownIdAnalysisState.Idle -> Unit
                        }
                    }
                }
            }

            item {
                SettingsNavigationRow(
                    title = "Privacy Policy",
                    onClick = { showInfoTitle = "Privacy Policy" }
                )
            }
            item {
                SettingsNavigationRow(
                    title = "User Agreement",
                    onClick = { showInfoTitle = "User Agreement" }
                )
            }
        }
    }

    if (showAutoUpdateDialog) {
        AlertDialog(
            onDismissRequest = { showAutoUpdateDialog = false },
            containerColor = Color.White,
            title = { Text("Auto-update Data") },
            text = {
                Column {
                    listOf("Wi-Fi Only", "Any Network", "Off").forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectAutoUpdateMode(mode)
                                    showAutoUpdateDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = settings.autoUpdateDataMode == mode,
                                onClick = {
                                    onSelectAutoUpdateMode(mode)
                                    showAutoUpdateDialog = false
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = DialerGreen)
                            )
                            Text(mode)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAutoUpdateDialog = false }) {
                    Text("Close", color = DialerGreen)
                }
            }
        )
    }

    showInfoTitle?.let { title ->
        AlertDialog(
            onDismissRequest = { showInfoTitle = null },
            containerColor = Color.White,
            title = { Text(title) },
            text = {
                Text(
                    text = if (title == "Privacy Policy") {
                        "Your call logs and contacts remain on-device. When online, Live Call Translator uses keyless public translation APIs and falls back to the offline phrase engine automatically; Pure Voice noise isolation runs 100% locally via STFT DSP."
                    } else {
                        "Phone provides live call translation and background noise isolation as assistive communication tools. Standard carrier charges apply for cellular calls."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = DialerTextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { showInfoTitle = null }) {
                    Text("OK", color = DialerGreen)
                }
            }
        )
    }
}

@Composable
fun CallerIdDisplayScreen(
    settings: DialerSettingsState,
    isDefaultDialer: Boolean,
    onBack: () -> Unit,
    onSelectMode: (CallerIdDisplayMode) -> Unit,
    onRequestDefaultDialer: () -> Unit,
    canUseFullScreenIntent: Boolean = true,
    hasNotificationsPermission: Boolean = true,
    isIncomingChannelHealthy: Boolean = true,
    canDrawOverlays: Boolean = false,
    isIgnoringBatteryOpt: Boolean = true,
    isTranssionDevice: Boolean = false,
    onOpenFullScreenSettings: () -> Unit = {},
    onOpenOverlaySettings: () -> Unit = {},
    onOpenBatterySettings: () -> Unit = {},
    onOpenLockscreenPermissions: () -> Unit = {},
    onOpenAutostartSettings: () -> Unit = {}
) {
    val lockscreenReady = canUseFullScreenIntent && hasNotificationsPermission && isIncomingChannelHealthy
    val wakeReady = lockscreenReady && (canDrawOverlays || !isTranssionDevice)

    Scaffold(
        containerColor = Color.White,
        topBar = {
            SettingsTopBar(
                title = stringResource(R.string.caller_id_display_title),
                onBack = onBack
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(24.dp))

            // Side-by-side Pop-up Window vs Fullscreen mini phone cards (Screenshot 6)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                CallerIdModeCard(
                    title = "Pop-up Window",
                    selected = settings.callerIdDisplayMode == CallerIdDisplayMode.POPUP,
                    isPopupPreview = true,
                    testTag = "caller_id_popup_option",
                    onClick = { onSelectMode(CallerIdDisplayMode.POPUP) }
                )
                CallerIdModeCard(
                    title = "Fullscreen",
                    selected = settings.callerIdDisplayMode == CallerIdDisplayMode.FULLSCREEN,
                    isPopupPreview = false,
                    testTag = "caller_id_fullscreen_option",
                    onClick = { onSelectMode(CallerIdDisplayMode.FULLSCREEN) }
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            Text(
                text = "Display mode of caller ID while using an app. Lock screen calls automatically open fullscreen.",
                fontSize = 15.sp,
                color = DialerTextPrimary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "To avoid conflicts, the \"Answer Calls Using Fingerprint\" function is not available when the caller ID is displayed in a pop-up window.",
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = DialerTextSecondary,
                textAlign = TextAlign.Start,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(20.dp))

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (isDefaultDialer) DialerGreenContainer.copy(alpha = 0.5f) else DialerSurfaceVariant,
                border = BorderStroke(1.dp, if (isDefaultDialer) DialerGreen else DialerDivider),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isDefaultDialer) Icons.Filled.CheckCircle else Icons.Filled.Call,
                        contentDescription = null,
                        tint = if (isDefaultDialer) DialerGreenDark else DialerTextSecondary
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isDefaultDialer) "Default Phone App Active" else "Set as Default Phone App",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = DialerTextPrimary
                        )
                        Text(
                            text = if (isDefaultDialer) {
                                "Real incoming calls use ${if (settings.callerIdDisplayMode == CallerIdDisplayMode.POPUP) "Pop-up Window" else "Fullscreen"} when unlocked and Fullscreen on Lock Screen."
                            } else {
                                "Required by Android so incoming cellular calls use this Caller ID screen."
                            },
                            fontSize = 12.sp,
                            color = DialerTextSecondary
                        )
                    }
                    if (!isDefaultDialer) {
                        TextButton(
                            onClick = onRequestDefaultDialer,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("Enable", color = DialerGreenDark, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (wakeReady) DialerGreenContainer.copy(alpha = 0.35f) else DialerSurfaceVariant,
                border = BorderStroke(1.dp, if (wakeReady) DialerGreen else DialerDivider),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lockscreen_readiness_card")
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (wakeReady) Icons.Filled.CheckCircle else Icons.Filled.LockOpen,
                            contentDescription = null,
                            tint = if (wakeReady) DialerGreenDark else DialerTextSecondary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (wakeReady) {
                                    "Lockscreen Full-Screen Ready"
                                } else {
                                    "Enable Lockscreen Full-Screen Display"
                                },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = DialerTextPrimary
                            )
                            Text(
                                text = buildString {
                                    if (!canUseFullScreenIntent) {
                                        append("Full-screen call permission is off. ")
                                    }
                                    if (!hasNotificationsPermission) {
                                        append("Notification permission is off. ")
                                    }
                                    if (!isIncomingChannelHealthy) {
                                        append("Incoming call channel is muted or lowered — set it to Urgent/High. ")
                                    }
                                    if (!canDrawOverlays) {
                                        append("Allow \"Display over other apps\" so incoming calls turn on the screen and open full-screen directly on Android 13. ")
                                    }
                                    if (isTranssionDevice) {
                                        append("On Infinix Hot 30 (XOS 13), also enable \"Display on Lock Screen\", \"Background Pop-up\", and Auto-start.")
                                    } else if (!isIgnoringBatteryOpt) {
                                        append("Set Battery to Unrestricted so background calls wake reliably.")
                                    } else if (wakeReady) {
                                        append("Incoming calls wake your screen directly in fullscreen when locked.")
                                    }
                                }.trim(),
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                color = DialerTextSecondary
                            )
                        }
                    }

                    if (!lockscreenReady || !canDrawOverlays || !isIgnoringBatteryOpt || isTranssionDevice) {
                        Spacer(modifier = Modifier.height(10.dp))
                        if (!lockscreenReady || isTranssionDevice) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (!lockscreenReady) {
                                    OutlinedButton(
                                        onClick = onOpenFullScreenSettings,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("allow_fullscreen_intent_button")
                                    ) {
                                        Text(
                                            text = "Allow Full Screen",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                if (isTranssionDevice || !lockscreenReady) {
                                    OutlinedButton(
                                        onClick = onOpenLockscreenPermissions,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("infinix_lockscreen_permissions_button")
                                    ) {
                                        Text(
                                            text = if (isTranssionDevice) "Infinix Permissions" else "App Permissions",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }

                        if (!canDrawOverlays || !isIgnoringBatteryOpt || isTranssionDevice) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (!canDrawOverlays) {
                                    OutlinedButton(
                                        onClick = onOpenOverlaySettings,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("allow_overlay_wake_button")
                                    ) {
                                        Text(
                                            text = "Display Over Apps",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                if (isTranssionDevice) {
                                    OutlinedButton(
                                        onClick = onOpenAutostartSettings,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("infinix_autostart_button")
                                    ) {
                                        Text(
                                            text = "Auto-start",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                if (!isIgnoringBatteryOpt) {
                                    OutlinedButton(
                                        onClick = onOpenBatterySettings,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("allow_unrestricted_battery_button")
                                    ) {
                                        Text(
                                            text = "Battery Unrestricted",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun CallerIdModeCard(
    title: String,
    selected: Boolean,
    isPopupPreview: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(8.dp)
            .testTag(testTag)
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) Color(0xFF3A3F47) else Color(0xFFD2D6DC)
            ),
            color = Color.White,
            modifier = Modifier.size(width = 104.dp, height = 178.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp)
            ) {
                if (isPopupPreview) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = DialerSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                            .align(Alignment.TopCenter)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.End
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(CallEndRed)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(CallAcceptGreen)
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 14.dp, start = 8.dp, end = 8.dp)
                            .align(Alignment.BottomCenter),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CallEnd,
                            contentDescription = null,
                            tint = CallEndRed.copy(alpha = 0.65f),
                            modifier = Modifier.size(12.dp)
                        )
                        Icon(
                            imageVector = Icons.Filled.Call,
                            contentDescription = null,
                            tint = CallAcceptGreen.copy(alpha = 0.65f),
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = title,
            fontSize = 13.sp,
            color = DialerTextPrimary
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Green active ring matching Screenshot 6
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .border(
                    width = if (selected) 5.dp else 1.5.dp,
                    color = if (selected) DialerGreen else Color(0xFFD2D6DC),
                    shape = CircleShape
                )
        )
    }
}

@Composable
fun AdvancedSettingsScreen(
    settings: DialerSettingsState,
    onBack: () -> Unit,
    onToggleSetting: (String, Boolean) -> Unit,
    onNavigateSpeedDial: () -> Unit,
    onNavigateAccessibility: () -> Unit
) {
    Scaffold(
        containerColor = Color.White,
        topBar = {
            SettingsTopBar(
                title = stringResource(R.string.advanced_settings_title),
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
            item {
                SettingsToggleRow(
                    title = "Answer Calls Using Fingerprint",
                    subtitle = "Touch your fingerprint sensor to answer incoming pop-up or full-screen calls without showing a fingerprint dialog.",
                    checked = settings.answerUsingFingerprint,
                    testTag = "switch_answer_fingerprint",
                    onCheckedChange = { onToggleSetting("answer_fingerprint", it) }
                )
            }
            item {
                SettingsToggleRow(
                    title = "Record Calls Using Fingerprint",
                    subtitle = "Start recording automatically when answering an incoming pop-up or full-screen call with the fingerprint sensor.",
                    checked = settings.recordUsingFingerprint,
                    testTag = "switch_record_fingerprint",
                    onCheckedChange = { onToggleSetting("record_fingerprint", it) }
                )
            }
            item {
                SettingsToggleRow(
                    title = "Power Button Ends Call",
                    checked = settings.powerButtonEndsCall,
                    testTag = "switch_power_ends_call",
                    onCheckedChange = { onToggleSetting("power_ends_call", it) }
                )
            }
            item {
                SettingsToggleRow(
                    title = "Vibrate on Answered/Ended Calls",
                    checked = settings.vibrateOnAnswerEnd,
                    testTag = "switch_vibrate_answer_end",
                    onCheckedChange = { onToggleSetting("vibrate_answer_end", it) }
                )
            }
            item {
                SettingsToggleRow(
                    title = "Call Time Reminder",
                    subtitle = "Vibrate at the last 15s per minute during a call.",
                    checked = settings.callTimeReminder,
                    testTag = "switch_call_time_reminder",
                    onCheckedChange = { onToggleSetting("call_time_reminder", it) }
                )
            }
            item {
                SettingsToggleRow(
                    title = "Proximity Sensor",
                    subtitle = "Turn the screen off automatically when holding the phone near your ear during calls.",
                    checked = settings.proximitySensorEnabled,
                    testTag = "switch_proximity_sensor",
                    onCheckedChange = { onToggleSetting("proximity_sensor_enabled", it) }
                )
            }
            item {
                val context = LocalContext.current
                val isIgnoringBatteryOpt = remember(context, settings.localCallBackgroundService) {
                    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                        pm?.isIgnoringBatteryOptimizations(context.packageName) == true
                }
                Column {
                    SettingsToggleRow(
                        title = "Local Call Background Listener",
                        subtitle = "Keep Wi-Fi & Bluetooth local calls ready when screen is off or Recents cleared (20–40 MB RAM).",
                        checked = settings.localCallBackgroundService,
                        testTag = "switch_local_call_background",
                        onCheckedChange = { onToggleSetting("local_call_background_service", it) }
                    )
                    if (settings.localCallBackgroundService && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        SettingsNavigationRow(
                            title = "Unrestricted Battery for Screen-Off Calls",
                            subtitle = if (isIgnoringBatteryOpt) {
                                "Allowed — service stays awake during deep sleep"
                            } else {
                                "Required on Android 13 so Local Call restarts after clearing all apps"
                            },
                            trailingValue = if (isIgnoringBatteryOpt) "On" else "Allow",
                            testTag = "nav_local_call_battery_opt",
                            onClick = {
                                val pkgUri = Uri.parse("package:${context.packageName}")
                                val directIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri)
                                runCatching {
                                    context.startActivity(directIntent)
                                }.onFailure {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                    }
                                }
                            }
                        )
                        if (LockscreenDialerHelper.isTranssionInfinixDevice()) {
                            SettingsNavigationRow(
                                title = "Infinix Auto-Start (Keep Alive on Clear All)",
                                subtitle = "Enable Auto-start in Phone Master so incoming local calls restart after closing all apps.",
                                trailingValue = "Open",
                                testTag = "nav_infinix_autostart_adv",
                                onClick = {
                                    LockscreenDialerHelper.openTranssionAutostartSettings(context)
                                }
                            )
                        }
                    }
                }
            }
            item {
                HorizontalDivider(
                    color = DialerDivider,
                    thickness = 0.7.dp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
            item {
                SettingsNavigationRow(
                    title = "Speed Dial",
                    testTag = "nav_speed_dial",
                    onClick = onNavigateSpeedDial
                )
            }
            item {
                SettingsNavigationRow(
                    title = "Accessibility",
                    testTag = "nav_accessibility",
                    onClick = onNavigateAccessibility
                )
            }
        }
    }
}

@Composable
fun AccessibilityScreen(
    settings: DialerSettingsState,
    noiseTelemetry: NoiseReductionTelemetry,
    noiseAiAdviceState: NoiseAiAdviceState,
    onBack: () -> Unit,
    onToggleSetting: (String, Boolean) -> Unit,
    onSelectTtyMode: (String) -> Unit,
    onSelectNoiseLevel: (NoiseSuppressionLevel) -> Unit,
    onToggleLoopbackMonitor: (Boolean) -> Unit,
    onToggleLiveNoiseMonitor: (Boolean) -> Unit,
    onStopLiveNoiseMonitor: () -> Unit,
    onAnalyzeAmbientNoiseWithAi: () -> Unit
) {
    var showTtyDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onToggleLiveNoiseMonitor(settings.aiNoiseReduction)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onStopLiveNoiseMonitor()
        }
    }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            SettingsTopBar(
                title = stringResource(R.string.accessibility_title),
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
                SettingsNavigationRow(
                    title = "TTY mode",
                    subtitle = settings.ttyMode,
                    testTag = "nav_tty_mode",
                    onClick = { showTtyDialog = true }
                )
            }
            item {
                SettingsToggleRow(
                    title = stringResource(R.string.ai_noise_reduction),
                    subtitle = "Offline 24-band Neural AI + MMSE-LSA cuts wind, traffic, crowd & hum cleanly without internet.",
                    checked = settings.aiNoiseReduction,
                    testTag = "switch_ai_noise_reduction",
                    onCheckedChange = { enabled ->
                        onToggleSetting("ai_noise_reduction", enabled)
                    }
                )
            }
            item {
                SettingsToggleRow(
                    title = "Hearing aids",
                    subtitle = "Turn on hearing aid compatibility",
                    checked = settings.hearingAids,
                    testTag = "switch_hearing_aids",
                    onCheckedChange = { onToggleSetting("hearing_aids", it) }
                )
            }

            // Live Pure-Software Spectral Noise Cancellation DSP Verification Card
            item {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = DialerSurfaceVariant,
                    border = BorderStroke(1.dp, DialerDivider),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.GraphicEq,
                                contentDescription = null,
                                tint = DialerGreenDark
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Pure Voice · Offline Neural AI",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp,
                                    color = DialerTextPrimary
                                )
                                Text(
                                    text = "24-Band Bark GRU + Pitch Comb · Cuts wind, traffic, crowd & clatter",
                                    fontSize = 12.sp,
                                    color = DialerGreenDark,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = noiseTelemetry.statusNote,
                                    fontSize = 11.sp,
                                    color = DialerTextSecondary
                                )
                            }
                        }

                        // Suppression strength preset selector
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            NoiseSuppressionLevel.entries.forEach { level ->
                                val selected = settings.aiNoiseLevel == level
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) DialerGreen else Color.White,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) DialerGreen else DialerDivider
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onSelectNoiseLevel(level) }
                                        .testTag("noise_preset_${level.name.lowercase()}")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Filled.Check,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                        }
                                        Text(
                                            text = level.label,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (selected) Color.White else DialerTextPrimary
                                        )
                                    }
                                }
                            }
                        }

                        // Real-time 16-bar audio spectrum from AudioRecord PCM samples
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            noiseTelemetry.waveformLevels.forEach { level ->
                                Box(
                                    modifier = Modifier
                                        .width(8.dp)
                                        .height((level * 34f).coerceAtLeast(4f).dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(
                                            if (noiseTelemetry.isActive && settings.aiNoiseReduction) {
                                                DialerGreen
                                            } else {
                                                DialerTextTertiary
                                            }
                                        )
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Raw: ${noiseTelemetry.rawLevelDb.toInt()} dB",
                                fontSize = 11.sp,
                                color = DialerTextSecondary
                            )
                            Text(
                                text = "Clean: ${noiseTelemetry.suppressedLevelDb.toInt()} dB",
                                fontSize = 11.sp,
                                color = DialerGreenDark,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Cut: -${noiseTelemetry.attenuationDb.toInt()} dB",
                                fontSize = 11.sp,
                                color = DialerTextPrimary,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Voice ${(noiseTelemetry.voiceConfidence * 100).toInt()}%",
                                fontSize = 11.sp,
                                color = DialerGreenDark,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        // Live audio loopback monitor toggle
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onToggleLoopbackMonitor(!noiseTelemetry.loopbackMonitorEnabled)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Headphones,
                                    contentDescription = null,
                                    tint = DialerGreenDark,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Hear Clean Mic Output (Loopback)",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = DialerTextPrimary
                                    )
                                    Text(
                                        text = "Play processed voice audio live through speaker/earpiece",
                                        fontSize = 11.sp,
                                        color = DialerTextSecondary
                                    )
                                }
                                Switch(
                                    checked = noiseTelemetry.loopbackMonitorEnabled,
                                    onCheckedChange = onToggleLoopbackMonitor,
                                    modifier = Modifier.testTag("switch_noise_loopback"),
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = DialerGreen
                                    )
                                )
                            }
                        }

                        Button(
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    onToggleLiveNoiseMonitor(settings.aiNoiseReduction)
                                } else {
                                    micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (noiseTelemetry.isActive) CallEndRed else DialerGreen
                            ),
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("test_noise_cancellation_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (noiseTelemetry.isActive) {
                                    "Stop Live Mic Test"
                                } else {
                                    "Test Live Noise Reduction"
                                }
                            )
                        }

                        OutlinedButton(
                            onClick = onAnalyzeAmbientNoiseWithAi,
                            border = BorderStroke(1.dp, DialerGreen),
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("analyze_ambient_noise_ai_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.GraphicEq,
                                contentDescription = null,
                                tint = DialerGreenDark,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Analyze Room Noise Profile",
                                color = DialerGreenDark,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        when (noiseAiAdviceState) {
                            NoiseAiAdviceState.Idle -> Unit
                            NoiseAiAdviceState.Loading -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(top = 4.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = DialerGreen
                                    )
                                    Text(
                                        text = "Analyzing ambient noise spectrum...",
                                        fontSize = 12.sp,
                                        color = DialerTextSecondary
                                    )
                                }
                            }
                            is NoiseAiAdviceState.Success -> {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = DialerGreenContainer.copy(alpha = 0.45f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "${noiseAiAdviceState.advice.noiseType} · Applied: ${noiseAiAdviceState.advice.recommendedLevel}",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = DialerGreenDark
                                        )
                                        Text(
                                            text = noiseAiAdviceState.advice.summary,
                                            fontSize = 12.sp,
                                            color = DialerTextPrimary
                                        )
                                    }
                                }
                            }
                            is NoiseAiAdviceState.Error -> {
                                Text(
                                    text = noiseAiAdviceState.message,
                                    fontSize = 12.sp,
                                    color = CallMissedRed
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTtyDialog) {
        AlertDialog(
            onDismissRequest = { showTtyDialog = false },
            containerColor = Color.White,
            title = { Text("TTY mode") },
            text = {
                Column {
                    listOf("TTY Off", "TTY Full", "TTY HCO", "TTY VCO").forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectTtyMode(mode)
                                    showTtyDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = settings.ttyMode == mode,
                                onClick = {
                                    onSelectTtyMode(mode)
                                    showTtyDialog = false
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = DialerGreen)
                            )
                            Text(mode)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTtyDialog = false }) {
                    Text("Close", color = DialerGreen)
                }
            }
        )
    }
}
