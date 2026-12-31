# Code all three apps use

MaterialBox, [MB Music](https://github.com/xrsn8r/MaterialBox-Music) and [MB Tube](https://github.com/xrsn8r/MB-Tube)
compile these folders into themselves, so a fix here reaches all of them. Everything is in the package `app.materialbox.common`.

| Folder | What's in it | Needs |
| --- | --- | --- |
| `core` | small helpers | Kotlin |
| `sync` | end-to-end encrypted syncing through the sync server (MB Music, MB Tube) | OkHttp, kotlinx.serialization |
| `updates` | finding and checking releases on GitHub (MB Music, MB Tube) | the same |
| `ui` | colours, corners, profile pictures, dragging rows to another place | Compose, Coil |
| `glass` | glass sheets, the tab bar's pill, and a slow clock for colours that drift | Compose, Material 3 Expressive, Haze |
| `liquid` | the Liquid glass style: lenses, the bottom bar, tabs, sliders and page tops | Android, Compose, Material 3, Backdrop, `android` |
| `cover` | the page of a player in the Apple Music style: a cover's drifting colours, its bar and the phone's volume | Android, Compose, Material 3, `android` |
| `android` | Battery Saver | Android |
| `family` | MaterialBox, MB Music and MB Books on one phone: who is signed in, continuing with that account, changing apps, and what one app knows that another can use (taste, the book of a film) | Android, Compose, Material 3, `core` and `ui` |
| `car` | what Android Auto can browse, search and play, and its covers (MB Music, MB Books) | Android, media3's session, OkHttp, `core` |
| `pages` | how pages slide, with the back gesture | Navigation |
| `player` | swipes over a video | Android, Compose |
| `desktop` | the window's own buttons and edges | Compose for desktop |
| `tests` | their tests, run with MaterialBox's | |

What differs between the apps, such as colours and words, is passed in. Nothing here may use code from one of the apps.

## How `family` keeps things safe

Each app answers the other through `FamilyProvider`. It checks the caller's package and that it was signed with that app's own
key, so no other app gets an answer, whatever it calls itself. Signing in goes with a code that works once, never with
a password or token, and a profile with a PIN still asks for it. The OpenRouter key is only handed over when you say so.
If an app's signing key ever changes, change its fingerprint in `FamilyApp` too.

## Changing something

1. Change it here, run MaterialBox's tests, and push to `main`.
2. In the other two repositories, take over the new version, run their tests, and commit:

   ```bash
   git submodule update --remote materialbox
   ```

They stay on the version they were tested with until then.
