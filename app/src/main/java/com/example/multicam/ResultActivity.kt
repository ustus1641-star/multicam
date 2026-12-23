package com.example.multicam

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.VideoView
import androidx.appcompat.app.AppCompatActivity
import com.example.multicam.net.Api
import java.io.File
import kotlin.concurrent.thread

/** Экран готового ролика: посмотреть, сохранить или удалить на всех телефонах. */
class ResultActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PATH = "path"
        const val EXTRA_CODE = "code"
        const val EXTRA_TAKE = "take"

        fun intent(context: Context, path: String, code: String, take: Int): Intent =
            Intent(context, ResultActivity::class.java).apply {
                putExtra(EXTRA_PATH, path)
                putExtra(EXTRA_CODE, code)
                putExtra(EXTRA_TAKE, take)
            }
    }

    private var path = ""
    private var code = ""
    private var take = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_result)

        path = intent.getStringExtra(EXTRA_PATH) ?: ""
        code = intent.getStringExtra(EXTRA_CODE) ?: ""
        take = intent.getIntExtra(EXTRA_TAKE, 0)

        val status = findViewById<TextView>(R.id.resultStatus)
        val video = findViewById<VideoView>(R.id.videoView)

        val file = File(path)
        if (file.exists()) {
            status.text = "Ролик готов · ${file.length() / 1024 / 1024} МБ"
            video.setVideoURI(Uri.fromFile(file))
            video.start()
        } else {
            status.text = "Файл не найден: $path"
        }

        findViewById<Button>(R.id.btnSave).setOnClickListener {
            status.text = "Ролик сохранён: $path"
        }

        findViewById<Button>(R.id.btnDelete).setOnClickListener {
            status.text = "Удаляю на всех телефонах…"
            thread {
                try {
                    Api.get(
                        mapOf(
                            "action" to "delete_take",
                            "code" to code,
                            "id" to DeviceId.get(this),
                            "take" to take.toString()
                        ),
                        timeoutMs = 20000
                    )
                    file.delete()
                    runOnUiThread { status.text = "Удалено. Можно снимать следующий." }
                } catch (e: Exception) {
                    runOnUiThread { status.text = "Не удалось удалить: ${e.message}" }
                }
            }
        }
    }
}
