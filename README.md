# MaterialBox

An anime, TV and movie app for Android, built for the Pixel 9 Pro with Material 3 Expressive.

- **Browse and search** anime (via the Anime Kitsu addon) and movies and TV (via Cinemeta), with seasons and episodes.
- **Stream** from Stremio addons you add yourself (paste a manifest URL or tap a `stremio://` install link).
  MaterialBox plays direct HTTP streams; torrent-only results need a debrid service configured in the addon.
- **Two players:** mpv for anime (styled ASS subtitles, broad codec support) and ExoPlayer for movies and TV.
  Either can be chosen per content type in Settings, and a stream that fails in one can be retried in the other.
- **Continue watching:** resume points are saved every 10 seconds and when you leave the player.
- **Pixel 9 Pro:** dynamic color, edge-to-edge, predictive back, auto picture-in-picture, arm64-only release builds.

MaterialBox hosts no content. It shows public metadata and plays links from addons you choose to install.

## Building

Requires JDK 21 and the Android SDK with platform `android-37.2`.

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The debug APK installs alongside release builds (`app.materialbox.debug`). See [RELEASING.md](RELEASING.md) for signed releases.
