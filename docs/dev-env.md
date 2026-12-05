# Dev environment (Linux box)

Everything runs locally. Nothing here touches the prod backend or prod DB.

## What is installed
- Java 17: `/home/linuxbrew/.linuxbrew/opt/openjdk@17/libexec`
- Android SDK: `~/Android/Sdk` (platform-tools, emulator, platforms;android-35, build-tools 35.0.0, system image `android-35;google_apis;x86_64`)
- AVD `orch_api35`: Pixel 6, 2048 MB RAM, 6 GB data. Runs headless.
- Maestro CLI in `~/.maestro/bin` (`maestro --version`).
- Dev Postgres: `~/.local/share/orchestrator-dev/pg`, port 5433, role/db `orchestrator`.
- Local backend: `http://127.0.0.1:8000`, fake Google Calendar, admin login `admin` / `devpass`, suggester token `dev-suggester-token`.

All scripts live in `scripts/dev/` and source `scripts/dev/dev.env` (dev values only; they override any prod `.env`).

## Ports and paths
| Thing | Value |
|---|---|
| Backend | 127.0.0.1:8000 (device reaches it as `http://10.0.2.2:8000/`) |
| Postgres | 127.0.0.1:5433 |
| Backend log | `~/.local/state/orchestrator-dev/backend.log` |
| Emulator log | `~/.local/state/orchestrator-dev/emulator.log` |
| Screenshots | `~/.cache/orchestrator-dev/shots/<name>.png` |
| UI dumps | `~/.cache/orchestrator-dev/dumps/<name>.xml` |

## Commands
- `scripts/dev/db-up.sh`: start dev Postgres, create role/db (safe to rerun).
- `scripts/dev/backend-up.sh`: db-up, `alembic upgrade head`, start uvicorn (restarts if already running), wait for health.
- `scripts/dev/backend-down.sh [--db]`: stop uvicorn (and Postgres with `--db`).
- `scripts/dev/seed.sh`: create categories and tasks (with and without due dates) via the API. Skips if tasks exist.
- `scripts/dev/emu-up.sh` / `emu-down.sh`: boot or stop the headless emulator. Only one instance, ever.
- `scripts/dev/install-debug.sh`: build debug APK (under the Gradle lock) pointed at `http://10.0.2.2:8000/`, `adb install -r`, grant notifications, launch.
- `scripts/dev/screenshot.sh <name>`: save a PNG and print its path.
- `scripts/dev/ui-dump.sh [name]`: save a uiautomator XML and print its path.
- `scripts/dev/e2e.sh`: backend-up, seed, emu-up, install-debug, then every `.maestro/*.yaml`, with a pass/fail summary.

Always run Gradle through `flock ~/.cache/orchestrator-gradle.lock ./gradlew ...`. Memory is tight (about 14 GB total, browsers use a lot).

## How to verify a feature
1. Backend and emulator up: `scripts/dev/backend-up.sh && scripts/dev/seed.sh && scripts/dev/emu-up.sh` (skip if already running).
2. Build and install: `scripts/dev/install-debug.sh`.
3. Run a flow: `maestro test .maestro/<flow>.yaml`. Add `takeScreenshot: name` steps in the flow, or run `scripts/dev/screenshot.sh <name>`.
4. Look at the result: use the Read tool on the PNG path printed by `screenshot.sh`. It shows the image. Check layout, text, empty states.
5. For exact text or element ids, run `scripts/dev/ui-dump.sh` and Read the XML (`text=`, `resource-id=`, `content-desc=`).
6. Use `adb shell input tap X Y`, `adb shell input text`, `adb logcat -d | tail` for quick poking.

Maestro tip: select by visible text or `id:` (resource-id; the app should set `testTagsAsResourceId` in Compose so test tags are visible). Keep flows short and independent.

If Maestro breaks on this box, fall back to `ui-dump.sh` plus `adb shell input tap` using bounds from the XML.

## Gotchas
- `backend/.venv/bin/alembic` and `uvicorn` have stale shebangs (old repo path). Scripts use `.venv/bin/python -m alembic` and `-m uvicorn`.
- The default login after a fresh DB: `admin` / `devpass`. DB starts with one category, "To Do".
- Reset all data: `scripts/dev/backend-down.sh --db && rm -rf ~/.local/share/orchestrator-dev/pg`, then `backend-up.sh`.
