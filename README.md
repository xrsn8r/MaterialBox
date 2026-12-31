# MaterialBox

An anime, TV and movie app for Android phones, Android TV and Windows, built with Material 3 Expressive.
Everything it shows comes from the Stremio addons you add (for example your own AIOStreams instance), and
an optional self-hosted sync server keeps your profiles, progress and watchlist in step across devices.

MaterialBox hosts no content. It shows what your installed addons provide and plays the links they return.

<p>
  <img src="docs/screenshots/profiles.jpg" width="230" alt="Who's watching? profile picker">
  <img src="docs/screenshots/pin.jpg" width="230" alt="Profile PIN entry">
</p>

## Features

**Browsing**
- Home, search, catalogs and details all come from your addons. Every page takes the colour of the title you're
  on, with its artwork melting into it, and catalog rows can be reordered or hidden.
- Two app styles on phones: Material, coloured by the title you're on, and Liquid glass, pure black with controls of
  clear glass that bend what's behind them (Settings → Appearance).
- Details pages with seasons, episodes, cast, collections, "More like this" and extra ratings (TMDB and MDBList,
  each optional with your own key).
- Anime IDs: TVDB-keyed anime is shown with all its seasons; Kitsu, MAL and AniList-style IDs work too.

**Watching**
- Two players: mpv for anime (styled ASS subtitles, broad codec support) and ExoPlayer for movies and TV, chosen per
  content type, with a one-tap switch when a stream won't play.
- A player that's only the video: it opens over the whole screen, swiping up shows the episodes, and swiping down
  shrinks it to a mini-player you can browse with. Swipes for brightness, volume and seeking too.
- Skip opening, ending, recap and preview (anime-skip.com, then AniSkip), Up Next with autoplay, default audio and
  subtitle languages (Japanese with English subtitles for anime out of the box), and per-show memory of your picks.
- A quality dial for choosing a file, episodes beside the picture, subtitle styling, playback speed, a sleep timer, picture-in-picture and lock-screen
  controls.
- Downloads for offline viewing. Direct links only: there is no torrent engine, so use a debrid service or another
  direct source in your addon.

**Library and sync**
- Continue watching, a watchlist, watch history, an upcoming-episodes calendar and a home-screen widget.
- Your own sync server (see [server/](server/README.md)): one account with profiles and optional PINs, passkeys, sign-in with a
  code on TVs and PCs, and a web page for managing profiles, addons and devices.
- Simkl as a tracker: watched episodes and watchlist adds are sent to Simkl, never read back.
- Clear error messages, offline copies of details pages, and automatic retry when the connection comes back.

**Together with MB Music and MB Books** (Android phones)
- If [MB Music](https://github.com/xrsn8r/MaterialBox-Music) is on the same phone, set up once: the second app offers to continue
  with the same account and profile, and can take over your OpenRouter key.
- A film's or show's page has a Soundtrack button that opens its music there. Hold your profile picture in Settings to change apps.
- When a film or show was made from a book, manga or light novel, Read the book opens it in [MB Books](https://github.com/xrsn8r/MB-Books). That app can also use what you watch for its suggestions, once you turn that on there.

**Android TV / Google TV**
- The same APK opens a remote-friendly interface on TVs, tuned for low-power boxes like the onn 4K: a top tab bar,
  D-pad poster rows, details with episodes, and a full-screen player (OK pauses, left and right seek, up and down
  show the controls).

**Windows**
- A desktop app sharing the same addons, sync and library code, with mpv bundled. See [desktop/](desktop/README.md).

**Web**
- Runs in Chrome, Edge and Safari from your own sync server, with the same profiles, addons and progress, and the phone
  app's look: pages lit in the colour of the title, the quality dial, genres and banners. Files are
  repackaged in the browser as they play, so MKV and Dolby Digital work. See
  [Watching in the browser](server/README.md#watching-in-the-browser).

## Installing

Download from [Releases](https://github.com/xrsn8r/MaterialBox/releases/latest). After the first install, every
version updates itself: a banner slides down when a new version is out, and a "What's new" sheet shows once after
each update.

| Device | File |
|---|---|
| Phones (Pixel and other 64-bit Android 12+) | `MaterialBox-<version>.arm64-v8a.apk` |
| TV boxes running a 32-bit system (onn 4K) | `MaterialBox-<version>.armeabi-v7a.apk` |
| Not sure | `MaterialBox-<version>.apk` (works everywhere, larger) |
| Windows 10/11 | `MaterialBox-<version>.msi` |

On a TV, the free Downloader app can fetch the APK. The Windows installer isn't code-signed, so SmartScreen asks
you to confirm with **More info → Run anyway**.

## Getting started

1. **Add an addon:** Settings → Addons, paste a manifest URL (or tap a `stremio://` install link).
2. **Optional keys** (Settings → Accounts, all stored only on your device or your own server):
   TMDB for logos and full-size artwork, MDBList for extra ratings, OpenRouter for AI suggestions, Simkl for tracking, and an anime-skip.com
   client ID for skip times.
3. **Optional sync server:** follow [server/README.md](server/README.md), then sign in under Settings → Accounts.

## Building

Requires JDK 21 and the Android SDK with platform `android-37.2`.

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The debug APK installs alongside release builds (`app.materialbox.debug`). GitHub also walks through
the minified app on an emulator and taps at random, with a made-up addon that misbehaves (`scripts/try-app.py`). See [RELEASING.md](RELEASING.md) for signed
releases, [common/README.md](common/README.md) for the code MB Music and MB Tube use too, [desktop/README.md](desktop/README.md) for the Windows app and [server/README.md](server/README.md) for the
sync server. Changes are listed in [CHANGELOG.md](CHANGELOG.md).

## Pictures

The faces to choose from for a profile aren't part of this repository. The apps load them from [AniList](https://anilist.co),
[TVmaze](https://www.tvmaze.com) (CC BY-SA) and Metahub, and they belong to the makers of those shows.

## Versions

From 1.0.0 on, version numbers follow the usual pattern: bug fixes bump the last number (1.0.1), new features the
middle one (1.1.0), and big changes the first.
