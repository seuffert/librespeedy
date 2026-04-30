package org.seuffert.net.librespeedy

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import dagger.hilt.android.AndroidEntryPoint
import org.seuffert.net.librespeedy.ui.screen.LibreSpeedyAppRoot
import org.seuffert.net.librespeedy.ui.theme.LibreSpeedyTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LibreSpeedyTheme {
                LibreSpeedyAppRoot()
            }
        }
    }
}

