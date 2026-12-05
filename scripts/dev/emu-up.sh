#!/usr/bin/env bash
# Boot the headless AVD orch_api35 (one instance only) and wait until it is ready.
set -euo pipefail
. "$(dirname "$0")/dev.env"
mkdir -p "$ORCH_STATE_DIR"
adb start-server >/dev/null
if adb devices | grep -q '^emulator-'; then
  echo "[emu-up] emulator already running"
else
  echo "[emu-up] starting orch_api35 headless (2048 MB)"
  # Close inherited fds (e.g. a flock lock) so the long-running emulator doesn't hold them.
  (
    for fd in /proc/$BASHPID/fd/*; do fd=${fd##*/}; [ "$fd" -gt 2 ] 2>/dev/null && eval "exec $fd>&-"; done
    exec setsid nohup emulator -avd orch_api35 -no-window -no-audio -no-boot-anim -no-snapshot-save \
      -gpu swiftshader_indirect -memory 2048 -netfast >"$ORCH_STATE_DIR/emulator.log" 2>&1
  ) &
  echo $! >"$ORCH_STATE_DIR/emulator.pid"
fi
echo "[emu-up] waiting for device"
timeout 300 adb wait-for-device
for _ in $(seq 1 180); do
  [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
  sleep 2
done
[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] || { echo "[emu-up] boot timed out; see $ORCH_STATE_DIR/emulator.log"; exit 1; }
echo "[emu-up] boot completed; disabling animations"
for k in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global "$k" 0
done
adb shell settings put global stay_on_while_plugged_in 7 || true
adb shell input keyevent KEYCODE_WAKEUP || true
adb shell wm dismiss-keyguard || true
# The emulator reaches the host as 10.0.2.2. adb reverse additionally lets 127.0.0.1:8000 work on the device.
adb reverse tcp:${ORCH_API_PORT} tcp:${ORCH_API_PORT} >/dev/null || true
echo "[emu-up] ready. Host is 10.0.2.2 from the device (http://10.0.2.2:${ORCH_API_PORT}/); 127.0.0.1:${ORCH_API_PORT} also works via adb reverse."
