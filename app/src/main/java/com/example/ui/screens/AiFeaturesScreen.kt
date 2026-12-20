package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PhoneCallback
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.NoiseSuppressionLevel
import com.example.data.local.CallSummaryEntity
import com.example.data.preferences.DialerSettingsState
import com.example.data.preferences.VoiceExtrasPreset
import com.example.ui.components.GreenSwitch
import com.example.ui.components.SettingsTopBar
import com.example.ui.theme.CallMissedRed
import com.example.ui.theme.DialerDivider
import com.example.ui.theme.DialerGreen
import com.example.ui.theme.DialerGreenContainer
import com.example.ui.theme.DialerGreenDark
import com.example.ui.theme.DialerSurfaceVariant
import com.example.ui.theme.DialerTextPrimary
import com.example.ui.theme.DialerTextSecondary
import com.example.ui.theme.DialerTextTertiary
import com.sufer.callservice.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiFeaturesScreen(
    settings: DialerSettingsState,
    callSummaries: List<CallSummaryEntity>,
    isGeneratingSummary: Boolean,
    isDefaultDialer: Boolean,
    onBack: () -> Unit,
    onToggleSetting: (String, Boolean) -> Unit,
    onSelectAutoAnswerConfig: (delaySeconds: Int, mode: String) -> Unit,
    onSelectNoiseLevel: (NoiseSuppressionLevel) -> Unit,
    onSelectVoicePreset: (VoiceExtrasPreset) -> Unit,
    onOpenLiveTranslator: () -> Unit,
    onOpenNoiseLab: () -> Unit,
    onOpenWhatsAppHelper: () -> Unit,
    onGenerateSampleSummary: () -> Unit,
    onGenerateManualSummary: (contactName: String, phoneNumber: String, note: String) -> Unit,
    onSaveSummaryNote: (summaryId: Long, note: String) -> Unit,
    onDeleteSummary: (summaryId: Long) -> Unit
) {
    var showNewSummaryDialog by remember { mutableStateOf(false) }
    var editingSummaryForNote by remember { mutableStateOf<CallSummaryEntity?>(null) }

    Scaffold(
        containerColor = Color(0xFFF6F7F9),
        topBar = {
            SettingsTopBar(
                title = stringResource(R.string.ai_features_title),
                onBack = onBack
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .testTag("ai_features_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "ai_card_translation") {
                AiFeatureCard(
                    icon = Icons.Filled.Translate,
                    title = stringResource(R.string.ai_call_translation_title),
                    description = stringResource(R.string.ai_call_translation_desc),
                    checked = settings.aiCallTranslationEnabled,
                    switchTag = "switch_ai_call_translation",
                    onToggle = { onToggleSetting("ai_call_translation", it) }
                ) {
                    HorizontalDivider(color = DialerDivider, thickness = 0.6.dp)
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${settings.translatorOtherLanguage} ⇄ ${settings.translatorMyLanguage}",
                            fontSize = 12.sp,
                            color = DialerTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = onOpenLiveTranslator,
                            colors = ButtonDefaults.buttonColors(containerColor = DialerGreen),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("ai_open_translator_button")
                        ) {
                            Text("Open Translator", fontSize = 13.sp)
                        }
                    }
                }
            }

            item(key = "ai_card_summaries") {
                AiFeatureCard(
                    icon = Icons.Filled.AutoAwesome,
                    title = stringResource(R.string.ai_call_summaries_title),
                    description = stringResource(R.string.ai_call_summaries_desc),
                    checked = settings.aiCallSummariesEnabled,
                    switchTag = "switch_ai_call_summaries",
                    onToggle = { onToggleSetting("ai_call_summaries", it) }
                ) {
                    HorizontalDivider(color = DialerDivider, thickness = 0.6.dp)
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onGenerateSampleSummary,
                            enabled = !isGeneratingSummary,
                            colors = ButtonDefaults.buttonColors(containerColor = DialerGreen),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("ai_generate_latest_summary")
                        ) {
                            if (isGeneratingSummary) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Summarizing...", fontSize = 12.sp, maxLines = 1)
                            } else {
                                Text("Summarize Last Call", fontSize = 12.sp, maxLines = 1)
                            }
                        }
                        OutlinedButton(
                            onClick = { showNewSummaryDialog = true },
                            enabled = !isGeneratingSummary,
                            border = BorderStroke(1.dp, DialerGreen),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("ai_add_manual_note")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = null,
                                tint = DialerGreenDark,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Call Note", color = DialerGreenDark, fontSize = 12.sp)
                        }
                    }
                }
            }

            if (callSummaries.isNotEmpty()) {
                item(key = "summaries_header") {
                    Text(
                        text = "Recent Call Recaps & Notes (${callSummaries.size})",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = DialerTextSecondary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
                items(
                    items = callSummaries.take(15),
                    key = { "summary_${it.id}" }
                ) { summary ->
                    CallSummaryRecapCard(
                        summary = summary,
                        onEditNote = { editingSummaryForNote = summary },
                        onDelete = { onDeleteSummary(summary.id) }
                    )
                }
            }

            item(key = "ai_card_auto_answer") {
                AiFeatureCard(
                    icon = Icons.Filled.PhoneCallback,
                    title = stringResource(R.string.ai_auto_answer_title),
                    description = stringResource(R.string.ai_auto_answer_desc),
                    checked = settings.aiAutoAnswerEnabled,
                    switchTag = "switch_ai_auto_answer",
                    onToggle = { onToggleSetting("ai_auto_answer", it) }
                ) {
                    HorizontalDivider(color = DialerDivider, thickness = 0.6.dp)
                    Spacer(modifier = Modifier.height(10.dp))
                    if (!isDefaultDialer) {
                        Text(
                            text = "Set Phone as your default dialer so AI Auto-Answer can answer live incoming calls.",
                            fontSize = 12.sp,
                            color = CallMissedRed
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    Text(
                        text = "Allowed callers",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = DialerTextPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    val modes = listOf("Contacts Only", "Trusted Only", "All Non-Spam")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        modes.forEach { mode ->
                            SelectableChoiceChip(
                                label = mode,
                                selected = settings.aiAutoAnswerMode == mode,
                                onClick = {
                                    onSelectAutoAnswerConfig(settings.aiAutoAnswerDelaySeconds, mode)
                                }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Answer delay (${settings.aiAutoAnswerDelaySeconds}s)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = DialerTextPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(3, 5, 8, 10).forEach { sec ->
                            SelectableChoiceChip(
                                label = "${sec}s",
                                selected = settings.aiAutoAnswerDelaySeconds == sec,
                                onClick = {
                                    onSelectAutoAnswerConfig(sec, settings.aiAutoAnswerMode)
                                }
                            )
                        }
                    }
                }
            }

            item(key = "ai_card_noise_suppression") {
                AiFeatureCard(
                    icon = Icons.Filled.GraphicEq,
                    title = stringResource(R.string.ai_noise_suppression_title),
                    description = stringResource(R.string.ai_noise_suppression_desc),
                    checked = settings.aiNoiseReduction,
                    switchTag = "switch_ai_noise_suppression",
                    onToggle = { onToggleSetting("ai_noise_reduction", it) }
                ) {
                    HorizontalDivider(color = DialerDivider, thickness = 0.6.dp)
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Suppression strength",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = DialerTextPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        NoiseSuppressionLevel.entries.forEach { level ->
                            val label = level.name.lowercase().replaceFirstChar { it.uppercase() }
                            SelectableChoiceChip(
                                label = label,
                                selected = settings.aiNoiseLevel == level,
                                onClick = { onSelectNoiseLevel(level) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = DialerSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenNoiseLab)
                            .testTag("ai_open_noise_lab")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Open Noise Lab & Offline Neural AI Profiler",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = DialerTextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Open Noise Lab",
                                tint = DialerTextSecondary
                            )
                        }
                    }
                }
            }

            item(key = "ai_card_social_voice") {
                AiFeatureCard(
                    icon = Icons.Filled.RecordVoiceOver,
                    title = stringResource(R.string.ai_social_assistant_title),
                    description = stringResource(R.string.ai_social_assistant_desc),
                    checked = settings.socialAssistantEnabled,
                    switchTag = "switch_ai_social_assistant",
                    onToggle = { onToggleSetting("social_assistant_enabled", it) }
                ) {
                    HorizontalDivider(color = DialerDivider, thickness = 0.6.dp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Auto-record supported calls",
                            fontSize = 13.sp,
                            color = DialerTextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        GreenSwitch(
                            checked = settings.autoRecordCalls,
                            onCheckedChange = { onToggleSetting("auto_record_calls", it) }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Show WhatsApp dialpad shortcut",
                            fontSize = 13.sp,
                            color = DialerTextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        GreenSwitch(
                            checked = settings.whatsappEnhancement,
                            onCheckedChange = { onToggleSetting("whatsapp_enhancement", it) }
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Voice modulation preset",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = DialerTextPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VoiceExtrasPreset.entries.forEach { preset ->
                            SelectableChoiceChip(
                                label = preset.label,
                                selected = settings.aiVoiceExtrasPreset == preset,
                                onClick = { onSelectVoicePreset(preset) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onOpenWhatsAppHelper,
                        border = BorderStroke(1.dp, DialerGreen),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("ai_open_whatsapp_helper")
                    ) {
                        Text("Open Social / WhatsApp Call Helper", color = DialerGreenDark, fontSize = 13.sp)
                    }
                }
            }
        }
    }

    if (showNewSummaryDialog) {
        var nameInput by remember { mutableStateOf("") }
        var phoneInput by remember { mutableStateOf("") }
        var noteInput by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showNewSummaryDialog = false },
            containerColor = Color.White,
            title = { Text("New AI Call Note & Recap", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Contact name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = phoneInput,
                        onValueChange = { phoneInput = it },
                        label = { Text("Phone number (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = noteInput,
                        onValueChange = { noteInput = it },
                        label = { Text("Call notes or key discussion points") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showNewSummaryDialog = false
                        onGenerateManualSummary(nameInput, phoneInput, noteInput)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DialerGreen)
                ) {
                    Text("Generate Recap")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewSummaryDialog = false }) {
                    Text("Cancel", color = DialerTextSecondary)
                }
            }
        )
    }

    editingSummaryForNote?.let { target ->
        var noteText by remember(target.id) { mutableStateOf(target.userNote) }
        AlertDialog(
            onDismissRequest = { editingSummaryForNote = null },
            containerColor = Color.White,
            title = { Text("Edit Call Note", fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Personal note") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveSummaryNote(target.id, noteText)
                        editingSummaryForNote = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DialerGreen)
                ) {
                    Text("Save Note")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingSummaryForNote = null }) {
                    Text("Cancel", color = DialerTextSecondary)
                }
            }
        )
    }
}

@Composable
private fun AiFeatureCard(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    switchTag: String,
    onToggle: (Boolean) -> Unit,
    extraContent: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        border = BorderStroke(0.8.dp, Color(0x14000000)),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 640.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(DialerGreenContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = DialerGreenDark,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = DialerTextPrimary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = description,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = DialerTextSecondary
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                GreenSwitch(
                    checked = checked,
                    onCheckedChange = onToggle,
                    testTag = switchTag
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            extraContent()
        }
    }
}

@Composable
private fun SelectableChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) DialerGreenContainer else DialerSurfaceVariant,
        border = BorderStroke(1.dp, if (selected) DialerGreen else Color.Transparent),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) DialerGreenDark else DialerTextPrimary
            )
        }
    }
}

