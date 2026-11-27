package io.github.ricardosrizzatti.obdtelemetria

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import io.github.ricardosrizzatti.obdtelemetria.navigation.AppNavigation
import io.github.ricardosrizzatti.obdtelemetria.ui.theme.ObdTelemetriaTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ObdTelemetriaTheme {
                AppNavigation()
            }
        }
    }
}
