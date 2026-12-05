#!/usr/bin/env bash
# Build the debug APK pointed at the host backend, install it on the emulator, and launch it.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/dev.env"
ROOT="$(cd "$HERE/../.." && pwd)"
APPID=com.orchestrator.app
mkdir -p "$HOME/.cache"
cd "$ROOT"
echo "[install-debug] assembleDebug (baseUrl http://10.0.2.2:${ORCH_API_PORT}/)"
flock "$HOME/.cache/orchestrator-gradle.lock" ./gradlew assembleDebug "-Porchestrator.baseUrl=http://10.0.2.2:${ORCH_API_PORT}/"
APK="$(ls -t app/build/outputs/apk/debug/*.apk | head -1)"
echo "[install-debug] installing $APK"
adb install -r "$APK"
adb shell pm grant "$APPID" android.permission.POST_NOTIFICATIONS 2>/dev/null || echo "[install-debug] (POST_NOTIFICATIONS grant skipped)"
adb shell am force-stop "$APPID"
adb shell monkey -p "$APPID" -c android.intent.category.LAUNCHER 1 >/dev/null
echo "[install-debug] launched $APPID"
