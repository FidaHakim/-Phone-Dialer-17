package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.audio.CallAudioRecorder
import com.example.audio.CallRecordingInfo
import com.example.audio.RecordingPlaybackState
import com.example.data.preferences.DialerSettingsState
import com.example.ui.components.SettingsTopBar
import com.example.ui.theme.DialerDivider
import com.example.ui.theme.DialerGreen
import com.example.ui.theme.DialerGreenContainer
import com.example.ui.theme.DialerGreenDark
import com.example.ui.theme.DialerSurfaceVariant
import com.example.ui.theme.DialerTextPrimary
import com.example.ui.theme.DialerTextSecondary
import com.sufer.callservice.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RecordedCallsScreen(
    settings: DialerSettingsState,
    recordings: List<File>,
    playbackState: RecordingPlaybackState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onToggleAutoRecord: (Boolean) -> Unit,
    onTogglePlayPause: (File) -> Unit,
    onStopPlayback: () -> Unit,
    onSeekPlayback: (Int) -> Unit,
    onShareRecording: (File) -> Unit,
    onDeleteRecording: (File) -> Unit
) {
    val context = LocalContext.current
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted && !settings.autoRecordCalls) {
            onToggleAutoRecord(true)
        }
    }

    var pendingDeleteTarget by remember { mutableStateOf<CallRecordingInfo?>(null) }

    LaunchedEffect(Unit) {
        onRefresh()
    }

    val recordingInfos = remember(recordings) {
        recordings.map { CallAudioRecorder.parseRecordingInfo(it) }
    }
    val totalSizeBytes = remember(recordingInfos) {
        recordingInfos.sumOf { it.sizeBytes }
    }
    val totalDurationMs = remember(recordingInfos) {
        recordingInfos.sumOf { it.durationMs }
    }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            SettingsTopBar(
                title = stringResource(R.string.recorded_calls_title),
                onBack = {
                    onStopPlayback()
                    onBack()
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .testTag("recorded_calls_list"),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            item(key = "rec_auto_toggle", contentType = "toggle") {
                SettingsToggleRow(
                    title = "Auto-record Calls",
                    subtitle = "Automatically record voice and local Wi-Fi/Bluetooth calls when connected.",
                    checked = settings.autoRecordCalls,
                    testTag = "recorded_calls_auto_switch",
                    onCheckedChange = { enable ->
                        if (enable && !hasMicPermission) {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            onToggleAutoRecord(enable)
                        }
                    }
                )
            }

            if (!hasMicPermission) {
                item(key = "rec_perm_card", contentType = "banner") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFFFFF6E5),
                        border = BorderStroke(1.dp, Color(0xFFF2D49B)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp)
                            .testTag("recorded_calls_perm_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Mic,
                                contentDescription = null,
                                tint = Color(0xFFB4690E),
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Microphone permission needed",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = DialerTextPrimary
                                )
                                Text(
                                    text = "Allow mic access to capture call audio.",
                                    fontSize = 12.sp,
                                    color = DialerTextSecondary
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                colors = ButtonDefaults.buttonColors(containerColor = DialerGreen),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("recorded_calls_grant_mic_button")
                            ) {
                                Text("Allow", fontSize = 13.sp, color = Color.White)
                            }
                        }
                    }
                }
            }

            item(key = "rec_summary", contentType = "summary") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = DialerSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                        .testTag("recorded_calls_summary_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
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
                                imageVector = Icons.Filled.GraphicEq,
                                contentDescription = null,
                                tint = DialerGreenDark,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (recordingInfos.isEmpty()) {
                                    "No saved recordings yet"
                                } else {
                                    val label = if (recordingInfos.size == 1) "recording" else "recordings"
                                    "${recordingInfos.size} $label · ${CallAudioRecorder.formatDuration(totalDurationMs)}"
                                },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = DialerTextPrimary
                            )
                            Text(
                                text = if (recordingInfos.isEmpty()) {
                                    "Stored privately on this device"
                                } else {
                                    "${CallAudioRecorder.formatFileSize(totalSizeBytes)} · Private on-device storage"
                                },
                                fontSize = 12.sp,
                                color = DialerTextSecondary
                            )
                        }
                    }
                }
            }

            playbackState.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                item(key = "rec_error_banner", contentType = "banner") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFFFECEC),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = err,
                            color = Color(0xFFB3261E),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            if (recordingInfos.isEmpty()) {
                item(key = "rec_empty", contentType = "empty") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 32.dp, vertical = 48.dp)
                            .testTag("recorded_calls_empty_state"),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(DialerSurfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FolderOpen,
                                contentDescription = null,
                                tint = DialerTextSecondary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "Your recorded calls will appear here",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = DialerTextPrimary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Tap Record during a call or turn on Auto-record Calls above to save recordings privately on your phone.",
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            color = DialerTextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                item(key = "rec_list_header", contentType = "section_header") {
                    HorizontalDivider(
                        color = DialerDivider,
                        thickness = 0.7.dp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                    )
                    Text(
                        text = "Saved Recordings",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = DialerTextSecondary,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                }

                items(
                    items = recordingInfos,
                    key = { it.file.absolutePath },
                    contentType = { "recording_item" }
                ) { info ->
                    val isSelected = playbackState.filePath == info.file.absolutePath
                    val isPlaying = isSelected && playbackState.isPlaying
                    RecordedCallRow(
                        info = info,
                        isSelected = isSelected,
                        isPlaying = isPlaying,
                        positionMs = if (isSelected) playbackState.positionMs else 0,
                        durationMs = if (isSelected && playbackState.durationMs > 0) {
                            playbackState.durationMs
                        } else {
                            info.durationMs.toInt().coerceAtLeast(0)
                        },
                        onTogglePlayPause = { onTogglePlayPause(info.file) },
                        onStop = onStopPlayback,
                        onSeek = onSeekPlayback,
                        onShare = { onShareRecording(info.file) },
                        onDelete = { pendingDeleteTarget = info }
                    )
                    HorizontalDivider(
                        color = DialerDivider,
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
            }

            item(key = "rec_note", contentType = "note") {
                Text(
                    text = "Tip: Local Wi-Fi/Bluetooth calls record both sides automatically. On cellular calls, Android may restrict two-way line audio depending on your device and region; speakerphone improves mic capture when restricted.",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = DialerTextSecondary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)
                )
            }
        }
    }

    pendingDeleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteTarget = null },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Delete recording?",
                    fontWeight = FontWeight.SemiBold,
                    color = DialerTextPrimary
                )
            },
            text = {
                Text(
                    text = "Remove \"${target.displayTitle}\" permanently from this device?",
                    color = DialerTextSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteTarget = null
                        onDeleteRecording(target.file)
                    },
                    modifier = Modifier.testTag("confirm_delete_recording_button")
                ) {
                    Text("Delete", color = Color(0xFFB3261E), fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTarget = null }) {
                    Text("Cancel", color = DialerTextSecondary)
                }
            }
        )
    }
}

