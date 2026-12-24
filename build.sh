#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
command -v gradle >/dev/null || { echo "Use Gradle 8.9 / JDK 17 or included GitHub Actions workflow."; exit 1; }
gradle --no-daemon :app:testDebugUnitTest :app:assembleDebug
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[ -n "$SDK" ] || { echo "Set ANDROID_HOME"; exit 1; }
APK=app/build/outputs/apk/debug/app-debug.apk
"$SDK/build-tools/35.0.0/apksigner" verify --verbose "$APK"
"$SDK/build-tools/35.0.0/aapt" dump permissions "$APK" > permissions.txt
cp "$APK" Arrival_Desk_Capture_v0_2_lab.apk
echo "Built: Arrival_Desk_Capture_v0_2_lab.apk"
