# Orchestrator Android — Claude Code Context

Native Android **client** for the Orchestrator backend: a calendar + todo app (v3). Kotlin +
Jetpack Compose, single activity, offline-first. No Google services (FCM, Play Services);
targets /e/OS on a Fairphone 5. Overhaul plan and decisions: `docs/OVERHAUL_PLAN.md`.

- **Repo:** `kjastram/orchestrator-android`, branch **`master`** (the backend repo uses `main`)
- **Backend:** `https://orchestrator-qn5ab.ondigitalocean.app` (prod). Google Calendar access
  goes through the backend; the app never talks to Google.
- **API contract (source of truth):** `../orchestrator/docs/calendar-todos-api.md`.

## Build & run

```bash
flock ~/.cache/orchestrator-gradle.lock ./gradlew assembleDebug testDebugUnitTest
```

- Kotlin 2.1 (Compose compiler plugin), AGP 8.7, Gradle 8.11, compileSdk/targetSdk 35,
  minSdk 26, JDK 17 locally (CI uses 21). Hilt and Room use **KSP**.
- Always run Gradle through `flock` (shared machine, one build at a time).
- **Base URL** is `BuildConfig.BASE_URL`. Release is always prod. Debug reads the Gradle
  property `orchestrator.baseUrl` (`-Porchestrator.baseUrl=http://10.0.2.2:8000/` or a line in
  `local.properties`), default prod. Debug builds allow cleartext only to `10.0.2.2`,
  `127.0.0.1`, `localhost` (`app/src/debug/res/xml/network_security_config.xml`).
- Debug and release share the application id `com.orchestrator.app` on purpose.
- Local dev loop (backend with fake Google, emulator, Maestro): `scripts/dev/`, see `docs/dev-env.md`.
  `scripts/dev/install-debug.sh` builds against the local backend and installs.

## Project structure

```
app/src/main/kotlin/com/orchestrator/app/
├── MainActivity.kt        splash, edge-to-edge, deep links (singleTop + onNewIntent)
├── OrchestratorApp.kt     Hilt app, WorkManager config, telemetry start
├── nav/                   Routes.kt (type-safe routes + DeepLinks), AppNavGraph, MainShell (2 tabs), MainViewModel
├── data/
│   ├── api/               ApiService, AuthInterceptor (JWT, 401 -> logout, 409 reauth), SessionEvents, ApiResult (ApiError, apiCall)
│   ├── db/                AppDatabase (app.db: tasks, categories, calendars, events, suggestions, outbox, id_map) + DAOs;
│   │                      TelemetryDatabase (telemetry.db, separate)
│   ├── model/             *Dtos.kt (wire), Models.kt (domain: Task, CalendarEvent, ...), Mappers.kt
│   ├── repository/        Task, Category, Calendar, Suggestion, Account, Auth (+ telemetry files)
│   ├── sync/              TaskOutbox (FIFO write queue), TaskSyncLogic (merge/patch rules), OutboxScheduler
│   │                      (+ OutboxFlushWorker), SyncManager.syncAll()
│   ├── store/             TokenStore (encrypted JWT), AppPrefs (DataStore: notification prefs, username, last sync),
│   │                      TelemetryPrefs, StepPrefs
│   └── device/            telemetry providers
├── di/                    AppModule (Retrofit/OkHttp/Gson/Clock/@ApplicationScope), DbModule, PrefsModule
├── ui/
│   ├── theme/             Theme (dynamic color + fallback), Color, Type, Shape, Spacing, Motion
│   ├── components/        AppTopBar, SwipeableRow, UndoSnackbar, EmptyState, Skeleton, DateTimeChips,
│   │                      DateLabels, AppBottomSheet, ColorDot, SectionHeader, Haptics
│   ├── login/             LoginScreen + VM
│   ├── settings/          SettingsScreen + VM (account, Google accounts, calendars, notifications, telemetry, version)
│   ├── calendar/          CalendarScreen, EventDetailScreen
│   ├── todos/             TodosScreen, TodoDetailScreen
│   └── suggestions/       SuggestionScreen (+VM, MiniDayTimeline), SuggestionBanner (for calendar/todos screens)
├── notification/          NotificationPlanner (pure, 48 h plan) -> NotificationScheduler (exact alarms, idempotent
│                          keys in NotificationIndex), NotificationAlarmReceiver/Poster (channels, rich notifications),
│                          NotificationActions (+Receiver, +Worker for offline retries), RescheduleReceiver, permission UI
├── service/               LocationTrackingService, TelemetryBootReceiver
├── util/                  DateTimes (wire date/time parsing), location + telemetry helpers
└── worker/                SyncWorker + SyncScheduler (15 min periodic, expedited on background/boot), telemetry
```

