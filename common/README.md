# Code all three apps use

MaterialBox, [MB Music](https://github.com/xrsn8r/MaterialBox-Music) and [MB Tube](https://github.com/xrsn8r/MB-Tube)
compile these folders into themselves, so a fix here reaches all of them. Everything is in the package `app.materialbox.common`.

| Folder | What's in it | Needs |
| --- | --- | --- |
| `core` | small helpers | Kotlin |
| `sync` | end-to-end encrypted syncing through the sync server (MB Music, MB Tube) | OkHttp, kotlinx.serialization |
| `updates` | finding and checking releases on GitHub (MB Music, MB Tube) | the same |
| `ui` | colours, corners, dragging rows to another place | Compose |
| `glass` | glass sheets and the tab bar's pill | Compose, Material 3 Expressive, Haze |
| `android` | Battery Saver | Android |
| `pages` | how pages slide, with the back gesture | Navigation |
| `player` | swipes over a video | Android, Compose |
| `desktop` | the window's own buttons and edges | Compose for desktop |
| `tests` | their tests, run with MaterialBox's | |

What differs between the apps, such as colours and words, is passed in. Nothing here may use code from one of the apps.

## Changing something

1. Change it here, run MaterialBox's tests, and push to `main`.
2. In the other two repositories, take over the new version, run their tests, and commit:

   ```bash
   git submodule update --remote materialbox
   ```

They stay on the version they were tested with until then.
