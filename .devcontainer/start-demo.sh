#!/usr/bin/env bash
# Starts the full Prism demo stack inside a Codespace and waits until the gateway answers.
set -euo pipefail
cd "$(dirname "$0")/.."

echo "Starting Prism (PostgreSQL + mock providers + gateway). First start builds the image: ~3-5 minutes."
docker compose -f docker-compose.demo.yml up -d --build

for _ in $(seq 1 90); do
  if curl -fsS -o /dev/null http://localhost:8080/console.html; then
    echo
    echo "Prism is up: open the forwarded port 8080 (Ports tab) for the ops console."
    echo "Admin token: prism-admin-dev   Try it: see docs/TRY_IT.md"
    exit 0
  fi
  sleep 2
done
echo "Gateway did not answer yet; check: docker compose -f docker-compose.demo.yml logs gateway" >&2
