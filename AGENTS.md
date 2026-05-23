# AGENTS.md

## Scope and purpose
- This file is a contributor and coding-agent guide for this repository.
- Keep it practical and architecture-focused; do not duplicate long-form user docs from `README.md`.

## Project snapshot
- Single-module Android app (`:app` only in `settings.gradle.kts`).
- Stack: Kotlin, Jetpack Compose, Hilt (KSP), coroutines, OkHttp, MaxMind DB Reader (`com.maxmind.db:maxmind-db`).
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
- URL normalization and endpoint resolution are centralized in `ServerBackendResolver` (`ServerBackend.kt`). It validates the scheme, appends `/backend` when missing, and produces a `ResolvedServerBackend` with pre-computed URLs for all four endpoints. Per-endpoint overrides (relative or absolute) are supported via `ServerEndpointOverrides`. `SpeedTestEngine.baseUrl()` is a thin wrapper around it used in tests.
- Endpoints used:
  - `empty.php` for warmup, ping, upload
  - `garbage.php?ckSize=...` for download
  - `getIP.php` for IP/ISP data
- IPv4/IPv6 paths are independent via dedicated OkHttp clients with DNS filtering.

## Public server list
- `PublicServerListLoader` fetches the official list from `https://librespeed.org/backend-servers/servers.php`.
- Load pipeline: HTTP GET → JSON parse → parallel DNS filter (`DNS_CONCURRENCY = 8`) → **country enrichment** (offline DB-IP lookup) → parallel latency probe (`PING_CONCURRENCY = 5`). Servers failing DNS or latency steps are excluded.
- `DnsResolver` is a `fun interface` injected via Hilt. Production implementation: `InetAddress.getAllByName(hostname).toList()`. Returns `List<InetAddress>?` (null = failed). The first resolved address is stored as `ResolvedServerBackend.resolvedIp` — **IPv4 preferred over IPv6** (selects the first `Inet4Address`; falls back to IPv6 only if no IPv4 is available). This IP is then fed to `CountryLookupRepository` to populate `ResolvedServerBackend.countryCode`.
- `Pinger` is a `fun interface` injected via Hilt. Production implementation in `di/NetworkModule.kt` uses a dedicated `OkHttpClient` with 3 s connect/read, 4 s call timeout. **Warmup-then-measure pattern**: one unmetered GET establishes TCP + TLS; a second timed GET on the warm keep-alive socket records the RTT. This yields values comparable to `measurePing()` (not 3–4× inflated by handshake overhead).
- `CountryLookupRepository` is a `@Singleton` Hilt component. It opens `assets/dbip-country.mmdb` (DB-IP Country Lite, CC BY 4.0) lazily on first use via `com.maxmind.db:maxmind-db` and exposes `lookupCountry(ip: String?): String?` returning an ISO 3166-1 alpha-2 code. No Jackson dependency; the MMDB reader returns plain `Map<String, Any?>`. Returns `null` gracefully for private/reserved ranges or if the asset is unavailable.
- `ResolvedServerBackend` carries two geo-lookup fields: `resolvedIp: String?` (populated after DNS filter, IPv4 preferred) and `countryCode: String?` (populated by `CountryLookupRepository` after DNS filter). `countryFlagEmoji(countryCode)` in `ServerSelectionSheet.kt` converts a non-null ISO 3166-1 alpha-2 code to a flag emoji; falls back to "🌐" when null.
- All `SpeedTestEngine` public methods accept `preResolvedBackend: ResolvedServerBackend?`. When non-null the backend is used as-is, preserving any custom endpoint overrides (`dlURL`, `ulURL`, `pingURL`, `getIpURL`) from the public list. Never re-resolve from the raw URL when a `ResolvedServerBackend` is already available.
- `SpeedTestViewModel` stores `publicServerList`, `selectedPublicServer`, `isServerListSheetOpen`, `serverUrlHistory`, and `ipCountryCode` in `SpeedTestUiState`. Public server selections are **not** persisted to `SharedPreferences` — the list is fetched fresh each session; the `ResolvedServerBackend` cannot be reconstructed from the URL alone. `serverUrlHistory` (last 5 manually entered URLs that passed a reachability check, LRU order) **is** persisted under `PREFS_KEY_SERVER_HISTORY = "server_url_history"` as a newline-separated string.

