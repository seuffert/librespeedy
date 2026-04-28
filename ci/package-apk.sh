#!/bin/bash
# Script to rename APK based on version from build.gradle.kts
# Usage: ./package-apk.sh <path_to_apk_dir> <output_name_prefix>

APK_DIR=$1
PREFIX=$2

# Extract version from version.properties and remove possible carriage returns
VERSION_NAME=$(grep "VERSION_NAME=" version.properties | cut -d'=' -f2 | tr -d '\r')
VERSION_CODE=$(grep "VERSION_CODE=" version.properties | cut -d'=' -f2 | tr -d '\r')

echo "Packaging version $VERSION_NAME ($VERSION_CODE)"
echo "Scanning $APK_DIR for APKs..."

# Output variables for GitLab CI if needed
if [ -n "$GITHUB_ENV" ]; then
    echo "VERSION_NAME=$VERSION_NAME" >> "$GITHUB_ENV"
fi
# GitLab CI way of passing variables to other stages
echo "VERSION_NAME=$VERSION_NAME" > build.env

for apk in "$APK_DIR"/*.apk; do
    if [ -f "$apk" ]; then
        echo "Found APK: $(basename "$apk")"
        # Determine build type (debug/release) from filename
        # Handles app-debug.apk -> debug
        BUILD_TYPE=$(basename "$apk" | sed 's/app-\(.*\).apk/\1/')
        NEW_NAME="${PREFIX}-v${VERSION_NAME}-${BUILD_TYPE}.apk"
        mv "$apk" "$APK_DIR/$NEW_NAME"
        echo "Renamed $(basename "$apk") to $NEW_NAME"
    fi
done
