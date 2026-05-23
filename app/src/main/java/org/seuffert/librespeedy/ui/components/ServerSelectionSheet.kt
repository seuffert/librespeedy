package org.seuffert.librespeedy.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.seuffert.librespeedy.R
import org.seuffert.librespeedy.ResolvedServerBackend
import org.seuffert.librespeedy.ServerBackendResolver
import org.seuffert.librespeedy.ui.theme.LibreSpeedyTheme

// ─────────────────────────────────────────────────────────────────────────────
// Public surface
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Bottom sheet that presents the loaded public LibreSpeed server list sorted by latency and allows
 * the user to pick one.
 *
 * Visibility is controlled by the caller via [isVisible]; call [onDismiss] to close
 * programmatically (e.g. swipe-to-dismiss, back gesture).
 *
 * Each row shows:
 * - A flag emoji derived from [ResolvedServerBackend.countryCode] via [countryFlagEmoji], or "🌐"
 *   as a placeholder if the country code is not yet known. [ResolvedServerBackend.countryCode] is
 *   populated from the bundled DB-IP database during the public server list load.
 * - Server name, hostname, and optional sponsor name.
 * - A colour-coded ping badge (green ≤ 50 ms / secondary ≤ 150 ms / error > 150 ms).
 * - A checkmark on the currently selected server.
 *
 * @param servers The latency-sorted list to display. Must not be empty when shown.
 * @param selectedServer The currently active server, used to highlight its row.
 * @param isVisible When `false` the composable emits nothing.
 * @param onServerSelected Called with the chosen [ResolvedServerBackend] when the user taps a row.
 * @param onDismiss Called when the sheet is dismissed without a selection.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerSelectionSheet(
    servers: List<ResolvedServerBackend>,
    selectedServer: ResolvedServerBackend?,
    isVisible: Boolean,
    onServerSelected: (ResolvedServerBackend) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!isVisible) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        ServerSelectionSheetContent(
            servers = servers,
            selectedServer = selectedServer,
            onServerSelected = onServerSelected,
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Internal sheet content (extracted for preview-ability)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun ServerSelectionSheetContent(
    servers: List<ResolvedServerBackend>,
    selectedServer: ResolvedServerBackend?,
    onServerSelected: (ResolvedServerBackend) -> Unit,
) {
    Column {
        // ── Header ───────────────────────────────────────────────────────────
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text(
                text = stringResource(R.string.server_list_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.server_list_subtitle, servers.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
        }

        // ── Server rows ───────────────────────────────────────────────────────
        LazyColumn {
            items(servers, key = { it.id ?: it.rawBaseUrl }) { server ->
                ServerListItem(
                    server = server,
                    isSelected = server == selectedServer,
                    onClick = { onServerSelected(server) },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = 20.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
            }
            // Bottom padding so the last item clears the navigation bar.
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Server row
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Single row in the server list.
 *
 * Layout:
 * ```
 * [flag/🌐]  Server Name (bold)                    [ping badge] [✓]
 *             speed.host.example.com
 *             Sponsor Name  (optional)
 * ```
 *
 * The flag column is deliberately kept at a fixed width so all text columns align regardless of
 * flag width differences between emoji/placeholder.
 */
@Composable
private fun ServerListItem(
    server: ResolvedServerBackend,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ── Flag / country placeholder ────────────────────────────────────────
        // countryFlagEmoji() returns the real flag emoji when countryCode is non-null
        // (populated from the bundled DB-IP database), or falls back to "🌐".
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(32.dp)) {
            Text(text = countryFlagEmoji(server.countryCode), fontSize = 22.sp)
        }

        // ── Name / host / sponsor ─────────────────────────────────────────────
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = server.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = server.baseUrl.host,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!server.sponsorName.isNullOrBlank()) {
                Text(
                    text = server.sponsorName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // ── Ping badge ────────────────────────────────────────────────────────
        server.pingMs?.let { PingBadge(pingMs = it) }

        // ── Selection checkmark ───────────────────────────────────────────────
        if (isSelected) {
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Ping badge
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Small rounded chip showing the round-trip time [pingMs].
 *
 * Colour semantics (derived from the Material 3 colour scheme so they adapt to light/dark mode
 * automatically):
 * - **≤ 50 ms** → `primaryContainer` / `onPrimaryContainer` — clearly low latency.
 * - **51–150 ms** → `secondaryContainer` / `onSecondaryContainer` — acceptable.
 * - **> 150 ms** → `errorContainer` / `onErrorContainer` — notably high latency.
 */
@Composable
private fun PingBadge(pingMs: Long) {
    val (background, foreground) =
        when {
            pingMs <= 50L ->
                MaterialTheme.colorScheme.primaryContainer to
                    MaterialTheme.colorScheme.onPrimaryContainer
            pingMs <= 150L ->
                MaterialTheme.colorScheme.secondaryContainer to
                    MaterialTheme.colorScheme.onSecondaryContainer
            else ->
                MaterialTheme.colorScheme.errorContainer to
                    MaterialTheme.colorScheme.onErrorContainer
        }

    Surface(shape = RoundedCornerShape(8.dp), color = background, contentColor = foreground) {
        Text(
            text = stringResource(R.string.server_list_item_ping_ms, pingMs),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Country flag helper
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Converts an ISO 3166-1 alpha-2 [countryCode] (e.g. "DE", "US") to the corresponding regional
 * indicator symbol emoji pair (🇩🇪, 🇺🇸, …).
 *
 * Returns "🌐" when [countryCode] is `null`, blank, or not exactly two ASCII letters — this serves
 * as the fallback for custom servers or IPs not found in the DB-IP database.
 *
 * Regional indicator symbols are consecutive Unicode code points starting at U+1F1E6 (🇦). A
 * two-letter country code maps directly by adding the offset `0x1F1E6 - 'A'.code` to each letter's
 * code point.
 *
 * [ResolvedServerBackend.countryCode] is populated from the bundled DB-IP Country Lite database
 * during public server list loading; when non-null this function automatically produces the real
 * flag without any further UI changes.
 */
fun countryFlagEmoji(countryCode: String?): String {
    if (countryCode.isNullOrBlank() || countryCode.length != 2) return "🌐"
    val upper = countryCode.uppercase()
    if (!upper.all { it in 'A'..'Z' }) return "🌐"
    val base = 0x1F1E6 - 'A'.code
    return upper.map { ch -> String(Character.toChars(ch.code + base)) }.joinToString("")
}

// ─────────────────────────────────────────────────────────────────────────────
// Previews
// ─────────────────────────────────────────────────────────────────────────────

@Preview(showBackground = true, widthDp = 411)
@Composable
private fun ServerSelectionSheetPreview() {
    LibreSpeedyTheme {
        val servers =
            listOf(
                ServerBackendResolver.resolve(
                        name = "Amsterdam, Netherlands (Clouvider)",
                        rawBaseUrl = "https://ams.speedtest.clouvider.net/backend",
                        id = 51,
                        sponsorName = "Clouvider",
                        sponsorURL = "https://www.clouvider.co.uk/",
                    )
                    .copy(pingMs = 12L, resolvedIp = "93.184.216.34", countryCode = "NL"),
                ServerBackendResolver.resolve(
                        name = "Frankfurt, Germany (23M)",
                        rawBaseUrl = "https://speed.fra23m.de/backend",
                        id = 77,
                        sponsorName = "23M GmbH",
                        sponsorURL = null,
                    )
                    .copy(pingMs = 28L, resolvedIp = "185.216.32.1"),
                ServerBackendResolver.resolve(
                        name = "New York, USA (Sharktech)",
                        rawBaseUrl = "https://nyspeed.sharktech.net/backend",
                        id = 94,
                        sponsorName = "Sharktech",
                    )
                    .copy(pingMs = 95L),
                ServerBackendResolver.resolve(
                        name = "Sydney, Australia",
                        rawBaseUrl = "https://speedtest.syd.example.com/backend",
                        id = 120,
                        sponsorName = null,
                    )
                    .copy(pingMs = 210L),
            )
        ServerSelectionSheetContent(
            servers = servers,
            selectedServer = servers[1],
            onServerSelected = {},
        )
    }
}
