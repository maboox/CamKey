package com.maboox.camkey.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import com.maboox.camkey.core.Hand

/** Runs MediaPipe Hand Landmarker (GPU when possible) on camera frames. */
class HandTracker(
    ctx: Context,
    useGpu: Boolean,
    private val onResult: (List<Hand>, Long, Int, Int) -> Unit,
) {
    private var landmarker: HandLandmarker? = null
    var usingGpu = false; private set
    private var lastTs = 0L

    init {
        if (useGpu) { landmarker = create(ctx, Delegate.GPU); usingGpu = landmarker != null }
        if (landmarker == null) landmarker = create(ctx, Delegate.CPU)
    }

    private fun create(ctx: Context, d: Delegate): HandLandmarker? = try {
        val base = BaseOptions.builder().setModelAssetPath("hand_landmarker.task").setDelegate(d).build()
        val opts = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(base)
            .setNumHands(2)
            .setMinHandDetectionConfidence(0.5f)
            .setMinHandPresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setResultListener { r: HandLandmarkerResult, img: MPImage -> handle(r, img) }
            .setErrorListener { e: RuntimeException -> Log.w("CamKey", "landmarker error", e) }
            .build()
        HandLandmarker.createFromOptions(ctx, opts)
    } catch (e: Throwable) {
        Log.w("CamKey", "could not create landmarker with $d", e)
        null
    }

    val ready get() = landmarker != null

    fun analyze(proxy: ImageProxy) {
        val lm = landmarker
        if (lm == null) { proxy.close(); return }
        val bmp: Bitmap
        val rot: Int
        try {
            bmp = proxy.toBitmap()
            rot = proxy.imageInfo.rotationDegrees
        } catch (e: Exception) {
            proxy.close(); return
        }
        proxy.close()
        val frame = if (rot != 0) {
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot.toFloat()) }, false)
        } else bmp
        val ts = SystemClock.uptimeMillis()
        if (ts <= lastTs) return
        lastTs = ts
        try { lm.detectAsync(BitmapImageBuilder(frame).build(), ts) } catch (e: Exception) { Log.w("CamKey", "detect", e) }
    }

    private fun handle(result: HandLandmarkerResult, input: MPImage) {
        val w = input.width
        val h = input.height
        val hands = result.landmarks().mapIndexed { i, list ->
            val arr = FloatArray(63)
            list.forEachIndexed { j, p ->
                if (j < 21) { arr[3 * j] = p.x() * w; arr[3 * j + 1] = p.y() * h; arr[3 * j + 2] = p.z() * w }
            }
            val cat = result.handednesses().getOrNull(i)?.firstOrNull()
            Hand(arr, cat?.categoryName() == "Right", cat?.score() ?: 0f)
        }
        onResult(hands, result.timestampMs(), w, h)
    }

    fun close() {
        try { landmarker?.close() } catch (e: Exception) {}
        landmarker = null
    }
}
