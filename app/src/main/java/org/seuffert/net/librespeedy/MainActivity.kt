package org.seuffert.librespeedy

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import dagger.hilt.android.AndroidEntryPoint
import org.seuffert.librespeedy.ui.screen.LibreSpeedyAppRoot
import org.seuffert.librespeedy.ui.theme.LibreSpeedyTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            LibreSpeedyTheme {
                LibreSpeedyAppRoot()
            }
        }
    }
}

