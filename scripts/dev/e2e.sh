#!/usr/bin/env bash
# Backend + emulator + install + every top-level Maestro flow in .maestro/ (sub-flows live in
# .maestro/subflows). Prints a pass/fail summary.
#   --reset   drop/recreate the dev DB (127.0.0.1:5433), reseed, and clear the app's data first.
# Flows make their own data (.maestro/scripts/fixture.js). Flows that mention make-suggestion.sh
# get a fresh open suggestion, its id passed as SID. Hold the emulator lock while this runs:
#   flock ~/.cache/orchestrator-emu.lock scripts/dev/e2e.sh
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/dev.env"
ROOT="$(cd "$HERE/../.." && pwd)"
APPID=com.orchestrator.app
reset=false
[ "${1:-}" = "--reset" ] && reset=true
set -e
if $reset; then "$HERE/db-reset.sh"; else "$HERE/backend-up.sh"; fi
"$HERE/seed.sh"
"$HERE/emu-up.sh"
"$HERE/install-debug.sh"
if $reset; then
  echo "[e2e] clearing app data"
  adb shell pm clear "$APPID" >/dev/null
  adb shell pm grant "$APPID" android.permission.POST_NOTIFICATIONS 2>/dev/null || true
fi
set +e
SHOTS="$HOME/.cache/orchestrator-dev/shots"
mkdir -p "$SHOTS"
cd "$SHOTS"  # takeScreenshot steps write here
pass=0; fail=0; failed=()
for f in "$ROOT"/.maestro/*.yaml; do
  [ -e "$f" ] || continue
  name="$(basename "$f" .yaml)"
  args=()
  if grep -q 'make-suggestion.sh' "$f"; then
    title="E2E suggestion"
    [ "$name" = suggestion-banner ] && title="E2E banner suggestion"
    sid="$("$HERE/make-suggestion.sh" "$title")" || { echo "[e2e] make-suggestion failed"; sid=none; }
    args=(-e "SID=$sid")
  fi
  echo "[e2e] maestro test $name.yaml ${args[*]:-}"
  if maestro test "${args[@]}" "$f"; then pass=$((pass+1)); else fail=$((fail+1)); failed+=("$name"); "$HERE/screenshot.sh" "fail-$name"; fi
done
echo "[e2e] SUMMARY: $pass passed, $fail failed ${failed[*]:-}"
[ "$fail" -eq 0 ]
