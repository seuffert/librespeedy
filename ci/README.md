# Continuous Integration & Infrastructure

This directory contains the infrastructure and automation scripts for the LibreSpeedy project.

## CI/CD Pipeline

The project uses GitLab CI/CD (defined in [.gitlab-ci.yml](../.gitlab-ci.yml)) to automate:
- **Linting**: Static analysis to ensure code quality.
- **Unit Testing**: Running the JVM test suite.
- **Artifact Packaging**: Generating versioned APKs for release.
- **GitLab Releases**: Automated release creation upon pushing tags.

## Docker Build Environment

To ensure fast and reproducible builds on GitLab's shared runners, we use a custom Docker image containing the Android SDK.

### Building and Pushing the Build Image

If you need to update the build environment (e.g., to upgrade the Android SDK, Build Tools, or JDK):

1. **Build the image**:
   ```bash
   docker build -t registry.gitlab.com/seuffert/librespeedy/android-build-base:jdk-25-api-36 ci/build-env/
   ```

2. **Login to GitLab Registry**:
   ```bash
   docker login registry.gitlab.com
   ```

3. **Push the image**:
   ```bash
   docker push registry.gitlab.com/seuffert/librespeedy/android-build-base:jdk-25-api-36
   ```

## Packaging Script

The [package-apk.sh](package-apk.sh) script is used by the CI pipeline to automatically extract version information from `app/build.gradle.kts` and rename build artifacts for release.
