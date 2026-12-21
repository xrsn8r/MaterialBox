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

Open `https://<your domain>` in any browser and sign in with the account password. For each profile:

- **Profile & addons:** rename, recolour or delete it; add and remove its addons, or copy addons
  from another profile.
- **Library:** see Continue watching, the watchlist and watch history, and remove anything.
- **Settings:** theme, pure black, trailer previews, autoplay, skipping, ambient mode, and which
  player (mpv or ExoPlayer) to use for anime, shows and movies.

Under **Account** you can sign in a device with a code, change the password and download a backup,
and under **Signed-in
devices** sign any device out. Devices pick up changes the next time the app opens; a phone using a
deleted profile moves to another one by itself.

**Signing in a TV or computer without typing the password:** on the device choose **Sign in with a
code**. It shows a code like `ABCD-EFGH` for 10 minutes. Enter it on a signed-in phone (Settings →
Accounts → **Sign in a device**) or under **Account → Sign in a device** on this page.

**Forgot a password you changed on the web page?** Add `MB_PASSWORD_RESET=1` to `.env`, run
`docker compose up -d`, sign in with the `.env` password, then remove that line and run
`docker compose up -d` again.

## Everyday tasks

**Update** to the latest version:

```bash
cd ~/materialbox && git pull && cd server && docker compose up -d --build
```

**See what it's doing:** `docker compose logs -f server` (Ctrl+C to stop watching).

**Change the password:** use Account on the web page. (Editing `MB_PASSWORD` in `.env` only takes
effect if the password was never changed on the web page; see the reset steps above.)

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
