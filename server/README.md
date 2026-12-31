# MaterialBox sync server

Keeps your MaterialBox library in step across devices: progress and resume points, watched
episodes, history, watchlist, Continue watching, addons and settings. One account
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

In `.env`, set `MB_DOMAIN` to your subdomain (e.g. `sync.yourdomain.com`, no `https://`). Save with Ctrl+O,
Enter, then Ctrl+X.

```bash
docker compose up -d
```

It downloads the ready-made server and starts it. (To build it from this folder instead, which takes a few minutes,
add `--build`.) Then open `https://sync.yourdomain.com/api/health` in a
browser. It should show `{"ok":true,...}`.

For the first sign-in, get a code that works once:

```bash
~/materialbox/server/sign-in-code.sh
```

Enter it on `https://sync.yourdomain.com`, then follow the steps there: add a passkey, try it, save the recovery codes.
After that, sign in from MaterialBox → Settings → Accounts with that address (see [Signing in](#signing-in)).

## Watching in the browser

Open `https://<your domain>/watch/` (or choose **Watch** on the web page) in Chrome, Edge or Safari and sign in. Titles
and streams come straight from your addons to the browser, not through this server.

- **What plays:** MP4 and MKV with H.264, and with HEVC or AV1 if the browser and device support them. AAC, Opus, FLAC,
  MP3 and Dolby Digital (AC-3, E-AC-3) sound. DTS and TrueHD don't play in browsers.
- **Files a site won't let browsers read:** the player offers to pass them through this server. It's off until you
  choose it, per browser (**Settings → Playback**). It uses about twice the file's size in server traffic,
  and your debrid service sees the server's address as well as yours, which some don't allow. Only signed-in devices
  can use it, and it never reaches addresses on the server's own network.
- **The look:** the phone app's. Each page takes its colour from the title's poster. If the poster's site doesn't let
  browsers read it, that one picture comes through this server once, and the browser remembers the colour.
- **Play and Streams:** Play starts the best file by itself. The button with the sliders opens the quality dial, with the
  whole list one tap further.
- **The watch page:** the title's buttons, episodes and what to watch next are below or beside the video. Go back, or swipe down on a phone, and the
  video keeps playing small while you look around.
- **Skipping, languages and filters:** skip buttons for anime, Up next, the audio and subtitles picked for each show,
  and your stream filters are the same as in the apps, and sync with them.
- **Not there yet:** downloads, the calendar and AI search.

The player uses [Mediabunny](https://mediabunny.dev) and its AC-3 extension, under the Mozilla Public License 2.0; the
licence is next to the files in `src/main/resources/web/watch/lib`. The only change is the import path in `ac3.js`.

## Moving covers for MB Music

MB Music can show an album's moving cover on the album's page and in the player. A small extra container finds them:
[Apple Music Animated Artworks](https://github.com/m8tec/apple-music-animated-artworks), made by someone else. It's off
unless you turn it on:

```bash
printf '\nCOMPOSE_PROFILES=covers\n' >> ~/materialbox/server/.env && ~/materialbox/server/update.sh
```

Then turn on **Moving covers** in MB Music, under Settings → Covers and lyrics. It needs server 1.18.0 or later.

- It reads Apple Music's public web pages, which isn't an official service. Apple's terms may not allow it, and it can stop
  working at any time. Only some albums have a moving cover.
- Only devices signed in to this server can use it, through the server itself. It isn't reachable from outside.
- Unlike what MB Music syncs, the artist and album names it's asked about can be read on this server, and it remembers them.
  The clips go straight from Apple to your device.

To turn it off, remove that line from `.env`, then:

```bash
cd ~/materialbox/server && docker compose rm -sf covers && docker compose up -d
```

## MB Books' extensions through this server

With **Through your server** on (MB Books → Extensions), everything its Mihon extensions load goes through this server:
your internet provider only sees that you're connected to it. It needs server 1.22.0 or later, and nothing to set up.

- Only signed-in devices can use it, for websites on the internet only. Which sites you visit isn't written down here.
- The sites see this server's address, and so does whoever hosts it. Some sites don't let servers in.

### Human checks for MB Books

[FlareSolverr](https://github.com/FlareSolverr/FlareSolverr), made by someone else, can pass sites' "I am human" checks with
a browser on this server. It's off unless you turn it on, and needs about 1 GB of free memory while it works:

```bash
cd ~/materialbox/server && (grep -q '^COMPOSE_PROFILES=' .env && sed -i '/^COMPOSE_PROFILES=/{/solver/!s/$/,solver/}' .env || printf '\nCOMPOSE_PROFILES=solver\n' >> .env) && ./update.sh
```

- A pass only counts for the address that earned it, so it's only used while **Through your server** is on.
- It doesn't get past every check, and can stop working when sites change theirs. MB Books then shows you the site's own check.
- Only this server can reach it, and its log doesn't keep the addresses it's asked about.

To turn it off, take `solver` out of that line in `.env`, then:

```bash
cd ~/materialbox/server && docker compose rm -sf solver && docker compose up -d
```

## The web page

Open `https://<your domain>` in any browser and sign in. For each profile:

- **Profile & addons:** rename it, choose its picture (a face from a show, or one of the original characters in any
  colour), or delete it; add and remove its addons, or copy addons
  from another profile.
- **Library:** see Continue watching, the watchlist and watch history, and remove anything.
- **Settings:** theme, pure black, trailer previews, autoplay, skipping, and which
  player (mpv or ExoPlayer) to use for anime, shows and movies.

**Sign-in & security** has your passkeys and recovery codes. Under **Account** you can sign in a device with a code and
download a backup, and under **Signed-in devices** sign any device out. Devices pick up changes the next time the app opens; a phone using a
deleted profile moves to another one by itself.

## Signing in

There is no password. A passkey is your fingerprint, face or device PIN, and it only works on your own domain, so a
look-alike page gets nothing. Add one on each phone and computer you use, unless your password manager already shares
them: on the web page under **Sign-in & security**, or on an Android phone in the app (Settings → Accounts).

- **Phone:** the app signs in with a passkey, or with a code.
- **Windows:** the phone shows a code (Settings → Accounts → **Sign in a device**, or in MB Music Settings → Sync →
  **Add a device**). Type it on the PC. It works once, for 5 minutes, so only type it on a device you own.
- **TV:** choose **Sign in with a code** on the device. It shows a code like `ABCD-EFGH` for 10 minutes.
  Enter it on a signed-in phone (Settings → Accounts → **Sign in a device**) or on the web page under **Account → Sign
  in a device**. Only approve a code you can see on your own device.
- **Browsers** are signed out after 30 days without use. The apps stay signed in.
- Adding or removing a passkey, setting a PIN and downloading a backup ask again who you are, unless you signed in or
  confirmed within the last 10 minutes.

**Lost every passkey?** Choose **Use a recovery code** when signing in; each code works once. Without codes either, run
this on the server and enter the code it prints in the same place. It works once, within an hour:

```bash
~/materialbox/server/sign-in-code.sh
```

**Changing the domain** makes the existing passkeys useless, because they belong to the old one. Run
`sign-in-code.sh`, sign in on the new address and add new ones.

## Everyday tasks

**Update** to the latest version:

```bash
~/materialbox/server/update.sh
```

It downloads the new version, restarts, waits until the server answers and removes the old version.

**See what it's doing:** `docker compose logs -f server` (Ctrl+C to stop watching).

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
- Signing in gives a device a token; only a hash of each token is stored, and any device can be signed out
  individually. For passkeys the server stores only their public half. Recovery codes are stored as hashes.
- Code and PIN guesses are limited for each visitor, so nobody can lock you out by guessing.
- `/.well-known/assetlinks.json` tells Android that MaterialBox and MB Music may use this server's passkeys.
- Sync is per profile (plus an account-wide area for addons): each change carries the time it
  was made, the newest change wins, and devices fetch whatever changed since they last synced.
- [MB Music](https://github.com/xrsn8r/MaterialBox-Music) syncs through the same account and profiles, in a space of its
  own. It encrypts everything on the device, so the server can't read it. When one of its devices approves another, the
  key passes through here sealed for the new device only. It needs server 1.14.0 or later.
- [MB Tube](https://github.com/xrsn8r/MB-Tube) does the same, in its own space and with its own key. It needs server 1.19.0
  or later.
- [MB Books](https://github.com/xrsn8r/MB-Books) too: your library, places, bookmarks and highlights, but not the files. It
  needs server 1.21.0 or later.
- MB Music's **Connect** keeps one queue for all of a profile's devices, over a live connection at `/api/music/live`. The
  server remembers the latest queue and which device plays it, and passes requests between devices. What's in the queue
  is encrypted too. The music itself never goes through here. It needs server 1.15.0 or later.
