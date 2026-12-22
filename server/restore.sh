#!/usr/bin/env bash
# Puts a backup back. Without a name it lists the nightly ones; a path restores a downloaded file.
#   ./restore.sh                       list the backups on the server
#   ./restore.sh <name from the list>
#   ./restore.sh ~/my-backup.db
# The current data is kept in /data/before-restore until the next restore.
set -euo pipefail
cd "$(dirname "$0")"
inside() { docker compose run --rm --no-deps -T --entrypoint bash server -c "$@"; }
if [ $# -eq 0 ]; then
  echo "Backups on this server:"
  inside 'ls -1 /data/backups 2>/dev/null' < /dev/null
  exit 0
fi
if [ -f "$1" ]; then
  inside 'cat > /data/restore.tmp' < "$1"
else
  inside 'cp -- "/data/backups/$(basename -- "$1")" /data/restore.tmp' _ "$1" < /dev/null
fi
if ! inside 'head -c 15 /data/restore.tmp | grep -q "^SQLite format 3"' < /dev/null; then
  inside 'rm -f /data/restore.tmp' < /dev/null
  echo "That isn't a MaterialBox backup. Nothing was changed."; exit 1
fi
docker compose stop server
inside 'rm -rf /data/before-restore && mkdir /data/before-restore && mv /data/materialbox.db* /data/before-restore/ && mv /data/restore.tmp /data/materialbox.db && touch /data/restored' < /dev/null
docker compose up -d --wait --wait-timeout 120
echo "Restored. Devices pick it up the next time they sync. One added since the backup needs signing in again."
