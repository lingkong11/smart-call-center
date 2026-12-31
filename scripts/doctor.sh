#!/usr/bin/env bash
set -euo pipefail

echo "== app /actuator/health =="
curl -fsS http://localhost:8080/actuator/health
echo

echo "== app /api/health/doctor =="
curl -fsS http://localhost:8080/api/health/doctor
echo

echo "== freeswitch status =="
docker compose exec -T freeswitch fs_cli -x "status"

echo "== mod_audio_fork =="
docker compose exec -T freeswitch fs_cli -x "module_exists mod_audio_fork"

echo "== sip registrations =="
docker compose exec -T freeswitch fs_cli -x "sofia status profile internal reg"
