package com.example.ui.components

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.hardware.fingerprint.FingerprintManager
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.util.concurrent.atomic.AtomicBoolean
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.data.local.ContactEntity
import com.example.ui.theme.CallMissedRed
import com.example.ui.theme.DialerDivider
import com.example.ui.theme.DialerGreen
import com.example.ui.theme.DialerGreenContainer
import com.example.ui.theme.DialerGreenDark
import com.example.ui.theme.DialerSurfaceVariant
import com.example.ui.theme.DialerTextPrimary
import com.example.ui.theme.DialerTextSecondary
import com.example.ui.theme.DialerTextTertiary
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

object T9Matcher {
    private fun mapCharToT9(ch: Char): Char = when (ch) {
        in '0'..'9' -> ch
        'a', 'b', 'c', 'A', 'B', 'C' -> '2'
        'd', 'e', 'f', 'D', 'E', 'F' -> '3'
        'g', 'h', 'i', 'G', 'H', 'I' -> '4'
        'j', 'k', 'l', 'J', 'K', 'L' -> '5'
        'm', 'n', 'o', 'M', 'N', 'O' -> '6'
        'p', 'q', 'r', 's', 'P', 'Q', 'R', 'S' -> '7'
        't', 'u', 'v', 'T', 'U', 'V' -> '8'
        'w', 'x', 'y', 'z', 'W', 'X', 'Y', 'Z' -> '9'
        else -> '\u0000'
    }

    fun toT9Digits(text: String): String = buildString(text.length) {
        for (i in 0 until text.length) {
            val mapped = mapCharToT9(text[i])
            if (mapped != '\u0000') append(mapped)
        }
    }

    fun matches(contact: ContactEntity, queryDigits: String): Boolean {
        if (queryDigits.isBlank()) return false
        val cleanQuery = queryDigits.filter { it in '0'..'9' }
        if (cleanQuery.isEmpty()) return false
        val phoneDigits = contact.phoneNumber.filter { it in '0'..'9' }
        if (phoneDigits.contains(cleanQuery)) return true
        val t9Name = toT9Digits(contact.name)
        return t9Name.contains(cleanQuery)
    }
}

@Suppress("DEPRECATION")
fun canUseFingerprint(context: Context): Boolean {
    return try {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)) {
            return false
        }
        val fm = context.getSystemService(FingerprintManager::class.java) ?: return false
        fm.isHardwareDetected && fm.hasEnrolledFingerprints()
    } catch (_: SecurityException) {
        false
    } catch (_: Exception) {
        false
    }
}

/**
 * Listens directly to the hardware fingerprint sensor via [FingerprintManager] without showing
 * Android's system BiometricPrompt dialog UI on any Android version.
 *
 * Returns a [CancellationSignal] that cancels both active listening and any pending timeout retry.
 * Note: On some newer OS builds or under-display optical sensors where background FingerprintManager
 * access is restricted by the OEM/HAL, callbacks will quietly stop without showing any popup UI.
 */
@Suppress("DEPRECATION")
fun startFingerprintCallListener(
    context: Context,
    title: String = "",
    subtitle: String = "",
    onAuthenticated: () -> Unit,
    onCancelled: () -> Unit = {}
): CancellationSignal? {
    if (!canUseFingerprint(context)) {
        return null
    }
    return try {
        val fm = context.getSystemService(FingerprintManager::class.java) ?: return null
        val mainHandler = Handler(Looper.getMainLooper())
        val outerSignal = CancellationSignal()
        val handled = AtomicBoolean(false)
        var innerSignal: CancellationSignal? = null
        var retryRunnable: Runnable? = null
        var retriesRemaining = 2

        outerSignal.setOnCancelListener {
            retryRunnable?.let { mainHandler.removeCallbacks(it) }
            retryRunnable = null
            innerSignal?.let {
                if (!it.isCanceled) it.cancel()
            }
            innerSignal = null
        }

        fun listenOnce() {
            if (outerSignal.isCanceled || handled.get()) return
            val attemptSignal = CancellationSignal()
            innerSignal = attemptSignal
            try {
                fm.authenticate(
                    null,
                    attemptSignal,
                    0,
                    object : FingerprintManager.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: FingerprintManager.AuthenticationResult?) {
                            if (outerSignal.isCanceled || !handled.compareAndSet(false, true)) return
                            onAuthenticated()
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                            if (outerSignal.isCanceled || handled.get()) return
                            if (errorCode == FingerprintManager.FINGERPRINT_ERROR_TIMEOUT && retriesRemaining > 0) {
                                retriesRemaining--
                                val retry = Runnable { listenOnce() }
                                retryRunnable = retry
                                mainHandler.postDelayed(retry, 250L)
                                return
                            }
                            if (errorCode != FingerprintManager.FINGERPRINT_ERROR_CANCELED) {
                                onCancelled()
                            }
                        }
                    },
                    mainHandler
                )
            } catch (_: SecurityException) {
                if (!outerSignal.isCanceled) onCancelled()
            } catch (_: Exception) {
                if (!outerSignal.isCanceled) onCancelled()
            }
        }

        listenOnce()
        outerSignal
    } catch (_: SecurityException) {
        null
    } catch (_: Exception) {
        null
    }
}

