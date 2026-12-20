# MaterialBox

An anime, TV and movie app for Android, built for the Pixel 9 Pro with Material 3 Expressive.

- **Your addon, your library:** catalogs, search, details and streams all come from the Stremio addons you add,
  such as your own AIOStreams instance. MaterialBox has no built-in metadata source.
  Add one by pasting its manifest URL in Settings or tapping a `stremio://` install link.
- **Direct streams only:** there is no torrent engine; streams play when your addon returns direct links
  (for example through a debrid service configured in AIOStreams).
- **Anime IDs:** TVDB-keyed anime (one show, all seasons) is shown with its real seasons; Kitsu/MAL/AniList-style
  IDs are shown as single seasons. Anime is recognised by the addon's `anime` type, an anime-database ID, or the Anime genre.
- **Two players:** mpv for anime (styled ASS subtitles, broad codec support) and ExoPlayer for movies and TV.
  Either can be chosen per content type in Settings, and a stream that fails in one can be retried in the other.
- **Continue watching:** resume points are saved every 10 seconds and when you leave the player.
- **Pixel 9 Pro:** dynamic color, edge-to-edge, predictive back, auto picture-in-picture, arm64-only release builds.

MaterialBox hosts no content. It shows what your installed addons provide and plays the links they return.

## Android TV / Google TV

The same APK runs on TVs (tested for the onn 4K streaming box). On a TV it opens a remote-friendly
interface instead of the phone one: a side rail (Home, Search, Library, Settings), poster rows that
follow the D-pad, a details page with seasons and episodes, a stream list, and a full-screen player.

- Sign in to your sync server on first launch; profiles, addons, watchlist and progress follow.
- Player keys: OK plays/pauses (or presses Skip opening / Up next when shown), left/right seek
  (hold to go faster), up/down show the controls, Back hides them and then leaves.
- Kept light for low-power boxes: no blur, no ambient glow, SurfaceView video, simple transitions.
- Includes 32-bit ARM code, since boxes like the onn 4K run a 32-bit system.

## Building

Requires JDK 21 and the Android SDK with platform `android-37.2`.

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The debug APK installs alongside release builds (`app.materialbox.debug`). See [RELEASING.md](RELEASING.md) for signed releases.
