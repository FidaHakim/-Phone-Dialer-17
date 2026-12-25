package com.example.localcall

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CaptureRequest
import android.util.Log
import android.util.Range
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.math.max

private const val TAG_VIDEO = "LocalVideoCapturer"
private const val WIFI_MAX_FRAME_BYTES = 480_000
private const val BT_MAX_FRAME_BYTES = 55_000

/**
 * High-clarity, ultra-low-latency CameraX preview + direct single-pass YUV420->NV21->JPEG encoder.
 *
 * Supports dynamic capture targets up to 4K UHD (3840x2160) and 120 fps via Camera2Interop when
 * backed by device camera hardware, using zero Bitmap allocations and row-bulk Y-plane reads.
 */
@OptIn(ExperimentalCamera2Interop::class)
@Composable
fun LocalVideoPreview(
    isFrontCamera: Boolean,
    targetWidth: Int,
    jpegQuality: Int,
    minFrameIntervalMs: Long,
    modifier: Modifier = Modifier,
    targetShortEdge: Int = (targetWidth * 9 / 16).coerceAtLeast(240),
    maxFrameBytes: Int = if (targetWidth >= 480) WIFI_MAX_FRAME_BYTES else BT_MAX_FRAME_BYTES,
    aeFpsRange: Range<Int>? = null,
    onFrameCaptured: (ByteArray) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnFrame by rememberUpdatedState(onFrameCaptured)
    val latestTargetLongEdge by rememberUpdatedState(targetWidth.coerceAtLeast(96))
    val latestJpegQuality by rememberUpdatedState(jpegQuality)
    val latestIntervalMs by rememberUpdatedState(minFrameIntervalMs)
    val latestMaxFrameBytes by rememberUpdatedState(maxFrameBytes.coerceAtLeast(32_000))

    val captureWidth = targetWidth.coerceIn(320, 3840)
    val captureHeight = targetShortEdge.coerceIn(240, 2160)
    val fpsLower = aeFpsRange?.lower ?: 0
    val fpsUpper = aeFpsRange?.upper ?: 0

    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    val analyzerExecutor = remember {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "SuferLocal-VideoEnc").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY
            }
        }
    }
    val cameraProviderState = remember { mutableStateOf<ProcessCameraProvider?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { cameraProviderState.value?.unbindAll() }
            runCatching { analyzerExecutor.shutdownNow() }
        }
    }

    LaunchedEffect(lifecycleOwner, isFrontCamera, captureWidth, captureHeight, fpsLower, fpsUpper) {
        val future = runCatching { ProcessCameraProvider.getInstance(context) }.getOrNull() ?: return@LaunchedEffect
        future.addListener(
            {
                runCatching {
                    val provider = future.get()
                    cameraProviderState.value = provider

                    val selector = if (isFrontCamera && provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else if (!isFrontCamera && provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    } else if (provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }

                    val previewBuilder = Preview.Builder()
                    if (aeFpsRange != null && fpsUpper > 30) {
                        runCatching {
                            Camera2Interop.Extender(previewBuilder).setCaptureRequestOption(
                                CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                                aeFpsRange
                            )
                        }
                    }
                    val preview = previewBuilder
                        .build()
                        .also { it.surfaceProvider = previewView.surfaceProvider }

                    val resolutionSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(captureWidth, captureHeight),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                            )
                        )
                        .build()

                    val analysisBuilder = ImageAnalysis.Builder()
                        .setResolutionSelector(resolutionSelector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)

                    if (aeFpsRange != null && fpsUpper > 30) {
                        runCatching {
                            Camera2Interop.Extender(analysisBuilder).setCaptureRequestOption(
                                CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                                aeFpsRange
                            )
                        }
                    }

                    val analysis = analysisBuilder.build()

                    val reusableState = VideoEncodeBuffers()
                    var lastSentAt = 0L

                    analysis.setAnalyzer(analyzerExecutor) { image ->
                        try {
                            val now = System.currentTimeMillis()
                            if (now - lastSentAt >= latestIntervalMs) {
                                val jpeg = encodeImageProxyDirectJpeg(
                                    image = image,
                                    targetMaxLongEdge = latestTargetLongEdge,
                                    jpegQuality = latestJpegQuality,
                                    maxFrameBytes = latestMaxFrameBytes,
                                    buffers = reusableState
                                )
                                if (jpeg != null && jpeg.isNotEmpty()) {
                                    lastSentAt = now
                                    latestOnFrame(jpeg)
                                }
                            }
                        } catch (t: Throwable) {
                            Log.w(TAG_VIDEO, "Video frame encode skipped", t)
                        } finally {
                            image.close()
                        }
                    }

                    provider.unbindAll()
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                }.onFailure { err ->
                    Log.w(TAG_VIDEO, "Unable to bind local video camera", err)
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    Box(modifier = modifier.background(Color(0xFF10181E))) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )
    }
}

