#!/bin/sh
# Prints a code that signs in once on your server's web page: the first time, or when every passkey and recovery code is lost.
set -e
cd "$(dirname "$0")"
code=$(docker compose exec -T server /opt/materialbox/bin/materialbox-server code)
echo "Your sign-in code: $code"
echo "It works once, within an hour. Enter it on your server's web page, then add a passkey there."
