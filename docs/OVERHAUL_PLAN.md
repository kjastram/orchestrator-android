# Overhaul plan: calendar + todos app (v3)

Goal: turn the app into a personal calendar + todo app with exactly two main
views (Calendar, Todos), a sleek modern native feel, Google Calendar
integration through the orchestrator backend, todos with due dates shown in the
calendar, local-alarm notifications, and AI todo suggestions produced on the
Linux box by claude-wrapper (no API billing).

API contract (source of truth): `../orchestrator/docs/calendar-todos-api.md`.

## Decisions (made with Kyle, 2026-12-04)
- Phone is /e/OS, no Play Services: no FCM. Notifications = periodic WorkManager
  sync (15 min) + exact local alarms.
- Google tokens live in the backend; the app only talks to the orchestrator API.
- Finance UI and finance data code are removed from the app (backend finance
  stays untouched).
- Background telemetry (battery, GPS, steps) STAYS but runs headless (no
  screens except toggles in Settings). It is being audited: data seems stale
  and step counts are inaccurate.
- Settings is reachable from a top-bar action / sheet, not as a third tab.

## Stack target
Kotlin 2.x with the Compose compiler plugin, AGP 8.7+, compileSdk/targetSdk 35,
minSdk 26, Compose BOM 2024.12+ (Material 3 1.3+), Hilt with KSP, Room with KSP,
Retrofit + Gson (Gson drops nulls: use `TaskUpdate.clear`), WorkManager,
kotlinx-datetime or java.time (minSdk 26 has java.time).

Debug builds read the API base URL from the gradle property
`orchestrator.baseUrl` (local.properties or `-P`), default prod. Debug allows
cleartext to `10.0.2.2` / `127.0.0.1` only (network security config, debug
source set). Release always uses prod.

## UX bar
Modern native Android: edge-to-edge, dynamic color with a tuned fallback
palette, predictive back, Material 3 motion (shared-axis / container
transform), haptics on complete/delete/drag, swipe actions with undo snackbars,
pull-to-refresh, bottom sheets for create/edit with keyboard-aware layout,
large touch targets, skeleton/placeholder loading instead of spinners, empty
states, offline-first (Room cache, optimistic writes, background retry).

Calendar: month grid with event dots and todo markers that collapses to a week
strip when you scroll the day's agenda; day/3-day timeline with now-line, tap
an empty slot to create, tap event for detail sheet; agenda list. Todos with a
due date appear on their day (checkable). Calendar colors per Google calendar,
visibility toggles.

Todos: grouped by category with sections (Overdue, Today, Upcoming, No date,
Done collapsed), quick-add bar with natural date chips (Today/Tomorrow/Pick),
swipe right = complete, swipe left = delete/snooze, drag to reorder, subtasks,
due date + optional time.

## File ownership during parallel work (do not edit outside your area)
- Foundation agent: build files, gradle catalog, manifest, DI, `data/**`
  except telemetry files, `nav/**`, `ui/theme/**`, `ui/components/**`,
  `ui/login/**`, `ui/settings/**`, `MainActivity`, `OrchestratorApp`.
- Telemetry agent: `service/**`, `worker/Telemetry*`, `data/device/**`,
  `data/repository/TelemetryRepository.kt`, `data/repository/StepUploader.kt`,
  `data/db/Telemetry*`, `data/store/StepPrefs*`, `data/store/TelemetryPrefs*`,
  `util/LocationPermission.kt`, `util/TelemetryTime.kt`, their tests. Needed
  manifest/build/DI changes go in its report, not into those files.
- Env agent: `scripts/dev/**`, `docs/dev-env.md`, `.maestro/**` (examples), `local.properties`.
- Later wave: Calendar UI agent `ui/calendar/**`; Todos UI agent `ui/todos/**`;
  Notifications agent `notification/**`, `worker/Sync*`.

## Shared machine rules
- 14 GB RAM, browsers already use a lot. Run Gradle only through
  `flock ~/.cache/orchestrator-gradle.lock ./gradlew ...` so only one build runs
  at a time. Do not start a second emulator.
- Never touch the prod DB. Local backend uses the dev Postgres from
  `scripts/dev/backend-up.sh` and `GOOGLE_CALENDAR_FAKE=true`.
- Do not commit or push; the lead commits after each wave.

## Verification
- JVM unit tests: `./gradlew testDebugUnitTest`.
- Emulator e2e: `scripts/dev/` brings up local backend (fake Google) +
  headless emulator + installs the debug APK pointed at `http://10.0.2.2:8000`;
  Maestro flows in `.maestro/` drive the UI; `scripts/dev/screenshot.sh` for
  visual checks.
- Backend: `cd ../orchestrator/backend && .venv/bin/pytest`.
