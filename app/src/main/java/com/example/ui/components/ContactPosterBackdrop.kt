package com.example.ui.components

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.preferences.DialerSettingsState
import com.example.ui.theme.InCallPlumBottom
import com.example.ui.theme.InCallPlumMidLower
import com.example.ui.theme.InCallPlumMidUpper
import com.example.ui.theme.InCallPlumTop
import com.example.ui.theme.InCallWarmBokeh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

@Immutable
data class PosterLibraryPreset(
    val id: Int,
    val name: String,
    val skyColors: List<Color>,
    val sunGlow: Color,
    val mountainFar: Color,
    val mountainNear: Color,
    val groundColor: Color
)

@Immutable
data class PosterColorPreset(
    val id: Int,
    val name: String,
    val baseColor: Color,
    val deepShade: Color,
    val rimGlow: Color
)

@Immutable
data class PosterGradientPreset(
    val id: Int,
    val name: String,
    val colors: List<Color>,
    val glow: Color
)

val PosterLibraryPresets = listOf(
    PosterLibraryPreset(
        id = 0,
        name = "Golden Horizon",
        skyColors = listOf(Color(0xFF47729A), Color(0xFF8AA4B5), Color(0xFFF3C67C)),
        sunGlow = Color(0xD9FFD47A),
        mountainFar = Color(0xFF566B77),
        mountainNear = Color(0xFF3E4A36),
        groundColor = Color(0xFF283124)
    ),
    PosterLibraryPreset(
        id = 1,
        name = "Misty Forest",
        skyColors = listOf(Color(0xFF1F3B3A), Color(0xFF436F68), Color(0xFF9AC2B5)),
        sunGlow = Color(0xB3C7F0DF),
        mountainFar = Color(0xFF2A4D48),
        mountainNear = Color(0xFF1B3330),
        groundColor = Color(0xFF10201E)
    ),
    PosterLibraryPreset(
        id = 2,
        name = "Coastal Dusk",
        skyColors = listOf(Color(0xFF2C3E73), Color(0xFF6B5C94), Color(0xFFE08C79)),
        sunGlow = Color(0xCCFFA87A),
        mountainFar = Color(0xFF3F3D66),
        mountainNear = Color(0xFF232542),
        groundColor = Color(0xFF15182B)
    ),
    PosterLibraryPreset(
        id = 3,
        name = "Alpine Dawn",
        skyColors = listOf(Color(0xFF3A5F8F), Color(0xFF7DA8D6), Color(0xFFDCE9F7)),
        sunGlow = Color(0xD9FFF1C9),
        mountainFar = Color(0xFF4E6F94),
        mountainNear = Color(0xFF2B4159),
        groundColor = Color(0xFF1C2B3D)
    ),
    PosterLibraryPreset(
        id = 4,
        name = "Sahara Amber",
        skyColors = listOf(Color(0xFF513831), Color(0xFF9E6244), Color(0xFFF2BE7E)),
        sunGlow = Color(0xE6FFE094),
        mountainFar = Color(0xFF754734),
        mountainNear = Color(0xFF4A2B20),
        groundColor = Color(0xFF2E1A14)
    )
)

val PosterColorPresets = listOf(
    PosterColorPreset(0, "Periwinkle", Color(0xFF6B99F2), Color(0xFF2A4A8A), Color(0x66B4D0FF)),
    PosterColorPreset(1, "Emerald", Color(0xFF1E9D5C), Color(0xFF0E4D2D), Color(0x668BF2BC)),
    PosterColorPreset(2, "Terracotta", Color(0xFFD06A4C), Color(0xFF662E1E), Color(0x66FFB8A1)),
    PosterColorPreset(3, "Royal Plum", Color(0xFF6B55A3), Color(0xFF2D224D), Color(0x66C7B5FF)),
    PosterColorPreset(4, "Rosewood", Color(0xFFC95474), Color(0xFF5E2032), Color(0x66FFB2C7)),
    PosterColorPreset(5, "Slate", Color(0xFF334155), Color(0xFF161D29), Color(0x6694A3B8))
)

