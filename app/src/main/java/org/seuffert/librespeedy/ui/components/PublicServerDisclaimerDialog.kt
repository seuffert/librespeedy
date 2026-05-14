package org.seuffert.librespeedy.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Public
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
 * One-time disclaimer dialog shown before the public LibreSpeed server list is
 * loaded for the first time.
 *
 * Informs the user that the listed servers are independent third parties and that
 * LibreSpeedy has no control over their data-collection practices.  Once the user
 * accepts, [onAccept] is called and the acknowledgement is persisted by the
 * ViewModel so this dialog is never shown again.  Tapping Cancel or dismissing
 * calls [onDismiss] without loading the list.
 *
 * @param onAccept  Called when the user taps "Accept".  The ViewModel persists the
 *   acknowledgement flag and triggers the list load.
 * @param onDismiss Called when the user taps "Cancel" or back-dismisses the dialog.
 *   The list is NOT loaded.
 */
@Composable
fun PublicServerDisclaimerDialog(
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Public,
                contentDescription = null,
            )
        },
        title = {
            Text(text = stringResource(R.string.public_server_disclaimer_title))
        },
        text = {
            Text(text = stringResource(R.string.public_server_disclaimer_body))
        },
        confirmButton = {
            TextButton(onClick = onAccept) {
                Text(text = stringResource(R.string.public_server_disclaimer_accept))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.public_server_disclaimer_cancel))
            }
        },
    )
}

@Preview(showBackground = true)
@Composable
private fun PublicServerDisclaimerDialogPreview() {
    LibreSpeedyTheme {
        PublicServerDisclaimerDialog(onAccept = {}, onDismiss = {})
    }
}

