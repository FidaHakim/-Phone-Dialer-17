package com.example.localcall

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Range
import android.util.Size
import androidx.compose.runtime.Immutable
import kotlin.math.max
import kotlin.math.min

enum class VideoResolutionPreset(
    val key: String,
    val label: String,
    val shortLabel: String,
    val longEdgePx: Int,
    val shortEdgePx: Int,
    val jpegQuality: Int,
    val maxFrameBytesWifi: Int
) {
    AUTO("AUTO", "Auto (Smart HD)", "Auto", 1280, 720, 86, 260_000),
    SD_480P("480P", "480p (SD)", "480p", 640, 480, 82, 160_000),
    HD_720P("720P", "720p (HD)", "720p", 1280, 720, 86, 260_000),
    FHD_1080P("1080P", "1080p (Full HD)", "1080p", 1920, 1080, 86, 360_000),
    QHD_1440P("1440P", "2K (1440p QHD)", "2K", 2560, 1440, 84, 420_000),
    UHD_4K("4K", "4K (2160p Ultra HD)", "4K", 3840, 2160, 82, 480_000);

    companion object {
        fun fromKey(key: String?): VideoResolutionPreset {
            return entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: AUTO
        }
    }
}

enum class VideoFpsPreset(
    val fps: Int,
    val label: String,
    val shortLabel: String
) {
    AUTO(0, "Auto (30 fps)", "Auto"),
    FPS_30(30, "30 fps", "30 fps"),
    FPS_60(60, "60 fps", "60 fps"),
    FPS_90(90, "90 fps", "90 fps"),
    FPS_120(120, "120 fps", "120 fps");

    companion object {
        fun fromFps(fps: Int): VideoFpsPreset {
            return entries.firstOrNull { it.fps == fps } ?: AUTO
        }
    }
}

@Immutable
data class CameraLensCapability(
    val maxLongEdge: Int,
    val maxShortEdge: Int,
    val maxFps: Int,
    val supportedSizes: List<Size> = emptyList(),
    val supportedFpsRanges: List<Range<Int>> = emptyList()
) {
    fun supportsPreset(preset: VideoResolutionPreset): Boolean {
        if (preset == VideoResolutionPreset.AUTO) return true
        return maxLongEdge >= preset.longEdgePx && maxShortEdge >= preset.shortEdgePx
    }

    fun supportsFps(fpsPreset: VideoFpsPreset): Boolean {
        if (fpsPreset == VideoFpsPreset.AUTO) return true
        return maxFps >= fpsPreset.fps
    }
}

@Immutable
data class DeviceVideoCapability(
    val maxLongEdge: Int,
    val maxShortEdge: Int,
    val maxFps: Int,
    val front: CameraLensCapability,
    val back: CameraLensCapability
) {
    val supports4K: Boolean
        get() = maxLongEdge >= 3840 && maxShortEdge >= 2160

    val supports120Fps: Boolean
        get() = maxFps >= 120

    fun supportsPreset(preset: VideoResolutionPreset): Boolean {
        if (preset == VideoResolutionPreset.AUTO) return true
        return front.supportsPreset(preset) || back.supportsPreset(preset)
    }

    fun supportsFps(fpsPreset: VideoFpsPreset): Boolean {
        if (fpsPreset == VideoFpsPreset.AUTO) return true
        return front.supportsFps(fpsPreset) || back.supportsFps(fpsPreset)
    }

    fun highestSupportedPreset(): VideoResolutionPreset {
        return VideoResolutionPreset.entries
            .filter { it != VideoResolutionPreset.AUTO }
            .lastOrNull { supportsPreset(it) }
            ?: VideoResolutionPreset.HD_720P
    }

    fun maxSummaryLabel(): String {
        val resLabel = when {
            maxLongEdge >= 3840 && maxShortEdge >= 2160 -> "4K UHD (3840×2160)"
            maxLongEdge >= 2560 && maxShortEdge >= 1440 -> "2K QHD (2560×1440)"
            maxLongEdge >= 1920 && maxShortEdge >= 1080 -> "1080p Full HD"
            maxLongEdge >= 1280 && maxShortEdge >= 720 -> "720p HD"
            else -> "${maxLongEdge}×${maxShortEdge}"
        }
        return "$resLabel · Up to $maxFps fps"
    }

    companion object {
        val DEFAULT_FALLBACK = DeviceVideoCapability(
            maxLongEdge = 1280,
            maxShortEdge = 720,
            maxFps = 30,
            front = CameraLensCapability(1280, 720, 30),
            back = CameraLensCapability(1280, 720, 30)
        )
    }
}

