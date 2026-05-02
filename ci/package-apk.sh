#!/bin/bash
# Script to rename APK based on version from build.gradle.kts
# Usage: ./package-apk.sh <path_to_apk_dir> <output_name_prefix>

APK_DIR=$1
PREFIX=$2

# Extract version from build.gradle.kts
VERSION_NAME=$(grep "versionName =" app/build.gradle.kts | sed 's/.*"\(.*\)".*/\1/')
VERSION_CODE=$(grep "versionCode =" app/build.gradle.kts | sed 's/.*= //')

echo "Packaging version $VERSION_NAME ($VERSION_CODE)"
echo "Scanning $APK_DIR for APKs..."

# Output variables for GitLab CI if needed
# GitLab CI way of passing variables to other stages
echo "VERSION_NAME=$VERSION_NAME" > build.env

for apk in "$APK_DIR"/*.apk; do
    if [ -f "$apk" ]; then
        echo "Found APK: $(basename "$apk")"
        # Determine build type (debug/release) from filename
        # Handles app-debug.apk -> debug
        RAW_BUILD_TYPE=$(basename "$apk" | sed 's/app-\(.*\).apk/\1/')
        case "$RAW_BUILD_TYPE" in
            release*) BUILD_TYPE="release" ;;
            debug*) BUILD_TYPE="debug" ;;
            *) BUILD_TYPE="$RAW_BUILD_TYPE" ;;
        esac
        NEW_NAME="${PREFIX}-v${VERSION_NAME}-${BUILD_TYPE}.apk"
        mv "$apk" "$APK_DIR/$NEW_NAME"
        echo "Renamed $(basename "$apk") to $NEW_NAME"
    fi
done