val PosterGradientPresets = listOf(
    PosterGradientPreset(0, "Warm Peach", listOf(Color(0xFFFDF0CF), Color(0xFFDDB78D), Color(0xFF4F5A4F)), Color(0x88FFE6A7)),
    PosterGradientPreset(1, "Aurora", listOf(Color(0xFF184E59), Color(0xFF298073), Color(0xFF83D4A3)), Color(0x6699F6E4)),
    PosterGradientPreset(2, "Berry Sunset", listOf(Color(0xFFF59E0B), Color(0xFFDB2777), Color(0xFF4C1D95)), Color(0x66FDE68A)),
    PosterGradientPreset(3, "Sky Mist", listOf(Color(0xFF93C5FD), Color(0xFF3B82F6), Color(0xFF1E3A8A)), Color(0x66DBEAFE)),
    PosterGradientPreset(4, "Obsidian Emerald", listOf(Color(0xFF142426), Color(0xFF1E4D45), Color(0xFF14AE52)), Color(0x665EEAD4))
)

private data class CachedPosterBitmap(
    val image: ImageBitmap,
    val kb: Int
)

private object ContactPosterBitmapCache {
    @Volatile
    private var cache: LruCache<String, CachedPosterBitmap>? = null

    private fun ensureCache(context: Context): LruCache<String, CachedPosterBitmap> {
        cache?.let { return it }
        return synchronized(this) {
            cache ?: run {
                val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                val maxHeapMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L)
                val maxKb = if (am?.isLowRamDevice == true || maxHeapMb <= 256L) 1536 else 3072
                object : LruCache<String, CachedPosterBitmap>(maxKb) {
                    override fun sizeOf(key: String, value: CachedPosterBitmap): Int = value.kb
                }.also { cache = it }
            }
        }
    }

    fun get(context: Context, key: String): ImageBitmap? = ensureCache(context).get(key)?.image

    fun put(context: Context, key: String, bitmap: Bitmap) {
        val image = bitmap.asImageBitmap()
        val kb = ((bitmap.width * bitmap.height * 2) / 1024).coerceAtLeast(1)
        ensureCache(context).put(key, CachedPosterBitmap(image, kb))
    }

    fun trimHalf() {
        val current = cache ?: return
        current.trimToSize((current.maxSize() / 2).coerceAtLeast(256))
    }

    fun trimAll() {
        cache?.evictAll()
    }
}

fun trimContactPosterCache() {
    ContactPosterBitmapCache.trimAll()
}

fun trimContactPosterCacheHalf() {
    ContactPosterBitmapCache.trimHalf()
}

