package com.example.multicam

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Environment
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Камера и запись видео. Умеет:
 *  - включать/выключать звук при записи;
 *  - менять ориентацию (вертикально / горизонтально);
 *  - менять зум (1×, 3×, 6×, портрет).
 * Файлы пишутся в Android/data/com.example.multicam/files/Movies/MultiCam
 */
class VideoRec(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val previewView: PreviewView
) {
    private var provider: ProcessCameraProvider? = null
    private var recorder: Recorder? = null
    private var recording: Recording? = null
    private var currentFile: File? = null
    private var camera: Camera? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var preview: Preview? = null

    private val main = ContextCompat.getMainExecutor(context)

    var onInfo: ((String) -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    var onFinished: ((File?) -> Unit)? = null

    val isRecording: Boolean get() = recording != null

    fun startCamera(onReady: (Boolean, String?) -> Unit) {
        val future = ProcessCameraProvider.getInstance(context)

        future.addListener({
            try {
                val p = future.get()
                provider = p

                val pv = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                preview = pv

                val r = Recorder.Builder()
                    .setQualitySelector(
                        QualitySelector.from(
                            Quality.FHD,
                            FallbackStrategy.lowerQualityOrHigherThan(Quality.FHD)
                        )
                    )
                    .build()
                recorder = r

                val vc = VideoCapture.withOutput(r)
                videoCapture = vc

                p.unbindAll()
                camera = p.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    pv,
                    vc
                )

                onReady(true, null)
            } catch (e: Exception) {
                onReady(false, "${e.javaClass.simpleName}: ${e.message}")
            }
        }, main)
    }

    // ---------- зум и ориентация ----------

    fun maxZoom(): Float = camera?.cameraInfo?.zoomState?.value?.maxZoomRatio ?: 1f

    fun zoomRatio(): Float = camera?.cameraInfo?.zoomState?.value?.zoomRatio ?: 1f

    /** Установить зум. Значение автоматически ограничивается максимумом камеры. */
    fun setZoom(ratio: Float) {
        val max = maxZoom()
        val target = ratio.coerceIn(1f, max)
        try {
            camera?.cameraControl?.setZoomRatio(target)
        } catch (e: Exception) {
            onError?.invoke("Зум не применился: ${e.message}")
        }
    }

    /** true — горизонтально (пейзаж), false — вертикально (портрет). */
    fun setLandscape(landscape: Boolean) {
        val rotation = if (landscape) Surface.ROTATION_90 else Surface.ROTATION_0
        try {
            videoCapture?.targetRotation = rotation
            preview?.targetRotation = rotation
        } catch (e: Exception) {
            onError?.invoke("Поворот не применился: ${e.message}")
        }
    }

    // ---------- запись ----------

    private fun outputDir(): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            ?: File(context.filesDir, "movies")
        val dir = File(base, "MultiCam")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /** Начинает запись. audio = true — писать звук с этого телефона. */
    fun start(audio: Boolean, prefix: String): File? {
        if (recording != null) return null
        val r = recorder ?: return null

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(outputDir(), "${prefix}_$stamp.mp4")
        currentFile = file

        return try {
            var pending = r.prepareRecording(context, FileOutputOptions.Builder(file).build())

            val micOk = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED

            if (audio && micOk) pending = pending.withAudioEnabled()

            recording = pending.start(main) { event -> handleEvent(event) }
            onInfo?.invoke(if (audio && micOk) "Запись со звуком" else "Запись без звука")
            file
        } catch (e: Exception) {
            onError?.invoke("Не удалось начать запись: ${e.javaClass.simpleName}: ${e.message}")
            currentFile = null
            null
        }
    }

    /** Пауза записи (файл продолжается, тайм-код не рвётся). */
    fun pause() {
        try {
            recording?.pause()
            onInfo?.invoke("Пауза")
        } catch (e: Exception) {
            onError?.invoke("Пауза не сработала: ${e.message}")
        }
    }

    /** Продолжить после паузы. */
    fun resume() {
        try {
            recording?.resume()
            onInfo?.invoke("Запись продолжена")
        } catch (e: Exception) {
            onError?.invoke("Продолжить не удалось: ${e.message}")
        }
    }

    fun stop() {
        try {
            recording?.stop()
        } catch (_: Exception) {
        }
    }

    private fun handleEvent(event: VideoRecordEvent) {
        when (event) {
            is VideoRecordEvent.Status -> {
                val seconds = event.recordingStats.recordedDurationNanos / 1_000_000_000L
                onInfo?.invoke("● Пишется: $seconds сек")
            }

            is VideoRecordEvent.Finalize -> {
                recording = null
                val file = currentFile

                if (event.hasError()) {
                    onError?.invoke("Запись прервана, код ${event.error}")
                }

                if (file != null && file.exists() && file.length() > 0) {
                    onInfo?.invoke("Файл готов: ${file.name} (${file.length() / 1024} КБ)")
                    onFinished?.invoke(file)
                } else {
                    onInfo?.invoke("Файл не создан")
                    onFinished?.invoke(null)
                }
            }

            else -> {}
        }
    }

    fun release() {
        stop()
        try {
            provider?.unbindAll()
        } catch (_: Exception) {
        }
        provider = null
        recorder = null
        camera = null
    }
}
