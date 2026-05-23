package org.seuffert.librespeedy.ui.about

import android.app.LocaleManager
import android.os.Build
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import org.seuffert.librespeedy.R
import org.seuffert.librespeedy.ui.components.LanguagePickerDialog
import org.seuffert.librespeedy.ui.theme.LibreSpeedyTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val packageInfo =
        remember(context) { context.packageManager.getPackageInfo(context.packageName, 0) }
    val versionName = packageInfo.versionName ?: "?"
    val versionCode = packageInfo.longVersionCode
    val buildType = stringResource(R.string.build_type_name)

    // Language picker — API 33+ only (LocaleManager is not available on earlier versions).
    // Use toLanguageTag() (not .language) so that multi-subtag tags like "zh-Hans" are
    // preserved and can be matched against the full BCP 47 tag used in the picker.
    // val + .value instead of var + by avoids the IDE false-positive "Assigned value is never
    // read" warning that fires when a MutableState delegate is mutated inside a lambda.
    val showLanguagePickerState = remember { mutableStateOf(false) }
    val currentLocaleTag =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locale = context.getSystemService(LocaleManager::class.java).applicationLocales[0]
            Log.d(
                "LanguagePicker",
                "applicationLocales[0] = $locale | " +
                    "toLanguageTag=${locale?.toLanguageTag()} | " +
                    "language=${locale?.language} | " +
                    "script=${locale?.script}",
            )
            when {
                locale == null -> ""
                locale.script == "Hans" -> "zh-Hans"
                else -> locale.language
            }.also { tag -> Log.d("LanguagePicker", "resolved currentLocaleTag = \"$tag\"") }
        } else ""
    // Resolve all labels unconditionally so stringResource is not called conditionally.
    val labelSystemDefault = stringResource(R.string.language_system_default)
    val labelEnglish = stringResource(R.string.language_english)
    val labelGerman = stringResource(R.string.language_german)
    val labelSpanish = stringResource(R.string.language_spanish)
    val labelFrench = stringResource(R.string.language_french)
    val labelPortuguese = stringResource(R.string.language_portuguese)
    val labelItalian = stringResource(R.string.language_italian)
    val labelRussian = stringResource(R.string.language_russian)
    val labelChinese = stringResource(R.string.language_chinese)
    val labelJapanese = stringResource(R.string.language_japanese)
    val labelTurkish = stringResource(R.string.language_turkish)
    val currentLanguageLabel =
        when (currentLocaleTag) {
            "en" -> labelEnglish
            "de" -> labelGerman
            "es" -> labelSpanish
            "fr" -> labelFrench
            "pt" -> labelPortuguese
            "it" -> labelItalian
            "ru" -> labelRussian
            "zh-Hans" -> labelChinese
            "ja" -> labelJapanese
            "tr" -> labelTurkish
            else -> labelSystemDefault
        }

    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.about_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.about_back),
                        )
                    }
                },
            )
        }
    ) { padding ->
        val sectionSpacing = 20.dp
        Column(
            modifier =
                Modifier.fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 24.dp)
                    .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.Start,
        ) {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(id = R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.size(48.dp).clip(CircleShape),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.about_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(sectionSpacing))
            AboutSection(title = stringResource(R.string.about_app_info)) {
                AboutInfoRow(stringResource(R.string.about_version_value, versionName, versionCode))
                AboutInfoRow(stringResource(R.string.about_build_type_value, buildType))
                AboutInfoRow(stringResource(R.string.about_package_value, context.packageName))
            }

            // Language section — only shown on API 33+ where LocaleManager is available.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Spacer(Modifier.height(sectionSpacing))
                AboutSection(title = stringResource(R.string.language_title)) {
                    AboutActionRow(
                        label = stringResource(R.string.language_picker_title),
                        subtitle = currentLanguageLabel,
                        leadingIcon = Icons.Outlined.Translate,
                        onClick = { showLanguagePickerState.value = true },
                    )
                }
            }

            Spacer(Modifier.height(sectionSpacing))
            AboutSection(title = stringResource(R.string.about_privacy_title)) {
                Text(
                    text = stringResource(R.string.about_privacy_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(sectionSpacing))
            AboutSection(title = stringResource(R.string.about_links_title)) {
                AboutLinkRow(
                    label = stringResource(R.string.about_source_code),
                    leadingIconRes = R.drawable.ic_gitlab_logo,
                    onClick = { uriHandler.openUri("https://gitlab.com/olidroid/librespeedy") },
                )
                AboutLinkRow(
                    label = stringResource(R.string.about_releases),
                    leadingIconRes = R.drawable.ic_gitlab_logo,
                    onClick = {
                        uriHandler.openUri("https://gitlab.com/olidroid/librespeedy/-/releases")
                    },
                )
                AboutLinkRow(
                    label = stringResource(R.string.about_report_issue),
                    leadingIconRes = R.drawable.ic_gitlab_logo,
                    onClick = {
                        uriHandler.openUri("https://gitlab.com/olidroid/librespeedy/-/issues")
                    },
                )
                AboutLinkRow(
                    label = stringResource(R.string.about_google_play),
                    leadingIconRes = R.drawable.play_logo,
                    onClick = {
                        uriHandler.openUri(
                            "https://play.google.com/store/apps/details?id=org.seuffert.librespeedy"
                        )
                    },
                )
            }

            Spacer(Modifier.height(sectionSpacing))
            AboutSection(title = stringResource(R.string.about_license_title)) {
                AboutLinkRow(
                    label = stringResource(R.string.about_license_name),
                    leadingIconRes = R.drawable.apache_oakleaf_logo,
                    onClick = { uriHandler.openUri("https://www.apache.org/licenses/LICENSE-2.0") },
                )
            }

            Spacer(Modifier.height(sectionSpacing))
            AboutSection(title = stringResource(R.string.about_ack_title)) {
                Text(
                    text = stringResource(R.string.about_ack_librespeed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.about_ack_gitlab),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.about_ack_dbip),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors =
                        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.librespeed_logo),
                            contentDescription = stringResource(R.string.about_librespeed_logo),
                            modifier = Modifier.height(48.dp).fillMaxWidth(),
                            contentScale = ContentScale.Fit,
                        )
                    }
                }
                AboutLinkRow(
                    label = stringResource(R.string.about_librespeed_github),
                    onClick = { uriHandler.openUri("https://github.com/librespeed") },
                )
                AboutLinkRow(
                    label = stringResource(R.string.about_gitlab_oss_program),
                    leadingIconRes = R.drawable.ic_gitlab_logo,
                    onClick = {
                        uriHandler.openUri("https://about.gitlab.com/solutions/open-source/")
                    },
                )
                AboutLinkRow(
                    label = stringResource(R.string.about_dbip_link),
                    onClick = { uriHandler.openUri("https://db-ip.com") },
                )
            }

            Spacer(Modifier.height(sectionSpacing))
            AboutSection(title = stringResource(R.string.about_ack_ai_section_title)) {
                Text(
                    text = stringResource(R.string.about_ack_ai),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showLanguagePickerState.value && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        LanguagePickerDialog(
            currentTag = currentLocaleTag,
            onDismiss = { showLanguagePickerState.value = false },
        )
    }
}

@Preview(showBackground = true)
@Composable
fun AboutScreenPreview() {
    LibreSpeedyTheme { AboutScreen(onBack = {}) }
}

@Composable
private fun AboutSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(8.dp))
    Column(content = content)
}

@Composable
private fun AboutInfoRow(value: String) {
    Text(
        text = value,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(vertical = 2.dp),
    )
}

@Composable
private fun AboutLinkRow(label: String, onClick: () -> Unit, leadingIconRes: Int? = null) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (leadingIconRes != null) {
                Image(
                    painter = painterResource(id = leadingIconRes),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
        }
    }
}

/**
 * A card row that triggers an in-app action (e.g. opening a dialog) rather than navigating to a
 * URL. Uses an [ImageVector] as the leading icon and shows an optional [subtitle] below the label.
 */
@Composable
private fun AboutActionRow(
    label: String,
    leadingIcon: ImageVector,
    onClick: () -> Unit,
    subtitle: String? = null,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = label, style = MaterialTheme.typography.bodyMedium)
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