@Composable
private fun RecordedCallRow(
    info: CallRecordingInfo,
    isSelected: Boolean,
    isPlaying: Boolean,
    positionMs: Int,
    durationMs: Int,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    onSeek: (Int) -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val dateLabel = remember(info.timestampMs) {
        SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault()).format(Date(info.timestampMs))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTogglePlayPause)
            .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp)
            .testTag("recorded_call_item_${info.file.name}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier.testTag("recorded_call_play_button")
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(if (isPlaying) DialerGreen else DialerGreenContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause recording" else "Play recording",
                        tint = if (isPlaying) Color.White else DialerGreenDark,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = info.displayTitle,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = DialerTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = dateLabel,
                    fontSize = 12.sp,
                    color = DialerTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${CallAudioRecorder.formatDuration(info.durationMs)} · ${CallAudioRecorder.formatFileSize(info.sizeBytes)} · ${info.formatLabel}",
                    fontSize = 11.sp,
                    color = DialerGreenDark,
                    fontWeight = FontWeight.Medium
                )
            }
            IconButton(
                onClick = onShare,
                modifier = Modifier.testTag("recorded_call_share_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Share,
                    contentDescription = "Share recording",
                    tint = DialerTextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("recorded_call_delete_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "Delete recording",
                    tint = DialerTextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = isSelected,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 52.dp, end = 12.dp, top = 4.dp)
            ) {
                val safeMax = durationMs.coerceAtLeast(1).toFloat()
                Slider(
                    value = positionMs.coerceIn(0, safeMax.toInt()).toFloat(),
                    onValueChange = { onSeek(it.toInt()) },
                    valueRange = 0f..safeMax,
                    colors = SliderDefaults.colors(
                        thumbColor = DialerGreen,
                        activeTrackColor = DialerGreen,
                        inactiveTrackColor = DialerDivider
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${CallAudioRecorder.formatDuration(positionMs.toLong())} / ${CallAudioRecorder.formatDuration(durationMs.toLong())}",
                        fontSize = 11.sp,
                        color = DialerTextSecondary
                    )
                    IconButton(onClick = onStop) {
                        Icon(
                            imageVector = Icons.Filled.Stop,
                            contentDescription = "Stop playback",
                            tint = DialerTextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
