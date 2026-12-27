# MaterialBox design

Minimal and quiet, so the artwork is what you notice. When adding a screen, use these before inventing anything.

## Colour
- **Canvas:** the plain theme background. No decorative gradients, glows or patterns. A fade is only for keeping
  text readable over artwork. ("Who's watching?" and the PIN page are always near-black, with a haze of the
  profiles' colours: `ProfileHaze`. The app icon is the same idea: near-black, one haze, a white play mark. The
  watch page has the video's own glow around the player, with see-through surfaces on it: `watchSurface()`.)
- **Accent:** `primary` is for the main action, switches, links and progress. Anything selected uses
  `secondaryContainer` (chips, tabs, navigation; `selectedColors()` for button groups).
- **Cards and fields:** `surfaceContainerHigh`. No coloured cards.
- **Artwork colours** (`ArtworkTheme`) only inside a title: its details page, the player and the remote. On TV, the whole app.
- **On top of artwork,** text and controls are white (or the theme's text colour in the Home banner).
  Buttons on artwork are glass (`frosted`), like the navigation bar.

## Shape
| Use | Shape |
|---|---|
| Buttons, chips, badges, search | Pill (`CircleShape`) |
| Thumbnails inside a card | 12dp (`shapes.medium`) |
| Cards, posters, tiles | 20dp (`shapes.large`) |
| Sheets and dialogs | 28dp (`shapes.extraLarge`) |
| Profiles | A circle with a thin outline: `ProfilePicture` |
| Cast | `PersonShape`, and nothing else uses it |

## Glass
Only for things that float over content: navigation, sheets, headers, the mini-player and player controls.
Use `Modifier.frosted` or `GlassSheet`, tinted with `glassTint()`. It's a solid colour in Battery Saver.

## Layout and type
- 16dp page margins (the navigation bar too), 12dp between cards, 20dp between rows.
- Every page starts with `ScreenTitle`; rows and sections use `RowTitle` or `titleLarge`. Headings are DM Sans Bold
  and come from the theme, without their own weights.

## TV and Windows
The same rules, with these differences:
- **TV:** the page wears the colour of the title you're on (`TvLight`): taken from its poster so it changes at once. The artwork melts into it, and the side bar,
  progress lines and glow follow. Colours are only read while drawing, so changing titles never rebuilds a page. No
  blur: TV boxes are slow. The focused item gets a white outline and, if it's a picture, a glow; buttons invert.
  Focus never lands on the side bar by itself: `TvPlace` starts it on a card and brings it back after a title.
  Side margins are 32dp.
- **Windows:** pages have 40dp margins (`PageMargin`). Use `ScreenTitle`, `Pill` and `SearchField` from `Components.kt`.

## Motion
Things move when touched or when something changes. Nothing drifts or spins on its own.
