# LibreSpeedy

LibreSpeedy is a modern, lightweight Android speed test client designed specifically for **LibreSpeed** backends. It provides accurate measurements of download speed, upload speed, ping, and jitter, with a focus on privacy and transparency.

![Build Status](https://gitlab.com/your-username/librespeedy/badges/main/pipeline.svg)
![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)

## Features

- **Direct Integration**: Works with any standard LibreSpeed PHP backend.
- **Dual Stack Support**: Separate testing for IPv4 and IPv6 connections.
- **Modern UI**: Built with Jetpack Compose and Material 3, including Dynamic Color support.
- **High Performance**: Uses OkHttp with optimized connection pooling and parallel streams for accurate multi-gigabit testing.
- **Privacy First**: No tracking, no analytics, and no unnecessary permissions.

## Getting Started

### Prerequisites

- Android device running **Android 12 (API 31)** or higher.
- A functional [LibreSpeed backend](https://github.com/librespeed/speedtest) URL.

### Installation

1. Download the latest `.apk` or `.aab` from the [Releases](https://gitlab.com/your-username/librespeedy/-/releases) page.
2. Install it on your device.
3. Enter your server URL (e.g., `https://speedtest.example.com`) and hit Start!

## Development

### Building from Source

LibreSpeedy is built using the latest Android toolchain.

1. Clone the repository:
   ```bash
   git clone https://gitlab.com/your-username/librespeedy.git
   ```
2. Open the project in **Android Studio Panda (2025.3.4)** or higher.
3. Ensure you have **JDK 17** configured.
4. Build the project:
   ```bash
   ./gradlew assembleDebug
   ```

### Running Tests

We maintain a suite of unit tests for core logic and state management:
```bash
./gradlew test
```

## CI/CD and Docker

To speed up GitLab CI, we use a custom Docker image containing the Android SDK.

### Building and Pushing the Build Image

If you need to update the build environment:
1. Build the image:
   ```bash
   docker build -t registry.gitlab.com/your-username/librespeedy/android-build-base:latest ci/build-env/
   ```
2. Login to GitLab Registry:
   ```bash
   docker login registry.gitlab.com
   ```
3. Push the image:
   ```bash
   docker push registry.gitlab.com/your-username/librespeedy/android-build-base:latest
   ```

## Contributing

Contributions are welcome! Please feel free to submit a Merge Request. For major changes, please open an issue first to discuss what you would like to change.

## License

This project is licensed under the **Apache License 2.0**. See the [LICENSE](LICENSE) file for details.

## Acknowledgments

- [LibreSpeed](https://github.com/librespeed/speedtest) for the excellent open-source speed test backend.
- The Android Open Source Project for the foundation of this app.
