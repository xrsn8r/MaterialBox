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
docker compose up -d
```

It downloads the ready-made server and starts it. (To build it from this folder instead, which takes a few minutes,
add `--build`.) Then open `https://sync.yourdomain.com/api/health` in a
browser. It should show `{"ok":true,...}`. Sign in from MaterialBox → Settings → Accounts with
that address and your password.

## Watching in the browser

Open `https://<your domain>/watch/` (or choose **Watch** on the web page) in Chrome, Edge or Safari and sign in. Titles
and streams come straight from your addons to the browser, not through this server.

- **What plays:** MP4 and MKV with H.264, and with HEVC or AV1 if the browser and device support them. AAC, Opus, FLAC,
  MP3 and Dolby Digital (AC-3, E-AC-3) sound. DTS and TrueHD don't play in browsers.
- **Files a site won't let browsers read:** the player offers to pass them through this server. It's off until you
  choose it, per browser (your profile picture → **Playback**). It uses about twice the file's size in server traffic,
  and your debrid service sees the server's address as well as yours, which some don't allow. Only signed-in devices
  can use it, and it never reaches addresses on the server's own network.
- **The watch page:** the video's colours glow around it (Ambient mode, in your profile picture → **Playback**), with
  the title's buttons, episodes and what to watch next below or beside it. Go back, or swipe down on a phone, and the
  video keeps playing small while you look around.
- **Skipping, languages and filters:** skip buttons for anime, Up next, the audio and subtitles picked for each show,
  and your stream filters are the same as in the apps, and sync with them.
- **Not there yet:** downloads, the calendar and AI search.

The player uses [Mediabunny](https://mediabunny.dev) and its AC-3 extension, under the Mozilla Public License 2.0; the
licence is next to the files in `src/main/resources/web/watch/lib`. The only change is the import path in `ac3.js`.

## The web page

Open `https://<your domain>` in any browser and sign in with the account password. For each profile:

- **Profile & addons:** rename it, choose its character and colour, or delete it; add and remove its addons, or copy addons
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
~/materialbox/server/update.sh
```

It downloads the new version, restarts, waits until the server answers and removes the old version.

**See what it's doing:** `docker compose logs -f server` (Ctrl+C to stop watching).

**Change the password:** use Account on the web page. (Editing `MB_PASSWORD` in `.env` only takes
effect if the password was never changed on the web page; see the reset steps above.)

**Backups:** the server saves a copy of its database every night at 04:00 (server time) and
keeps the last 7. To copy them off the server:

```bash
docker compose cp server:/data/backups ./backups
```

Keep a copy somewhere else too, since these are lost if the whole server is: the web page's **Account → Download a
backup** saves one to your computer.

To restore, run `./restore.sh` to list the server's own backups, then `./restore.sh <name>` with one of them, or
with the path of a file you copied to the server. What was there before is kept in `/data/before-restore`.

**Is it healthy?** `docker compose ps` says `healthy` when the server is answering.

## How it works

- `server` is the API (Kotlin/Ktor) with a SQLite database in the `materialbox-data` volume.
- `caddy` serves it over HTTPS and renews the certificate on its own.
- The server image is built and tested by GitHub Actions (`.github/workflows/server-image.yml`) whenever `server/`
  changes. Logs are kept to 30 MB per container, and a crashed server restarts by itself.
- Signing in exchanges the password for a device token; only a hash of each token is stored, and
  any device can be signed out individually. Password guesses are limited to 5 a minute.
- Sync is per profile (plus an account-wide area for addons): each change carries the time it
  was made, the newest change wins, and devices fetch whatever changed since they last synced.