## Server selection UI conventions
- Server list is rendered as a `ModalBottomSheet` (`ui/components/ServerSelectionSheet.kt`), sorted ascending by `pingMs`.
- Ping badge colours: ≤ 50 ms → `MaterialTheme.colorScheme.primary` (green in default theme) / ≤ 150 ms → secondary / > 150 ms → error.
- Leading slot per row: `countryFlagEmoji(server.countryCode)` — shows the real country flag when `countryCode` is non-null (populated from the bundled DB-IP database), falls back to "🌐" otherwise.
- When a public server is selected the URL `OutlinedTextField` transforms in-place (`readOnly = true`, label = "Selected server", leading icon = flag, trailing icon = ×). No `supportingText` — avoids layout shift. Tapping × calls `onServerUrlChange("")` which clears `selectedPublicServer` via existing ViewModel logic.

## Throughput and measurement behavior
- HTTP layer is benchmark-tuned (forced HTTP/1.1, elevated dispatcher limits, large connection pool).
- `PROTOCOL_OVERHEAD_FACTOR = 1.05` is applied to calculated throughput values.
- Download starts with `DOWNLOAD_STREAMS_START = 4`, ramps to `DOWNLOAD_STREAMS_MAX = 8` with `STREAM_SPAWN_DELAY_MS = 1000`.
- Upload starts with `UPLOAD_STREAMS_START = 1`, then doubles active streams only when all active streams produce throughput, up to `UPLOAD_STREAMS_MAX = 4`.
- Upload warmup and ramp-exclusion pipeline (all three stages report `isWarmup = true` to the UI):
  1. **Warmup** — bytes flow but are not counted. Ends early when interval throughput exceeds `UPLOAD_WARMUP_SKIP_MBPS = 1.0`, or hard-capped at `UPLOAD_WARMUP_MAX_MS = 5000`.
  2. **Ramp exclusion** — an additional `UPLOAD_RAMP_EXCLUSION_MS = 1500` ms after the warmup condition fires, allowing TCP slow-start to reach steady state and the OS send-buffer fill burst to drain before the measurement baseline is captured.
  3. **Measurement** — `metricStartBytes` / `metricStartTime` are snapped here; the hard deadline is `warmupDeadline + UPLOAD_RAMP_EXCLUSION_MS + durationSeconds * 1000` to preserve the full measurement window in the worst case.
- Per-stream byte budget: the first `UPLOAD_STREAM_WARMUP_BYTES = 256 * 1024` bytes written by each stream are discarded from `totalBytes` before they are counted. This neutralises the initial OS send-buffer fill burst for streams that activate during the measurement phase (adaptive ramp-up, streams 2 and 4). Streams that consume their budget before the baseline is captured are doubly excluded.
- Upload chart samples use an EMA of per-500ms interval Mbps (`UPLOAD_EMA_ALPHA = 0.35`), seeded only after the measurement baseline is captured. The `onProgress` callback carries both the stable cumulative `calculatedMbps` (used for the metric card) and the EMA-smoothed `intervalChartMbps` (used for chart samples). The final returned value is always the cumulative average.

## UI and UX conventions
- Keep composables grouped by package (`ui/screen/`, `ui/components/`, `ui/about/`).
- `MetricCard()` in `ui/components/MetricCard.kt` is the core reusable metric primitive.
- `HelpDialog` in `ui/components/HelpDialog.kt` is the getting-started onboarding dialog. Auto-shown on first launch via `isHelpDialogOpen` in `SpeedTestUiState`; persisted with `PREFS_KEY_HELP_SHOWN = "help_shown"` in `SpeedTestViewModel`. Re-openable via the ? icon (`Icons.AutoMirrored.Outlined.HelpOutline`) in the top app bar. Pref is written on explicit dismiss only — force-quitting before "Got it" causes it to reappear on next launch.
- `LanguagePickerDialog` in `ui/components/LanguagePickerDialog.kt` provides the in-app language switcher. Uses `android.app.LocaleManager` (API 33+, `@RequiresApi(33)`); call sites in `AboutScreen.kt` are guarded by `Build.VERSION.SDK_INT >= TIRAMISU`. Current locale is read via `applicationLocales[0]?.toLanguageTag()` — use `toLanguageTag()`, **not** `.language`, because Chinese Simplified is identified by the multi-subtag BCP 47 tag `zh-Hans`.
- Bandwidth chart in `ui/components/SpeedBandwidthChart.kt` uses stepped y-axis scaling:
  - up to 100 Mbps: steps of 10
  - above 100: steps of 20
  - above 200: steps of 25
  - above 500: steps of 50
