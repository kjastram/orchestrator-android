#!/usr/bin/env bash
# Backend + emulator + install + all Maestro flows in .maestro/. Prints a pass/fail summary.
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/dev.env"
ROOT="$(cd "$HERE/../.." && pwd)"
set -e
"$HERE/backend-up.sh"
"$HERE/seed.sh"
"$HERE/emu-up.sh"
"$HERE/install-debug.sh"
set +e
pass=0; fail=0; failed=()
for f in "$ROOT"/.maestro/*.yaml; do
  [ -e "$f" ] || continue
  echo "[e2e] maestro test $(basename "$f")"
  if maestro test "$f"; then pass=$((pass+1)); else fail=$((fail+1)); failed+=("$(basename "$f")"); "$HERE/screenshot.sh" "fail-$(basename "$f" .yaml)"; fi
done
echo "[e2e] SUMMARY: $pass passed, $fail failed ${failed[*]:-}"
[ "$fail" -eq 0 ]
