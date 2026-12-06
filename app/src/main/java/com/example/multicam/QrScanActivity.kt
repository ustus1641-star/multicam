package com.example.multicam

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

class QrScanActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var hintText: TextView

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var scanner: BarcodeScanner? = null

    @Volatile
    private var accepted = false

    @Volatile
    private var candidate: String? = null

    private val acceptRunnable = Runnable {
        val raw = candidate
        if (raw != null) accept(raw)
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startCamera()
            } else {
                Toast.makeText(this, "Без камеры QR не отсканировать", Toast.LENGTH_LONG).show()
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_qr_scan)

        previewView = findViewById(R.id.previewView)
        hintText = findViewById(R.id.hintText)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }

                scanner = BarcodeScanning.getClient(
                    BarcodeScannerOptions.Builder()
                        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                        .build()
                )

                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                analysis.setAnalyzer(executor) { proxy -> analyze(proxy) }

                provider.unbindAll()
                provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
            } catch (e: Exception) {
                hintText.text = "Камера не запустилась: ${e.message}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyze(proxy: ImageProxy) {
        val localScanner = scanner
        val media = proxy.image

        if (accepted || localScanner == null || media == null) {
            proxy.close()
            return
        }

        val image = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)

        localScanner.process(image)
            .addOnSuccessListener { barcodes ->
                val raw = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue
                if (raw != null) onBarcodeFound(raw)
            }
            .addOnCompleteListener { proxy.close() }
    }

    /**
     * Код принимается не с первого кадра: сначала ждём паузу, чтобы камера
     * навелась и код прочитался целиком. Если тот же код попадёт в кадр
     * повторно — принимаем сразу, не дожидаясь конца паузы.
     */
    private fun onBarcodeFound(raw: String) {
        if (accepted) return

        val current = candidate
        if (current == null) {
            candidate = raw
            main.post { hintText.text = "Код найден. Держите камеру неподвижно…" }
            main.postDelayed(acceptRunnable, ACCEPT_DELAY_MS)
        } else if (current == raw) {
            main.post { hintText.text = "Код подтверждён" }
            accept(raw)
        } else {
            candidate = raw
            main.removeCallbacks(acceptRunnable)
            main.post { hintText.text = "Код найден. Держите камеру неподвижно…" }
            main.postDelayed(acceptRunnable, ACCEPT_DELAY_MS)
        }
    }

    private fun accept(raw: String) {
        if (accepted) return
        accepted = true
        main.removeCallbacks(acceptRunnable)
        main.post {
            setResult(RESULT_OK, Intent().putExtra(EXTRA_QR, raw))
            finish()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        main.removeCallbacksAndMessages(null)
        try {
            scanner?.close()
        } catch (_: Exception) {
        }
        scanner = null
        executor.shutdown()
    }

    companion object {
        const val EXTRA_QR = "extra_qr"

        /** Пауза перед тем, как принять код, миллисекунды. */
        private const val ACCEPT_DELAY_MS = 900L
    }
}
