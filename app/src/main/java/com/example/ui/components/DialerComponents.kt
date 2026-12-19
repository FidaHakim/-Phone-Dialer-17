package com.example.ui.components

import android.app.KeyguardManager
import android.content.Context
import android.os.CancellationSignal
import android.telephony.PhoneNumberUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PersonAddAlt1
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Voicemail
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sufer.callservice.R
import com.example.data.preferences.CallerIdDisplayMode
import com.example.data.preferences.DialerSettingsState
import com.example.ui.IncomingCallState
import com.example.ui.MainTab
import com.example.ui.theme.CallAcceptGreen
import com.example.ui.theme.CallEndRed
import com.example.ui.theme.CallMissedRed
import com.example.ui.theme.DialerGreen
import com.example.ui.theme.DialerSurfaceVariant
import com.example.ui.theme.DialerTextPrimary
import com.example.ui.theme.DialerTextSecondary
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val DialpadPanelShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
private val DialpadKeyShape = RoundedCornerShape(18.dp)
private val DockPillShape = RoundedCornerShape(32.dp)
private val DockIndicatorShape = RoundedCornerShape(28.dp)
private val Sim1SplitShape = RoundedCornerShape(
    topStart = 26.dp,
    bottomStart = 26.dp,
    topEnd = 5.dp,
    bottomEnd = 5.dp
)
private val Sim2SplitShape = RoundedCornerShape(
    topStart = 5.dp,
    bottomStart = 5.dp,
    topEnd = 26.dp,
    bottomEnd = 26.dp
)

@Composable
fun DialpadNineDotsIcon(
    tint: Color,
    modifier: Modifier = Modifier.size(22.dp)
) {
    Spacer(
        modifier = modifier.drawBehind {
            val radius = size.minDimension * 0.088f
            val step = size.minDimension * 0.31f
            val cx = size.width / 2f
            val cy = size.height / 2f
            for (row in -1..1) {
                for (col in -1..1) {
                    drawCircle(
                        color = tint,
                        radius = radius,
                        center = Offset(cx + col * step, cy + row * step)
                    )
                }
            }
        }
    )
}

@Composable
fun FloatingHeaderUtilityPill(
    showNotificationDot: Boolean,
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(Color.White)
            .border(0.5.dp, Color(0x14000000), CircleShape)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onSearchClick,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("recents_search_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = "Search",
                    tint = DialerTextPrimary,
                    modifier = Modifier.size(21.dp)
                )
            }
            Box(
                modifier = Modifier.size(48.dp),
                contentAlignment = Alignment.Center
            ) {
                IconButton(
                    onClick = onSettingsClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("recents_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = "Settings",
                        tint = DialerTextPrimary,
                        modifier = Modifier.size(21.dp)
                    )
                }
                if (showNotificationDot) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = (-10).dp, y = 10.dp)
                            .size(5.5.dp)
                            .clip(CircleShape)
                            .background(CallMissedRed)
                    )
                }
            }
        }
    }
}

@Composable
fun SimBadge(
    slot: Int,
    tint: Color = DialerTextSecondary,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .border(1.dp, tint.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
            .padding(horizontal = 3.5.dp, vertical = 0.5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = slot.toString(),
            fontSize = 9.sp,
            lineHeight = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = tint
        )
    }
}

@Composable
fun HdBadge(
    tint: Color = DialerTextSecondary,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .border(1.dp, tint.copy(alpha = 0.75f), RoundedCornerShape(3.dp))
            .padding(horizontal = 4.dp, vertical = 0.5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "HD",
            fontSize = 9.sp,
            lineHeight = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = tint
        )
    }
}

@Composable
fun GreenSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    testTag: String = ""
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        modifier = if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = DialerGreen,
            checkedBorderColor = DialerGreen,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = Color(0xFFD0D4DC),
            uncheckedBorderColor = Color(0xFFD0D4DC),
            disabledCheckedThumbColor = Color.White,
            disabledCheckedTrackColor = DialerGreen.copy(alpha = 0.4f),
            disabledUncheckedThumbColor = Color.White,
            disabledUncheckedTrackColor = Color(0xFFE6E8EC)
        )
    )
}

@Composable
fun SettingsTopBar(
    title: String,
    onBack: () -> Unit,
    trailingAction: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White)
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("settings_back_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = DialerTextPrimary
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = DialerTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        trailingAction?.invoke()
    }
}

private data class DialKey(
    val main: String,
    val sub: String,
    val isVoicemail: Boolean = false
)

private val dialKeys = listOf(
    listOf(
        DialKey("1", "", isVoicemail = true),
        DialKey("2", "ABC"),
        DialKey("3", "DEF")
    ),
    listOf(
        DialKey("4", "GHI"),
        DialKey("5", "JKL"),
        DialKey("6", "MNO")
    ),
    listOf(
        DialKey("7", "PQRS"),
        DialKey("8", "TUV"),
        DialKey("9", "WXYZ")
    ),
    listOf(
        DialKey("*", ""),
        DialKey("0", "+"),
        DialKey("#", "")
    )
)