private val avatarPalettes = listOf(
    Color(0xFFE06D53) to Color.White, // Terracotta
    Color(0xFF4A78B5) to Color.White, // Slate Blue
    Color(0xFF489673) to Color.White, // Sage Green
    Color(0xFFC98A32) to Color.White, // Warm Ochre
    Color(0xFF7C65A8) to Color.White, // Muted Plum
    Color(0xFF2D8C96) to Color.White, // Deep Teal
    Color(0xFFB85A78) to Color.White  // Dusty Rose
)

private val GoogleSearchPillShape = RoundedCornerShape(28.dp)
private val GoogleSearchTextStyle = TextStyle(
    color = DialerTextPrimary,
    fontSize = 15.sp
)

/**
 * Non-recompiling scroll probe supplied by scrollable lists so async avatar I/O pauses
 * immediately while the user is dragging or flinging at 60/90 fps.
 */
internal val LocalListScrollingCheck = compositionLocalOf<() -> Boolean> { { false } }

private data class CachedPhotoEntry(
    val image: ImageBitmap,
    val kb: Int
)

private class CircularDrawScratch {
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val srcInPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
    }
    val srcRect = Rect()
    val dstRect = Rect()
}

internal object ContactPhotoCache {
    @Volatile
    private var cache: LruCache<String, CachedPhotoEntry>? = null

    @Volatile
    private var cachedIsLowEnd: Boolean? = null

    private val missingUris = ConcurrentHashMap.newKeySet<String>()

    private val decodeTempBuffer = ThreadLocal.withInitial { ByteArray(16 * 1024) }
    private val drawScratch = ThreadLocal.withInitial { CircularDrawScratch() }

