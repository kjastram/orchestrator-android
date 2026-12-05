#!/usr/bin/env bash
# Usage: ui-dump.sh [name] -> ~/.cache/orchestrator-dev/dumps/<name>.xml (uiautomator view hierarchy)
set -euo pipefail
. "$(dirname "$0")/dev.env"
name="${1:-ui}"
dir="$HOME/.cache/orchestrator-dev/dumps"
mkdir -p "$dir"
adb shell uiautomator dump /sdcard/ui-dump.xml >/dev/null
adb pull /sdcard/ui-dump.xml "$dir/$name.xml" >/dev/null
echo "$dir/$name.xml"
