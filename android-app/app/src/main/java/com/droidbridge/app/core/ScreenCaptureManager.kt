package com.droidbridge.app.core

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.view.WindowManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

class ScreenCaptureManager(private val context: Context) {

    private var mediaProjection: MediaProjection? = null
    private var streamDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var recordDisplay: VirtualDisplay? = null
    private var mediaRecorder: MediaRecorder? = null
    private var currentRecordingFile: File? = null

    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private val latestFrame = AtomicReference<ByteArray?>(null)

    @Volatile var streamWidth: Int = 720
        private set
    @Volatile var streamHeight: Int = 1280
        private set
    @Volatile var jpegQuality: Int = 65
    @Volatile var targetFps: Int = 15
    @Volatile var scaleFactor: Float = 0.55f

    private var lastFrameCapturedMs: Long = 0L
    private var lastFrameEmittedMs: Long = 0L
    private var frameCounter: Int = 0
    private var fpsWindowStartMs: Long = System.currentTimeMillis()

    var onFrameAvailable: ((ByteArray) -> Unit)? = null

    // Heartbeat keeps live Web UI updated smoothly even when phone display is static
    private val idleHeartbeatRunnable = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val frame = latestFrame.get()
            if (frame != null && (now - lastFrameEmittedMs) >= 450L) {
                lastFrameEmittedMs = now
                onFrameAvailable?.invoke(frame)
                recordFpsTick(now)
            }
            captureHandler?.postDelayed(this, 500L)
        }
    }

    private fun recordFpsTick(now: Long) {
        frameCounter++
        if (now - fpsWindowStartMs >= 1000L) {
            val fps = frameCounter
            frameCounter = 0
            fpsWindowStartMs = now
            BridgeState.update { it.copy(currentFps = fps) }
        }
    }

    fun recordingsDir(): File {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "recordings")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun startProjection(resultCode: Int, data: Intent) {
        stopAll()
        val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = mpm.getMediaProjection(resultCode, data)

        captureThread = HandlerThread("AndroDiveCapture").apply { start() }
        captureHandler = Handler(captureThread!!.looper)

        mediaProjection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopAll()
                BridgeState.update { it.copy(screenCaptureActive = false, isRecording = false, activeRecordingName = null) }
                BridgeState.log("Screen", "PROJECTION_STOPPED", "MediaProjection ended")
            }
        }, captureHandler)

        setupStreamDisplay()
        captureHandler?.postDelayed(idleHeartbeatRunnable, 500L)
        BridgeState.update { it.copy(screenCaptureActive = true) }
        BridgeState.log("Screen", "PROJECTION_STARTED", "${streamWidth}x${streamHeight}")
    }

    fun reconfigureStream(scale: Float? = null, quality: Int? = null, fps: Int? = null) {
        var needsResize = false
        if (scale != null) {
            val clamped = scale.coerceIn(0.25f, 1.0f)
            if (kotlin.math.abs(clamped - scaleFactor) > 0.05f) {
                scaleFactor = clamped
                needsResize = true
            }
        }
        if (quality != null) jpegQuality = quality.coerceIn(25, 95)
        if (fps != null) targetFps = fps.coerceIn(1, 30)

        if (needsResize && mediaProjection != null) {
            captureHandler?.post {
                streamDisplay?.release()
                imageReader?.close()
                setupStreamDisplay()
            }
        }
    }

    private fun setupStreamDisplay() {
        val mp = mediaProjection ?: return
        val (fullW, fullH, dpi) = getRealDisplayInfo()
        streamWidth = ((fullW * scaleFactor).toInt() / 2) * 2
        streamHeight = ((fullH * scaleFactor).toInt() / 2) * 2
        streamWidth = streamWidth.coerceAtLeast(240)
        streamHeight = streamHeight.coerceAtLeast(240)

        imageReader = ImageReader.newInstance(streamWidth, streamHeight, PixelFormat.RGBA_8888, 3)
        imageReader?.setOnImageAvailableListener({ reader ->
            val image = try {
                reader.acquireLatestImage()
            } catch (_: Exception) {
                null
            } ?: return@setOnImageAvailableListener

            try {
                val now = System.currentTimeMillis()
                val minInterval = (1000L / targetFps.coerceIn(1, 30))
                if (now - lastFrameCapturedMs < minInterval) {
                    return@setOnImageAvailableListener
                }
                lastFrameCapturedMs = now

                val planes = image.planes
                val buffer = planes[0].buffer
                val pixelStride = planes[0].pixelStride
                val rowStride = planes[0].rowStride
                val rowPadding = rowStride - pixelStride * streamWidth

                val bitmap = Bitmap.createBitmap(
                    streamWidth + rowPadding / pixelStride,
                    streamHeight,
                    Bitmap.Config.ARGB_8888
                )
                bitmap.copyPixelsFromBuffer(buffer)
                val cropped = if (rowPadding > 0) {
                    val c = Bitmap.createBitmap(bitmap, 0, 0, streamWidth, streamHeight)
                    bitmap.recycle()
                    c
                } else bitmap

                val baos = ByteArrayOutputStream()
                cropped.compress(Bitmap.CompressFormat.JPEG, jpegQuality, baos)
                cropped.recycle()

                val jpegBytes = baos.toByteArray()
                latestFrame.set(jpegBytes)
                lastFrameEmittedMs = now
                onFrameAvailable?.invoke(jpegBytes)
                recordFpsTick(now)
            } catch (_: Exception) {
            } finally {
                image.close()
            }
        }, captureHandler)

        streamDisplay = mp.createVirtualDisplay(
            "AndroDiveStream",
            streamWidth,
            streamHeight,
            dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            captureHandler
        )
    }

    fun getLatestJpegFrame(): ByteArray? = latestFrame.get()

    @Synchronized
    fun startRecording(): Pair<Boolean, String> {
        val mp = mediaProjection ?: return Pair(false, "Screen capture permission not active. Press Start on phone first.")
        if (mediaRecorder != null) {
            return Pair(false, "Already recording: ${currentRecordingFile?.name}")
        }
        return try {
            val (fullW, fullH, dpi) = getRealDisplayInfo()
            val recW = ((fullW.coerceAtMost(1080)) / 16) * 16
            val ratio = fullH.toFloat() / fullW.toFloat()
            val recH = (((recW * ratio).toInt().coerceAtMost(1920)) / 16) * 16

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val outFile = File(recordingsDir(), "androdive_$stamp.mp4")

            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }

            recorder.apply {
                setVideoSource(MediaRecorder.VideoSource.SURFACE)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                setVideoSize(recW, recH)
                setVideoFrameRate(30)
                setVideoEncodingBitRate(4_000_000)
                setOutputFile(outFile.absolutePath)
                prepare()
            }

            recordDisplay = mp.createVirtualDisplay(
                "AndroDiveRecorder",
                recW,
                recH,
                dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                recorder.surface,
                null,
                null
            )
            recorder.start()

            mediaRecorder = recorder
            currentRecordingFile = outFile
            BridgeState.update { it.copy(isRecording = true, activeRecordingName = outFile.name) }
            BridgeState.log("Record", "STARTED", outFile.name)
            Pair(true, outFile.name)
        } catch (e: Exception) {
            cleanupRecorder()
            Pair(false, "Recording start failed: ${e.message}")
        }
    }

    @Synchronized
    fun stopRecording(): Pair<Boolean, String> {
        val recorder = mediaRecorder ?: return Pair(false, "No active recording")
        val fileName = currentRecordingFile?.name ?: "recording.mp4"
        return try {
            recorder.stop()
            cleanupRecorder()
            BridgeState.update { it.copy(isRecording = false, activeRecordingName = null) }
            BridgeState.log("Record", "STOPPED", fileName)
            Pair(true, fileName)
        } catch (e: Exception) {
            cleanupRecorder()
            BridgeState.update { it.copy(isRecording = false, activeRecordingName = null) }
            Pair(false, "Recording stop error: ${e.message}")
        }
    }

    private fun cleanupRecorder() {
        try { recordDisplay?.release() } catch (_: Exception) {}
        recordDisplay = null
        try { mediaRecorder?.reset() } catch (_: Exception) {}
        try { mediaRecorder?.release() } catch (_: Exception) {}
        mediaRecorder = null
        currentRecordingFile = null
    }

    fun listRecordings(): JSONArray {
        val arr = JSONArray()
        val files = recordingsDir().listFiles { f -> f.isFile && f.name.endsWith(".mp4") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
        for (f in files) {
            arr.put(
                JSONObject().apply {
                    put("name", f.name)
                    put("size", f.length())
                    put("lastModified", f.lastModified())
                }
            )
        }
        return arr
    }

    fun getRecordingFile(name: String): File? {
        val safe = File(name).name
        val f = File(recordingsDir(), safe)
        return if (f.exists() && f.isFile) f else null
    }

    fun deleteRecording(name: String): Boolean {
        val f = getRecordingFile(name) ?: return false
        return f.delete()
    }

    fun stopAll() {
        captureHandler?.removeCallbacks(idleHeartbeatRunnable)
        cleanupRecorder()
        try { streamDisplay?.release() } catch (_: Exception) {}
        streamDisplay = null
        try { imageReader?.close() } catch (_: Exception) {}
        imageReader = null
        try { mediaProjection?.stop() } catch (_: Exception) {}
        mediaProjection = null
        try { captureThread?.quitSafely() } catch (_: Exception) {}
        captureThread = null
        captureHandler = null
        latestFrame.set(null)
    }

    private fun getRealDisplayInfo(): Triple<Int, Int, Int> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dpi = context.resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            Triple(b.width(), b.height(), dpi)
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            Triple(dm.widthPixels, dm.heightPixels, dm.densityDpi)
        }
    }
}