@Composable
fun DialpadSection(
    dialedDigits: String,
    defaultSimSlot: Int,
    activeSimCount: Int = 1,
    whatsappEnhancement: Boolean,
    onDigitClick: (String) -> Unit,
    onDigitLongClick: (String) -> Unit,
    onVoicemailLongClick: () -> Unit,
    onBackspaceClick: () -> Unit,
    onBackspaceLongClick: () -> Unit,
    onAddContactClick: () -> Unit,
    onVideoCallClick: () -> Unit,
    onSimCallClick: (Int) -> Unit,
    onWhatsAppCallClick: () -> Unit,
    onToggleDialpad: () -> Unit
) {
    val currentOnToggleDialpad by rememberUpdatedState(onToggleDialpad)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DialpadPanelShape)
            .background(Color.White)
            .border(0.7.dp, Color(0x12000000), DialpadPanelShape)
            .pointerInput(Unit) {
                var totalDrag = 0f
                detectVerticalDragGestures(
                    onDragStart = { totalDrag = 0f },
                    onVerticalDrag = { _, dragAmount -> totalDrag += dragAmount },
                    onDragEnd = {
                        if (totalDrag > 90f) {
                            currentOnToggleDialpad()
                        }
                    }
                )
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 94.dp)
                .navigationBarsPadding()
        ) {
            DialpadDigitsBar(
                dialedDigits = dialedDigits,
                onAddContactClick = onAddContactClick,
                onBackspaceClick = onBackspaceClick,
                onBackspaceLongClick = onBackspaceLongClick
            )

            Spacer(modifier = Modifier.height(4.dp))

            DialpadKeypadGrid(
                onDigitClick = onDigitClick,
                onDigitLongClick = onDigitLongClick,
                onVoicemailLongClick = onVoicemailLongClick
            )

            Spacer(modifier = Modifier.height(12.dp))

            DialpadCallActionRow(
                defaultSimSlot = defaultSimSlot,
                activeSimCount = activeSimCount,
                whatsappEnhancement = whatsappEnhancement,
                onVideoCallClick = onVideoCallClick,
                onSimCallClick = onSimCallClick,
                onWhatsAppCallClick = onWhatsAppCallClick
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DialpadDigitsBar(
    dialedDigits: String,
    onAddContactClick: () -> Unit,
    onBackspaceClick: () -> Unit,
    onBackspaceLongClick: () -> Unit
) {
    val countryCode = remember { Locale.getDefault().country }
    AnimatedVisibility(
        visible = dialedDigits.isNotEmpty(),
        enter = expandVertically(tween(90)) + fadeIn(tween(75)),
        exit = shrinkVertically(tween(80)) + fadeOut(tween(65))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onAddContactClick,
                modifier = Modifier.testTag("dialpad_add_contact_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.PersonAddAlt1,
                    contentDescription = "Save to Contacts",
                    tint = DialerGreen
                )
            }
            val formattedDigits = remember(dialedDigits, countryCode) {
                if (dialedDigits.length > 20 || dialedDigits.startsWith("*") || dialedDigits.startsWith("#")) {
                    dialedDigits
                } else {
                    PhoneNumberUtils.formatNumber(dialedDigits, countryCode) ?: dialedDigits
                }
            }
            Text(
                text = formattedDigits,
                style = MaterialTheme.typography.displaySmall.copy(
                    fontSize = if (formattedDigits.length > 13) 24.sp else 30.sp,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum"
                ),
                color = DialerTextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .combinedClickable(
                        onClick = onBackspaceClick,
                        onLongClick = onBackspaceLongClick
                    )
                    .testTag("dialpad_backspace_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Backspace,
                    contentDescription = "Delete digit",
                    tint = DialerTextSecondary
                )
            }
        }
    }
}

@Composable
private fun DialpadKeypadGrid(
    onDigitClick: (String) -> Unit,
    onDigitLongClick: (String) -> Unit,
    onVoicemailLongClick: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        dialKeys.forEach { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                row.forEach { key ->
                    DialpadKeyCell(
                        key = key,
                        onDigitClick = onDigitClick,
                        onDigitLongClick = onDigitLongClick,
                        onVoicemailLongClick = onVoicemailLongClick,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DialpadKeyCell(
    key: DialKey,
    onDigitClick: (String) -> Unit,
    onDigitLongClick: (String) -> Unit,
    onVoicemailLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnDigitClick by rememberUpdatedState(onDigitClick)
    val currentOnDigitLongClick by rememberUpdatedState(onDigitLongClick)
    val currentOnVoicemailLongClick by rememberUpdatedState(onVoicemailLongClick)

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.93f else 1f,
        animationSpec = tween(durationMillis = 55),
        label = "dial_key_scale"
    )

    Box(
        modifier = modifier
            .height(64.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(DialpadKeyShape)
            .background(if (isPressed) Color(0x0C000000) else Color.Transparent)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = androidx.compose.foundation.LocalIndication.current,
                onClick = { currentOnDigitClick(key.main) },
                onLongClick = {
                    when (key.main) {
                        "0" -> currentOnDigitClick("+")
                        "1" -> currentOnVoicemailLongClick()
                        else -> currentOnDigitLongClick(key.main)
                    }
                }
            )
            .testTag("dialpad_key_${key.main}"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = key.main,
                fontSize = when (key.main) {
                    "*" -> 30.sp
                    "#" -> 24.sp
                    else -> 28.sp
                },
                fontWeight = FontWeight.Normal,
                color = DialerTextPrimary,
                lineHeight = 30.sp
            )
            if (key.isVoicemail) {
                Icon(
                    imageVector = Icons.Outlined.Voicemail,
                    contentDescription = "Voicemail",
                    tint = DialerTextSecondary,
                    modifier = Modifier.size(15.dp)
                )
            } else if (key.sub.isNotEmpty()) {
                Text(
                    text = key.sub,
                    fontSize = if (key.main == "0") 14.sp else 10.sp,
                    fontWeight = FontWeight.Normal,
                    color = DialerTextSecondary,
                    letterSpacing = if (key.main == "0") 0.sp else 0.7.sp,
                    lineHeight = if (key.main == "0") 15.sp else 12.sp
                )
            } else {
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DialpadCallActionRow(
    defaultSimSlot: Int,
    activeSimCount: Int,
    whatsappEnhancement: Boolean,
    onVideoCallClick: () -> Unit,
    onSimCallClick: (Int) -> Unit,
    onWhatsAppCallClick: () -> Unit
) {
    var showSimChooser by remember { mutableStateOf(false) }

    // Dialpad Bottom Row: Videocam left | Dual SIM 1 & 2 Split Call Pill (if dual SIM) or Single Call Circle | Circular WhatsApp right
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(
            onClick = onVideoCallClick,
            modifier = Modifier
                .size(48.dp)
                .testTag("dialpad_video_call_button")
        ) {
            Icon(
                imageVector = Icons.Outlined.Videocam,
                contentDescription = "Video Call",
                tint = DialerTextPrimary,
                modifier = Modifier.size(25.dp)
            )
        }

        if (activeSimCount >= 2) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                SimSplitCallHalfButton(
                    simNumber = "1",
                    shape = Sim1SplitShape,
                    tag = "call_sim1_button",
                    onClick = { onSimCallClick(1) }
                )
                SimSplitCallHalfButton(
                    simNumber = "2",
                    shape = Sim2SplitShape,
                    tag = "call_sim2_button",
                    onClick = { onSimCallClick(2) }
                )
            }
        } else {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(DialerGreen)
                        .combinedClickable(
                            onClick = { onSimCallClick(defaultSimSlot.coerceIn(1, 2)) },
                            onLongClick = { showSimChooser = true }
                        )
                        .testTag("call_sim1_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Call,
                        contentDescription = "Call",
                        tint = Color.White,
                        modifier = Modifier.size(27.dp)
                    )
                }
                DropdownMenu(
                    expanded = showSimChooser,
                    onDismissRequest = { showSimChooser = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Call with SIM 1") },
                        onClick = {
                            showSimChooser = false
                            onSimCallClick(1)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Call with SIM 2") },
                        onClick = {
                            showSimChooser = false
                            onSimCallClick(2)
                        }
                    )
                }
            }
        }

        if (whatsappEnhancement) {
            IconButton(
                onClick = onWhatsAppCallClick,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("dialpad_whatsapp_button")
            ) {
                WhatsAppIcon(size = 44.dp)
            }
        } else {
            Spacer(modifier = Modifier.size(48.dp))
        }
    }
}

@Composable
private fun SimSplitCallHalfButton(
    simNumber: String,
    shape: Shape,
    tag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .width(66.dp)
            .height(52.dp)
            .clip(shape)
            .background(DialerGreen)
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
            Box(
                modifier = Modifier.size(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Call,
                    contentDescription = "Call with SIM $simNumber",
                    tint = Color.White,
                    modifier = Modifier
                        .size(21.dp)
                        .align(Alignment.BottomStart)
                )
            Text(
                text = simNumber,
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 10.sp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 1.dp, end = 1.dp)
            )
        }
    }
}

