#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BASE="${BASE_URL:-http://localhost:8080}"

docker compose -f "$ROOT/docker-compose.yml" ps --format 'table {{.Name}}\t{{.Status}}'

curl -fsS "$BASE/actuator/health"; echo
curl -fsS "$BASE/api/health/doctor"; echo
curl -fsS "$BASE/" | grep -q "系统配置" && echo "console: OK"
curl -fsS "$BASE/api/calls?page=1&size=5" | head -c 300; echo
curl -fsS "$BASE/api/config" | head -c 300; echo

echo "loopback: MSYS_NO_PATHCONV=1 docker run --rm --network container:smart-call-center-freeswitch-1 -v \"$ROOT/scripts:/scripts:ro\" python:3.11-alpine python /scripts/p0_loopback_check.py --host 172.19.0.2 --listen-ip 172.19.0.2"
