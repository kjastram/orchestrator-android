#!/usr/bin/env bash
# Usage: make-suggestion.sh [title]  -> prints the id of a new open suggestion.
# Creates a todo through the API, then inserts a pending suggestion for it straight into the
# DEV database (127.0.0.1:5433), so quiet hours and the 3-per-day limit don't get in the way
# of tests. Slot: the next full hour, 30 minutes.
set -euo pipefail
. "$(dirname "$0")/dev.env"
[ "$ORCH_PG_PORT" = 5433 ] || { echo "refusing: not the dev DB port" >&2; exit 1; }
title="${1:-E2E suggestion}"
B="http://127.0.0.1:$ORCH_API_PORT"
TOKEN="$(curl -fsS -X POST "$B/auth/login" -H 'Content-Type: application/json' \
  -d "{\"username\":\"$ORCH_ADMIN_USER\",\"password\":\"$ORCH_ADMIN_PASS\"}" | python3 -c 'import sys,json;print(json.load(sys.stdin)["access_token"])')"
tid="$(curl -fsS -X POST "$B/api/tasks" -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d "$(python3 -c 'import json,sys;print(json.dumps({"title":sys.argv[1]}))' "$title")" | python3 -c 'import sys,json;print(json.load(sys.stdin)["id"])')"
PGBIN="$(dirname "$(readlink -f "$(command -v pg_ctl)")")"
"$PGBIN/psql" -h 127.0.0.1 -p 5433 -U orchestrator -d orchestrator -v ON_ERROR_STOP=1 -qtA -c "
insert into task_suggestions (id, task_id, run_id, notify_at, slot_start, slot_end, message, reason, status)
values (gen_random_uuid(), '$tid', 'e2e', now(),
        date_trunc('hour', now()) + interval '1 hour', date_trunc('hour', now()) + interval '90 minutes',
        'Good time to get this done', 'e2e fixture', 'pending')
returning id"
