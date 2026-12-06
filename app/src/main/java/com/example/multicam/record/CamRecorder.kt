package com.example.multicam.record

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Environment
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
 * Камера и запись видео. Пишем сразу в файл, без галереи и без разрешений на хранилище:
 * папка приложения доступна по USB и через любой файловый менеджер.
 */
class CamRecorder(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val previewView: PreviewView
) {
    private var provider: ProcessCameraProvider? = null
    private var recorder: Recorder? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var currentFile: File? = null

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

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }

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
                p.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    vc
                )

                onReady(true, null)
            } catch (e: Exception) {
                onReady(false, "${e.javaClass.simpleName}: ${e.message}")
            }
        }, main)
    }

    private fun outputDir(): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            ?: File(context.filesDir, "movies")
        val dir = File(base, "MultiCam")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /** Начинает запись. Возвращает имя файла или null, если запись не пошла. */
    fun startRecording(prefix: String): File? {
        if (recording != null) return null
        val r = recorder ?: return null

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(outputDir(), "${prefix}_$stamp.mp4")
        currentFile = file

        return try {
            var pending = r.prepareRecording(context, FileOutputOptions.Builder(file).build())

            val audioOk = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED

            if (audioOk) pending = pending.withAudioEnabled()

            recording = pending.start(main) { event -> handleEvent(event) }
            onInfo?.invoke("Запись начата: ${file.name}")
            file
        } catch (e: Exception) {
            onError?.invoke("Не удалось начать запись: ${e.javaClass.simpleName}: ${e.message}")
            currentFile = null
            null
        }
    }

    fun stopRecording() {
        try {
            recording?.stop()
        } catch (_: Exception) {
        }
    }

    private fun handleEvent(event: VideoRecordEvent) {
        when (event) {
            is VideoRecordEvent.Start -> onInfo?.invoke("Камера пишет")

            is VideoRecordEvent.Status -> {
                val seconds = event.recordingStats.recordedDurationNanos / 1_000_000_000L
                onInfo?.invoke("Пишется: $seconds сек")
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
        }
    }

    fun release() {
        stopRecording()
        try {
            provider?.unbindAll()
        } catch (_: Exception) {
        }
        provider = null
        videoCapture = null
        recorder = null
    }
}