    // Single IO decode thread prevents slow eMMC flash from choking on concurrent random reads.
    val ioDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread(r, "contact-photo-loader").apply {
            priority = Thread.MIN_PRIORITY + 1
            isDaemon = true
        }
    }.asCoroutineDispatcher()

    internal fun classifyLowEndRam(
        isLowRamFlag: Boolean,
        totalRamMb: Long,
        maxHeapMb: Long
    ): Boolean {
        if (isLowRamFlag) return true
        // Use physical device RAM when available; standard 256MB VM heap must not penalize 4GB+ phones.
        return if (totalRamMb > 0L) {
            totalRamMb <= 2600L
        } else {
            maxHeapMb <= 192L
        }
    }

    fun isLowEndRamDevice(context: Context): Boolean {
        cachedIsLowEnd?.let { return it }
        return runCatching {
            val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val maxHeapMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L)
            val totalRamMb = if (am != null) {
                val info = ActivityManager.MemoryInfo()
                am.getMemoryInfo(info)
                info.totalMem / (1024L * 1024L)
            } else {
                0L
            }
            classifyLowEndRam(
                isLowRamFlag = am?.isLowRamDevice == true,
                totalRamMb = totalRamMb,
                maxHeapMb = maxHeapMb
            )
        }.getOrDefault(false).also { cachedIsLowEnd = it }
    }

    private fun ensureCache(context: Context): LruCache<String, CachedPhotoEntry> {
        cache?.let { return it }
        return synchronized(this) {
            cache ?: run {
                val maxHeapMb = (Runtime.getRuntime().maxMemory() / (1024L * 1024L))
                val maxKb = when {
                    isLowEndRamDevice(context) -> 2560
                    maxHeapMb >= 512L -> 6144
                    else -> 4096
                }
                object : LruCache<String, CachedPhotoEntry>(maxKb) {
                    override fun sizeOf(key: String, value: CachedPhotoEntry): Int = value.kb
                }.also { cache = it }
            }
        }
    }

    fun trimHalf() {
        val c = cache ?: return
        c.trimToSize((c.maxSize() / 2).coerceAtLeast(512))
    }

    fun trimAll() {
        cache?.evictAll()
        missingUris.clear()
    }

    fun getCached(uri: String?): ImageBitmap? {
        if (uri.isNullOrBlank()) return null
        return cache?.get(uri)?.image
    }

    fun isKnownMissing(uri: String?): Boolean {
        if (uri.isNullOrBlank()) return true
        return missingUris.contains(uri)
    }

    suspend fun prefetchPhotos(
        context: Context,
        uris: List<String>,
        maxSizePx: Int = 88,
        shouldPause: () -> Boolean = { false }
    ) {
        if (uris.isEmpty()) return
        val appContext = context.applicationContext ?: context
        val effectiveSizePx = if (isLowEndRamDevice(appContext)) minOf(maxSizePx, 64) else maxSizePx
        withContext(ioDispatcher) {
            for (i in uris.indices) {
                coroutineContext.ensureActive()
                if (shouldPause()) break
                val uri = uris[i]
                if (uri.isNotBlank() && getCached(uri) == null && !missingUris.contains(uri)) {
                    decodeDownsampled(appContext, uri, effectiveSizePx)
                }
            }
        }
    }

    private fun createCircularThumbnail(src: Bitmap, targetSizePx: Int): Bitmap {
        val outSize = minOf(src.width, src.height, targetSizePx).coerceAtLeast(1)
        val output = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val scratch = drawScratch.get() ?: CircularDrawScratch()
        val radius = outSize / 2f
        canvas.drawCircle(radius, radius, radius, scratch.fillPaint)
        val srcSize = minOf(src.width, src.height)
        val left = (src.width - srcSize) / 2
        val top = (src.height - srcSize) / 2
        scratch.srcRect.set(left, top, left + srcSize, top + srcSize)
        scratch.dstRect.set(0, 0, outSize, outSize)
        canvas.drawBitmap(src, scratch.srcRect, scratch.dstRect, scratch.srcInPaint)
        return output
    }

    fun decodeDownsampled(context: Context, uriString: String, maxSizePx: Int = 88): ImageBitmap? {
        if (missingUris.contains(uriString)) return null
        val lru = ensureCache(context)
        lru.get(uriString)?.let { return it.image }
        val effectiveMaxPx = if (isLowEndRamDevice(context)) minOf(maxSizePx, 64) else maxSizePx
        val decoded = runCatching {
            val uri = Uri.parse(uriString)
            val tempStorage = decodeTempBuffer.get()
            val boundsOpts = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
                inTempStorage = tempStorage
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            var sampleSize = 1
            val w = boundsOpts.outWidth
            val h = boundsOpts.outHeight
            if (w <= 0 || h <= 0) return@runCatching null
            if (w > effectiveMaxPx || h > effectiveMaxPx) {
                while ((w / (sampleSize * 2)) >= effectiveMaxPx && (h / (sampleSize * 2)) >= effectiveMaxPx) {
                    sampleSize *= 2
                }
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
                inTempStorage = tempStorage
                @Suppress("DEPRECATION")
                inDither = false
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)?.let { raw ->
                    val finalBmp = createCircularThumbnail(raw, effectiveMaxPx)
                    if (finalBmp !== raw) raw.recycle()
                    finalBmp.prepareToDraw()
                    val kb = ((finalBmp.width * finalBmp.height * 4) / 1024).coerceAtLeast(1)
                    val img = finalBmp.asImageBitmap()
                    lru.put(uriString, CachedPhotoEntry(img, kb))
                    img
                }
            }
        }.getOrNull()
        if (decoded == null && missingUris.size < 512) {
            missingUris.add(uriString)
        }
        return decoded
    }
}

