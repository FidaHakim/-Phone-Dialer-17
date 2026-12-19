package com.example.localcall

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.util.Log
import android.util.Size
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

private const val TAG_VIDEO = "LocalVideoCapturer"

/**
 * Lightweight UI-process CameraX preview + frame encoder for Local Video mode.
 * Keeps camera buffers strictly inside the UI process (never loading camera HAL into `:localcall`).
 */
@Composable
fun LocalVideoPreview(
    isFrontCamera: Boolean,
    targetWidth: Int,
    jpegQuality: Int,
    minFrameIntervalMs: Long,
    modifier: Modifier = Modifier,
    onFrameCaptured: (ByteArray) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnFrame by rememberUpdatedState(onFrameCaptured)
    val latestTargetWidth by rememberUpdatedState(targetWidth)
    val latestJpegQuality by rememberUpdatedState(jpegQuality)
    val latestIntervalMs by rememberUpdatedState(minFrameIntervalMs)

    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    val analyzerExecutor = remember {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "SuferLocal-VideoEnc").apply { isDaemon = true }
        }
    }
    val cameraProviderState = remember { mutableStateOf<ProcessCameraProvider?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { cameraProviderState.value?.unbindAll() }
            runCatching { analyzerExecutor.shutdownNow() }
        }
    }

    LaunchedEffect(lifecycleOwner, isFrontCamera) {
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

                    val preview = Preview.Builder()
                        .build()
                        .also { it.surfaceProvider = previewView.surfaceProvider }

                    val resolutionSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(480, 360),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                            )
                        )
                        .build()

                    val analysis = ImageAnalysis.Builder()
                        .setResolutionSelector(resolutionSelector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    val outStream = ByteArrayOutputStream(16 * 1024)
                    var lastSentAt = 0L

                    analysis.setAnalyzer(analyzerExecutor) { image ->
                        try {
                            val now = System.currentTimeMillis()
                            if (now - lastSentAt >= latestIntervalMs) {
                                val jpeg = imageProxyToScaledJpeg(
                                    image = image,
                                    targetMaxWidth = latestTargetWidth,
                                    jpegQuality = latestJpegQuality,
                                    reuseOut = outStream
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

private fun imageProxyToScaledJpeg(
    image: ImageProxy,
    targetMaxWidth: Int,
    jpegQuality: Int,
    reuseOut: ByteArrayOutputStream
): ByteArray? {
    val yPlane = image.planes.getOrNull(0) ?: return null
    val uPlane = image.planes.getOrNull(1) ?: return null
    val vPlane = image.planes.getOrNull(2) ?: return null

    val width = image.width
    val height = image.height
    if (width <= 0 || height <= 0) return null

    val nv21 = yuv420ToNv21(yPlane, uPlane, vPlane, width, height)
    reuseOut.reset()
    val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
    if (!yuvImage.compressToJpeg(Rect(0, 0, width, height), 76, reuseOut)) {
        return null
    }
    val rawJpeg = reuseOut.toByteArray()
    val rotation = image.imageInfo.rotationDegrees

    val decodeOpts = BitmapFactory.Options().apply {
        var sample = 1
        val effectiveW = if (rotation % 180 != 0) height else width
        while (effectiveW / (sample * 2) >= targetMaxWidth.coerceAtLeast(96)) {
            sample *= 2
        }
        inSampleSize = sample
    }

    var working = BitmapFactory.decodeByteArray(rawJpeg, 0, rawJpeg.size, decodeOpts) ?: return null
    return try {
        if (rotation != 0) {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            val rotated = Bitmap.createBitmap(working, 0, 0, working.width, working.height, matrix, true)
            if (rotated !== working) {
                working.recycle()
                working = rotated
            }
        }
        if (targetMaxWidth > 0 && working.width > targetMaxWidth) {
            val aspect = working.height.toFloat() / working.width.coerceAtLeast(1).toFloat()
            val outH = (targetMaxWidth * aspect).toInt().coerceAtLeast(24)
            val scaled = Bitmap.createScaledBitmap(working, targetMaxWidth, outH, true)
            if (scaled !== working) {
                working.recycle()
                working = scaled
            }
        }
        reuseOut.reset()
        working.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(30, 80), reuseOut)
        reuseOut.toByteArray().takeIf { it.size <= 90_000 }
    } finally {
        if (!working.isRecycled) {
            working.recycle()
        }
    }
}

private fun yuv420ToNv21(
    yPlane: ImageProxy.PlaneProxy,
    uPlane: ImageProxy.PlaneProxy,
    vPlane: ImageProxy.PlaneProxy,
    width: Int,
    height: Int
): ByteArray {
    val ySize = width * height
    val uvSize = ySize / 2
    val nv21 = ByteArray(ySize + uvSize)

    val yBuf = yPlane.buffer
    val yRowStride = yPlane.rowStride
    val yPixelStride = yPlane.pixelStride
    var pos = 0
    if (yPixelStride == 1 && yRowStride == width && yBuf.remaining() >= ySize) {
        yBuf.position(0)
        yBuf.get(nv21, 0, ySize)
        pos = ySize
    } else {
        val rowBuf = ByteArray(yRowStride)
        for (row in 0 until height) {
            val rowStart = row * yRowStride
            if (rowStart >= yBuf.limit()) break
            yBuf.position(rowStart)
            val toRead = minOf(yRowStride, yBuf.remaining())
            yBuf.get(rowBuf, 0, toRead)
            if (yPixelStride == 1) {
                val copyLen = minOf(width, toRead)
                System.arraycopy(rowBuf, 0, nv21, pos, copyLen)
                pos += width
            } else {
                for (col in 0 until width) {
                    val idx = col * yPixelStride
                    nv21[pos++] = if (idx < toRead) rowBuf[idx] else 0
                }
            }
        }
    }

    val chromaHeight = height / 2
    val chromaWidth = width / 2
    val vBuf = vPlane.buffer
    val uBuf = uPlane.buffer
    val vRowStride = vPlane.rowStride
    val uRowStride = uPlane.rowStride
    val vPixelStride = vPlane.pixelStride
    val uPixelStride = uPlane.pixelStride

    for (row in 0 until chromaHeight) {
        val vRowStart = row * vRowStride
        val uRowStart = row * uRowStride
        for (col in 0 until chromaWidth) {
            val vIndex = vRowStart + col * vPixelStride
            val uIndex = uRowStart + col * uPixelStride
            nv21[pos++] = if (vIndex < vBuf.limit()) vBuf.get(vIndex) else 0
            nv21[pos++] = if (uIndex < uBuf.limit()) uBuf.get(uIndex) else 0
        }
    }
    return nv21
}