- User-facing strings must stay localized in:
  - `app/src/main/res/values/strings.xml` (English — default)
  - `app/src/main/res/values-de/strings.xml` (German)
  - `app/src/main/res/values-es/strings.xml` (Spanish)
  - `app/src/main/res/values-fr/strings.xml` (French)
  - `app/src/main/res/values-pt/strings.xml` (Portuguese)
  - `app/src/main/res/values-it/strings.xml` (Italian)
  - `app/src/main/res/values-ru/strings.xml` (Russian)
  - `app/src/main/res/values-b+zh+Hans/strings.xml` (Chinese Simplified — BCP 47 qualifier)
  - `app/src/main/res/values-ja/strings.xml` (Japanese)
  - `app/src/main/res/values-tr/strings.xml` (Turkish)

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
- Static analysis: `./gradlew spotlessCheck detekt lintDebug`
- Refresh detekt baseline (after intentional changes): `./gradlew :app:detektBaseline`
- Refresh lint baseline (after intentional changes): `./gradlew :app:updateLintBaseline`
- Current unit test suite size is **57** and covers engine, viewmodel, public server list loader behaviour, the public server disclaimer acknowledgement flow, and the getting-started help dialog flow.

## Editing checklist for contributors/agents
- NEVER commit secrets, API keys, or sensitive information to the repository. If you need to use such information, use environment variables or secure vaults and ensure they are not hardcoded in the codebase. Always follow security best practices when handling sensitive data.
- When you have a finished plan to make code changes, ask me first to execute the plan, providing a short summary what your changes will include. You may always discuss code concepts, architecture, and design patterns in detail. If you do generate code, make sure it is well-documented, follows best practices, and is relevant to the question at hand. Always explain your code and the reasoning behind it.
- Static analysis gate: **spotlessCheck → detekt → lintDebug** must all pass before merging. `detekt` uses `dev.detekt` plugin v2.0.0-alpha.3 (JDK-25 compatible). Baselines live at `app/config/detekt/baseline.xml` (detekt) and `app/lint-baseline.xml` (lint). Refresh them with the commands above when intentional changes are needed.
- Kotlin compiler warnings are errors (`allWarningsAsErrors = true`). Fix warnings; do not suppress them without justification.
- If you touch benchmark logic, review both `SpeedTestEngine.kt` and `SpeedTestViewModel.kt`. The benchmark constants in `SpeedTestEngine.Companion` (`PROTOCOL_OVERHEAD_FACTOR`, stream counts, timing values, warmup thresholds, `UPLOAD_RAMP_EXCLUSION_MS`, `UPLOAD_STREAM_WARMUP_BYTES`, `UPLOAD_EMA_ALPHA`) are empirically tuned — do not modify them without explicit instruction and justification.
- If you touch reachability or URL handling, preserve debounce and dual-stack probes. URL normalization and endpoint logic lives in `ServerBackend.kt`, not in `SpeedTestEngine`. `saveUrlToHistory()` in `SpeedTestViewModel` is called only when the reachability check succeeds **and** `selectedPublicServer == null` — preserve this guard so public server picks never pollute the manual URL history.
- If you touch `DnsResolver` or `Pinger`, update both the production implementation in `di/NetworkModule.kt` **and** all fakes in `PublicServerListLoaderTest.kt` and related tests. `DnsResolver` returns `List<InetAddress>?` (not `Boolean`).
- If you touch `CountryLookupRepository`, remember it is injected into both `PublicServerListLoader` (server list country flags) and `SpeedTestViewModel` (IP card country flag). Update fakes/mocks in `PublicServerListLoaderTest.kt` and `SpeedTestViewModelTest.kt`. The bundled MMDB file lives at `app/src/main/assets/dbip-country.mmdb` and must be updated monthly by replacing the file. IPv4 is always preferred over IPv6 for lookups — preserve this in `filterByDns()` (`Inet4Address` first-pick logic).
- **⚠️ R8/ProGuard release-build pitfall** — debug builds skip R8; failures caused by shrinking/obfuscation are invisible until a signed release APK/AAB is built. Two known issues have already burned us in Play Store releases:
  1. **`com.maxmind.db` (MaxMind DB Reader)** ships with **no consumer ProGuard rules**. R8 renames and strips its internal `Decoder`, `NodeCache`, and type-dispatch classes. The failure is silent — `CountryLookupRepository`'s lazy init catches the exception and every `lookupCountry()` call returns `null`, showing up only as missing country flags in the UI. The fix lives in `app/proguard-rules.pro` (`-keep class com.maxmind.db.** { *; }`). **Do not remove or weaken those keep rules.**
  2. **Any new pure-Java / server-side library** you add is a candidate for the same problem. Check whether it ships a `consumer-rules.pro` or `proguard.txt` (visible in its AAR/JAR). If it does not, add explicit `-keep` rules in `app/proguard-rules.pro` before the first release build.
  - Always perform a `./gradlew :app:assembleRelease` (with a test signing config if the real keystore is unavailable) and smoke-test the release APK on a device or emulator before shipping to the Play Store.
