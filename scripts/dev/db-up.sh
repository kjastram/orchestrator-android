#!/usr/bin/env bash
# Start the dev Postgres cluster (port 5433) and make sure role/db "orchestrator" exist.
set -euo pipefail
. "$(dirname "$0")/dev.env"
PGBIN="$(dirname "$(readlink -f "$(command -v pg_ctl)")")"
mkdir -p "$ORCH_STATE_DIR"
if [ ! -f "$ORCH_PG_DIR/PG_VERSION" ]; then
  echo "[db-up] initdb in $ORCH_PG_DIR"
  mkdir -p "$ORCH_PG_DIR"
  "$PGBIN/initdb" -D "$ORCH_PG_DIR" -U postgres --auth=trust -E UTF8 >/dev/null
fi
if "$PGBIN/pg_ctl" -D "$ORCH_PG_DIR" status >/dev/null 2>&1; then
  echo "[db-up] postgres already running"
else
  echo "[db-up] starting postgres on 127.0.0.1:$ORCH_PG_PORT"
  "$PGBIN/pg_ctl" -D "$ORCH_PG_DIR" -l "$ORCH_STATE_DIR/postgres.log" -w \
    -o "-p $ORCH_PG_PORT -c listen_addresses=127.0.0.1 -c unix_socket_directories=/tmp" start >/dev/null
fi
PSQL=("$PGBIN/psql" -h 127.0.0.1 -p "$ORCH_PG_PORT" -U postgres -v ON_ERROR_STOP=1 -qtA)
if [ "$("${PSQL[@]}" -d postgres -c "select 1 from pg_roles where rolname='orchestrator'")" != 1 ]; then
  echo "[db-up] creating role orchestrator"
  "${PSQL[@]}" -d postgres -c "create role orchestrator login superuser password 'orchestrator'"
fi
if [ "$("${PSQL[@]}" -d postgres -c "select 1 from pg_database where datname='orchestrator'")" != 1 ]; then
  echo "[db-up] creating database orchestrator"
  "${PSQL[@]}" -d postgres -c "create database orchestrator owner orchestrator"
fi
echo "[db-up] ready: postgresql://orchestrator@127.0.0.1:$ORCH_PG_PORT/orchestrator"
