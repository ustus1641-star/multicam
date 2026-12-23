package com.example.multicam

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.VideoView
import androidx.appcompat.app.AppCompatActivity
import java.io.File

/**
 * После СТОП у мастера: «Продолжить съёмку» (следующая запись = следующая сцена)
 * или «Посмотреть» — тогда загрузка всех телефонов и сборка ролика.
 */
class ChoiceActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PATH = "path"
        const val EXTRA_CODE = "code"
        const val EXTRA_TAKE = "take"
        const val EXTRA_VIEWS = "views"
        const val EXTRA_NAME = "name"
        const val EXTRA_LANDSCAPE = "landscape"
        const val EXTRA_ZOOM = "zoom"

        fun intent(
            context: Context,
            path: String,
            code: String,
            take: Int,
            views: String,
            name: String,
            landscape: Boolean,
            zoom: Float
        ): Intent = Intent(context, ChoiceActivity::class.java).apply {
            putExtra(EXTRA_PATH, path)
            putExtra(EXTRA_CODE, code)
            putExtra(EXTRA_TAKE, take)
            putExtra(EXTRA_VIEWS, views)
            putExtra(EXTRA_NAME, name)
            putExtra(EXTRA_LANDSCAPE, landscape)
            putExtra(EXTRA_ZOOM, zoom)
        }
    }

    private var code = ""
    private var take = 1
    private var views = "[]"
    private var name = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_choice)

        val path = intent.getStringExtra(EXTRA_PATH) ?: ""
        code = intent.getStringExtra(EXTRA_CODE) ?: ""
        take = intent.getIntExtra(EXTRA_TAKE, 1)
        views = intent.getStringExtra(EXTRA_VIEWS) ?: "[]"
        name = intent.getStringExtra(EXTRA_NAME) ?: ""

        findViewById<TextView>(R.id.choiceTitle).text = "Сцена $take снята"
        findViewById<TextView>(R.id.choiceInfo).text = "в ролике сцен: $take"

        val video = findViewById<VideoView>(R.id.choiceVideo)
        val file = File(path)
        if (file.exists()) {
            video.setVideoURI(Uri.fromFile(file))
            video.seekTo(300)
        }

        findViewById<Button>(R.id.btnContinue).setOnClickListener {
            startActivity(
                ShootActivity.intent(
                    this,
                    code = code,
                    role = "master",
                    landscape = intent.getBooleanExtra(EXTRA_LANDSCAPE, false),
                    zoom = intent.getFloatExtra(EXTRA_ZOOM, 1f),
                    views = views,
                    startScene = take + 1,
                    clipName = name
                )
            )
            finish()
        }

        findViewById<Button>(R.id.btnWatch).setOnClickListener {
            startActivity(
                UploadActivity.intent(this, code, take, views, name)
            )
            finish()
        }
    }
}
