package org.seuffert.librespeedy.ui.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import org.seuffert.librespeedy.ui.about.AboutScreen

@Composable
fun LibreSpeedyAppRoot() {
    var showAbout by rememberSaveable { mutableStateOf(false) }

    if (showAbout) {
        AboutScreen(
            onBack = {
                @Suppress("AssignedValueIsNeverRead")
                showAbout = false
            }
        )
    } else {
        SpeedTestScreen(
            onOpenAbout = {
                @Suppress("AssignedValueIsNeverRead")
                showAbout = true
            }
        )
    }
}