@Composable
private fun AsyncContactPhoto(
    photoUri: String,
    name: String,
    fallbackColor: Color,
    fallbackInitial: String,
    fontSizeSp: Int
) {
    val context = LocalContext.current
    val isScrollingCheck = LocalListScrollingCheck.current
    val bitmap by produceState<ImageBitmap?>(initialValue = ContactPhotoCache.getCached(photoUri), photoUri) {
        if (value == null && !ContactPhotoCache.isKnownMissing(photoUri)) {
            if (isScrollingCheck()) {
                snapshotFlow { isScrollingCheck() }.first { !it }
            }
            // Brief settle pause avoids decoding transient rows between quick consecutive swipes
            val waitMs = if (ContactPhotoCache.isLowEndRamDevice(context)) 40L else 16L
            delay(waitMs)
            if (isScrollingCheck()) {
                snapshotFlow { isScrollingCheck() }.first { !it }
            }
            value = withContext(ContactPhotoCache.ioDispatcher) {
                ContactPhotoCache.decodeDownsampled(context, photoUri)
            }
        }
    }
    val currentBitmap = bitmap
    if (currentBitmap != null) {
        Image(
            bitmap = currentBitmap,
            contentDescription = name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    } else {
        Text(
            text = fallbackInitial,
            color = fallbackColor,
            fontWeight = FontWeight.Normal,
            fontSize = fontSizeSp.sp
        )
    }
}

@Composable
fun ContactAvatar(
    name: String,
    photoUri: String?,
    size: Dp = 42.dp,
    fontSizeSp: Int = 18,
    showPersonGlyphIfSymbol: Boolean = false,
    colorIndex: Int = abs(name.hashCode()),
    precomputedInitial: String? = null
) {
    val syncCached = if (photoUri.isNullOrBlank()) null else ContactPhotoCache.getCached(photoUri)
    if (syncCached != null) {
        Image(
            bitmap = syncCached,
            contentDescription = name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size)
        )
        return
    }
    val palette = avatarPalettes[(colorIndex and Int.MAX_VALUE) % avatarPalettes.size]
    val usePersonGlyph: Boolean
    val initial: String
    if (precomputedInitial != null) {
        usePersonGlyph = showPersonGlyphIfSymbol
        initial = precomputedInitial
    } else {
        val trimmed = name.trim()
        val firstChar = trimmed.firstOrNull()
        usePersonGlyph = showPersonGlyphIfSymbol && (firstChar == null || !firstChar.isLetter())
        initial = if (usePersonGlyph) "" else (firstChar?.uppercaseChar()?.toString() ?: "?")
    }

    Box(
        modifier = Modifier
            .size(size)
            .background(palette.first, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        when {
            !photoUri.isNullOrBlank() && !ContactPhotoCache.isKnownMissing(photoUri) -> {
                AsyncContactPhoto(
                    photoUri = photoUri,
                    name = name,
                    fallbackColor = palette.second,
                    fallbackInitial = initial,
                    fontSizeSp = fontSizeSp
                )
            }
            usePersonGlyph -> {
                Icon(
                    imageVector = Icons.Filled.Person,
                    contentDescription = name,
                    tint = Color.White,
                    modifier = Modifier.size(size * 0.56f)
                )
            }
            else -> {
                Text(
                    text = initial,
                    color = palette.second,
                    fontWeight = FontWeight.Normal,
                    fontSize = fontSizeSp.sp
                )
            }
        }
    }
}

@Composable
fun GoogleSearchPillBar(
    query: String,
    placeholder: String,
    isVoiceActive: Boolean,
    onQueryChange: (String) -> Unit,
    onVoiceSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    testTag: String,
    onBackClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = GoogleSearchPillShape,
        color = Color(0xFFF0F4F9),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .height(48.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBackClick != null) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Close search",
                        tint = DialerTextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(12.dp))
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = DialerTextSecondary,
                    modifier = Modifier.size(21.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
            }
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = if (isVoiceActive) "Listening..." else placeholder,
                        color = DialerTextSecondary,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = GoogleSearchTextStyle,
                    cursorBrush = SolidColor(DialerGreen),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(testTag)
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Clear search",
                        tint = DialerTextSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            } else {
                IconButton(
                    onClick = onVoiceSearchClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("google_voice_search_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Mic,
                        contentDescription = "Voice search",
                        tint = if (isVoiceActive) DialerGreen else DialerTextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            IconButton(
                onClick = onSettingsClick,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("pill_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = "Settings",
                    tint = DialerTextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun SwipeableDialerRow(
    onSwipeRightCall: () -> Unit,
    onSwipeLeftMessage: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = Color.White,
    content: @Composable () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val offsetX = remember { Animatable(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }

    val currentOnSwipeRight by rememberUpdatedState(onSwipeRightCall)
    val currentOnSwipeLeft by rememberUpdatedState(onSwipeLeftMessage)

    val showSwipeBackdrop by remember {
        derivedStateOf {
            val activeOffset = if (isDragging) dragOffsetPx else offsetX.value
            abs(activeOffset) > 4f
        }
    }
    val isRightSwipe by remember {
        derivedStateOf {
            val activeOffset = if (isDragging) dragOffsetPx else offsetX.value
            activeOffset > 0f
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { delta ->
                    if (!isDragging) {
                        isDragging = true
                        dragOffsetPx = offsetX.value.coerceIn(-220f, 220f)
                    }
                    dragOffsetPx = (dragOffsetPx + delta).coerceIn(-220f, 220f)
                },
                onDragStarted = {
                    isDragging = true
                    dragOffsetPx = offsetX.value.coerceIn(-220f, 220f)
                },
                onDragStopped = {
                    val finalOffset = if (isDragging) dragOffsetPx else offsetX.value
                    when {
                        finalOffset > 140f -> {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            currentOnSwipeRight()
                        }
                        finalOffset < -140f -> {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            currentOnSwipeLeft()
                        }
                    }
                    scope.launch {
                        offsetX.snapTo(finalOffset)
                        isDragging = false
                        offsetX.animateTo(0f)
                    }
                }
            )
    ) {
        if (showSwipeBackdrop) {
            Row(
                modifier = Modifier
                    .matchParentSize()
                    .background(if (isRightSwipe) DialerGreen else Color(0xFF1A73E8))
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (isRightSwipe) Arrangement.Start else Arrangement.End
            ) {
                if (isRightSwipe) {
                    Icon(
                        imageVector = Icons.Filled.Call,
                        contentDescription = "Swipe to call",
                        tint = Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Call", color = Color.White, fontWeight = FontWeight.SemiBold)
                } else {
                    Text("Message", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Message,
                        contentDescription = "Swipe to message",
                        tint = Color.White
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationX = if (isDragging) dragOffsetPx else offsetX.value
                }
                .background(containerColor)
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactDetailBottomSheet(
    contact: ContactEntity,
    recentCallSummary: String?,
    onDismiss: () -> Unit,
    onCall: () -> Unit,
    onMessage: () -> Unit,
    onVideoCall: () -> Unit,
    onWhatsApp: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleWhitelist: () -> Unit,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onBlock: () -> Unit,
    onDelete: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ContactAvatar(
                name = contact.name,
                photoUri = contact.photoUri,
                size = 72.dp,
                fontSizeSp = 26
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = contact.name,
                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 24.sp),
                color = DialerTextPrimary
            )
            Text(
                text = "${contact.label} · ${contact.phoneNumber}",
                style = MaterialTheme.typography.bodyMedium,
                color = DialerTextSecondary
            )
            if (!recentCallSummary.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = recentCallSummary,
                    fontSize = 12.sp,
                    color = DialerGreenDark,
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Google Contacts / Dialer circular action buttons row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                ContactQuickCircleAction(
                    icon = Icons.Filled.Call,
                    label = "Call",
                    tint = DialerGreenDark,
                    bg = DialerGreenContainer,
                    onClick = onCall
                )
                ContactQuickCircleAction(
                    icon = Icons.AutoMirrored.Filled.Message,
                    label = "Text",
                    tint = Color(0xFF0B57D0),
                    bg = Color(0xFFD3E3FD),
                    onClick = onMessage
                )
                ContactQuickCircleAction(
                    icon = Icons.Outlined.Videocam,
                    label = "Video",
                    tint = Color(0xFF0B57D0),
                    bg = Color(0xFFD3E3FD),
                    onClick = onVideoCall
                )
                ContactQuickCircleAction(
                    icon = if (contact.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                    label = if (contact.isFavorite) "Starred" else "Favorite",
                    tint = Color(0xFF754E00),
                    bg = Color(0xFFFEEFC3),
                    onClick = onToggleFavorite
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = DialerSurfaceVariant,
                border = BorderStroke(1.dp, DialerDivider),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onWhatsApp)
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WhatsAppIcon(size = 22.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text("WhatsApp Voice Call", modifier = Modifier.weight(1f), color = DialerTextPrimary)
                    }
                    HorizontalDivider(color = DialerDivider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Whitelist (Family/Friends)", modifier = Modifier.weight(1f), color = DialerTextPrimary)
                        Switch(
                            checked = contact.isWhitelisted,
                            onCheckedChange = { onToggleWhitelist() },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = DialerGreen)
                        )
                    }
                    HorizontalDivider(color = DialerDivider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onEdit)
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = null, tint = DialerTextSecondary, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(12.dp))
                        Text("Edit in Contacts", color = DialerTextPrimary)
                    }
                    HorizontalDivider(color = DialerDivider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onShare)
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, tint = DialerTextSecondary, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(12.dp))
                        Text("Share Contact", color = DialerTextPrimary)
                    }
                    HorizontalDivider(color = DialerDivider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onBlock)
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Block, contentDescription = null, tint = CallMissedRed, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(12.dp))
                        Text("Block Number", color = CallMissedRed)
                    }
                    HorizontalDivider(color = DialerDivider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onDelete)
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = DialerTextSecondary, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(12.dp))
                        Text("Delete from Dialer Cache", color = DialerTextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun ContactQuickCircleAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    bg: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(bg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(label, fontSize = 12.sp, color = DialerTextPrimary)
    }
}
