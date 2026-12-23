package com.example.multicam

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import kotlin.concurrent.thread

/**
 * Экран загрузки: ждём файлы со всех телефонов, потом сервер собирает ролик.
 * Кнопок нет — случайное касание ничего не прервёт.
 */
class UploadActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_TAKES = "takes"
        const val EXTRA_VIEWS = "views"
        const val EXTRA_NAME = "name"

        fun intent(context: Context, code: String, takes: Int, views: String, name: String): Intent =
            Intent(context, UploadActivity::class.java).apply {
                putExtra(EXTRA_CODE, code)
                putExtra(EXTRA_TAKES, takes)
                putExtra(EXTRA_VIEWS, views)
                putExtra(EXTRA_NAME, name)
            }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_upload)

        val code = intent.getStringExtra(EXTRA_CODE) ?: ""
        val takes = intent.getIntExtra(EXTRA_TAKES, 1)
        val views = intent.getStringExtra(EXTRA_VIEWS) ?: "[]"
        val name = intent.getStringExtra(EXTRA_NAME) ?: ""

        val status = findViewById<TextView>(R.id.uploadStatus)
        val bar = findViewById<ProgressBar>(R.id.bar)
        val barNote = findViewById<TextView>(R.id.barNote)
        val filesBox = findViewById<android.widget.LinearLayout>(R.id.filesBox)

        val list = (1..takes).toList()

        thread(name = "mcam-upload-wait") {
            try {
                // 1) ждём, пока все телефоны загрузят все сцены
                var waited = 0
                while (waited < 180 * 1000) {
                    var done = 0
                    for (t in list) {
                        val got = try {
                            Uploader.uploadedForTake(code, t)
                        } catch (e: Exception) {
                            0
                        }
                        if (got > 0) done++
                    }
                    val percent = done * 100 / list.size

                    runOnUiThread {
                        bar.progress = percent
                        status.text = "Сцены загружены: $done из ${list.size}"
                        filesBox.removeAllViews()
                        for (t in list) {
                            val row = TextView(this@UploadActivity)
                            val ok = try {
                                Uploader.uploadedForTake(code, t) > 0
                            } catch (e: Exception) {
                                false
                            }
                            row.text = (if (ok) "✓  " else "…  ") + "Сцена $t"
                            row.textSize = 13f
                            row.setTextColor(if (ok) 0xFF9BF5C6.toInt() else 0xFFC9A9C0.toInt())
                            row.setPadding(0, 6, 0, 6)
                            filesBox.addView(row)
                        }
                    }

                    if (done >= list.size) break
                    Thread.sleep(1500)
                    waited += 1500
                }

                // 2) сборка
                runOnUiThread {
                    bar.isIndeterminate = true
                    status.text = "Свожу ролик…"
                    barNote.text = "Нарезка сцен по видам и склейка со звуком мастера"
                }

                val res = Uploader.assemble(code, list, views)
                val url = res.optString("url", "")
                if (url.isEmpty()) throw Exception("сервер не вернул ссылку")

                val dir = File(getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES), "MultiCam")
                if (!dir.exists()) dir.mkdirs()
                val safeName = if (name.isBlank()) "Ролик_$takes" else name
                val out = File(dir, "$safeName.mp4")
                Uploader.downloadFinal(url, out)

                runOnUiThread {
                    bar.isIndeterminate = false
                    bar.progress = 100
                    status.text = "Ролик готов"
                    startActivity(ResultActivity.intent(this, out.absolutePath, code, takes))
                    finish()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    bar.isIndeterminate = false
                    status.text = "Ошибка: ${e.message}"
                    barNote.text = "Проверьте связь и попробуйте «Посмотреть» ещё раз"
                }
            }
        }
    }
}
