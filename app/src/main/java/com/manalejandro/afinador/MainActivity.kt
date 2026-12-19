package com.manalejandro.afinador

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.manalejandro.afinador.ui.TunerScreen
import com.manalejandro.afinador.ui.TunerViewModel
import com.manalejandro.afinador.ui.theme.AfinadorTheme

class MainActivity : ComponentActivity() {

    private val viewModel: TunerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Start listening as early as possible instead of waiting for the
        // first composition to report the permission result.
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        viewModel.onPermissionResult(granted)
        setContent {
            AfinadorTheme {
                TunerScreen(viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Keep the display awake while tuning so the screen never locks
        // mid-string. Cleared in onPause; no wake-lock permission needed.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        viewModel.onScreenVisible()
    }

    override fun onPause() {
        viewModel.onScreenHidden()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onPause()
    }
}
