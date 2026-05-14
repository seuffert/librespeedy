package org.seuffert.librespeedy.ui.components

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.seuffert.librespeedy.R

/**
 * A dialog that lets the user pick an in-app language override using the Android 13+
 * [LocaleManager] API. The system-default entry (empty tag) clears any previous override and
 * restores the device language. Selecting a locale triggers an automatic Activity recreation
 * via the OS, so no explicit recreate() call is needed here.
 *
 * Guard all call sites with [Build.VERSION.SDK_INT] >= [Build.VERSION_CODES.TIRAMISU].
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
fun LanguagePickerDialog(
    currentTag: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current

    data class LangOption(val tag: String, val flag: String, val label: String)

    val options = listOf(
        LangOption("", "🌐", stringResource(R.string.language_system_default)),
        LangOption("en", "🇬🇧", stringResource(R.string.language_english)),
        LangOption("de", "🇩🇪", stringResource(R.string.language_german)),
        LangOption("es", "🇪🇸", stringResource(R.string.language_spanish)),
        LangOption("fr", "🇫🇷", stringResource(R.string.language_french)),
        LangOption("pt", "🇧🇷", stringResource(R.string.language_portuguese)),
        LangOption("it", "🇮🇹", stringResource(R.string.language_italian)),
        LangOption("ru", "🇷🇺", stringResource(R.string.language_russian)),
        LangOption("zh-Hans", "🇨🇳", stringResource(R.string.language_chinese)),
        LangOption("ja", "🇯🇵", stringResource(R.string.language_japanese)),
        LangOption("tr", "🇹🇷", stringResource(R.string.language_turkish)),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.language_picker_title)) },
        text = {
            Column {
                options.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = currentTag == option.tag,
                                onClick = {
                                    val localeManager =
                                        context.getSystemService(LocaleManager::class.java)
                                    localeManager.applicationLocales =
                                        if (option.tag.isEmpty()) {
                                            LocaleList.getEmptyLocaleList()
                                        } else {
                                            LocaleList.forLanguageTags(option.tag)
                                        }
                                    onDismiss()
                                },
                                role = Role.RadioButton,
                            )
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = currentTag == option.tag,
                            onClick = null,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = option.flag,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        },
        // Selection itself closes the dialog; the dismiss button is a safety exit.
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

