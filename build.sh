#!/usr/bin/env sh
# Builds the debug APK (auto-signed, installable as-is).
# Needs: internet (first run), Android SDK with platform 37 (ANDROID_HOME or local.properties sdk.dir).
# JDK 25 is downloaded automatically by Gradle (foojay toolchain resolver).
set -e
cd "$(dirname "$0")"
chmod +x gradlew
./gradlew :app:assembleDebug
echo
echo "APK: $(pwd)/app/build/outputs/apk/debug/app-debug.apk"
