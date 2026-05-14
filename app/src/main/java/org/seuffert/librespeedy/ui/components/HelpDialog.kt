package org.seuffert.librespeedy.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import org.seuffert.librespeedy.R
import org.seuffert.librespeedy.ui.theme.LibreSpeedyTheme

/**
 * Getting-started help dialog shown automatically on first launch and on demand
 * via the ? icon in the top app bar.
 *
 * Explains the two ways to configure a server: manual URL entry and the public
 * server list. Dismissed by tapping "Got it"; the ViewModel persists the flag so
 * the dialog does not auto-appear again after the user explicitly closes it.
 *
 * @param onDismiss Called when the user taps "Got it". The ViewModel writes the
 *   PREFS_KEY_HELP_SHOWN flag and closes the dialog.
 */
@Composable
fun HelpDialog(
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                contentDescription = null,
            )
        },
        title = {
            Text(text = stringResource(R.string.help_dialog_title))
        },
        text = {
            Text(text = stringResource(R.string.help_dialog_body))
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.help_dialog_ok))
            }
        },
    )
}

@Preview(showBackground = true)
@Composable
private fun HelpDialogPreview() {
    LibreSpeedyTheme {
        HelpDialog(onDismiss = {})
    }
}



