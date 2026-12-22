#!/usr/bin/env bash
# Updates the sync server to the latest version and waits until it answers.
set -euo pipefail
cd "$(dirname "$0")"
git pull --ff-only
docker compose pull caddy
if ! docker compose pull server; then
  echo "Couldn't download the ready-made server, so building it here (a few minutes)."
  docker compose build server
fi
docker compose up -d --remove-orphans --wait --wait-timeout 120
# The previous version of the server's image.
docker image prune -f --filter label=org.opencontainers.image.source=https://github.com/xrsn8r/MaterialBox > /dev/null
echo "The sync server is up to date and running."
