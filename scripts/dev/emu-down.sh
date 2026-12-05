#!/usr/bin/env bash
# Shut down the running emulator.
set -euo pipefail
. "$(dirname "$0")/dev.env"
if adb devices | grep -q '^emulator-'; then
  echo "[emu-down] killing emulator"
  adb emu kill >/dev/null 2>&1 || true
  sleep 3
else
  echo "[emu-down] no emulator running"
fi
rm -f "$ORCH_STATE_DIR/emulator.pid"
