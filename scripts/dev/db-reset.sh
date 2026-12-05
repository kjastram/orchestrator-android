#!/usr/bin/env bash
# Drop and recreate the DEV database (127.0.0.1:5433 only), migrate, restart the backend.
# Never touches any other server. Run seed.sh afterwards for sample data.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/dev.env"
[ "$ORCH_PG_PORT" = 5433 ] || { echo "[db-reset] refusing: ORCH_PG_PORT is $ORCH_PG_PORT, expected 5433"; exit 1; }
case "$DATABASE_URL" in
  *@127.0.0.1:5433/*) ;;
  *) echo "[db-reset] refusing: DATABASE_URL is not the local dev DB"; exit 1 ;;
esac
"$HERE/backend-down.sh"
"$HERE/db-up.sh"
PGBIN="$(dirname "$(readlink -f "$(command -v pg_ctl)")")"
PSQL=("$PGBIN/psql" -h 127.0.0.1 -p 5433 -U postgres -v ON_ERROR_STOP=1 -qtA -d postgres)
echo "[db-reset] dropping and recreating database orchestrator on 127.0.0.1:5433"
"${PSQL[@]}" -c "select pg_terminate_backend(pid) from pg_stat_activity where datname='orchestrator' and pid <> pg_backend_pid()" >/dev/null
"${PSQL[@]}" -c "drop database if exists orchestrator"
"${PSQL[@]}" -c "create database orchestrator owner orchestrator"
# backend-up runs the migrations and starts uvicorn (fresh in-memory fake Google too).
"$HERE/backend-up.sh"