@Composable
private fun CallSummaryRecapCard(
    summary: CallSummaryEntity,
    onEditNote: () -> Unit,
    onDelete: () -> Unit
) {
    val dateLabel = remember(summary.createdAtMillis) {
        SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(summary.createdAtMillis))
    }
    val highlights = remember(summary.highlights) {
        summary.highlights.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    }
    val actionItems = remember(summary.actionItems) {
        summary.actionItems.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(0.75.dp, Color(0x14000000)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = summary.headline,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = DialerTextPrimary
                    )
                    Text(
                        text = "$dateLabel · ${summary.providerLabel}",
                        fontSize = 11.sp,
                        color = DialerTextTertiary
                    )
                }
                IconButton(onClick = onEditNote) {
                    Icon(
                        imageVector = Icons.Filled.EditNote,
                        contentDescription = "Edit call note",
                        tint = DialerGreenDark,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = "Delete summary",
                        tint = DialerTextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (highlights.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                highlights.forEach { bullet ->
                    Text(
                        text = "• $bullet",
                        fontSize = 12.sp,
                        color = DialerTextSecondary
                    )
                }
            }
            if (actionItems.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                actionItems.forEach { action ->
                    Text(
                        text = "Action: $action",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = DialerGreenDark
                    )
                }
            }
            if (summary.userNote.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = DialerSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Note: ${summary.userNote}",
                        fontSize = 12.sp,
                        color = DialerTextPrimary,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }
        }
    }
}