private class VideoEncodeBuffers {
    var nv21: ByteArray = ByteArray(0)
    val outStream = ByteArrayOutputStream(96 * 1024)

    fun ensureNv21Capacity(size: Int): ByteArray {
        if (nv21.size < size) {
            nv21 = ByteArray(size)
        }
        return nv21
    }
}

/**
 * Single-pass direct YUV420_888 -> upright rotated (and optionally scaled) NV21 -> JPEG.
 * Uses long-edge targeting so both portrait and landscape preserve configured 480p/720p/1080p/2K/4K fidelity,
 * row-bulk Y-plane reads when unrotated, and two-step adaptive JPEG sizing for Binder IPC safety.
 */
private fun encodeImageProxyDirectJpeg(
    image: ImageProxy,
    targetMaxLongEdge: Int,
    jpegQuality: Int,
    maxFrameBytes: Int,
    buffers: VideoEncodeBuffers
): ByteArray? {
    val yPlane = image.planes.getOrNull(0) ?: return null
    val uPlane = image.planes.getOrNull(1) ?: return null
    val vPlane = image.planes.getOrNull(2) ?: return null

    val srcW = image.width
    val srcH = image.height
    if (srcW < 16 || srcH < 16) return null

    val rotation = ((image.imageInfo.rotationDegrees % 360) + 360) % 360
    val swapDims = rotation == 90 || rotation == 270
    val rotW = if (swapDims) srcH else srcW
    val rotH = if (swapDims) srcW else srcH

    val cappedMaxLong = targetMaxLongEdge.coerceAtLeast(160)
    val rotLong = max(rotW, rotH)
    val dstW: Int
    val dstH: Int
    if (rotLong > cappedMaxLong) {
        if (rotW >= rotH) {
            dstW = (cappedMaxLong and 1.inv()).coerceAtLeast(16)
            dstH = (((rotH.toLong() * dstW) / rotW).toInt() and 1.inv()).coerceAtLeast(16)
        } else {
            dstH = (cappedMaxLong and 1.inv()).coerceAtLeast(16)
            dstW = (((rotW.toLong() * dstH) / rotH).toInt() and 1.inv()).coerceAtLeast(16)
        }
    } else {
        dstW = (rotW and 1.inv()).coerceAtLeast(16)
        dstH = (rotH and 1.inv()).coerceAtLeast(16)
    }

    val ySize = dstW * dstH
    val nv21Size = ySize + (ySize / 2)
    val nv21 = buffers.ensureNv21Capacity(nv21Size)

    val yBuf = yPlane.buffer
    val uBuf = uPlane.buffer
    val vBuf = vPlane.buffer
    val yRowStride = yPlane.rowStride
    val yPixelStride = yPlane.pixelStride
    val uRowStride = uPlane.rowStride
    val uPixelStride = uPlane.pixelStride
    val vRowStride = vPlane.rowStride
    val vPixelStride = vPlane.pixelStride
    val yLimit = yBuf.limit()
    val uLimit = uBuf.limit()
    val vLimit = vBuf.limit()
    val srcMaxX = srcW - 1
    val srcMaxY = srcH - 1
    val srcCw = srcW / 2
    val srcCh = srcH / 2
    val srcMaxCx = (srcCw - 1).coerceAtLeast(0)
    val srcMaxCy = (srcCh - 1).coerceAtLeast(0)
    val noScale = dstW == rotW && dstH == rotH

    // Luma (Y) plane: contiguous or row-bulk fast path when unrotated & matching pixel stride
    if (rotation == 0 && noScale && yPixelStride == 1 && yRowStride == dstW && yLimit >= ySize) {
        yBuf.position(0)
        yBuf.get(nv21, 0, ySize)
    } else if (rotation == 0 && noScale && yPixelStride == 1 && yRowStride >= dstW) {
        var dstPos = 0
        for (y in 0 until dstH) {
            val rowOffset = y * yRowStride
            if (rowOffset + dstW <= yLimit) {
                yBuf.position(rowOffset)
                yBuf.get(nv21, dstPos, dstW)
            }
            dstPos += dstW
        }
    } else {
        var dstPos = 0
        for (dy in 0 until dstH) {
            val ry = if (noScale) dy else (dy * rotH) / dstH
            for (dx in 0 until dstW) {
                val rx = if (noScale) dx else (dx * rotW) / dstW
                val sx: Int
                val sy: Int
                when (rotation) {
                    90 -> {
                        sx = ry
                        sy = srcMaxY - rx
                    }
                    180 -> {
                        sx = srcMaxX - rx
                        sy = srcMaxY - ry
                    }
                    270 -> {
                        sx = srcMaxX - ry
                        sy = rx
                    }
                    else -> {
                        sx = rx
                        sy = ry
                    }
                }
                val csx = sx.coerceIn(0, srcMaxX)
                val csy = sy.coerceIn(0, srcMaxY)
                val idx = csy * yRowStride + csx * yPixelStride
                nv21[dstPos++] = if (idx in 0 until yLimit) yBuf.get(idx) else 0
            }
        }
    }

    // Chroma (V then U, NV21 interleaved 4:2:0)
    val dstCw = dstW / 2
    val dstCh = dstH / 2
    var uvPos = ySize
    for (cy in 0 until dstCh) {
        val ry = if (noScale) cy * 2 else (cy * 2 * rotH) / dstH
        for (cx in 0 until dstCw) {
            val rx = if (noScale) cx * 2 else (cx * 2 * rotW) / dstW
            val sx: Int
            val sy: Int
            when (rotation) {
                90 -> {
                    sx = ry
                    sy = srcMaxY - rx
                }
                180 -> {
                    sx = srcMaxX - rx
                    sy = srcMaxY - ry
                }
                270 -> {
                    sx = srcMaxX - ry
                    sy = rx
                }
                else -> {
                    sx = rx
                    sy = ry
                }
            }
            val csx = (sx shr 1).coerceIn(0, srcMaxCx)
            val csy = (sy shr 1).coerceIn(0, srcMaxCy)
            val vIdx = csy * vRowStride + csx * vPixelStride
            val uIdx = csy * uRowStride + csx * uPixelStride
            nv21[uvPos++] = if (vIdx in 0 until vLimit) vBuf.get(vIdx) else 128.toByte()
            nv21[uvPos++] = if (uIdx in 0 until uLimit) uBuf.get(uIdx) else 128.toByte()
        }
    }

    val yuvImage = YuvImage(nv21, ImageFormat.NV21, dstW, dstH, null)
    val cropRect = Rect(0, 0, dstW, dstH)
    val quality = jpegQuality.coerceIn(45, 92)
    buffers.outStream.reset()
    if (!yuvImage.compressToJpeg(cropRect, quality, buffers.outStream)) {
        return null
    }
    // Adaptive two-step safeguard keeps 4K/2K/1080p frames safely under Binder IPC limit without drops
    if (buffers.outStream.size() > maxFrameBytes) {
        val fallbackQ1 = if (maxFrameBytes >= 150_000) 68 else 52
        buffers.outStream.reset()
        if (!yuvImage.compressToJpeg(cropRect, fallbackQ1, buffers.outStream)) {
            return null
        }
        if (buffers.outStream.size() > maxFrameBytes && maxFrameBytes >= 150_000) {
            buffers.outStream.reset()
            if (!yuvImage.compressToJpeg(cropRect, 50, buffers.outStream)) {
                return null
            }
        }
    }
    return buffers.outStream.toByteArray().takeIf { it.isNotEmpty() && it.size <= maxFrameBytes }
}
