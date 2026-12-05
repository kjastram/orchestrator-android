#!/usr/bin/env bash
# Stop uvicorn. Pass --db to also stop the dev Postgres.
set -euo pipefail
. "$(dirname "$0")/dev.env"
PIDFILE="$ORCH_STATE_DIR/backend.pid"
if [ -f "$PIDFILE" ] && kill -0 "$(cat "$PIDFILE")" 2>/dev/null; then
  echo "[backend-down] stopping uvicorn pid $(cat "$PIDFILE")"
  kill "$(cat "$PIDFILE")"
  for _ in $(seq 1 20); do kill -0 "$(cat "$PIDFILE")" 2>/dev/null || break; sleep 0.5; done
else
  echo "[backend-down] uvicorn not running"
fi
rm -f "$PIDFILE"
if [ "${1:-}" = "--db" ]; then
  PGBIN="$(dirname "$(readlink -f "$(command -v pg_ctl)")")"
  echo "[backend-down] stopping postgres"
  "$PGBIN/pg_ctl" -D "$ORCH_PG_DIR" -m fast stop || true
fi
