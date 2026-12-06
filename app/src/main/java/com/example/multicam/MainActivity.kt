package com.example.multicam

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<Button>(R.id.btnMaster).setOnClickListener {
            startActivity(Intent(this, MasterActivity::class.java))
        }

        findViewById<Button>(R.id.btnSlave).setOnClickListener {
            startActivity(Intent(this, SlaveActivity::class.java))
        }
    }
}
