#!/usr/bin/env bash
# Private single-tenant deployment bootstrap. No platform SaaS service required.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
COMPOSE="docker compose -f $ROOT/docker-compose.yml"
ENV_FILE="$ROOT/.env"
OFFLINE_DIR="${1:-$ROOT/offline-images}"
BASE="${BASE_URL:-http://localhost:8080}"
PG_USER="${PG_USER:-callcenter}"
PG_DATABASE="${PG_DATABASE:-call_center}"
COMPOSE_UP_ARGS=()

if [[ -d "$OFFLINE_DIR" ]] && compgen -G "$OFFLINE_DIR/*.tar" > /dev/null; then
  echo "== loading offline images from $OFFLINE_DIR =="
  for archive in "$OFFLINE_DIR"/*.tar; do
    docker load -i "$archive"
  done
  COMPOSE_UP_ARGS+=(--no-build)
else
  COMPOSE_UP_ARGS+=(--build)
fi

if [[ ! -f "$ENV_FILE" ]]; then
  echo "== creating .env from .env.example =="
  cp "$ROOT/.env.example" "$ENV_FILE"
fi

echo "== enforcing fixed single tenant =="
sed -i.bak -E 's/^TENANT_MODE=.*/TENANT_MODE=private/' "$ENV_FILE"
sed -i.bak -E 's/^DEFAULT_TENANT_ID=.*/DEFAULT_TENANT_ID=1/' "$ENV_FILE"
sed -i.bak -E 's/^ALLOW_ANONYMOUS_DEFAULT=.*/ALLOW_ANONYMOUS_DEFAULT=true/' "$ENV_FILE"
rm -f "$ENV_FILE.bak"

echo "== starting four containers =="
$COMPOSE up -d "${COMPOSE_UP_ARGS[@]}"

echo "== waiting for app health =="
READY=0
for attempt in $(seq 1 60); do
  if curl -fsS "$BASE/actuator/health" >/dev/null 2>&1; then
    READY=1
    break
  fi
  sleep 2
done
test "$READY" = "1"

echo "== verifying tenant seed =="
$COMPOSE exec -T postgres psql -U "$PG_USER" -d "$PG_DATABASE" -tAc "SELECT id, name FROM tenant WHERE id = 1"

echo "== seeding initial knowledge document (idempotent) =="
curl -fsS -X POST "$BASE/api/v1/knowledge/docs" \
  -H 'Content-Type: application/json' \
  -d '{"docKey":"private-welcome","title":"私有化部署欢迎语与常见问题","content":"您好，欢迎使用智能语音客服。可以查询订单、了解退换货政策，也可以说转人工联系坐席。订单查询需要提供八位订单号。"}'
echo

echo "== warming hybrid retrieval =="
WARMED=0
for attempt in 1 2 3; do
  if curl -fsS -X POST "$BASE/api/v1/retrieval" \
    -H 'Content-Type: application/json' \
    -d '{"channel":"IM","sessionId":"private-warmup","query":"订单查询需要提供什么","topK":3,"timeoutMs":250}' \
    | grep -q '"hits":\[{'; then
    WARMED=1
    break
  fi
  sleep 1
done
test "$WARMED" = "1" && echo "retrieval warmup: OK"

echo "== checking local extension dialplan =="
$COMPOSE exec -T freeswitch fs_cli -x "sofia status profile internal reg"

echo "private init complete: tenant=1 mode=private"
