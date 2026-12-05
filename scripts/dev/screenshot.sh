#!/usr/bin/env bash
# Usage: screenshot.sh <name>  -> ~/.cache/orchestrator-dev/shots/<name>.png
set -euo pipefail
. "$(dirname "$0")/dev.env"
name="${1:?usage: screenshot.sh <name>}"
dir="$HOME/.cache/orchestrator-dev/shots"
mkdir -p "$dir"
adb exec-out screencap -p >"$dir/$name.png"
echo "$dir/$name.png"
