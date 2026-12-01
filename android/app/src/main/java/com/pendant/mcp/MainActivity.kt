package com.pendant.mcp

import android.Manifest
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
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
            PendantTheme {
                PendantApp(vm) { prompt ->
                    scanQr.launch(ScanOptions().setPrompt(prompt).setBeepEnabled(false).setOrientationLocked(false))
                }
            }
        }
    }
}