@Composable
fun ContactPosterBackdrop(
    settings: DialerSettingsState,
    modifier: Modifier = Modifier,
    overrideMode: String = settings.posterMode,
    overrideSource: String = settings.posterSource,
    overrideLibraryIndex: Int = settings.posterLibraryIndex,
    overrideColorIndex: Int = settings.posterColorIndex,
    overrideGradientIndex: Int = settings.posterGradientIndex,
    overridePhotoUri: String = settings.posterPhotoUri,
    overrideBlurEnabled: Boolean = settings.posterBlurEnabled
) {
    val isAvatarMode = overrideMode == "avatar"

    Box(modifier = modifier) {
        if (isAvatarMode) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val base = Brush.verticalGradient(
                            colors = listOf(
                                InCallPlumTop,
                                InCallPlumMidUpper,
                                InCallPlumMidLower,
                                InCallPlumBottom
                            )
                        )
                        val warm = Brush.radialGradient(
                            colors = listOf(InCallWarmBokeh, Color.Transparent),
                            center = Offset(size.width * 0.45f, size.height * 0.46f),
                            radius = size.maxDimension * 0.56f
                        )
                        val cool = Brush.radialGradient(
                            colors = listOf(Color(0x3D2D5A5C), Color.Transparent),
                            center = Offset(size.width * 0.88f, size.height * 0.25f),
                            radius = size.maxDimension * 0.5f
                        )
                        onDrawBehind {
                            drawRect(brush = base)
                            drawRect(brush = warm)
                            drawRect(brush = cool)
                        }
                    }
            )
        } else {
            when (overrideSource) {
                "color" -> {
                    val preset = PosterColorPresets[overrideColorIndex.coerceIn(0, PosterColorPresets.lastIndex)]
                    Spacer(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val grad = Brush.verticalGradient(
                                    colors = listOf(preset.baseColor, preset.deepShade)
                                )
                                val glow = Brush.radialGradient(
                                    colors = listOf(preset.rimGlow, Color.Transparent),
                                    center = Offset(size.width * 0.5f, size.height * 0.36f),
                                    radius = size.maxDimension * (if (overrideBlurEnabled) 0.72f else 0.52f)
                                )
                                onDrawBehind {
                                    drawRect(brush = grad)
                                    drawRect(brush = glow)
                                    if (overrideBlurEnabled) {
                                        drawRect(color = Color.White.copy(alpha = 0.08f))
                                    }
                                }
                            }
                    )
                }

                "gradient" -> {
                    val preset = PosterGradientPresets[overrideGradientIndex.coerceIn(0, PosterGradientPresets.lastIndex)]
                    Spacer(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val grad = Brush.verticalGradient(colors = preset.colors)
                                val glow = Brush.radialGradient(
                                    colors = listOf(preset.glow, Color.Transparent),
                                    center = Offset(size.width * 0.35f, size.height * 0.42f),
                                    radius = size.maxDimension * (if (overrideBlurEnabled) 0.76f else 0.55f)
                                )
                                onDrawBehind {
                                    drawRect(brush = grad)
                                    drawRect(brush = glow)
                                    if (overrideBlurEnabled) {
                                        drawRect(color = Color.White.copy(alpha = 0.07f))
                                    }
                                }
                            }
                    )
                }

                "photo" if overridePhotoUri.isNotBlank() -> {
                    val context = LocalContext.current
                    val cacheKey = "$overridePhotoUri|${if (overrideBlurEnabled) 1 else 0}"
                    val cached = ContactPosterBitmapCache.get(context, cacheKey)
                    val photoBitmap by produceState<ImageBitmap?>(initialValue = cached, cacheKey) {
                        if (value == null) {
                            value = withContext(Dispatchers.IO) {
                                decodePosterBitmap(context, overridePhotoUri, blurred = overrideBlurEnabled)
                            }
                        }
                    }
                    if (photoBitmap != null) {
                        Image(
                            bitmap = photoBitmap!!,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        LibraryScenicBackdrop(
                            preset = PosterLibraryPresets[overrideLibraryIndex.coerceIn(0, PosterLibraryPresets.lastIndex)],
                            blurred = overrideBlurEnabled
                        )
                    }
                }

                else -> {
                    val preset = PosterLibraryPresets[overrideLibraryIndex.coerceIn(0, PosterLibraryPresets.lastIndex)]
                    LibraryScenicBackdrop(
                        preset = preset,
                        blurred = overrideBlurEnabled
                    )
                }
            }

            // Subtle readability scrim preserving sky & horizon vibrancy
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val scrim = Brush.verticalGradient(
                            colors = listOf(
                                Color(0x160D1419),
                                Color(0x040D1419),
                                Color(0x260B1014)
                            )
                        )
                        onDrawBehind { drawRect(brush = scrim) }
                    }
            )
        }
    }
}

