# AGENTS.md

## Project snapshot
- Single-module Android app: only `:app` is included in `settings.gradle.kts`.
- Stack is Kotlin + Jetpack Compose + Hilt + coroutines + OkHttp; versions live in `gradle/libs.versions.toml`.
- Build targets: `compileSdk = 36`, `targetSdk = 36`, `minSdk = 31` (Android 12+); Gradle runs on JDK 25 while app compilation stays on Java/Kotlin JVM 17 (`app/build.gradle.kts`, `gradle/gradle-daemon-jvm.properties`).
- `README.md` and `LICENSE` (Apache 2.0) are present in the root.
- CI/CD is configured via `.gitlab-ci.yml` using a custom Docker build image.

## Runtime architecture
- App entry is `LibreSpeedyApp` (`@HiltAndroidApp`) plus `MainActivity` (`@AndroidEntryPoint`).
- UI, screen layout, and custom drawing all currently live in `app/src/main/java/org/seuffert/net/librespeedy/MainActivity.kt`; `SpeedTestScreen()` is the top-level Compose screen.
- State flows one way: `SpeedTestViewModel.state: StateFlow<SpeedTestUiState>` → `collectAsStateWithLifecycle()` in `SpeedTestScreen()`.
- `SpeedTestViewModel` persists `serverUrl` in `SharedPreferences`, debounces reachability checks, then runs ping → download → upload sequentially.
- `SpeedTestEngine` is the only networking/service layer; keep HTTP and benchmark logic there rather than in UI code.

## LibreSpeed integration details
- `SpeedTestEngine.baseUrl()` appends `/backend` unless the user URL already ends with it.
- The app talks directly to LibreSpeed PHP endpoints: `empty.php` for warmup/ping/upload, `garbage.php?ckSize=...` for download streams, and `getIP.php` for IP/ISP info.
- IPv4/IPv6 are separate execution paths: `SpeedTestEngine` builds dedicated clients with custom `Dns` filters (`Inet4Address` / `Inet6Address`), and `SpeedTestScreen()` exposes separate Start buttons.
- Throughput logic is intentionally benchmark-tuned: forced HTTP/1.1, high OkHttp dispatcher limits, a large connection pool, delayed stream ramp-up, and a `PROTOCOL_OVERHEAD_FACTOR` multiplier in `SpeedTestEngine.kt`.

## Dependency injection and code conventions
- Hilt uses KSP, not KAPT (`"ksp"(libs.hilt.android.compiler)` / `"ksp"(libs.hilt.compiler)` in `app/build.gradle.kts`).
- Shared networking setup belongs in `app/src/main/java/org/seuffert/net/librespeedy/di/NetworkModule.kt`; `provideOkHttpClient()` disables caching and sets 10s connect / 30s read-write timeouts.
- This project has not yet split UI into feature packages; prefer minimal edits that match the current flat structure unless you are intentionally refactoring.
- `MetricCard()` in `MainActivity.kt` is the main reusable UI primitive; its progress border is custom-drawn with `Canvas` + `PathEffect`, not stock progress widgets.
- User-facing copy is localized at least in `app/src/main/res/values/strings.xml`, `values-de/strings.xml`, and `values-es/strings.xml`; update all three when changing existing strings.

## Verified developer workflows
- Debug APK build: `./gradlew :app:assembleDebug`
- Local JVM tests: `./gradlew :app:testDebugUnitTest`
- Combined smoke check: `./gradlew :app:testDebugUnitTest :app:assembleDebug`
- Automated tests: 8 unit tests covering `SpeedTestEngine` logic (URL normalization, Mbps calculation, JSON parsing) and `SpeedTestViewModel` (state transitions).
- Testing stack: JUnit 4 + MockK + kotlinx-coroutines-test + org.json.

## Practical editing guidance
- When changing test flow, read both `SpeedTestViewModel.kt` and `SpeedTestEngine.kt`; progress text, phase changes, and cancellation are split across both files.
- When changing server URL handling, preserve the `/backend` normalization and the paired IPv4/IPv6 reachability probes from `checkServerUrl()`.
- When adding dependencies or plugins, wire them through the version catalog first (`gradle/libs.versions.toml`) before editing module build files.
- If you touch Hilt setup, verify all three points together: `LibreSpeedyApp`, `@AndroidEntryPoint` on `MainActivity`, and constructor injection into `SpeedTestViewModel` / `SpeedTestEngine`.
