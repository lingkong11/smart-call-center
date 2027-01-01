#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
COMPOSE="docker compose -f $ROOT/docker-compose.yml"
BASE="${BASE_URL:-http://localhost:8080}"
PG_USER="${PG_USER:-callcenter}"
PG_DATABASE="${PG_DATABASE:-call_center}"

echo "== app /actuator/health =="
curl -fsS "$BASE/actuator/health"; echo

echo "== app /api/health/doctor =="
DOCTOR="$(curl -fsS "$BASE/api/health/doctor")"
echo "$DOCTOR"
echo "$DOCTOR" | grep -q '"postgres":"OK"' && echo "postgres(app): OK"

echo "== PostgreSQL / pgvector =="
PGEXT="$($COMPOSE exec -T postgres psql -U "$PG_USER" -d "$PG_DATABASE" -tAc "SELECT extname FROM pg_extension WHERE extname = 'vector'")"
test "$(echo "$PGEXT" | tr -d '[:space:]')" = "vector" && echo "pgvector extension: OK"
$COMPOSE exec -T postgres psql -U "$PG_USER" -d "$PG_DATABASE" -tAc "SELECT count(*) FROM flyway_schema_history WHERE success = true"

echo "== Elasticsearch / IK =="
ES_EXEC="$COMPOSE exec -T elasticsearch"
$ES_EXEC curl -fsS http://localhost:9200/_cluster/health; echo
$ES_EXEC curl -fsS http://localhost:9200/_cat/plugins?v | grep -q "analysis-ik" && echo "IK plugin: OK"
ANALYZE="$($ES_EXEC curl -fsS -X POST http://localhost:9200/_analyze -H 'Content-Type: application/json' \
  -d '{"analyzer":"ik_smart","text":"智能语音外呼知识库"}')"
echo "$ANALYZE" | grep -q '"token"' && echo "IK analyzer: OK"

echo "== model probe =="
if echo "$DOCTOR" | grep -q '"modelConfigured":true'; then
  echo "model configuration: online"
else
  echo "model configuration: offline-fallback"
fi
if [[ -n "${EMBEDDING_ENDPOINT:-}" && -n "${DASHSCOPE_API_KEY:-}" ]]; then
  curl -fsS --max-time 5 -X POST "$EMBEDDING_ENDPOINT" \
    -H "Authorization: Bearer $DASHSCOPE_API_KEY" \
    -H 'Content-Type: application/json' \
    -d '{"model":"qwen3.7-text-embedding-flash","input":"doctor"}' >/dev/null \
    && echo "embedding endpoint: OK"
else
  echo "embedding endpoint: offline-fallback (no credentials)"
fi

echo "== freeswitch status =="
$COMPOSE exec -T freeswitch fs_cli -x "status"

echo "== mod_audio_fork =="
$COMPOSE exec -T freeswitch fs_cli -x "module_exists mod_audio_fork" | grep -q true && echo "mod_audio_fork: OK"

echo "== sip registrations =="
$COMPOSE exec -T freeswitch fs_cli -x "sofia status profile internal reg"

echo "== 440 Hz audio loopback =="
FS_CONTAINER="$(docker compose -f "$ROOT/docker-compose.yml" ps -q freeswitch)"
test -n "$FS_CONTAINER"
FS_IP="$(docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$FS_CONTAINER" | awk 'NR==1{print $1}')"
test -n "$FS_IP"
LOOPBACK=""
for attempt in 1 2; do
  LOOPBACK="$(MSYS_NO_PATHCONV=1 docker run --rm --network "container:${FS_CONTAINER}" \
    -v "$ROOT/scripts:/scripts:ro" python:3.11-alpine \
    python /scripts/p0_loopback_check.py --host "$FS_IP" --listen-ip "$FS_IP")"
  echo "$LOOPBACK"
  echo "$LOOPBACK" | grep -q '"passed": true' && break
  sleep 2
done
echo "$LOOPBACK" | grep -q '"passed": true'