data class EffectiveVideoCaptureConfig(
    val longEdgePx: Int,
    val shortEdgePx: Int,
    val targetFps: Int,
    val minFrameIntervalMs: Long,
    val jpegQuality: Int,
    val maxFrameBytes: Int,
    val aeFpsRange: Range<Int>?
)

object VideoCapabilityProbe {

    @Volatile
    private var cachedCapability: DeviceVideoCapability? = null

    fun probe(context: Context): DeviceVideoCapability {
        cachedCapability?.let { return it }
        val result = runCatching {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return@runCatching DeviceVideoCapability.DEFAULT_FALLBACK
            var bestFront: CameraLensCapability? = null
            var bestBack: CameraLensCapability? = null

            for (cameraId in manager.cameraIdList) {
                val chars = manager.getCameraCharacteristics(cameraId)
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                val lens = extractLensCapability(chars)
                when (facing) {
                    CameraCharacteristics.LENS_FACING_FRONT -> {
                        if (bestFront == null || lens.maxLongEdge * lens.maxShortEdge > bestFront.maxLongEdge * bestFront.maxShortEdge) {
                            bestFront = lens
                        }
                    }
                    CameraCharacteristics.LENS_FACING_BACK -> {
                        if (bestBack == null || lens.maxLongEdge * lens.maxShortEdge > bestBack.maxLongEdge * bestBack.maxShortEdge) {
                            bestBack = lens
                        }
                    }
                }
            }

            val resolvedFront = bestFront ?: bestBack ?: CameraLensCapability(1280, 720, 30)
            val resolvedBack = bestBack ?: bestFront ?: CameraLensCapability(1280, 720, 30)
            val overallMaxLong = max(resolvedFront.maxLongEdge, resolvedBack.maxLongEdge)
            val overallMaxShort = max(resolvedFront.maxShortEdge, resolvedBack.maxShortEdge)
            val overallMaxFps = max(resolvedFront.maxFps, resolvedBack.maxFps)

            DeviceVideoCapability(
                maxLongEdge = overallMaxLong,
                maxShortEdge = overallMaxShort,
                maxFps = overallMaxFps,
                front = resolvedFront,
                back = resolvedBack
            )
        }.getOrElse { DeviceVideoCapability.DEFAULT_FALLBACK }

        cachedCapability = result
        return result
    }

    private fun extractLensCapability(chars: CameraCharacteristics): CameraLensCapability {
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val yuvSizes = map?.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty()
        val previewSizes = map?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
        val hsSizes = map?.highSpeedVideoSizes?.toList().orEmpty()
        val allSizes = (yuvSizes + previewSizes + hsSizes).distinctBy { "${it.width}x${it.height}" }

        // Cap video call resolution consideration at 4K UHD (3840x2160) so high-megapixel still sizes
        // from YUV_420_888 sensor full-frame arrays aren't overstated above video capability.
        val videoEligibleSizes = allSizes.filter { size ->
            val longEdge = max(size.width, size.height)
            val shortEdge = min(size.width, size.height)
            longEdge <= 4096 && shortEdge <= 2160
        }.ifEmpty { allSizes }

        val bestSize = videoEligibleSizes.maxByOrNull { max(it.width, it.height).toLong() * min(it.width, it.height).toLong() }
        val maxLong = bestSize?.let { max(it.width, it.height) } ?: 1280
        val maxShort = bestSize?.let { min(it.width, it.height) } ?: 720

        val aeRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.toList().orEmpty()
        val hsRanges = hsSizes.flatMap { sz ->
            runCatching { map?.getHighSpeedVideoFpsRangesFor(sz)?.toList().orEmpty() }.getOrDefault(emptyList())
        }
        val combinedRanges = (aeRanges + hsRanges).distinctBy { "${it.lower}-${it.upper}" }
        val rawMaxFps = combinedRanges.maxOfOrNull { it.upper } ?: 30
        val cappedMaxFps = rawMaxFps.coerceIn(15, 120)

        return CameraLensCapability(
            maxLongEdge = maxLong,
            maxShortEdge = maxShort,
            maxFps = cappedMaxFps,
            supportedSizes = videoEligibleSizes,
            supportedFpsRanges = combinedRanges
        )
    }

