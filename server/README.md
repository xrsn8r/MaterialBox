# MaterialBox sync server

Keeps your MaterialBox library in step across devices: progress and resume points, watched
episodes, history, watchlist, Continue watching, addons and settings. One account (your password)
with up to 8 profiles. Runs on your own server in Docker, with HTTPS set up automatically.

## What you need

- A Linux server with Docker (Ubuntu 24.04 is what this was tested on).
- A domain or subdomain pointing at the server, e.g. `sync.yourdomain.com`.
- Ports 80 and 443 open on the server (Caddy uses 80 to get the HTTPS certificate).

## 1. Point your domain at the server

Find the server's public IP address. On the server:

```bash
curl -4 ifconfig.me
```

In Cloudflare: open your domain → **DNS** → **Records** → **Add record**:

| Type | Name | IPv4 address | Proxy status |
|---|---|---|---|
| A | `sync` | the IP from above | **DNS only** (grey cloud) |

Leave the proxy off (grey cloud). Caddy gets its own certificate, and the orange-cloud proxy
would get in the way of that.

Check it worked (can take a few minutes):

```bash
getent hosts sync.yourdomain.com
```

It should print your server's IP.

## 2. Check nothing else is using ports 80 and 443

```bash
sudo ss -tlnp | grep -E ':(80|443)\b'
```

No output means they're free. If something shows up (often nginx or apache), stop it first, or
ask for help fitting the two together.

If the server has a firewall enabled (`sudo ufw status` says "active"), allow the ports:

```bash
sudo ufw allow 80,443/tcp && sudo ufw allow 443/udp
```

## 3. Install and start

```bash
git clone https://github.com/xrsn8r/MaterialBox.git ~/materialbox
cd ~/materialbox/server
cp .env.example .env
nano .env
```

In `.env`, set `MB_DOMAIN` to your subdomain (e.g. `sync.yourdomain.com`, no `https://`) and
`MB_PASSWORD` to the password you'll sign in with (at least 12 characters). Save with Ctrl+O,
Enter, then Ctrl+X.

```bash
docker compose up -d --build
```

The first build takes a few minutes. Then open `https://sync.yourdomain.com/api/health` in a
browser. It should show `{"ok":true,...}`. Sign in from MaterialBox → Settings → Accounts with
that address and your password.

## The web page

Open `https://<your domain>` in any browser and sign in with the account password to:

- add, rename, recolour and delete profiles (each with its watch counts)
- add and remove each profile's addons, or copy addons from another profile
- see signed-in devices and sign them out

Devices pick up addon changes the next time the app opens. A phone using a deleted profile moves to
another one by itself.

## Everyday tasks

**Update** to the latest version:

```bash
cd ~/materialbox && git pull && cd server && docker compose up -d --build
```

**See what it's doing:** `docker compose logs -f server` (Ctrl+C to stop watching).

**Change the password:** edit `MB_PASSWORD` in `.env`, then `docker compose up -d`. Devices that
are already signed in stay signed in; sign them out from the app's device list if needed.

**Backups:** the server saves a copy of its database every night at 04:00 (server time) and
keeps the last 7. To copy them off the server:

```bash
docker compose cp server:/data/backups ./backups
```

To restore one, stop the server (`docker compose stop server`), copy the backup over
`/data/materialbox.db` with `docker compose cp`, and start it again.

## How it works

- `server` is the API (Kotlin/Ktor) with a SQLite database in the `materialbox-data` volume.
- `caddy` serves it over HTTPS and renews the certificate on its own.
- Signing in exchanges the password for a device token; only a hash of each token is stored, and
  any device can be signed out individually. Password guesses are limited to 5 a minute.
- Sync is per profile (plus an account-wide area for addons): each change carries the time it
  was made, the newest change wins, and devices fetch whatever changed since they last synced.
