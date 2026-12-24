#!/bin/sh
# Turns password sign-in back on, for when every passkey and recovery code is lost.
# The password goes back to the one in server/.env. Devices stay signed in.
set -e
cd "$(dirname "$0")"
docker compose exec -T server touch /data/password-on
docker compose restart server
echo "The password works again. Sign in on your server's web page with the one in $(pwd)/.env (MB_PASSWORD), then add a passkey."