## Data flow

- Screens read Room through repository `Flow`s; nothing waits on the network to render.
- **Tasks are offline-first.** `TaskRepository` writes go to Room at once (ids `local-<uuid>`
  for new tasks), then into the `outbox` table. `TaskOutbox.flush()` sends ops FIFO; a created
  task's local id is mapped to the server id (`id_map`) and later ops follow it. Offline/5xx
  -> retried by `OutboxFlushWorker` (network constraint, backoff). 4xx -> op dropped, message on
  `TaskRepository.writeErrors`. Deletes wait `DEFAULT_UNDO_WINDOW_MS` so `undoDelete` works.
- `TaskRepository.refresh()` merges the server list but keeps rows with unsent edits.
- Calendars/events/categories/suggestions are cached; their writes go online and update the cache.
- `SyncManager.syncAll()` = flush outbox + refresh everything (pull-to-refresh, app start,
  periodic SyncWorker).
- 401 anywhere clears the token and fires `SessionEvents.loggedOut` (nav goes to Login).
  409 `google_reauth_required` adds the account to `SessionEvents.googleReauthRequired`.
- Gson drops nulls: to null a task field use `TaskChanges.clearX` (sent as `TaskUpdate.clear`).

## API contract (must stay in sync with backend)

`data/api/ApiService.kt` mirrors routes in `../orchestrator/backend/app/routers/`:

| ApiService | Notes |
|-----------|-------|
| `POST auth/login` | JWT |
| `api/tasks` GET (`include_done`, `updated_since`) / POST; `api/tasks/{id}` PATCH (`clear` list) / DELETE; `api/tasks/reorder` POST; `api/tasks/{id}/move` POST | `due_time` "HH:MM", `completed_at` |
| `api/task-categories` GET/POST, `api/task-categories/{id}` PATCH/DELETE | |
| `api/google/accounts` GET | read-only in the app |
| `api/calendar/calendars` GET (`refresh`), `api/calendar/calendars/{id}` PATCH | visible, color |
| `api/calendar/events` GET (`start`,`end`, max 120 days) / POST; `api/calendar/events/{calendarId}/{eventId}` PATCH/DELETE | `{events, errors}` |
| `api/calendar/freebusy` GET | |
| `api/suggestions` GET; `api/suggestions/{id}/delivered|accept|dismiss|snooze` POST | |
| `api/device-telemetry/batch`, `api/steps`, `api/device-tokens` | telemetry (`TelemetryApi` in TelemetryRepository) |

- `api/tasks/{id}/move` nests a task (`parent_id`) or promotes it (`to_top_level=true`).
- Wire DTOs are in `data/model/*Dtos.kt`; change them when backend schemas change.

## Deep links

`orchestrator://todo/{id}`, `orchestrator://event/{calendarId}/{eventId}`,
`orchestrator://suggestion/{id}`. Build them with `nav/DeepLinks` (`DeepLinks.intent(context, DeepLinks.todo(id))`).

## Releasing

```bash
git tag v3.0.0 && git push origin v3.0.0
```

GitHub Actions (`.github/workflows/release.yml`, JDK 21) builds a **signed** release APK and
publishes a GitHub Release; Obtainium on the phone picks it up. Signing needs repo secrets
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (see `README.md`). Keep the
keystore (`~/orchestrator-android.jks`) safe; losing it blocks same-app-id updates. Bump
`versionCode`/`versionName` in `app/build.gradle.kts` before tagging.
