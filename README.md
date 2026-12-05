# Orchestrator Android

Personal calendar + todo app for the [Orchestrator](https://github.com/kjastram/orchestrator)
backend. Kotlin + Jetpack Compose, offline-first, no Google Play services (runs on /e/OS on a
Fairphone 5).

- **Calendar** tab: month / week / 3-day / day / agenda views of your Google calendars (through
  the backend), todos with a due date shown on their day, event create/edit/delete.
- **Todos** tab: grouped by due date or category, quick add with natural dates, swipe to
  complete or delete (with undo), drag to reorder or nest, subtasks.
- **Notifications** without FCM: a 15-minute background sync plus exact local alarms for event
  reminders, todo due times and AI suggestions.
- **Suggestions**: a job on the Linux box suggests when to do slipping todos. They arrive as a
  notification and as a banner on both tabs; Schedule puts them on the calendar.

Details for developers (architecture, sessions, notifications, API contract): `CLAUDE.md`.

## Build

Needs JDK 17 and the Android SDK (compileSdk 35). On the shared Linux box always use the lock:

```bash
flock ~/.cache/orchestrator-gradle.lock ./gradlew testDebugUnitTest assembleDebug
flock ~/.cache/orchestrator-gradle.lock ./gradlew assembleRelease lintDebug
```

Debug builds talk to prod unless you pass `-Porchestrator.baseUrl=http://10.0.2.2:8000/` (or set
it in `local.properties`). Release always talks to prod.

## Local dev and end-to-end tests

Local backend (dev Postgres on port 5433, fake Google Calendar), headless emulator and Maestro.
See `docs/dev-env.md`.

```bash
scripts/dev/backend-up.sh && scripts/dev/seed.sh     # backend on 127.0.0.1:8000, admin / devpass
scripts/dev/emu-up.sh && scripts/dev/install-debug.sh
flock ~/.cache/orchestrator-emu.lock scripts/dev/e2e.sh          # every flow in .maestro/
flock ~/.cache/orchestrator-emu.lock scripts/dev/e2e.sh --reset  # same, from a fresh dev DB
scripts/dev/make-suggestion.sh "Some todo"                       # an open suggestion to look at
```

## Connect Google Calendar

The app never talks to Google. Connect accounts on the backend with its script:

```bash
cd ../orchestrator/backend
.venv/bin/python scripts/google_connect.py --client-json ~/Downloads/client_secret_XXX.json
# add --api http://127.0.0.1:8000 for the local backend
```

## Release

1. Bump `versionCode` / `versionName` in `app/build.gradle.kts`.
2. Run unit tests, `assembleRelease`, `lintDebug` and `e2e.sh --reset`.
3. `git tag vX.Y.Z && git push origin vX.Y.Z`.

GitHub Actions (`.github/workflows/release.yml`) builds the signed APK and publishes a GitHub
Release. Obtainium on the phone (source `https://github.com/kjastram/orchestrator-android`,
filter `app-release.apk`) installs it.

### One-time signing setup

```bash
keytool -genkey -v -keystore ~/orchestrator-android.jks -storetype PKCS12 \
  -alias orchestrator -keyalg RSA -keysize 2048 -validity 10000
gh secret set KEYSTORE_BASE64 --repo kjastram/orchestrator-android --body "$(base64 -w0 ~/orchestrator-android.jks)"
gh secret set KEYSTORE_PASSWORD --repo kjastram/orchestrator-android --body "..."
gh secret set KEY_ALIAS --repo kjastram/orchestrator-android --body "orchestrator"
gh secret set KEY_PASSWORD --repo kjastram/orchestrator-android --body "..."
```

Keep the keystore safe: losing it means the phone can't update the app in place.