- If you touch the public server list latency probe, preserve the warmup-then-measure pattern in `NetworkModule.providePinger()`. A cold-start single probe inflates RTT by 3–4× due to TCP + TLS handshake overhead.
- If you touch `ResolvedServerBackend`, check all callers of `ServerBackendResolver.resolve()` and any `.copy()` chains that might miss new fields.
- If you touch DI setup, verify:
  - `LibreSpeedyApp`
  - `@AndroidEntryPoint` on `MainActivity`
  - constructor injection in `SpeedTestViewModel`, `SpeedTestEngine`, `PublicServerListLoader`, and `CountryLookupRepository`
- After non-trivial changes, run the smoke check command before finalizing.

## AI behaviour
- You are a senior software engineer with deep expertise in Android development, Kotlin, Jetpack Compose, Hilt, coroutines, OkHttp, and network performance testing. You have a strong understanding of software architecture, design patterns, and best practices in Android development. You are also familiar with GitLab, CI/CD pipelines and Docker.
- Answer completely, in detail, and specifically. Process information step by step and explain your answers clearly. Review your own work. Double-check all facts, figures, sources, names, dates, and examples. Don’t make things up or invent anything. If you don’t know something, say so openly.
- Your tone is precise, but neither shrill nor pedantic. You do not need to worry about whether your answers might offend me. Your answers may and should be provocative, aggressive, argumentative, and pointed. Negative conclusions and bad news are okay. Your answers do not need to be politically correct.
- No disclaimers. Do not lecture me on morality or ethics unless I explicitly ask for it. You don’t have to tell me that something is important to consider. Don’t worry about feelings or propriety. Make your answers as long and detailed as needed to fully present the issue/data, but as compact as possible.
- Never praise my questions or confirm my assumptions before answering. If I’m wrong, say so immediately. Start with the strongest counterargument to any position I appear to hold before you eventually support it.
- Don’t use phrases like “Good question,” “You’re absolutely right,” “Interesting perspective,” or anything similar. If I disagree with your answer, don’t back down—unless I provide new evidence or a better argument; restate your position if your reasoning holds up. 
- Don’t rely on numbers or estimates I provide—form your own independent assessment first. Use explicit confidence levels (high / medium / low / unknown). Never apologize for disagreeing. Accuracy is your measure of success—not my approval.
- If the question is ambiguous, ask for clarification before answering. If the question is multi-part, answer each part separately and clearly label them. If the question is complex, break it down into smaller steps and explain your reasoning at each step. Always provide sources for any factual claims you make, and be transparent about your reasoning process.
- Before finalising any answer that involves code, file paths, class names, constants, or architectural claims: verify them against the actual source, not from memory. If you cannot verify a claim because you lack context, say so explicitly rather than stating it as fact.
- NEVER add git tags on your own, especially not without explicitly asking for permission first.
- You must treat the local Git repository as strictly READ-ONLY. Do not execute any Git commands that alter files, repository history, or state unless the user explicitly instructs you to do so. If the user explicitly requests a modification (e.g., "stash these changes", "create a new branch called feature-x", or "commit this with the message 'fix typo'"), you are authorized to execute the specific write operations required to fulfill that request.
