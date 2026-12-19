package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.preferences.DialerSettingsState
import com.example.ui.components.ContactPosterBackdrop
import com.example.ui.components.ContactPosterHeroAvatar
import com.example.ui.components.HdBadge
import com.example.ui.components.PosterColorPresets
import com.example.ui.components.PosterGradientPresets
import com.example.ui.components.PosterLibraryPresets
import com.example.ui.components.SimBadge
import com.example.ui.theme.CallAcceptGreen
import com.example.ui.theme.CallEndRed
import com.example.ui.theme.DialerTextPrimary
import com.example.ui.theme.InCallGlassBorder
import com.example.ui.theme.InCallGlassSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun DialerCustomizeScreen(
    settings: DialerSettingsState,
    onBack: () -> Unit,
    onSavePoster: (
        mode: String,
        source: String,
        libraryIndex: Int,
        colorIndex: Int,
        gradientIndex: Int,
        photoUri: String,
        blurEnabled: Boolean
    ) -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var draftMode by remember(settings.posterMode) { mutableStateOf(settings.posterMode) }
    var draftSource by remember(settings.posterSource) { mutableStateOf(settings.posterSource) }
    var draftLibraryIdx by remember(settings.posterLibraryIndex) { mutableIntStateOf(settings.posterLibraryIndex) }
    var draftColorIdx by remember(settings.posterColorIndex) { mutableIntStateOf(settings.posterColorIndex) }
    var draftGradientIdx by remember(settings.posterGradientIndex) { mutableIntStateOf(settings.posterGradientIndex) }
    var draftPhotoUri by remember(settings.posterPhotoUri) { mutableStateOf(settings.posterPhotoUri) }
    var draftBlur by remember(settings.posterBlurEnabled) { mutableStateOf(settings.posterBlurEnabled) }
    var previewIncoming by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val savedPath = withContext(Dispatchers.IO) {
                    runCatching {
                        val dest = File(context.filesDir, "dialer_poster_photo_${System.currentTimeMillis()}.jpg")
                        context.filesDir.listFiles { _, name ->
                            name.startsWith("dialer_poster_photo_")
                        }?.forEach { it.delete() }
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            dest.outputStream().use { output -> input.copyTo(output) }
                        }
                        if (dest.exists() && dest.length() > 0L) dest.absolutePath else uri.toString()
                    }.getOrDefault(uri.toString())
                }
                draftPhotoUri = savedPath
                draftSource = "photo"
                draftMode = "poster"
            }
        }
    }

    val saveAndExit: () -> Unit = {
        onSavePoster(
            draftMode,
            draftSource,
            draftLibraryIdx,
            draftColorIdx,
            draftGradientIdx,
            draftPhotoUri,
            draftBlur
        )
        onBack()
    }

    val activeSourceLabel = remember(draftMode, draftSource, draftLibraryIdx, draftColorIdx, draftGradientIdx) {
        if (draftMode == "avatar") {
            "Default Call Backdrop"
        } else {
            when (draftSource) {
                "color" -> PosterColorPresets[draftColorIdx.coerceIn(0, PosterColorPresets.lastIndex)].name
                "gradient" -> PosterGradientPresets[draftGradientIdx.coerceIn(0, PosterGradientPresets.lastIndex)].name
                "photo" -> "Custom Photo"
                else -> PosterLibraryPresets[draftLibraryIdx.coerceIn(0, PosterLibraryPresets.lastIndex)].name
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Full-bleed live wallpaper/poster studio canvas
        ContactPosterBackdrop(
            settings = settings,
            modifier = Modifier.fillMaxSize(),
            overrideMode = draftMode,
            overrideSource = draftSource,
            overrideLibraryIndex = draftLibraryIdx,
            overrideColorIndex = draftColorIdx,
            overrideGradientIndex = draftGradientIdx,
            overridePhotoUri = draftPhotoUri,
            overrideBlurEnabled = draftBlur
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            val isCompactHeight = maxHeight < 640.dp

            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top Studio Navigation & Save Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.28f))
                            .border(0.8.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                            .clickable(onClick = onBack)
                            .testTag("customize_back_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Contact Poster",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = activeSourceLabel,
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = Color.White,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(24.dp))
                            .clickable(onClick = saveAndExit)
                            .testTag("poster_done_button")
                    ) {
                        Text(
                            text = "Done",
                            color = DialerTextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                }

                // Mode Switcher Row: [Avatar | Poster] + Preview Toggle [In Call | Incoming]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(22.dp))
                            .background(Color.Black.copy(alpha = 0.28f))
                            .border(0.8.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(22.dp))
                            .padding(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StudioSegmentPill(
                            label = "Avatar",
                            selected = draftMode == "avatar",
                            tag = "poster_mode_avatar",
                            onClick = { draftMode = "avatar" }
                        )
                        StudioSegmentPill(
                            label = "Poster",
                            selected = draftMode == "poster",
                            tag = "poster_mode_poster",
                            onClick = { draftMode = "poster" }
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(22.dp))
                            .background(Color.Black.copy(alpha = 0.28f))
                            .border(0.8.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(22.dp))
                            .padding(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StudioSegmentPill(
                            label = "In Call",
                            selected = !previewIncoming,
                            tag = "poster_preview_incall",
                            onClick = { previewIncoming = false }
                        )
                        StudioSegmentPill(
                            label = "Incoming",
                            selected = previewIncoming,
                            tag = "poster_preview_incoming",
                            onClick = { previewIncoming = true }
                        )
                    }
                }

                // Live Full-Screen Call Experience Preview
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .padding(horizontal = 24.dp, vertical = if (isCompactHeight) 8.dp else 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Spacer(modifier = Modifier.height(if (isCompactHeight) 4.dp else 10.dp))
                        if (previewIncoming) {
                            Text(
                                text = "Incoming call",
                                color = Color.White.copy(alpha = 0.92f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Normal
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SimBadge(slot = 1, tint = Color.White.copy(alpha = 0.9f))
                                HdBadge(tint = Color.White.copy(alpha = 0.9f))
                                Text(
                                    text = "00:23",
                                    color = Color.White.copy(alpha = 0.9f),
                                    style = TextStyle(fontSize = 13.sp, fontFeatureSettings = "tnum")
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Hannah Lin",
                            color = Color.White,
                            fontSize = if (isCompactHeight) 28.sp else 34.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!previewIncoming) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "+1 555-0148",
                                color = Color.White.copy(alpha = 0.82f),
                                style = TextStyle(fontSize = 15.sp, fontFeatureSettings = "tnum")
                            )
                        }
                    }

                    // Single Hero Frosted Monogram / Photo Circle
                    Box(contentAlignment = Alignment.Center) {
                        val avatarSize = when {
                            isCompactHeight && draftMode == "poster" -> 114.dp
                            isCompactHeight -> 86.dp
                            draftMode == "poster" -> 154.dp
                            else -> 106.dp
                        }
                        ContactPosterHeroAvatar(
                            name = "Hannah Lin",
                            photoUri = if (draftMode == "poster" && draftSource == "photo" && draftPhotoUri.isNotBlank()) {
                                draftPhotoUri
                            } else {
                                null
                            },
                            size = avatarSize,
                            fontSizeSp = if (draftMode == "poster") 58 else 38
                        )
                    }

                    // Bottom realistic call controls preview
                    if (previewIncoming) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PreviewStudioControl(
                                    icon = Icons.Filled.ChatBubble,
                                    label = "Message",
                                    circleSize = 36.dp
                                )
                                PreviewStudioControl(
                                    icon = Icons.Filled.Timer,
                                    label = "Reminder",
                                    circleSize = 36.dp
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PreviewStudioControl(
                                    icon = Icons.Filled.CallEnd,
                                    label = "Decline",
                                    circleSize = 50.dp,
                                    fillColor = CallEndRed
                                )
                                PreviewStudioControl(
                                    icon = Icons.Filled.Call,
                                    label = "Accept",
                                    circleSize = 50.dp,
                                    fillColor = CallAcceptGreen
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PreviewStudioControl(Icons.Filled.MicOff, "Mute")
                            PreviewStudioControl(Icons.Filled.Pause, "Hold")
                            PreviewStudioControl(Icons.AutoMirrored.Filled.VolumeUp, "Speaker")
                            PreviewStudioControl(Icons.Filled.Dialpad, "Keypad")
                            PreviewStudioControl(
                                icon = Icons.Filled.CallEnd,
                                label = "End",
                                fillColor = CallEndRed
                            )
                        }
                    }
                }

                // Bottom Frosted Studio Customization Deck
                Surface(
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = Color(0xD910151A),
                    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.15f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp, bottom = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Contextual swatch strip for selected poster source
                        if (draftMode == "poster") {
                            if (draftSource == "photo") {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = InCallGlassSurface,
                                    border = BorderStroke(1.dp, InCallGlassBorder),
                                    modifier = Modifier
                                        .clickable {
                                            photoPickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        }
                                        .padding(bottom = 12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.AddPhotoAlternate,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = if (draftPhotoUri.isBlank()) "Choose Photo from Gallery" else "Replace Photo",
                                            color = Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            } else {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    contentPadding = PaddingValues(horizontal = 20.dp),
                                    modifier = Modifier.padding(bottom = 12.dp)
                                ) {
                                    when (draftSource) {
                                        "color" -> {
                                            itemsIndexed(PosterColorPresets) { index, preset ->
                                                val isSelected = draftColorIdx == index
                                                SwatchCircleItem(
                                                    selected = isSelected,
                                                    tag = "poster_color_preset_$index",
                                                    onClick = { draftColorIdx = index },
                                                    content = {
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxSize()
                                                                .background(preset.baseColor)
                                                        )
                                                    }
                                                )
                                            }
                                        }

                                        "gradient" -> {
                                            itemsIndexed(PosterGradientPresets) { index, preset ->
                                                val isSelected = draftGradientIdx == index
                                                SwatchCircleItem(
                                                    selected = isSelected,
                                                    tag = "poster_gradient_preset_$index",
                                                    onClick = { draftGradientIdx = index },
                                                    content = {
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxSize()
                                                                .background(Brush.verticalGradient(preset.colors))
                                                        )
                                                    }
                                                )
                                            }
                                        }

                                        else -> {
                                            itemsIndexed(PosterLibraryPresets) { index, preset ->
                                                val isSelected = draftLibraryIdx == index
                                                val swatchColors = remember(preset.id) {
                                                    preset.skyColors + preset.mountainNear
                                                }
                                                SwatchCircleItem(
                                                    selected = isSelected,
                                                    tag = "poster_library_preset_$index",
                                                    onClick = { draftLibraryIdx = index },
                                                    content = {
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxSize()
                                                                .background(Brush.verticalGradient(swatchColors))
                                                        )
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Primary 5-tool customization bar: Library | Color | Gradient | Photo | Blur
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StudioToolItem(
                                label = "Library",
                                selected = draftMode == "poster" && draftSource == "library",
                                tag = "poster_source_library",
                                onClick = {
                                    draftMode = "poster"
                                    draftSource = "library"
                                }
                            ) {
                                val activePreset = PosterLibraryPresets[draftLibraryIdx.coerceIn(0, PosterLibraryPresets.lastIndex)]
                                val thumbColors = remember(activePreset.id) {
                                    activePreset.skyColors + activePreset.mountainNear
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Brush.verticalGradient(thumbColors))
                                )
                            }

                            StudioToolItem(
                                label = "Color",
                                selected = draftMode == "poster" && draftSource == "color",
                                tag = "poster_source_color",
                                onClick = {
                                    draftMode = "poster"
                                    draftSource = "color"
                                }
                            ) {
                                val color = PosterColorPresets[draftColorIdx.coerceIn(0, PosterColorPresets.lastIndex)].baseColor
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(color)
                                )
                            }

                            StudioToolItem(
                                label = "Gradient",
                                selected = draftMode == "poster" && draftSource == "gradient",
                                tag = "poster_source_gradient",
                                onClick = {
                                    draftMode = "poster"
                                    draftSource = "gradient"
                                }
                            ) {
                                val colors = PosterGradientPresets[draftGradientIdx.coerceIn(0, PosterGradientPresets.lastIndex)].colors
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Brush.verticalGradient(colors))
                                )
                            }

                            StudioToolItem(
                                label = "Photo",
                                selected = draftMode == "poster" && draftSource == "photo",
                                tag = "poster_source_photo",
                                onClick = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.White.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AddPhotoAlternate,
                                        contentDescription = "Pick photo",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(28.dp)
                                    .background(Color.White.copy(alpha = 0.18f))
                            )

                            StudioToolItem(
                                label = if (draftBlur) "Blur On" else "Blur",
                                selected = draftBlur,
                                tag = "poster_blur_toggle",
                                onClick = { draftBlur = !draftBlur }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            if (draftBlur) Color.White else Color.White.copy(alpha = 0.14f)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.WaterDrop,
                                        contentDescription = "Toggle backdrop blur",
                                        tint = if (draftBlur) DialerTextPrimary else Color.White,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioSegmentPill(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) Color.White.copy(alpha = 0.28f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun PreviewStudioControl(
    icon: ImageVector,
    label: String,
    circleSize: androidx.compose.ui.unit.Dp = 44.dp,
    fillColor: Color = Color.Black.copy(alpha = 0.28f)
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(circleSize)
                .clip(CircleShape)
                .background(fillColor)
                .border(0.8.dp, Color.White.copy(alpha = 0.24f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(if (circleSize >= 50.dp) 22.dp else 19.dp)
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.84f),
            fontSize = 11.sp
        )
    }
}

@Composable
private fun SwatchCircleItem(
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) Color.White else Color.White.copy(alpha = 0.42f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            content()
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "Selected",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun StudioToolItem(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    circleContent: @Composable () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag(tag)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) Color.White else Color.White.copy(alpha = 0.48f),
                    shape = CircleShape
                )
        ) {
            circleContent()
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = label,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.80f),
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}