@Composable
fun FloatingDialerBottomDock(
    selectedTab: MainTab,
    isDialpadVisible: Boolean,
    onSelectTab: (MainTab) -> Unit,
    onDialpadButtonClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val tabWidth = 98.dp
    val tabSpacing = 2.dp
    val maxOffsetPx = remember(density) { with(density) { (tabWidth + tabSpacing).toPx() } }
    val nudgeAmplitudePx = remember(density) { with(density) { 4.5.dp.toPx() } }
    val selectedIndex = if (selectedTab == MainTab.RECENTS) 0 else 1

    val currentSelectedTab by rememberUpdatedState(selectedTab)
    val currentOnSelectTab by rememberUpdatedState(onSelectTab)

    var isDragging by remember { mutableStateOf(false) }
    var dragOffsetPx by remember { mutableFloatStateOf(if (selectedIndex == 0) 0f else maxOffsetPx) }
    var prevIndex by remember { mutableIntStateOf(selectedIndex) }

    val offsetAnim = remember { Animatable(if (selectedIndex == 0) 0f else maxOffsetPx) }
    val dockNudgeAnim = remember { Animatable(0f) }

    LaunchedEffect(selectedIndex, isDragging, maxOffsetPx) {
        if (!isDragging) {
            val targetOffset = if (selectedIndex == 0) 0f else maxOffsetPx
            if (prevIndex != selectedIndex) {
                val direction = if (selectedIndex > prevIndex) 1f else -1f
                prevIndex = selectedIndex
                launch {
                    dockNudgeAnim.snapTo(direction * nudgeAmplitudePx)
                    dockNudgeAnim.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = 0.36f,
                            stiffness = 380f
                        )
                    )
                }
            }
            offsetAnim.animateTo(
                targetValue = targetOffset,
                animationSpec = spring(
                    dampingRatio = 0.44f,
                    stiffness = 360f
                )
            )
        }
    }

    val liquidIndicatorBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFFF3F8F5),
                Color(0xFFE4EEE8)
            )
        )
    }

    val selectRecents = remember(onSelectTab) { { onSelectTab(MainTab.RECENTS) } }
    val selectContacts = remember(onSelectTab) { { onSelectTab(MainTab.CONTACTS) } }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Box(
            modifier = Modifier
                .graphicsLayer {
                    translationX = dockNudgeAnim.value
                }
                .clip(DockPillShape)
                .background(Color(0xFAFFFFFF))
                .border(0.75.dp, Color(0x18000000), DockPillShape)
        ) {
            Box(
                modifier = Modifier
                    .padding(4.dp)
                    .height(IntrinsicSize.Min)
                    .pointerInput(maxOffsetPx) {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                isDragging = true
                                dragOffsetPx = offsetAnim.value.coerceIn(0f, maxOffsetPx)
                                scope.launch { offsetAnim.stop() }
                            },
                            onDragEnd = {
                                val finalPx = dragOffsetPx
                                val targetTab = if (finalPx >= maxOffsetPx * 0.5f) {
                                    MainTab.CONTACTS
                                } else {
                                    MainTab.RECENTS
                                }
                                scope.launch {
                                    offsetAnim.snapTo(finalPx)
                                    isDragging = false
                                }
                                if (targetTab != currentSelectedTab) {
                                    currentOnSelectTab(targetTab)
                                }
                            },
                            onDragCancel = {
                                val finalPx = dragOffsetPx
                                scope.launch {
                                    offsetAnim.snapTo(finalPx)
                                    isDragging = false
                                }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                dragOffsetPx = (dragOffsetPx + dragAmount).coerceIn(0f, maxOffsetPx)
                            }
                        )
                    }
            ) {
                // XOS 16 liquid glass pill indicator with spring overshoot + velocity stretch/squash in GPU layer
                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            val currentOffset = if (isDragging) dragOffsetPx else offsetAnim.value
                            val speedRatio = if (isDragging) {
                                0f
                            } else {
                                (abs(offsetAnim.velocity) / (maxOffsetPx * 4.2f)).coerceIn(0f, 1f)
                            }
                            translationX = currentOffset
                            scaleX = if (isDragging) 1.09f else 1f + speedRatio * 0.26f
                            scaleY = if (isDragging) 1.05f else 1f - speedRatio * 0.08f
                        }
                        .width(tabWidth)
                        .fillMaxHeight()
                        .clip(DockIndicatorShape)
                        .background(liquidIndicatorBrush)
                        .border(0.8.dp, Color.White.copy(alpha = 0.85f), DockIndicatorShape)
                )

                val recentsSelected by remember(selectedIndex) {
                    derivedStateOf {
                        if (isDragging) dragOffsetPx < maxOffsetPx * 0.5f else selectedIndex == 0
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(tabSpacing)
                ) {
                    FloatingDockTabItem(
                        label = stringResource(R.string.tab_recents),
                        selected = recentsSelected,
                        tag = "nav_tab_recents",
                        onClick = selectRecents,
                        icon = { tint ->
                            RecentsSolidClockIcon(
                                tint = tint,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    )
                    FloatingDockTabItem(
                        label = stringResource(R.string.tab_contacts),
                        selected = !recentsSelected,
                        tag = "nav_tab_contacts",
                        onClick = selectContacts,
                        icon = { tint ->
                            ContactsSolidPersonIcon(
                                tint = tint,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    )
                }
            }
        }

        val dialpadScaleState = animateFloatAsState(
            targetValue = if (isDialpadVisible) 1.05f else 1f,
            animationSpec = spring(dampingRatio = 0.48f, stiffness = 420f),
            label = "dialpad_button_bounce"
        )

        Box(
            modifier = Modifier
                .size(56.dp)
                .graphicsLayer {
                    val s = dialpadScaleState.value
                    scaleX = s
                    scaleY = s
                }
                .clip(CircleShape)
                .background(Color.White)
                .border(0.6.dp, Color(0x16000000), CircleShape)
                .clickable(onClick = onDialpadButtonClick)
                .testTag("toggle_dialpad_button"),
            contentAlignment = Alignment.Center
        ) {
            DialpadNineDotsIcon(
                tint = Color(0xFF1F2226),
                modifier = Modifier.size(23.dp)
            )
        }
    }
}

@Composable
private fun RecentsSolidClockIcon(
    tint: Color,
    modifier: Modifier = Modifier.size(26.dp)
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val strokePx = 2.15.dp.toPx()
            val radius = size.minDimension * 0.45f
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val handPath = Path().apply {
                moveTo(cx, cy - radius * 0.48f)
                lineTo(cx, cy)
                lineTo(cx + radius * 0.36f, cy + radius * 0.28f)
            }
            val handStyle = Stroke(
                width = strokePx,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
            onDrawBehind {
                drawCircle(
                    color = tint,
                    radius = radius,
                    center = Offset(cx, cy)
                )
                drawPath(
                    path = handPath,
                    color = Color.White,
                    style = handStyle
                )
            }
        }
    )
}

