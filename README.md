# <img src="fastlane/metadata/android/en-US/images/icon.png" width="48" height="48"> LibreSpeedy

LibreSpeedy is a modern, lightweight Android speed test client designed specifically for **LibreSpeed** backends. It provides accurate measurements of download speed, upload speed, ping, and jitter, with a focus on privacy and transparency.

![Build Status](https://gitlab.com/seuffert/librespeedy/badges/main/pipeline.svg)
 [![Latest Release](https://gitlab.com/seuffert/librespeedy/-/badges/release.svg)](https://gitlab.com/seuffert/librespeedy/-/releases)
![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)

## Features

- **Direct Integration**: Works with any standard LibreSpeed PHP backend.
- **Dual Stack Support**: Separate testing for IPv4 and IPv6 connections.
- **Modern UI**: Built with Jetpack Compose and Material 3, including Dynamic Color support.
- **High Performance**: Uses OkHttp with optimized connection pooling and parallel streams for accurate multi-gigabit testing.
- **Privacy First**: No tracking, no analytics, and no unnecessary permissions.
- **Built-in About Screen**: Plain in-app app/version/privacy/license/project links.

## Getting Started

### Prerequisites

- Android device running **Android 12 (API 31)** or higher.
- A functional [LibreSpeed backend](https://github.com/librespeed/speedtest) URL.

### Installation

1. Download the latest `.apk` or `.aab` from the [Releases](https://gitlab.com/seuffert/librespeedy/-/releases) page.
2. Install it on your device.
3. Enter your server URL (e.g., `https://speedtest.example.com`) and hit Start!

## Development

### Building from Source

LibreSpeedy is built using the latest Android toolchain.

1. Clone the repository:
   ```bash
   git clone https://gitlab.com/seuffert/librespeedy.git
   ```
2. Open the project in **Android Studio Panda (2025.3.4)** or higher.
3. Ensure Gradle runs with **JDK 25** configured.
4. The Android app itself still targets **Java 17 / Kotlin JVM 17** bytecode.
5. Build the project:
   ```bash
   ./gradlew assembleDebug
   ```

### Running Tests

We maintain a suite of unit tests for core logic and state management:
```bash
./gradlew test
```

### UI Structure

- `MainActivity.kt` hosts the activity/theme only.
- `ui/screen/SpeedTestScreen.kt` contains the speed test UI.
- `ui/about/AboutScreen.kt` contains the About screen.
- `ui/components/MetricCard.kt` contains shared metric card UI.

## Infrastructure

Details about our CI/CD pipeline and custom Docker build environment can be found in the [ci/ directory](ci/README.md).

## Contributing

Contributions are welcome! Please feel free to submit a Merge Request. For major changes, please open an issue first to discuss what you would like to change.

## License

This project is licensed under the **Apache License 2.0**. See the [LICENSE](LICENSE) file for details.

## Acknowledgments

- [LibreSpeed](https://github.com/librespeed/speedtest) for the excellent open-source speed test backend.
- The Android Open Source Project for the foundation of this app.
