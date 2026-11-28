package com.couchpad.remote

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.couchpad.remote.ui.CouchpadApp
import com.couchpad.remote.ui.theme.CouchpadTheme

class MainActivity : ComponentActivity() {

    private val app get() = application as App

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { startIfAllowed() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val hue by app.hue.collectAsStateWithLifecycle()
            CouchpadTheme(hue = hue) {
                CouchpadApp(app = app, onRequestPermissions = ::requestPermissions)
            }
        }
        if (app.peripheral.hasPermission()) startIfAllowed() else requestPermissions()
    }

    override fun onResume() {
        super.onResume()
        startIfAllowed()
        app.agent.resume()
    }

    private fun startIfAllowed() {
        if (app.peripheral.hasPermission()) CouchpadService.start(this) else app.peripheral.start()
    }

    private fun requestPermissions() {
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_ADVERTISE)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (perms.isEmpty()) startIfAllowed() else permissionLauncher.launch(perms.toTypedArray())
    }
}
