# Changelog

All notable changes to LibreSpeedy are documented here.

## [Unreleased]

### Fixes
- Normalize locale tag matching via language and script (instead of raw `toLanguageTag()`) and disable Google Play Store language splits to ensure reliable in-app language switching in release builds
- Preserve exception causes by properly chaining them in `SpeedTestException` wrapping sites
- Format `SpeedTestException` throw in `PublicServerListLoader` to satisfy ktfmt line-length rules

### Build & Quality Tooling
- Upgrade Gradle to version 9.5.1
- Suppress `@Incubating` Gradle API warnings in build scripts
- Add Spotless integration (using ktfmt 0.54 and Kotlinlang style) for automated Kotlin and Gradle formatting
- Add Detekt 2.0.0-alpha.3, enforce `allWarningsAsErrors = true`, and harden Android Lint rules
- Update `json` dependency to version `"20260522"`

### Documentation
- Document R8/ProGuard release-build pitfalls in `AGENTS.md`

## [0.5.1] – 2026-05-23

- Fix: add ProGuard keep rules for `com.maxmind.db` so R8 no longer strips the MMDB reader in release builds, restoring country flags for servers and the IP card

## [0.5.0] – 2026-05-19

- Country flags for public servers in the server-selection sheet, resolved offline via the bundled DB-IP Country Lite MMDB database (`com.maxmind.db:maxmind-db`); IPv4 preferred over IPv6 for lookup
- Country flag shown next to the card title in the "Your Current IPs" card, derived from the device's active IPv4 address (falls back to IPv6 if no IPv4 is available)
- IP card renamed from "IP Information" to "Your Current IPs" across all 10 supported locales
- DB-IP attribution added to the About screen (CC BY 4.0 compliance)

## [0.4.6] – 2026-05-18

- Server URL history: the last 5 manually entered URLs that passed a reachability check are stored and offered in a dropdown when the URL field is focused; public server selections are never stored in history
- Fix: language picker now calls `recreate()` immediately on selection, eliminating a brief flash of the old locale between dialog dismissal and Activity recreation
- Fix: bandwidth chart sync mode now uses `max(download, upload)` as the shared y-axis ceiling instead of always anchoring to the download maximum

## [0.4.5] – 2026-05-15

- In-app language switcher in the About screen (Android 13+); supports English, German, Spanish, French, Portuguese, Italian, Russian, Chinese (Simplified), Japanese, and Turkish
- Language picker uses Unicode flag emoji and the system `LocaleManager` API — no extra dependencies required

## [0.4.4] – 2026-05-14

- First-run getting-started help dialog; re-openable at any time via the ? icon in the top app bar
- Copy IP address to clipboard by tapping the IP information card
- Simplified stop button label to prevent text wrapping on narrow screens
- Globe button aligned to the same vertical column as the top app bar action icons

## [0.4.3] – 2026-05-14

- Bandwidth chart: show empty-state overlay with title and download/upload legend before the first test
- Show one-time disclaimer before loading the public server list for the first time

## [0.4.2] – 2026-05-11

- Added official public server list selection via globe button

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
