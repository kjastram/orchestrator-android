#!/usr/bin/env bash
# Start dev Postgres, run migrations, start uvicorn on 127.0.0.1:8000 in the background.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/dev.env"
"$HERE/db-up.sh"
mkdir -p "$ORCH_STATE_DIR"
PIDFILE="$ORCH_STATE_DIR/backend.pid"
LOG="$ORCH_STATE_DIR/backend.log"
cd "$ORCH_BACKEND_DIR"
echo "[backend-up] alembic upgrade head (DB: 127.0.0.1:$ORCH_PG_PORT)"
.venv/bin/python -m alembic upgrade head
if [ -f "$PIDFILE" ] && kill -0 "$(cat "$PIDFILE")" 2>/dev/null; then
  echo "[backend-up] already running (pid $(cat "$PIDFILE")); restarting to pick up code changes"
  "$HERE/backend-down.sh"
fi
echo "[backend-up] starting uvicorn on 127.0.0.1:$ORCH_API_PORT, log $LOG"
# Close inherited fds first: under `flock lockfile script` uvicorn would otherwise keep the lock
# held after the script ends.
(
  for fd in /proc/$BASHPID/fd/*; do fd=${fd##*/}; [ "$fd" -gt 2 ] 2>/dev/null && eval "exec $fd>&-"; done
  exec nohup .venv/bin/python -m uvicorn app.main:app --host 127.0.0.1 --port "$ORCH_API_PORT" >"$LOG" 2>&1
) &
echo $! >"$PIDFILE"
for _ in $(seq 1 60); do
  if curl -fsS "http://127.0.0.1:$ORCH_API_PORT/" >/dev/null 2>&1; then
    echo "[backend-up] healthy at http://127.0.0.1:$ORCH_API_PORT (pid $(cat "$PIDFILE"))"; exit 0
  fi
  kill -0 "$(cat "$PIDFILE")" 2>/dev/null || { echo "[backend-up] uvicorn died; see $LOG"; tail -20 "$LOG"; exit 1; }
  sleep 1
done
echo "[backend-up] timed out waiting for health; see $LOG"; exit 1
