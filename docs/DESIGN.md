# MaterialBox design

Minimal and quiet, so the artwork is what you notice. When adding a screen, use these before inventing anything.

## Colour
- **The page wears the title's colour.** On the phone and the TV, one title lights the whole app (`PageLight`, `Tones`;
  `TvLight` on the TV): the one Home is on, the one whose page is open, or the last one. Its artwork melts into the page
  (`Modifier.melt`), and the navigation pill, progress lines and glow follow. A page says what lights it with `LitBy(item)`,
  or keeps what's there with `KeepLight()`. Colours are read while drawing, so a change never rebuilds a page.
- **Pure black stays black:** the page has no colour then, only the artwork, buttons and pill do. Light mode uses pale
  versions of the same tones.
- **White is the main action** (black in light mode): Play, the chosen chip, the chosen card's outline. One per screen
  for `MainButton`. Everything else is a see-through `RoundButton` or `Pick` (`veil()`).
- Never blur video live: it goes straight to the screen, so Haze draws stray lines there. Glass over it uses a small,
  blurred still (`LocalStill`), and only the pages are a source for sheets.
- "Who's watching?" and the PIN are near-black with a haze of the profile's colour. No other decoration. Faces from
  shows have a colour of their own (`profileLight`), which stands for the profile wherever its colour would.
- **On top of video,** text and controls are white.

## Shape
| Use | Shape |
|---|---|
| Buttons, chips, badges, search | Pill (`CircleShape`) |
| Thumbnails inside a card | 12dp (`shapes.medium`) |
| Posters and small cards | 20dp (`shapes.large`) |
| Banners, genre tiles, quality steps | 28dp |
| Sheets and dialogs | 28dp (`shapes.extraLarge`) |
| Profiles | A circle with a thin outline: `ProfilePicture` |
| Cast | `PersonShape`, and nothing else uses it |

## The two app styles
`AppStyle` (phones, kept per device). Material is what this page describes. Liquid glass is a style of its own:

- Pages are pure black, always dark, without coloured light. The font is Inter, and pages push in from the side.
- Its glass is never Haze. `common/liquid` is a lens (the optics are [Backdrop](https://github.com/Kyant0/AndroidLiquidGlass),
  Apache 2.0) that bends what's behind it, has a hairline of light around it and swells under a finger. `LiquidSource` is
  what glass shows. A piece of glass is never inside its own source.
- Below Android 13 and in Battery Saver, a lens is a plain dark pane (`bends` says which).
- Buttons at the top of a page share a capsule (`GlassTop`). `LiquidDock` is the bottom bar, `AppSlider` the slider.
- **Player** (`GlassControls`): three lenses in the middle, capsules in the corners. Glass can't see a video, which goes
  straight to the screen, so `rememberLivePicture` copies small pictures of it, only while the controls are up.
- Check `appGlass` or `LocalLiquidGlass` only where the two really differ. Everything else stays shared.

## Glass
In the Material style. Only for things that float over content: navigation, sheets, headers, the mini-player and player controls.
Use `Modifier.frosted` or `GlassSheet`, tinted with `glassTint()`. It's a solid colour in Battery Saver.

## Layout and type
- 16dp page margins (the navigation bar too), 12dp between cards, 20dp between rows.
- Every page starts with `ScreenTitle`; rows and sections use `RowTitle` or `titleLarge`. Headings are bold
  and come from the theme, without their own weights.
- **The font is MB Round** (`AppFont`), Outfit with rounded corners, made by `scripts/make-font.py`. Clocks use
  `TextStyle.clock()` so digits don't jump.

## The phone's pages
- **Home:** `Deck`: a row of cards, and the picture, words and colour of the one it's on.
- **Title:** artwork, words, Play, then seasons as chips and a tall list of episodes.
- **Files:** a quality dial (`QualityDial`), with the full list one tap away.
- **Search:** the field sits above the navigation pill, by your thumb. The best match fills the page.
- **Library:** wide banners. **For you:** one pick at a time. **Profiles:** one person at a time, PIN included.
- **Settings:** plain rows that say what they're set to. Use `SettingSwitch`, `SettingChoice` and `SettingNote`.
- **Player:** controls at the bottom like the TV's. Opening the episodes moves the picture aside instead of covering it.

Sheets that open by themselves take turns (`Turns`): never two at once.

## The app icon
White, with one simple shape filled with a soft haze and a white symbol in it. MaterialBox is a green square,
MB Music a violet circle and MB Tube a red screen.

## TV and Windows
The same rules, with these differences:
- **TV:** the colour comes from the poster, so it changes at once (`TvLight`). No
  blur: TV boxes are slow. The focused item gets a white outline and, if it's a picture, a glow; buttons invert.
  Focus never lands on the side bar by itself: `TvPlace` starts it on a card and brings it back after a title.
  Side margins are 32dp.
- **Windows:** the TV's look, for a mouse. `PageBackdrop` draws the title's picture and colour behind every page, and
  resting on a card (`Modifier.card`) changes both, as focus does on TV. The side menu is a floating pill that opens
  under the mouse. Streams open in a panel over the right of the page. Rows have small arrows, as a mouse can't swipe.
  Esc and the mouse's Back button take away what's on top (`Nav.over`), then the page. Pages start after the menu
  (`RailWidth`) with 28dp margins (`PageMargin`). Use `ScreenTitle`, `Pill`, `PageButton`, `RoundButton` and
  `SearchField` from `Components.kt`. `DesktopLookTest` walks through the app.

- **Web** (`server/…/web/watch`): the phone's pages, with a side rail from 800px up. `colour.js` finds a title's hue and
  `style.css` makes the shades from it (`--page`, `--foot`, `--lit`, `--glow`), so nothing else sets colours. Use
  `light(item)` to light a page, or a card with the class `tinted`; `picture()` for wide artwork; `.glass` for glass.

## Motion
Things move when touched or when something changes. Nothing drifts or spins on its own, apart from the blobs
behind the Liquid glass profiles, which take about a minute to come back to where they were.