@Composable
fun LibraryScenicBackdrop(
    preset: PosterLibraryPreset,
    blurred: Boolean,
    modifier: Modifier = Modifier.fillMaxSize()
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            if (blurred) {
                val baseAtmosphere = Brush.verticalGradient(
                    0.0f to preset.skyColors.first(),
                    0.26f to preset.skyColors[1],
                    0.47f to preset.skyColors.last(),
                    0.66f to preset.mountainFar,
                    0.82f to preset.mountainNear,
                    1.0f to preset.groundColor
                )
                val topHazeBloom = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.16f),
                        preset.skyColors[1].copy(alpha = 0.20f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.78f, h * 0.26f),
                    radius = size.maxDimension * 0.44f
                )
                val sunHorizonBloom = Brush.radialGradient(
                    colors = listOf(
                        preset.sunGlow,
                        preset.sunGlow.copy(alpha = 0.56f),
                        preset.skyColors.last().copy(alpha = 0.18f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.24f, h * 0.54f),
                    radius = size.maxDimension * 0.62f
                )
                val centerWarmGlow = Brush.radialGradient(
                    colors = listOf(
                        preset.sunGlow.copy(alpha = 0.52f),
                        preset.skyColors.last().copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.46f, h * 0.48f),
                    radius = size.maxDimension * 0.42f
                )
                val rightDuskShade = Brush.radialGradient(
                    colors = listOf(
                        preset.mountainFar.copy(alpha = 0.58f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.92f, h * 0.56f),
                    radius = size.maxDimension * 0.50f
                )
                val lowerShadowLeft = Brush.radialGradient(
                    colors = listOf(
                        preset.groundColor.copy(alpha = 0.88f),
                        preset.mountainNear.copy(alpha = 0.42f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.12f, h * 0.90f),
                    radius = size.maxDimension * 0.48f
                )
                val lowerShadowRight = Brush.radialGradient(
                    colors = listOf(
                        preset.groundColor.copy(alpha = 0.92f),
                        preset.mountainNear.copy(alpha = 0.48f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.88f, h * 0.84f),
                    radius = size.maxDimension * 0.52f
                )
                val lowerBokehGlow = Brush.radialGradient(
                    colors = listOf(
                        preset.mountainNear.copy(alpha = 0.44f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.50f, h * 0.78f),
                    radius = size.maxDimension * 0.34f
                )
                onDrawBehind {
                    drawRect(brush = baseAtmosphere)
                    drawRect(brush = topHazeBloom)
                    drawRect(brush = sunHorizonBloom)
                    drawRect(brush = centerWarmGlow)
                    drawRect(brush = rightDuskShade)
                    drawRect(brush = lowerShadowLeft)
                    drawRect(brush = lowerShadowRight)
                    drawRect(brush = lowerBokehGlow)
                }
            } else {
                val skyBrush = Brush.verticalGradient(
                    colors = preset.skyColors,
                    startY = 0f,
                    endY = h * 0.68f
                )
                val sunBrush = Brush.radialGradient(
                    colors = listOf(preset.sunGlow, preset.sunGlow.copy(alpha = 0.25f), Color.Transparent),
                    center = Offset(w * 0.30f, h * 0.50f),
                    radius = size.maxDimension * 0.42f
                )
                val groundBrush = Brush.verticalGradient(
                    colors = listOf(preset.mountainNear, preset.groundColor),
                    startY = h * 0.56f,
                    endY = h
                )
                val farRidge = Path().apply {
                    moveTo(0f, h * 0.62f)
                    cubicTo(w * 0.22f, h * 0.52f, w * 0.48f, h * 0.59f, w * 0.72f, h * 0.51f)
                    lineTo(w, h * 0.56f)
                    lineTo(w, h)
                    lineTo(0f, h)
                    close()
                }
                val nearRidge = Path().apply {
                    moveTo(0f, h * 0.70f)
                    cubicTo(w * 0.28f, h * 0.64f, w * 0.58f, h * 0.61f, w, h * 0.68f)
                    lineTo(w, h)
                    lineTo(0f, h)
                    close()
                }
                onDrawBehind {
                    drawRect(brush = skyBrush)
                    drawRect(brush = sunBrush)
                    drawPath(path = farRidge, color = preset.mountainFar)
                    drawPath(path = nearRidge, brush = groundBrush)
                }
            }
        }
    )
}

@Composable
fun ContactPosterHeroAvatar(
    name: String,
    photoUri: String?,
    size: Dp,
    fontSizeSp: Int,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    val syncCached = if (photoUri.isNullOrBlank()) null else ContactPhotoCache.getCached(photoUri)
    val decodedPhoto by produceState<ImageBitmap?>(initialValue = syncCached, photoUri) {
        if (value == null && !photoUri.isNullOrBlank()) {
            value = withContext(ContactPhotoCache.ioDispatcher) {
                ContactPhotoCache.decodeDownsampled(context, photoUri, maxSizePx = 220)
            }
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .drawWithCache {
                val baseFill = Brush.verticalGradient(
                    colors = listOf(
                        Color(0x28FFFFFF),
                        Color(0x30FFE3BA),
                        Color(0x64FFB766)
                    )
                )
                val innerTopHighlight = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.22f),
                        Color.Transparent
                    ),
                    center = Offset(this.size.width * 0.36f, this.size.height * 0.22f),
                    radius = this.size.maxDimension * 0.58f
                )
                onDrawBehind {
                    drawRect(brush = baseFill)
                    drawRect(brush = innerTopHighlight)
                }
            }
            .border(
                width = 1.25.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.80f),
                        Color.White.copy(alpha = 0.42f),
                        Color.White.copy(alpha = 0.68f)
                    )
                ),
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (decodedPhoto != null) {
            Image(
                bitmap = decodedPhoto!!,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
            )
        } else {
            Text(
                text = initial,
                color = Color.White,
                fontSize = fontSizeSp.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private fun decodePosterBitmap(
    context: Context,
    uriString: String,
    blurred: Boolean
): ImageBitmap? {
    val cacheKey = "$uriString|${if (blurred) 1 else 0}"
    ContactPosterBitmapCache.get(context, cacheKey)?.let { return it }

    return runCatching {
        val targetDim = if (blurred) 110 else 480
        val file = java.io.File(uriString)
        val isLocalFile = uriString.startsWith("/") && file.exists()
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        if (isLocalFile) {
            BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        } else {
            context.contentResolver.openInputStream(Uri.parse(uriString))?.use {
                BitmapFactory.decodeStream(it, null, boundsOpts)
            }
        }
        var sample = 1
        while (boundsOpts.outWidth / (sample * 2) >= targetDim &&
            boundsOpts.outHeight / (sample * 2) >= targetDim
        ) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
            @Suppress("DEPRECATION")
            inDither = false
        }
        val raw = if (isLocalFile) {
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } else {
            context.contentResolver.openInputStream(Uri.parse(uriString))?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        } ?: return null

        val maxSide = max(raw.width, raw.height)
        val scaled = if (maxSide > targetDim) {
            val scale = targetDim.toFloat() / maxSide.toFloat()
            val nw = (raw.width * scale).roundToInt().coerceAtLeast(1)
            val nh = (raw.height * scale).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(raw, nw, nh, true).also {
                if (it !== raw) raw.recycle()
            }
        } else {
            raw
        }

        val finalBmp = if (blurred) {
            fastBoxBlur(scaled, radius = 6).also {
                if (it !== scaled) scaled.recycle()
            }
        } else {
            scaled
        }

        finalBmp.prepareToDraw()
        ContactPosterBitmapCache.put(context, cacheKey, finalBmp)
        ContactPosterBitmapCache.get(context, cacheKey) ?: finalBmp.asImageBitmap()
    }.getOrNull()
}

private fun fastBoxBlur(source: Bitmap, radius: Int): Bitmap {
    val w = source.width
    val h = source.height
    if (w <= 2 || h <= 2 || radius < 1) return source

    val work = if (source.config == Bitmap.Config.ARGB_8888 && source.isMutable) {
        source
    } else {
        source.copy(Bitmap.Config.ARGB_8888, true) ?: return source
    }
    val pixels = IntArray(w * h)
    val temp = IntArray(w * h)
    work.getPixels(pixels, 0, w, 0, 0, w, h)
    val div = radius * 2 + 1

    repeat(2) {
        // Horizontal pass
        for (y in 0 until h) {
            val rowOffset = y * w
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (k in -radius..radius) {
                val c = pixels[rowOffset + k.coerceIn(0, w - 1)]
                rSum += (c ushr 16) and 0xFF
                gSum += (c ushr 8) and 0xFF
                bSum += c and 0xFF
            }
            for (x in 0 until w) {
                temp[rowOffset + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                val outX = (x - radius).coerceIn(0, w - 1)
                val inX = (x + radius + 1).coerceIn(0, w - 1)
                val cOut = pixels[rowOffset + outX]
                val cIn = pixels[rowOffset + inX]
                rSum += ((cIn ushr 16) and 0xFF) - ((cOut ushr 16) and 0xFF)
                gSum += ((cIn ushr 8) and 0xFF) - ((cOut ushr 8) and 0xFF)
                bSum += (cIn and 0xFF) - (cOut and 0xFF)
            }
        }
        // Vertical pass
        for (x in 0 until w) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (k in -radius..radius) {
                val c = temp[k.coerceIn(0, h - 1) * w + x]
                rSum += (c ushr 16) and 0xFF
                gSum += (c ushr 8) and 0xFF
                bSum += c and 0xFF
            }
            for (y in 0 until h) {
                pixels[y * w + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                val outY = (y - radius).coerceIn(0, h - 1)
                val inY = (y + radius + 1).coerceIn(0, h - 1)
                val cOut = temp[outY * w + x]
                val cIn = temp[inY * w + x]
                rSum += ((cIn ushr 16) and 0xFF) - ((cOut ushr 16) and 0xFF)
                gSum += ((cIn ushr 8) and 0xFF) - ((cOut ushr 8) and 0xFF)
                bSum += (cIn and 0xFF) - (cOut and 0xFF)
            }
        }
    }

    val out = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
    out.setPixels(pixels, 0, w, 0, 0, w, h)
    if (work !== source) work.recycle()
    return out
}