    fun resolveCaptureConfig(
        resolutionKey: String,
        requestedFps: Int,
        isFrontCamera: Boolean,
        isBluetooth: Boolean,
        capability: DeviceVideoCapability
    ): EffectiveVideoCaptureConfig {
        if (isBluetooth) {
            return EffectiveVideoCaptureConfig(
                longEdgePx = 320,
                shortEdgePx = 240,
                targetFps = 9,
                minFrameIntervalMs = 110L,
                jpegQuality = 68,
                maxFrameBytes = 55_000,
                aeFpsRange = null
            )
        }

        val lens = if (isFrontCamera) capability.front else capability.back
        val requestedPreset = VideoResolutionPreset.fromKey(resolutionKey)
        val desiredLong: Int
        val desiredShort: Int
        val desiredQuality: Int
        val desiredMaxBytes: Int

        if (requestedPreset == VideoResolutionPreset.AUTO) {
            val smartPreset = if (lens.supportsPreset(VideoResolutionPreset.HD_720P)) {
                VideoResolutionPreset.HD_720P
            } else {
                VideoResolutionPreset.SD_480P
            }
            desiredLong = smartPreset.longEdgePx
            desiredShort = smartPreset.shortEdgePx
            desiredQuality = smartPreset.jpegQuality
            desiredMaxBytes = smartPreset.maxFrameBytesWifi
        } else {
            val effectivePreset = clampPresetToLens(requestedPreset, lens)
            desiredLong = effectivePreset.longEdgePx
            desiredShort = effectivePreset.shortEdgePx
            desiredQuality = effectivePreset.jpegQuality
            desiredMaxBytes = effectivePreset.maxFrameBytesWifi
        }

        val desiredFps = if (requestedFps <= 0) 30 else requestedFps.coerceIn(15, 120)
        val effectiveFps = desiredFps.coerceAtMost(lens.maxFps.coerceAtLeast(30))
        val intervalMs = (1000L / effectiveFps.coerceAtLeast(15)).coerceIn(8L, 67L)

        // Pick closest standard Camera2 AE FPS range if aiming above 30 fps
        val bestAeRange = if (effectiveFps > 30 && lens.supportedFpsRanges.isNotEmpty()) {
            lens.supportedFpsRanges
                .filter { it.upper <= effectiveFps }
                .maxWithOrNull(compareBy<Range<Int>> { it.upper }.thenBy { it.lower })
        } else {
            null
        }

        return EffectiveVideoCaptureConfig(
            longEdgePx = desiredLong,
            shortEdgePx = desiredShort,
            targetFps = effectiveFps,
            minFrameIntervalMs = intervalMs,
            jpegQuality = desiredQuality,
            maxFrameBytes = desiredMaxBytes,
            aeFpsRange = bestAeRange
        )
    }

    private fun clampPresetToLens(
        requested: VideoResolutionPreset,
        lens: CameraLensCapability
    ): VideoResolutionPreset {
        val ordered = listOf(
            VideoResolutionPreset.UHD_4K,
            VideoResolutionPreset.QHD_1440P,
            VideoResolutionPreset.FHD_1080P,
            VideoResolutionPreset.HD_720P,
            VideoResolutionPreset.SD_480P
        )
        val startIndex = ordered.indexOf(requested).coerceAtLeast(0)
        for (i in startIndex until ordered.size) {
            val candidate = ordered[i]
            if (lens.supportsPreset(candidate)) {
                return candidate
            }
        }
        return VideoResolutionPreset.SD_480P
    }
}
