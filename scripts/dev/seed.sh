#!/usr/bin/env bash
# Seed the local backend with a few categories and tasks. Skips if any tasks already exist.
set -euo pipefail
. "$(dirname "$0")/dev.env"
B="http://127.0.0.1:$ORCH_API_PORT"
TOKEN="$(curl -fsS -X POST "$B/auth/login" -H 'Content-Type: application/json' \
  -d "{\"username\":\"$ORCH_ADMIN_USER\",\"password\":\"$ORCH_ADMIN_PASS\"}" | python3 -c 'import sys,json;print(json.load(sys.stdin)["access_token"])')"
api() { curl -fsS -X "$1" "$B$2" -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' ${3:+-d "$3"}; }
jid() { python3 -c 'import sys,json;print(json.load(sys.stdin)["id"])'; }
if [ "$(api GET '/api/tasks?include_done=true' | python3 -c 'import sys,json;print(len(json.load(sys.stdin)))')" != 0 ]; then
  echo "[seed] tasks already exist; skipping"; exit 0
fi
today=$(date +%F); tomorrow=$(date -d '+1 day' +%F); nextweek=$(date -d '+7 days' +%F); yesterday=$(date -d '-1 day' +%F)
echo "[seed] creating categories and tasks"
home=$(api POST /api/task-categories '{"name":"Home"}' | jid)
work=$(api POST /api/task-categories '{"name":"Work"}' | jid)
errands=$(api POST /api/task-categories '{"name":"Errands"}' | jid)
t() { api POST /api/tasks "$1" >/dev/null; }
t "{\"title\":\"Pay electric bill\",\"category_id\":\"$home\",\"due_date\":\"$yesterday\"}"
t "{\"title\":\"Fix kitchen faucet\",\"category_id\":\"$home\",\"due_date\":\"$today\"}"
t "{\"title\":\"Water plants\",\"category_id\":\"$home\"}"
t "{\"title\":\"Send weekly report\",\"category_id\":\"$work\",\"due_date\":\"$tomorrow\"}"
t "{\"title\":\"Review pull requests\",\"category_id\":\"$work\",\"due_date\":\"$today\"}"
t "{\"title\":\"Plan next quarter\",\"category_id\":\"$work\",\"due_date\":\"$nextweek\"}"
t "{\"title\":\"Buy groceries\",\"category_id\":\"$errands\",\"due_date\":\"$tomorrow\"}"
t "{\"title\":\"Return package\",\"category_id\":\"$errands\"}"
echo "[seed] done"
