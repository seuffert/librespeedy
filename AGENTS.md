# AGENTS.md

## Scope and purpose
- This file is a contributor and coding-agent guide for this repository.
- Keep it practical and architecture-focused; do not duplicate long-form user docs from `README.md`.

## Project snapshot
- Single-module Android app (`:app` only in `settings.gradle.kts`).
- Stack: Kotlin, Jetpack Compose, Hilt (KSP), coroutines, OkHttp.
- SDK targets: `compileSdk = 36`, `targetSdk = 36`, `minSdk = 31`.
- Toolchain split: Gradle on JDK 25, app bytecode on JVM 17.
- CI/CD: GitLab pipeline in `.gitlab-ci.yml` with custom Docker image (`ci/build-env/`).

## Runtime architecture
- Entry points: `LibreSpeedyApp` (`@HiltAndroidApp`) and `MainActivity` (`@AndroidEntryPoint`).
- `MainActivity` is intentionally thin; primary app UI lives in `ui/screen/LibreSpeedyAppRoot.kt` and `ui/screen/SpeedTestScreen.kt`.
- `SpeedTestViewModel` orchestrates flow and state; `SpeedTestEngine` owns all network + benchmark logic.
- One-way state flow: `SpeedTestViewModel.state` -> `collectAsStateWithLifecycle()` in Compose UI.
- Test phases: `IDLE -> PING -> DOWNLOAD -> UPLOAD -> DONE`.

## LibreSpeed integration details
- URL normalization is centralized in `SpeedTestEngine.baseUrl()` and appends `/backend` when needed.
- Endpoints used:
  - `empty.php` for warmup, ping, upload
  - `garbage.php?ckSize=...` for download
  - `getIP.php` for IP/ISP data
- IPv4/IPv6 paths are independent via dedicated OkHttp clients with DNS filtering.

## Throughput and measurement behavior
- HTTP layer is benchmark-tuned (forced HTTP/1.1, elevated dispatcher limits, large connection pool).
- `PROTOCOL_OVERHEAD_FACTOR = 1.05` is applied to calculated throughput values.
- Download starts with `DOWNLOAD_STREAMS_START = 4`, ramps to `DOWNLOAD_STREAMS_MAX = 8` with `STREAM_SPAWN_DELAY_MS = 1000`.
- Upload starts with `UPLOAD_STREAMS_START = 1`, then doubles active streams only when all active streams produce throughput, up to `UPLOAD_STREAMS_MAX = 4`.
- Upload warmup:
  - max warmup window `UPLOAD_WARMUP_MAX_MS = 5000`
  - warmup is skipped early when measured throughput exceeds `UPLOAD_WARMUP_SKIP_MBPS = 1.0`
  - warmup is excluded from measured upload duration and upload chart samples

## UI and UX conventions
- Keep composables grouped by package (`ui/screen/`, `ui/components/`, `ui/about/`).
- `MetricCard()` in `ui/components/MetricCard.kt` is the core reusable metric primitive.
- Bandwidth chart in `ui/components/SpeedBandwidthChart.kt` uses stepped y-axis scaling:
  - up to 100 Mbps: steps of 10
  - above 100: steps of 20
  - above 200: steps of 25
  - above 500: steps of 50
- User-facing strings must stay localized in:
  - `app/src/main/res/values/strings.xml`
  - `app/src/main/res/values-de/strings.xml`
  - `app/src/main/res/values-es/strings.xml`

## Connectivity change handling
- `SpeedTestViewModel` registers `ConnectivityManager.registerDefaultNetworkCallback`.
- App reacts to real network transitions (`onAvailable`/`onLost`) by:
  - stopping active tests
  - showing network-change status text
  - running the existing debounced reachability check (`REACHABILITY_DEBOUNCE_MS = 1000`)
- Capability-only callback churn should not cancel tests.

## Dependency injection and build conventions
- Hilt uses KSP (`ksp(libs.hilt.android.compiler)`, `ksp(libs.hilt.compiler)`), not KAPT.
- Shared OkHttp configuration belongs in `di/NetworkModule.kt`.
- Add new deps through `gradle/libs.versions.toml` first, then reference aliases in module build files.

## Verified workflows
- Debug APK: `./gradlew :app:assembleDebug`
- Unit tests: `./gradlew :app:testDebugUnitTest`
- Smoke check: `./gradlew :app:testDebugUnitTest :app:assembleDebug`
- Current unit test suite size is around low-20s and covers engine/viewmodel behavior.

## Editing checklist for contributors/agents
- If you touch benchmark logic, review both `SpeedTestEngine.kt` and `SpeedTestViewModel.kt`.
- If you touch reachability or URL handling, preserve debounce and dual-stack probes.
- If you touch DI setup, verify:
  - `LibreSpeedyApp`
  - `@AndroidEntryPoint` on `MainActivity`
  - constructor injection in `SpeedTestViewModel` and `SpeedTestEngine`
- After non-trivial changes, run the smoke check command before finalizing.
