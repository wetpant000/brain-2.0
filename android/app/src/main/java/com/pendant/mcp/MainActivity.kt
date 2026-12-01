package com.pendant.mcp

import android.Manifest
import android.os.Bundle
import android.widget.Toast
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

class MainActivity : ComponentActivity() {
    private val vm: AppVm by viewModels()

    private val scanQr = registerForActivityResult(ScanContract()) { r ->
        r.contents?.let { if (!vm.pairAny(it)) Toast.makeText(this, "That isn't a Pendant MCP QR code", Toast.LENGTH_SHORT).show() }
    }

    private val perms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        perms.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
        vm.startHub()
        vm.startPendant()
        setContent {
            val dark = when (vm.themeMode.value) {
                "light" -> false
                "dark" -> true
                else -> isSystemInDarkTheme()
            }
            // status and navigation bar icons follow the app's theme, not only the phone's
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            PendantTheme(dark = dark) {
                PendantApp(vm) { prompt ->
                    scanQr.launch(ScanOptions().setPrompt(prompt).setBeepEnabled(false).setOrientationLocked(false))
                }
            }
        }
    }
}
