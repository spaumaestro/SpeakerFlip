package com.speakerflip

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var button: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        status = findViewById(R.id.status)
        button = findViewById(R.id.toggle)

        button.setOnClickListener {
            if (hasBtConnect()) {
                AudioRouter.apply(this, !AudioRouter.isSpeakerForced(this))
            } else {
                requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 100)
            }
            refresh(null)
        }

        // Ask for the Bluetooth permission up front on first launch.
        if (!hasBtConnect()) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 100)
        }
        refresh(null)
    }

    private fun hasBtConnect(): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100) refresh(null)
    }

    override fun onResume() {
        super.onResume()
        refresh(null)
    }

    private fun refresh(result: String?) {
        val forced = AudioRouter.isSpeakerForced(this)
        status.text = buildString {
            appendLine(getString(R.string.current_output, AudioRouter.currentOutputLabel(this@MainActivity)))
            appendLine(getString(if (forced) R.string.state_speaker else R.string.state_auto))
            if (result != null) append(result)
        }
    }
}
