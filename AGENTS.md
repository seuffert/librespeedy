# AGENTS.md

## Project snapshot
- Single-module Android app: only `:app` is included in `settings.gradle.kts`.
- Stack is Kotlin + Jetpack Compose + Hilt + coroutines + OkHttp; versions live in `gradle/libs.versions.toml`.
- Build targets: `compileSdk = 36`, `targetSdk = 36`, `minSdk = 31` (Android 12+); Gradle runs on JDK 25 while app compilation stays on Java/Kotlin JVM 17 (`app/build.gradle.kts`, `gradle/gradle-daemon-jvm.properties`).
- `README.md` and `LICENSE` (Apache 2.0) are present in the root.
- CI/CD is configured via `.gitlab-ci.yml` using a custom Docker build image.

## Runtime architecture
- App entry is `LibreSpeedyApp` (`@HiltAndroidApp`) plus `MainActivity` (`@AndroidEntryPoint`).
- `MainActivity.kt` is now a thin activity host. UI is split by feature/package: `ui/screen/LibreSpeedyAppRoot.kt` + `ui/screen/SpeedTestScreen.kt`, `ui/about/AboutScreen.kt`, and reusable components in `ui/components/MetricCard.kt`.
- Theme is in `app/src/main/java/org/seuffert/net/librespeedy/ui/theme/` (`Color.kt`, `Theme.kt`, `Type.kt`); `LibreSpeedyTheme` wraps `setContent` in `MainActivity` and supports Material 3 Dynamic Color.
- State flows one way: `SpeedTestViewModel.state: StateFlow<SpeedTestUiState>` → `collectAsStateWithLifecycle()` in `SpeedTestScreen()`.
- `TestPhase` enum values: `IDLE → PING → DOWNLOAD → UPLOAD → DONE`; `isRunning` in the screen is `phase != IDLE && phase != DONE`.
- `SpeedTestViewModel` extends `AndroidViewModel` (not plain `ViewModel`); it persists `serverUrl` in `SharedPreferences`, debounces reachability checks, then runs ping → download → upload sequentially.
- `SpeedTestEngine` is the only networking/service layer; keep HTTP and benchmark logic there rather than in UI code.
- `IpInfo(ip, isp)` and `SpeedTestException` are both defined at the top of `SpeedTestEngine.kt`.

## LibreSpeed integration details
- `SpeedTestEngine.baseUrl()` appends `/backend` unless the user URL already ends with it.
- The app talks directly to LibreSpeed PHP endpoints: `empty.php` for warmup/ping/upload, `garbage.php?ckSize=...` for download streams, and `getIP.php` for IP/ISP info.
- IPv4/IPv6 are separate execution paths: `SpeedTestEngine` builds dedicated clients with custom `Dns` filters (`Inet4Address` / `Inet6Address`), and `SpeedTestScreen()` exposes separate Start buttons.
- Throughput logic is intentionally benchmark-tuned: forced HTTP/1.1, high OkHttp dispatcher limits (`maxRequests=128`, `maxRequestsPerHost=64`), a 64-connection pool, and a `PROTOCOL_OVERHEAD_FACTOR = 1.05` multiplier in `SpeedTestEngine.kt`.
- Stream ramp-up: the first `DOWNLOAD_STREAMS_START = 4` / `UPLOAD_STREAMS_START = 4` streams launch immediately; each additional stream is delayed by `STREAM_SPAWN_DELAY_MS = 1_000L` ms (e.g., stream 5 waits 1 s, stream 6 waits 2 s, up to `DOWNLOAD_STREAMS_MAX = 8` / `UPLOAD_STREAMS_MAX = 4`).
- `SpeedTestUiState` holds both raw and calculated throughput: `rawDownloadMbps`/`rawUploadMbps` are the measured byte rate converted to Mbps; `downloadMbps`/`uploadMbps` are those values multiplied by `PROTOCOL_OVERHEAD_FACTOR`. The UI displays the calculated values; tests assert on both.

## Dependency injection and code conventions
- Hilt uses KSP, not KAPT (`"ksp"(libs.hilt.android.compiler)` / `"ksp"(libs.hilt.compiler)` in `app/build.gradle.kts`).
- Shared networking setup belongs in `app/src/main/java/org/seuffert/net/librespeedy/di/NetworkModule.kt`; `provideOkHttpClient()` disables caching and sets 10s connect / 30s read-write timeouts.
- UI is split into focused files under `ui/screen/`, `ui/about/`, and `ui/components/`; keep new composables in the matching package rather than growing `MainActivity.kt`.
- `MetricCard()` in `ui/components/MetricCard.kt` is the main reusable UI primitive; its progress border is custom-drawn with `Canvas` + `PathEffect` via the private `createRoundedRectPath()` helper in the same file, not stock progress widgets.
- The `AboutScreen` includes acknowledgments for the LibreSpeed project, including their official logo (stored locally as `librespeed_logo.png`) and a link to their GitHub.
- Splash screen is theme-aware (Light/Dark) using the `androidx.core:core-splashscreen` API; background colors are defined in `colors.xml` and overridden in `values-night/themes.xml`.
- User-facing copy is localized at least in `app/src/main/res/values/strings.xml`, `values-de/strings.xml`, and `values-es/strings.xml`; update all three when changing existing strings.

## Verified developer workflows
- Debug APK build: `./gradlew :app:assembleDebug`
- Local JVM tests: `./gradlew :app:testDebugUnitTest`
- Combined smoke check: `./gradlew :app:testDebugUnitTest :app:assembleDebug`
- Automated tests: 11 unit tests covering `SpeedTestEngine` logic (URL normalization, Mbps calculation, JSON parsing) and `SpeedTestViewModel` (state transitions).
- Testing stack: JUnit 4 + MockK + kotlinx-coroutines-test + org.json.

## Practical editing guidance
- When changing test flow, read both `SpeedTestViewModel.kt` and `SpeedTestEngine.kt`; progress text, phase changes, and cancellation are split across both files.
- When changing server URL handling, preserve the `/backend` normalization and the paired IPv4/IPv6 reachability probes from `checkServerUrl()`; the debounce delay is `REACHABILITY_DEBOUNCE_MS = 1_000L` — the spinner only appears *after* this delay, so buttons are disabled-but-visible while the user is still typing.
- When adding dependencies or plugins, wire them through the version catalog first (`gradle/libs.versions.toml`) before editing module build files.
- If you touch Hilt setup, verify all three points together: `LibreSpeedyApp`, `@AndroidEntryPoint` on `MainActivity`, and constructor injection into `SpeedTestViewModel` / `SpeedTestEngine`.
