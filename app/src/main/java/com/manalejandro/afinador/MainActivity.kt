package com.manalejandro.afinador

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.manalejandro.afinador.ui.TunerScreen
import com.manalejandro.afinador.ui.TunerViewModel
import com.manalejandro.afinador.ui.theme.AfinadorTheme

class MainActivity : ComponentActivity() {

    private val viewModel: TunerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AfinadorTheme {
                TunerScreen(viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onScreenVisible()
    }

    override fun onPause() {
        viewModel.onScreenHidden()
        super.onPause()
    }
}
