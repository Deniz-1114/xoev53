package com.xoev53.companion

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.xoev53.companion.ui.HomeScreen
import com.xoev53.companion.ui.XOTheme
import com.xoev53.companion.viewmodel.MainViewModel

/**
 * Single-activity entry point. All UI lives in [HomeScreen]; all state and
 * business logic live in [MainViewModel]. The ViewModel survives rotation
 * and configuration changes by default, which also keeps the Bluetooth
 * receiver / AudioFX objects alive across recompositions.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            XOTheme {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    HomeScreen(viewModel = viewModel)
                }
            }
        }
    }
}
