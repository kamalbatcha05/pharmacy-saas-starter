#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

if ! command -v docker >/dev/null 2>&1 || ! docker compose version >/dev/null 2>&1; then
  echo "Docker with the Compose plugin is required." >&2
  exit 1
fi

docker compose up -d postgres

(
  cd "$ROOT/backend"
  exec mvn spring-boot:run
) &
API_PID=$!

(
  cd "$ROOT/frontend"
  exec npm run dev
) &
WEB_PID=$!

cleanup() {
  kill "$API_PID" "$WEB_PID" 2>/dev/null || true
  wait "$API_PID" "$WEB_PID" 2>/dev/null || true
}
trap cleanup EXIT INT TERM

echo "API: http://localhost:8080"
echo "Web: http://localhost:5173"
wait "$API_PID" "$WEB_PID"