@Composable
private fun ContactsSolidPersonIcon(
    tint: Color,
    modifier: Modifier = Modifier.size(26.dp)
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val headCenter = Offset(w * 0.5f, h * 0.285f)
            val headRadius = w * 0.205f
            val bodyPath = Path().apply {
                val topY = h * 0.54f
                val bottomY = h * 0.89f
                val leftX = w * 0.13f
                val rightX = w * 0.87f
                val cornerR = w * 0.095f
                moveTo(leftX, bottomY - cornerR)
                cubicTo(
                    leftX, topY + h * 0.04f,
                    w * 0.28f, topY,
                    w * 0.5f, topY
                )
                cubicTo(
                    w * 0.72f, topY,
                    rightX, topY + h * 0.04f,
                    rightX, bottomY - cornerR
                )
                quadraticTo(rightX, bottomY, rightX - cornerR, bottomY)
                lineTo(leftX + cornerR, bottomY)
                quadraticTo(leftX, bottomY, leftX, bottomY - cornerR)
                close()
            }
            onDrawBehind {
                drawCircle(
                    color = tint,
                    radius = headRadius,
                    center = headCenter
                )
                drawPath(
                    path = bodyPath,
                    color = tint
                )
            }
        }
    )
}

@Composable
private fun FloatingDockTabItem(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit
) {
    val contentColor by animateColorAsState(
        targetValue = if (selected) DialerGreen else Color(0xFF1F2226),
        animationSpec = tween(durationMillis = 120),
        label = "dock_tab_tint"
    )
    val iconScaleAnim = remember { Animatable(1f) }
    var wasSelected by remember { mutableStateOf(selected) }

    LaunchedEffect(selected) {
        if (selected && !wasSelected) {
            iconScaleAnim.snapTo(0.88f)
            iconScaleAnim.animateTo(
                targetValue = 1.16f,
                animationSpec = tween(durationMillis = 85)
            )
            iconScaleAnim.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.36f,
                    stiffness = 460f
                )
            )
        } else if (!selected) {
            iconScaleAnim.animateTo(1f, tween(durationMillis = 100))
        }
        wasSelected = selected
    }

    Column(
        modifier = Modifier
            .width(98.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(28.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier.graphicsLayer {
                scaleX = iconScaleAnim.value
                scaleY = iconScaleAnim.value
            }
        ) {
            icon(contentColor)
        }
        Spacer(modifier = Modifier.height(1.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            maxLines = 1
        )
    }
}

@Composable
fun IncomingCallOverlay(
    incomingCall: IncomingCallState?,
    settings: DialerSettingsState,
    displayMode: CallerIdDisplayMode,
    fingerprintAnswerEnabled: Boolean,
    fingerprintRecordEnabled: Boolean = false,
    onAnswer: () -> Unit,
    onAnswerWithSpeaker: () -> Unit = onAnswer,
    onAnswerWithRecord: () -> Unit = onAnswer,
    onDecline: () -> Unit,
    onSilenceRinger: () -> Unit = {},
    onSendQuickReply: (phoneNumber: String, message: String) -> Unit = { _, _ -> },
    onSetCallReminder: (callerName: String, phoneNumber: String, delayMinutes: Int) -> Unit = { _, _, _ -> },
    onBlockAndDecline: (phoneNumber: String) -> Unit = { _ -> onDecline() },
    onCancelAutoAnswer: () -> Unit = {}
) {
    val context = LocalContext.current
    var expandedToFullscreen by remember(incomingCall?.phoneNumber) { mutableStateOf(false) }
    var fingerprintRetriggerCount by remember(incomingCall?.phoneNumber) { mutableIntStateOf(0) }
    var fingerprintPromptActive by remember(incomingCall?.phoneNumber) { mutableStateOf(false) }
    var showQuickReplySheet by remember(incomingCall?.phoneNumber) { mutableStateOf(false) }
    var showReminderOptions by remember(incomingCall?.phoneNumber) { mutableStateOf(false) }
    var startOnSpeaker by remember(incomingCall?.phoneNumber) { mutableStateOf(false) }
    var customReplyText by remember(incomingCall?.phoneNumber) { mutableStateOf("") }

    val showPopup = incomingCall != null &&
        displayMode == CallerIdDisplayMode.POPUP &&
        !expandedToFullscreen
    val showFullscreen = incomingCall != null &&
        (displayMode == CallerIdDisplayMode.FULLSCREEN || expandedToFullscreen)

    val sensorAvailable = remember(showFullscreen, fingerprintAnswerEnabled) {
        showFullscreen && fingerprintAnswerEnabled && canUseFingerprint(context)
    }

    DisposableEffect(showFullscreen, incomingCall?.phoneNumber, fingerprintAnswerEnabled, fingerprintRetriggerCount) {
        var signal: CancellationSignal? = null
        if (showFullscreen && fingerprintAnswerEnabled && sensorAvailable && incomingCall != null) {
            fingerprintPromptActive = true
            signal = startFingerprintCallListener(
                context = context,
                title = "Answer Incoming Call",
                subtitle = if (fingerprintRecordEnabled) {
                    "Touch fingerprint sensor to answer & record ${incomingCall.callerName}"
                } else {
                    "Touch fingerprint sensor to answer ${incomingCall.callerName}"
                },
                onAuthenticated = {
                    fingerprintPromptActive = false
                    if (fingerprintRecordEnabled) {
                        onAnswerWithRecord()
                    } else {
                        onAnswer()
                    }
                },
                onCancelled = {
                    fingerprintPromptActive = false
                }
            )
            if (signal == null) {
                fingerprintPromptActive = false
            }
        } else {
            fingerprintPromptActive = false
        }
        onDispose {
            signal?.cancel()
            fingerprintPromptActive = false
        }
    }

    AnimatedVisibility(
        visible = showPopup,
        enter = slideInVertically(
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            initialOffsetY = { -it }
        ) + fadeIn(tween(180)),
        exit = slideOutVertically(
            animationSpec = tween(180),
            targetOffsetY = { -it }
        ) + fadeOut(tween(150))
    ) {
        incomingCall?.let { call ->
            val formattedPhone = remember(call.phoneNumber) {
                PhoneNumberUtils.formatNumber(call.phoneNumber, Locale.getDefault().country) ?: call.phoneNumber
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color(0xF5141B21),
                    shadowElevation = 12.dp,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .clickable { expandedToFullscreen = true }
                        .pointerInput(call.phoneNumber) {
                            var dragY = 0f
                            detectVerticalDragGestures(
                                onDragStart = { dragY = 0f },
                                onVerticalDrag = { _, dragAmount -> dragY += dragAmount },
                                onDragEnd = {
                                    if (dragY > 45f) {
                                        expandedToFullscreen = true
                                    }
                                }
                            )
                        }
                        .testTag("incoming_popup_card")
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Top metadata bar: SIM + Incoming call + Silence button
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 10.dp, top = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SimBadge(slot = call.simSlot, tint = Color.White.copy(alpha = 0.82f))
                                if (settings.volteHdVoiceEnabled) {
                                    HdBadge(tint = Color.White.copy(alpha = 0.78f))
                                }
                                Text(
                                    text = "Incoming call",
                                    color = Color.White.copy(alpha = 0.78f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (call.isSilenced) Color.White.copy(alpha = 0.18f)
                                        else Color.White.copy(alpha = 0.08f)
                                    )
                                    .clickable(onClick = onSilenceRinger)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .testTag("incoming_popup_silence")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.NotificationsOff,
                                    contentDescription = if (call.isSilenced) "Silenced" else "Silence",
                                    tint = Color.White.copy(alpha = 0.9f),
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (call.isSilenced) "Silenced" else "Silence",
                                    color = Color.White.copy(alpha = 0.9f),
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ContactAvatar(
                                name = call.callerName,
                                photoUri = call.photoUri,
                                size = 46.dp,
                                fontSizeSp = 18
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = call.callerName,
                                        color = Color.White,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (!call.tagLabel.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            color = if (call.isSpamOrFraud) {
                                                CallEndRed.copy(alpha = 0.90f)
                                            } else {
                                                Color.White.copy(alpha = 0.16f)
                                            },
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(
                                                text = call.tagLabel,
                                                color = Color.White,
                                                fontSize = 10.sp,
                                                fontWeight = if (call.isSpamOrFraud) FontWeight.SemiBold else FontWeight.Normal,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                val subLine = listOfNotNull(
                                    formattedPhone,
                                    call.locationAndCarrier?.takeIf { it.isNotBlank() }
                                ).joinToString(" · ")
                                Text(
                                    text = subLine,
                                    color = Color.White.copy(alpha = 0.72f),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 12.sp,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(CallEndRed)
                                    .clickable(onClick = onDecline)
                                    .testTag("incoming_popup_decline"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CallEnd,
                                    contentDescription = "Decline",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(CallAcceptGreen)
                                    .clickable(onClick = onAnswer)
                                    .testTag("incoming_popup_answer"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Call,
                                    contentDescription = "Answer",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(34.dp)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color.White.copy(alpha = 0.28f))
                            )
                        }
                    }
                }
            }
        }
    }

    AnimatedVisibility(
        visible = showFullscreen,
        enter = fadeIn(tween(180)) + scaleIn(
            initialScale = 0.96f,
            animationSpec = spring(stiffness = Spring.StiffnessMedium)
        ),
        exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.97f, animationSpec = tween(150))
    ) {
        incomingCall?.let { call ->
            val isKeyguardLocked = remember(call.phoneNumber) {
                runCatching {
                    (context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isKeyguardLocked == true
                }.getOrDefault(false)
            }
            val formattedPhone = remember(call.phoneNumber) {
                PhoneNumberUtils.formatNumber(call.phoneNumber, Locale.getDefault().country) ?: call.phoneNumber
            }

            val answerAction = {
                if (startOnSpeaker) onAnswerWithSpeaker() else onAnswer()
            }
            val infiniteTransition = rememberInfiniteTransition(label = "whatsapp_incoming_pulse")
            val outerRingProgress by infiniteTransition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 2100, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "outer_pulse"
            )
            val innerRingProgress by infiniteTransition.animateFloat(
                initialValue = 0.5f,
                targetValue = 1.5f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 2100, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "inner_pulse"
            )
            val acceptBounceOffset by infiniteTransition.animateFloat(
                initialValue = 0f,
                targetValue = -10f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 720, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "accept_bounce"
            )

            Box(modifier = Modifier.fillMaxSize()) {
                ContactPosterBackdrop(
                    settings = settings,
                    modifier = Modifier.fillMaxSize()
                )

                // WhatsApp-inspired dark emerald/charcoal atmospheric glass scrim
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0x880B141A),
                                    Color(0x42075E54),
                                    Color(0x9E0B141A)
                                )
                            )
                        )
                )

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                ) {
                    val isCompactHeight = maxHeight < 580.dp
                    val outerVerticalPad = if (isCompactHeight) 12.dp else 24.dp
                    val sectionGap = if (isCompactHeight) 16.dp else 24.dp

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp, vertical = outerVerticalPad),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Top header: encryption/SIM badge pill + "Incoming call" + bold Caller Name + phone/carrier
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (displayMode == CallerIdDisplayMode.POPUP && expandedToFullscreen) {
                                IconButton(
                                    onClick = { expandedToFullscreen = false },
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .testTag("incoming_fullscreen_collapse")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.KeyboardArrowUp,
                                        contentDescription = "Collapse to popup",
                                        tint = Color.White.copy(alpha = 0.88f)
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = if (isCompactHeight) 2.dp else 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color(0x52111B21),
                                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.18f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Lock,
                                            contentDescription = null,
                                            tint = Color(0xFF25D366),
                                            modifier = Modifier.size(12.dp)
                                        )
                                        val isLocalTransport = call.tagLabel?.contains("Local Call", ignoreCase = true) == true
                                        Text(
                                            text = if (isLocalTransport) {
                                                "End-to-end encrypted"
                                            } else {
                                                "End-to-end · SIM ${call.simSlot}"
                                            },
                                            color = Color.White.copy(alpha = 0.88f),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(if (isCompactHeight) 6.dp else 10.dp))
                                Text(
                                    text = "Incoming call",
                                    color = Color.White.copy(alpha = 0.88f),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Normal
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = call.callerName,
                                    color = Color.White,
                                    fontSize = if (isCompactHeight) 28.sp else 34.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subtitleParts = listOfNotNull(
                                    formattedPhone.takeIf { it.isNotBlank() && it != call.callerName },
                                    call.locationAndCarrier?.takeIf { it.isNotBlank() }
                                )
                                if (subtitleParts.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = subtitleParts.joinToString(" · "),
                                        color = Color.White.copy(alpha = 0.78f),
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                if (call.autoAnswerSecondsRemaining != null) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = DialerGreen.copy(alpha = 0.88f),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable(onClick = onCancelAutoAnswer)
                                            .testTag("incoming_auto_answer_cancel")
                                    ) {
                                        Text(
                                            text = "AI Auto-Answer in ${call.autoAnswerSecondsRemaining}s · Tap to cancel",
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                                if (!call.tagLabel.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (call.isSpamOrFraud) {
                                            CallEndRed.copy(alpha = 0.90f)
                                        } else {
                                            Color.White.copy(alpha = 0.16f)
                                        },
                                        border = BorderStroke(
                                            0.8.dp,
                                            if (call.isSpamOrFraud) Color.White.copy(alpha = 0.3f)
                                            else Color.White.copy(alpha = 0.22f)
                                        )
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            if (call.isSpamOrFraud) {
                                                Icon(
                                                    imageVector = Icons.Filled.Warning,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                            Text(
                                                text = call.tagLabel,
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = if (call.isSpamOrFraud) FontWeight.SemiBold else FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // WhatsApp-style pulsing rings around frosted monogram / contact avatar
                        val isPoster = settings.posterMode == "poster"
                        val circleSize = when {
                            isCompactHeight && isPoster -> 136.dp
                            isCompactHeight -> 108.dp
                            isPoster -> 196.dp
                            else -> 146.dp
                        }
                        Box(
                            modifier = Modifier.size(circleSize),
                            contentAlignment = Alignment.Center
                        ) {
                            val ring1Scale = 1f + outerRingProgress * 0.44f
                            val ring1Alpha = ((1f - outerRingProgress) * 0.40f).coerceIn(0f, 0.40f)
                            val normalizedInner = innerRingProgress % 1f
                            val ring2Scale = 1f + normalizedInner * 0.44f
                            val ring2Alpha = ((1f - normalizedInner) * 0.32f).coerceIn(0f, 0.32f)

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = ring1Scale
                                        scaleY = ring1Scale
                                        alpha = ring1Alpha
                                    }
                                    .border(1.5.dp, Color(0xFF25D366), CircleShape)
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = ring2Scale
                                        scaleY = ring2Scale
                                        alpha = ring2Alpha
                                    }
                                    .border(1.2.dp, Color.White, CircleShape)
                            )
                            ContactPosterHeroAvatar(
                                name = call.callerName,
                                photoUri = call.photoUri,
                                size = circleSize,
                                fontSizeSp = when {
                                    isCompactHeight && isPoster -> 54
                                    isCompactHeight -> 42
                                    isPoster -> 78
                                    else -> 56
                                }
                            )
                        }

                        // Bottom Action Cluster: Answer & Record chip + 4 WhatsApp feature buttons + bouncing Decline/Accept
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = if (isCompactHeight) 4.dp else 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(bottom = 10.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = Color(0x52111B21),
                                    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.24f)),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(20.dp))
                                        .clickable(onClick = onAnswerWithRecord)
                                        .testTag("incoming_answer_record_chip")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.FiberManualRecord,
                                            contentDescription = "Answer and record",
                                            tint = Color(0xFFFF5252),
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            text = "Answer & Record",
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }

                                if (fingerprintAnswerEnabled && sensorAvailable) {
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = if (fingerprintPromptActive) DialerGreen.copy(alpha = 0.28f)
                                        else Color(0x52111B21),
                                        border = BorderStroke(
                                            0.8.dp,
                                            if (fingerprintPromptActive) DialerGreen else Color.White.copy(alpha = 0.25f)
                                        ),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(20.dp))
                                            .clickable { fingerprintRetriggerCount++ }
                                            .testTag("incoming_fingerprint_answer")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Fingerprint,
                                                contentDescription = "Answer with fingerprint",
                                                tint = DialerGreen,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = if (fingerprintPromptActive) "Touch sensor" else "Fingerprint",
                                                color = Color.White,
                                                fontSize = 12.sp
                                            )
                                        }
                                    }
                                }
                            }

                            // 4-button WhatsApp feature strip: Silence, Speaker, Message, Reminder
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IncomingSecondaryActionCircle(
                                    icon = Icons.Filled.NotificationsOff,
                                    label = if (call.isSilenced) "Silenced" else "Silence",
                                    isActive = call.isSilenced,
                                    tag = "incoming_silence_button",
                                    modifier = Modifier.weight(1f),
                                    onClick = onSilenceRinger
                                )
                                IncomingSecondaryActionCircle(
                                    icon = Icons.AutoMirrored.Filled.VolumeUp,
                                    label = "Speaker",
                                    isActive = startOnSpeaker,
                                    tag = "incoming_speaker_button",
                                    modifier = Modifier.weight(1f),
                                    onClick = { startOnSpeaker = !startOnSpeaker }
                                )
                                IncomingSecondaryActionCircle(
                                    icon = Icons.Filled.ChatBubble,
                                    label = "Message",
                                    isActive = showQuickReplySheet,
                                    tag = "incoming_message_button",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        showReminderOptions = false
                                        showQuickReplySheet = !showQuickReplySheet
                                    }
                                )
                                IncomingSecondaryActionCircle(
                                    icon = Icons.Filled.Timer,
                                    label = "Reminder",
                                    isActive = showReminderOptions,
                                    tag = "incoming_reminder_button",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        showQuickReplySheet = false
                                        showReminderOptions = !showReminderOptions
                                    }
                                )
                            }

                            Spacer(modifier = Modifier.height(sectionGap))

                            if (isKeyguardLocked) {
                                SlideToAnswerBar(
                                    onAnswer = answerAction,
                                    onDecline = onDecline
                                )
                            } else {
                                val callBtnSize = if (isCompactHeight) 64.dp else 74.dp
                                var answerDragY by remember(call.phoneNumber) { mutableFloatStateOf(0f) }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 32.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier.width(88.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(callBtnSize)
                                                .clip(CircleShape)
                                                .background(Color(0xFFE02B20))
                                                .clickable(onClick = onDecline)
                                                .testTag("incoming_fullscreen_decline"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.CallEnd,
                                                contentDescription = "Decline",
                                                tint = Color.White,
                                                modifier = Modifier.size(if (isCompactHeight) 28.dp else 32.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = "Decline",
                                            color = Color.White.copy(alpha = 0.94f),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Normal
                                        )
                                    }

                                    Column(
                                        modifier = Modifier.width(96.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .graphicsLayer {
                                                    translationY = (acceptBounceOffset + answerDragY).coerceAtMost(0f)
                                                }
                                                .size(callBtnSize)
                                                .clip(CircleShape)
                                                .background(Color(0xFF25D366))
                                                .clickable(onClick = answerAction)
                                                .pointerInput(call.phoneNumber, startOnSpeaker) {
                                                    detectVerticalDragGestures(
                                                        onDragStart = { answerDragY = 0f },
                                                        onVerticalDrag = { change, dragAmount ->
                                                            change.consume()
                                                            answerDragY = (answerDragY + dragAmount).coerceIn(-160f, 20f)
                                                        },
                                                        onDragEnd = {
                                                            if (answerDragY <= -55f) {
                                                                answerAction()
                                                            }
                                                            answerDragY = 0f
                                                        },
                                                        onDragCancel = { answerDragY = 0f }
                                                    )
                                                }
                                                .testTag("incoming_fullscreen_answer"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Call,
                                                contentDescription = "Accept",
                                                tint = Color.White,
                                                modifier = Modifier.size(if (isCompactHeight) 26.dp else 30.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = if (startOnSpeaker) "Speaker" else "Accept",
                                            color = Color.White.copy(alpha = 0.94f),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Normal
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Quick SMS Reply frosted panel with custom text input + Block Caller option
                AnimatedVisibility(
                    visible = showQuickReplySheet,
                    enter = slideInVertically(tween(180)) { it / 2 } + fadeIn(tween(150)),
                    exit = slideOutVertically(tween(150)) { it / 2 } + fadeOut(tween(130)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 20.dp)
                ) {
                    IncomingQuickActionPanel(
                        title = "Decline with message",
                        options = listOf(
                            "Can't talk right now.",
                            "I'll call you back shortly.",
                            "In a meeting, please text me.",
                            "On my way!"
                        ),
                        customReplyText = customReplyText,
                        onCustomReplyChange = { customReplyText = it },
                        onSendCustomReply = { msg ->
                            val clean = msg.trim()
                            if (clean.isNotEmpty()) {
                                showQuickReplySheet = false
                                customReplyText = ""
                                onSendQuickReply(call.phoneNumber, clean)
                            }
                        },
                        showBlockAction = true,
                        onBlockCaller = {
                            showQuickReplySheet = false
                            onBlockAndDecline(call.phoneNumber)
                        },
                        onSelectOption = { msg ->
                            showQuickReplySheet = false
                            onSendQuickReply(call.phoneNumber, msg)
                        },
                        onClose = { showQuickReplySheet = false }
                    )
                }

                // Callback Reminder frosted panel
                AnimatedVisibility(
                    visible = showReminderOptions,
                    enter = slideInVertically(tween(180)) { it / 2 } + fadeIn(tween(150)),
                    exit = slideOutVertically(tween(150)) { it / 2 } + fadeOut(tween(130)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 20.dp)
                ) {
                    IncomingQuickActionPanel(
                        title = "Remind me to call back",
                        options = listOf(
                            "In 5 minutes",
                            "In 15 minutes",
                            "In 1 hour",
                            "In 3 hours"
                        ),
                        onSelectOption = { choice ->
                            showReminderOptions = false
                            val mins = when {
                                choice.contains("5") && !choice.contains("15") -> 5
                                choice.contains("15") -> 15
                                choice.contains("3") -> 180
                                else -> 60
                            }
                            onSetCallReminder(call.callerName, call.phoneNumber, mins)
                        },
                        onClose = { showReminderOptions = false }
                    )
                }
            }
        }
    }
}

@Composable
private fun IncomingSecondaryActionCircle(
    icon: ImageVector,
    label: String,
    isActive: Boolean = false,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
            .testTag(tag)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(if (isActive) Color.White else Color(0x52111B21))
                .border(0.8.dp, Color.White.copy(alpha = 0.42f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (isActive) DialerTextPrimary else Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.94f),
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun IncomingQuickActionPanel(
    title: String,
    options: List<String>,
    customReplyText: String? = null,
    onCustomReplyChange: ((String) -> Unit)? = null,
    onSendCustomReply: ((String) -> Unit)? = null,
    showBlockAction: Boolean = false,
    onBlockCaller: (() -> Unit)? = null,
    onSelectOption: (String) -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xEE111B21))
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(24.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close",
                    tint = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        options.forEach { option ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.12f))
                    .clickable { onSelectOption(option) }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text(
                    text = option,
                    color = Color.White,
                    fontSize = 14.sp
                )
            }
        }
        if (customReplyText != null && onCustomReplyChange != null && onSendCustomReply != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = customReplyText,
                    onValueChange = onCustomReplyChange,
                    placeholder = {
                        Text(
                            text = "Write a custom reply...",
                            color = Color.White.copy(alpha = 0.56f),
                            fontSize = 13.sp
                        )
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color(0xFF25D366),
                        unfocusedBorderColor = Color.White.copy(alpha = 0.28f),
                        cursorColor = Color(0xFF25D366)
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("incoming_custom_reply_input")
                )
                IconButton(
                    onClick = { onSendCustomReply(customReplyText) },
                    enabled = customReplyText.isNotBlank(),
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (customReplyText.isNotBlank()) Color(0xFF25D366)
                            else Color.White.copy(alpha = 0.14f)
                        )
                        .testTag("incoming_custom_reply_send")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send reply",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        if (showBlockAction && onBlockCaller != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0x38E02B20))
                    .clickable(onClick = onBlockCaller)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("incoming_block_caller_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Block,
                    contentDescription = null,
                    tint = Color(0xFFFF6B6B),
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Block caller & decline",
                    color = Color(0xFFFF8A80),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun SlideToAnswerBar(
    onAnswer: () -> Unit,
    onDecline: () -> Unit
) {
    val density = LocalDensity.current
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    var dragUpPx by remember { mutableFloatStateOf(0f) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .clip(RoundedCornerShape(34.dp))
                .background(Color.Black.copy(alpha = 0.34f))
                .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(34.dp))
                .padding(6.dp)
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { dragUpPx = 0f },
                        onVerticalDrag = { _, dragAmount ->
                            dragUpPx = (dragUpPx + dragAmount).coerceIn(-160f, 20f)
                        },
                        onDragEnd = {
                            if (dragUpPx <= -55f) onAnswer()
                            dragUpPx = 0f
                        },
                        onDragCancel = { dragUpPx = 0f }
                    )
                }
                .testTag("incoming_slide_answer_bar"),
            contentAlignment = Alignment.CenterStart
        ) {
            val thumbSizePx = with(density) { 56.dp.toPx() }
            val maxDragPx = (constraints.maxWidth - thumbSizePx).coerceAtLeast(1f)

            Text(
                text = "Slide or swipe up to answer",
                color = Color.White.copy(alpha = (1f - (dragOffsetPx / maxDragPx)).coerceIn(0.2f, 0.9f)),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.Center)
            )

            Box(
                modifier = Modifier
                    .graphicsLayer {
                        translationX = dragOffsetPx
                        translationY = dragUpPx.coerceIn(-48f, 0f)
                    }
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF25D366))
                    .pointerInput(maxDragPx) {
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                dragOffsetPx = (dragOffsetPx + dragAmount).coerceIn(0f, maxDragPx)
                            },
                            onDragEnd = {
                                if (dragOffsetPx >= maxDragPx * 0.78f) {
                                    onAnswer()
                                } else {
                                    dragOffsetPx = 0f
                                }
                            },
                            onDragCancel = { dragOffsetPx = 0f }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Call,
                    contentDescription = "Slide to accept",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFFE02B20))
                .clickable(onClick = onDecline)
                .padding(horizontal = 24.dp, vertical = 10.dp)
                .testTag("incoming_locked_decline"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Decline",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun WhatsAppIcon(
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 24.dp
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(0xFF25D366)),
        contentAlignment = Alignment.Center
    ) {
        Spacer(
            modifier = Modifier
                .size(size * 0.70f)
                .drawWithCache {
                    val w = this.size.width
                    val h = this.size.height
                    val strokePx = w * 0.095f
                    val arcStroke = Stroke(width = strokePx, cap = StrokeCap.Round)
                    val tailStroke = Stroke(width = strokePx * 0.78f, join = StrokeJoin.Round)
                    val arcTopLeft = Offset(w * 0.14f, h * 0.10f)
                    val arcSize = Size(w * 0.74f, h * 0.74f)

                    val tailPath = Path().apply {
                        moveTo(w * 0.21f, h * 0.68f)
                        lineTo(w * 0.13f, h * 0.87f)
                        lineTo(w * 0.34f, h * 0.80f)
                        close()
                    }
                    val innerTailMask = Path().apply {
                        moveTo(w * 0.245f, h * 0.695f)
                        lineTo(w * 0.185f, h * 0.815f)
                        lineTo(w * 0.315f, h * 0.770f)
                        close()
                    }
                    val phonePath = Path().apply {
                        moveTo(w * 0.37f, h * 0.30f)
                        cubicTo(w * 0.35f, h * 0.29f, w * 0.33f, h * 0.30f, w * 0.32f, h * 0.32f)
                        cubicTo(w * 0.30f, h * 0.35f, w * 0.29f, h * 0.39f, w * 0.31f, h * 0.43f)
                        cubicTo(w * 0.35f, h * 0.51f, w * 0.43f, h * 0.59f, w * 0.53f, h * 0.64f)
                        cubicTo(w * 0.57f, h * 0.66f, w * 0.61f, h * 0.65f, w * 0.64f, h * 0.63f)
                        cubicTo(w * 0.66f, h * 0.61f, w * 0.67f, h * 0.59f, w * 0.66f, h * 0.57f)
                        lineTo(w * 0.61f, h * 0.53f)
                        cubicTo(w * 0.59f, h * 0.52f, w * 0.57f, h * 0.52f, w * 0.56f, h * 0.54f)
                        lineTo(w * 0.54f, h * 0.56f)
                        cubicTo(w * 0.53f, h * 0.57f, w * 0.51f, h * 0.57f, w * 0.49f, h * 0.56f)
                        cubicTo(w * 0.45f, h * 0.53f, w * 0.42f, h * 0.50f, w * 0.39f, h * 0.46f)
                        cubicTo(w * 0.38f, h * 0.44f, w * 0.38f, h * 0.42f, w * 0.39f, h * 0.41f)
                        lineTo(w * 0.41f, h * 0.39f)
                        cubicTo(w * 0.42f, h * 0.38f, w * 0.42f, h * 0.36f, w * 0.41f, h * 0.34f)
                        close()
                    }
                    onDrawBehind {
                        drawArc(
                            color = Color.White,
                            startAngle = 148f,
                            sweepAngle = 326f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = arcStroke
                        )
                        drawPath(path = tailPath, color = Color.White, style = tailStroke)
                        drawPath(path = tailPath, color = Color.White)
                        drawPath(path = innerTailMask, color = Color(0xFF25D366))
                        drawPath(path = phonePath, color = Color.White)
                    }
                }
        )
    }
}
