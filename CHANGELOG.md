# Changelog

All notable changes to LibreSpeedy are documented here.

## [0.4.2] – 2026-05-11

### Public server list and server selection
- Load and display the official [librespeed.org](https://librespeed.org) sponsored public server list via a globe button next to the server URL field.
- Pipeline per load: HTTP fetch → JSON parse → parallel DNS lookup (up to 8 concurrent) → parallel latency probe (up to 5 concurrent). Servers that fail DNS or do not respond to the probe are excluded.
- Servers are sorted by ascending ping and displayed in a `ModalBottomSheet` (`ServerSelectionSheet.kt`) with colour-coded ping badges (≤ 50 ms green / ≤ 150 ms amber / > 150 ms error), a country-flag slot (🌐 placeholder; real emoji flag ready for MaxMind GeoLite2 integration in a future iteration), and a checkmark on the active row.
- Globe button: opens the sheet if a list is cached; triggers a fresh load if not; shows a spinner while loading.
- Selecting a server from the sheet transforms the URL text field in-place: `readOnly = true`, label → "Selected server", leading icon → country flag, trailing icon → × to deselect. No layout shift (no `supportingText`). Deselecting returns the field to normal URL-entry mode.
- Public server selections are **not** persisted to SharedPreferences. The list is fetched fresh each session; persisting the raw URL would cause it to reappear as a confusing plain URL entry on restart.
- Custom endpoint overrides (`dlURL`, `ulURL`, `pingURL`, `getIpURL`) from the public list are fully preserved and passed through to `SpeedTestEngine` at test time via the `preResolvedBackend` parameter — non-standard filenames and absolute cross-domain URLs work correctly.

### DNS resolver and geo-lookup foundation
- `DnsResolver` return type changed from `Boolean` to `List<InetAddress>?`. The first resolved address is stored in `ResolvedServerBackend.resolvedIp` for each server that passes the DNS filter.
- `ResolvedServerBackend` gains two new fields: `resolvedIp: String?` (DNS result, populated now) and `countryCode: String?` (ISO 3166-1 alpha-2, always `null` this release). The `countryFlagEmoji()` function in `ServerSelectionSheet.kt` automatically converts a non-null country code to a flag emoji — no UI change needed when MaxMind is wired up.

### Latency probe accuracy fix
- `Pinger` (used during server list probing) now follows a warmup-then-measure pattern: one unmetered GET establishes the TCP + TLS connection, then a second timed GET on the warm keep-alive socket records the RTT. Previously, a single cold-start request measured 3–4 RTTs (TCP SYN + TLS + HTTP), producing values 3–4× higher than `measurePing()` and making server ranking misleading.

### SpeedTestEngine endpoint pre-resolution
- All public `SpeedTestEngine` methods (`checkReachability`, `fetchIpInfo`, `measurePing`, `measureDownload`, `measureUpload`) accept an optional `preResolvedBackend: ResolvedServerBackend?`. When non-null, endpoint URLs are taken from the pre-resolved backend instead of being re-derived from the raw URL, preserving any custom endpoint overrides.

### Test suite
- Unit test count grew from ~25 to 51.
- New test class: `PublicServerListLoaderTest` — covers JSON parsing, DNS filtering (including `resolvedIp` population), latency probing, mutex serialisation, and error paths.
- New `SpeedTestViewModelTest` cases: public server list loading and sort order, `onPublicServerSelected` (including assertion that `putString` is NOT called), manual URL edit clearing selection, sheet open/dismiss lifecycle.
- `DnsResolver` fakes updated from `() -> Boolean` to `() -> List<InetAddress>?` throughout.

## [0.3.7] – 2026-05-10

- Fix: reduce early bandwidth measurement bump during upload ramp-up
- Bandwidth chart: upload y-axis can be toggled independently from the download y-axis
- AI-assisted development disclosed in About screen and project files

## [0.3.5] – 2026

- Upgrade Android Gradle Plugin to 9.2.1

## [0.3.4] – 2026

- Improved edge-to-edge window inset handling
- Add GitLab for Open Source Program acknowledgment to About screen

## [0.3.3]

- Add Google Play Store link to About screen

## [0.3.1]

- Change app package name to `org.seuffert.librespeedy`
- Add privacy policy

## [0.2.4]

- Custom LibreSpeed backend URL support
- Adaptive upload stream ramp-up
- UI layout fixes

## [0.2.1]

- German and Spanish localization

## [0.2.0]

- About screen

## [0.1.1] – Initial release

- Ping, jitter, download, and upload speed test
- Separate IPv4 and IPv6 test paths
- Live bandwidth chart with adaptive y-axis scaling
- Reachability check before test start
- Automatic test stop on network change


