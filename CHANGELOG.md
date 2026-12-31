# Changelog

Each release's notes are also on the [Releases](https://github.com/xrsn8r/MaterialBox/releases) page and in the
app's "What's new" sheet.

## 2.6.0: Who's watching?

- **New profile pictures:** 12 faces, six from anime and six from shows. Choose one under Settings, or on your server's web page. They bring their own colour, and show on your phone, TV, computer and the web.
- **The originals stay:** all 14 characters and the first letter are still there, in any colour.
- **A profile page in glass:** with the Liquid glass style, everyone is a drop of glass over a slow blob of their colour, in pairs. The PIN's keys are glass too.
- The web pages need server 1.23.0 for the new pictures. Until it's updated they show the first letter instead.

## 2.5.0: Read the book

- **Read the book:** when a film or show was made from a book, manga or light novel, its page has a button that opens it in MB Books. A series starts with its first book. It needs MB Books 0.15.0 or later on the same phone.
- **MB Books joins the family:** set up once in any of the three apps and the others offer to continue with your account. Hold your profile picture in Settings to change apps.
- **Title pages:** Soundtrack is now a button with its name on it, next to Read the book.
- **Liquid glass:** sheets reach every edge of the screen.

## 2.4.0: Liquid glass

- **A second app style for phones:** Liquid glass, under Settings → Appearance → App style. Pages are pure black, and the controls above them are clear glass that bends what's behind it. Material stays the usual one, and each device keeps its own choice.
- **Bottom bar:** a drop of glass marks the open tab, and you can drag it to another one. Search has its own round button, and the bar folds away while you scroll.
- **Home, Library, Search, title pages, Settings and sheets** have their own look in this style, with a new font and pages that push in from the side.
- **Player:** three glass lenses for back, pause and forward, with the video showing through them. The rest sits in the corners, above a thin seek bar.
- Glass needs Android 13 or later. On older phones and in Battery Saver the controls are plain dark panes.

## 2.3.2: switching episodes is safe

- **Fixed a crash after switching:** going to another episode or stream could close the app a little later, or leave you without the notification and lock-screen controls.
- **Tidier players:** the phone and TV players are split into smaller parts, ready for the new app style. They look and work the same.

## 2.3.1: steadier everywhere

- Fixed: the phone app could close by itself while Home was refreshing.
- Fixed: the phone and TV apps could freeze when you left them, or changed episodes, while mpv was playing.
- Fixed on Windows: picking subtitles or audio in the player's menu works. Long lists scroll, and your choice is kept for the next episode.
- Titles, episodes or people that an addon lists twice no longer close the app, on the phone, TV or Windows.
- When the connection drops, the phone and TV players try again by themselves and carry on where you were. The TV player also has a Try again button.
- When your addons don't answer, Home keeps the rows it had, and tells you if it has none to show.
- Windows: a stream that breaks off or can't be played says so and keeps your place, two quick presses no longer open two players, and Home finishes loading when you switch tabs.
- Phone: after a failed episode change, the player no longer stays on "loading".
- Server 1.21.1: when no addon answers, the web app says so, keeps Continue watching on the page and lets you try a search again.

## 2.3.0: better together with MB Music

- Set up once: if you're signed in to MB Music on the same phone, MaterialBox offers to continue with that account and profile. It works the other way round too. A profile with a PIN still asks for it.
- Your OpenRouter key can come along, if you want it to.
- Soundtracks: a film's or show's page has a new button that opens its music in MB Music.
- Hold your profile picture in Settings to change apps. A tap still switches profiles.
- Your picture is now also there when you're signed out, so the other app is always one tap away.
- For all of this, MB Music needs to be 2.2.0 or later.

## 2.2.1: a quicker start

- Opens a little sooner: only what the first page needs is started right away, and checking for updates and addon changes waits a moment.
- Swipes over the video count what your finger moved as it lifted, so quick flicks always work.
- The code MaterialBox shares with MB Music and MB Tube now lives in one place, so a fix reaches all three.
- Server 1.20.1: the web pages have the new icon in browser tabs, shortcuts and on the home screen, also where an old one was remembered.

## 2.2.0: the Windows app, made over

- The Windows app now looks like the TV app: each page takes the colour of the title you're on, with its picture behind it.
- Home: rest the mouse on a card and the page shows that title, with its logo, description and colour.
- The side menu is a small floating pill that opens when you point at it.
- Title pages: a large logo and scores, episodes in one row that opens on the one you're at, and below them the cast, similar titles and details.
- Streams open in a panel at the side, with quality, size and sound easy to compare.
- Esc and your mouse's Back button go back, one step at a time.
- Search, Library, Settings, For you and profiles share the same look, in dark, pure black and light.

## 2.1.0: switch streams while you watch

- Switch stream: the player's ••• menu now lists every other file for what you're watching. Pick one and it goes on from the same spot. It's also offered when a stream won't play.
- On TV there's a Streams button in the player, and a broken stream now offers the others instead of leaving you stuck.
- The quality dial understands addons that say FHD, UHD or HD instead of a number, so it no longer just says Other. Your quality filters work with them too.
- Menus opened in the player no longer show two scratchy lines, and the video behind them is softly blurred again.
- The same goes for menus opened while the small player is showing.

## 2.0.0: a new look

- The phone app has a new look on every page, to match the TV: the whole page takes the colour of the show you're on, and its picture melts into it.
- Home: swipe through cards of what you're watching and what's featured, and the page changes with them.
- Title pages: the picture fills the top, with a taller episode list underneath.
- Choosing a file is now a quality dial: 720p, 1080p, 4K and so on. The full list is one tap away.
- Search: the search field sits by your thumb, genres have colours of their own, and the best match fills the page.
- Library: wide banners that show how much is left, with Play on each.
- For you: one suggestion at a time, with why it was picked. Swipe for the next.
- Player: the controls match the TV's, and opening the episodes slides the picture aside instead of covering it.
- Ambient mode is gone from the app's player, so video goes straight to the screen and uses less battery. The web player still has it.
- Who's watching: one person at a time, with the PIN on the same page.
- Settings: plain rows that show what each is set to, and live previews for themes and subtitles.
- A font of our own, MB Round, in the phone, TV, Windows and web versions.
- A new app icon.
- Search no longer opens part-way down the page.
- Unused code and styles are gone from all versions.

## 1.29.4: a smooth ambient glow

- Ambient mode: the glow beside the video glides from colour to colour. It used to change about 4 times a second, which looked like stutter after a cut to a brighter or darker scene.
- The player does less work each time the glow changes.

## 1.29.3: new episodes right away

- Opening a title shows what's saved at once, then checks for new episodes if that's more than 10 minutes old.
- Pull down on a title's page to check right now. On TV and Windows there's a Refresh button.
- Playing something from another device also finds an episode that has only just come out.

## 1.29.2: fewer addon requests

- Opening the app no longer asks your addons for everything again. Rows are kept for 3 hours and a title's details for 6. Pull down on Home (or use Refresh on TV) to get new rows right away.
- Requests are spread out, and the same thing is never asked for twice at once.
- When an addon is too busy, its error no longer shows up as if it were the title. You see the last saved details, or the app tries again and then says so plainly.
- Posters and banners that are turned away are tried again, and the banner uses another picture when one doesn't load.

## 1.29.1: next episode button

- The phone's player has a Next episode button beside the seek bar, so you don't have to wait for the credits.
- The "Up next" pop-up is now hazy glass, like the rest of the player's controls.

## 1.29.0: just the video

- The phone's player is now only the video. It opens over the whole screen, and the page that used to sit underneath
  it is gone.
- Swipe down, or press back, and it shrinks straight into the mini-player, following your finger. Tap or swipe up the
  mini-player to go back to fullscreen.
- Swipe up for the episodes, or use the new button beside the seek bar.
- Tap the title to open its page while the video keeps playing in the mini-player. Watchlist and downloads are there.

## 1.28.1: a cleaner "Who's watching?"

- The background is now a soft haze of every profile's colour. On a PIN page it takes that profile's own colour.
- Profile pictures are plain circles with a thin outline, on every screen.
- **TV:** the colours now change as soon as you move to a title, instead of waiting for its artwork to load.
- **TV:** Settings opens on Appearance, at the top of the list, instead of jumping to Subtitles.
- **TV:** the app starts on your first title in Continue watching with the side bar closed. Closing a title takes you
  back to where you were.
- Fixed a rare crash when opening a title that loads instantly.

## 1.28.0: living colour on TV

- **TV:** the page now takes on the colours of the title you're on. Its artwork melts into the page, the title you pick
  glows, and the side bar is a floating pill in the same colour. The details page, Library, Search and Settings match.
- **TV:** logos that are all black are now drawn in white, so you can read them.
- **Phone:** "View Details" on Home is now dark glass like the nav bar, and the artwork runs on behind it.

## 1.27.1: the small window plays on

- **Leaving the app:** on a busy phone, a video could pause by itself on its way into the small window. It now plays on.
- **Turning the screen off** with the small window open no longer pauses either. Closing the window still does.

## 1.27.0: no more password

- **Signing in:** the password is gone from the apps, the web page and the server. You sign in with a passkey, a recovery code, or a code from a device that's already signed in.
- **Lost everything?** `sign-in-code.sh` on your server prints a code that signs you in once, within an hour. It replaces `password-on.sh`, and it's also how a new server gets its first sign-in.
- **Server:** this needs version 1.17.0. Devices that are signed in stay signed in.

## 1.26.0: sign in your PC from your phone

- **Windows:** your phone now shows the code and you type it on the PC. Open **Settings → Accounts → Sign in a device**.
  It works once, for five minutes. The password and passkey messages are gone from the Windows app.
- **Server:** this needs server 1.16.0, so update your server first.
- **Server page:** it no longer says "null" at the top once your password is turned off.

## 1.25.5: a light edge

- **Navigation bar:** the bar, its buttons and the small player have a thin light outline, so they stand out from what's
  behind them.

## 1.25.4: a centred icon

- **App icon:** the play symbol sat slightly to the right, and the shape around it leaned. Both are centred now, on the
  phone, TV, Windows and the web.

## 1.25.3: the next episode really plays

- **Next episode in mpv:** the player switched to the next episode, but its video never started loading. Every episode now
  gets a fresh video view, on TV and on the phone.

## 1.25.2: next episode on TV

- **Up next:** OK starts the next episode whenever the button shows. Before, nothing happened if the button had appeared while the controls were open.
- **Next key:** a remote's own Next key works at any moment, not only during the credits.
- **After switching:** the remote always keeps working in the new episode.

## 1.25.1: one search button

- **Phone:** with the bottom bar collapsed, Search no longer shows two search buttons. The left one now shows the tab you
  came from and takes you back to it.

## 1.25.0: passkeys

- **Passkeys:** sign in to your account with your fingerprint, face or device PIN, in the phone app and on the web.
  Set one up in Settings → Accounts on the phone, or on the web page under Sign-in & security. Update your sync server
  first (1.13.0, `server/update.sh`).
- **The password is going away** in a future update, so every app and the web version ask you to switch until there's a
  passkey. Turn it off yourself once you've tried a passkey and saved your recovery codes.
- **Signing in with a code** is now possible on phones too. TVs and Windows keep using codes; none of your devices are
  signed out.
- **Safer sign-in page:** guesses are limited per visitor, browsers are signed out after 30 days without use, and
  backups, PINs and passkey changes ask who you are again.
- **Locked out?** Recovery codes, or `server/password-on.sh` on the server.

## 1.24.0: little characters for profiles, and history on Windows

- **Profile pictures:** choose from 14 characters, drawn in the profile's own colour: animals, a ghost, a robot, an
  alien, a monster and a ninja. They show on every device; the first letter is still there if you prefer it.
- **Where to choose:** Settings → Accounts on the phone, Settings on Windows, or the web page. You can rename and
  recolour profiles there too. Needs the sync server's update (1.12.0, `server/update.sh`).
- **Windows, Library → History:** everything you've watched, by day, as on the phone. Remove one entry or clear the list.
- **Windows, switching profiles:** click your picture in the side bar. Locked profiles no longer need a restart.

## 1.23.1: bug fixes, mostly in sync

- **Switching profiles offline:** what you watched but hadn't synced is kept, and each profile comes back as you left it
  on that device, even without a connection. Before, unsent changes were lost.
- **Signing in again:** choosing another profile no longer copies the previous person's library into it, and a new or
  reset server gets your keys and settings again.
- **Sync now** no longer gets stuck on "Syncing…" after you leave the page or when Wi-Fi shows a sign-in page.
- A change you make in the middle of a sync is no longer undone by it.
- **Web:** changes made while the connection was down are sent once it's back, and switching profiles during a sync no
  longer mixes them. Needs the sync server's update (1.11.1, `server/update.sh`).
- **Skip opening:** one failed lookup no longer hides it for that show until the app restarts.
- **mpv:** closing a video before it starts no longer forgets where you were, and going back from the end works properly.
- **Windows:** a clear message when mpv can't start, instead of an empty player.
- **Remote:** the next and previous buttons follow the episode straight away.
- Behind the scenes: sync is split into smaller parts with its own tests, and the apps share more code.

## 1.23.0: the new PIN page everywhere, and a better TV player

- **Windows and web:** "Who's watching?" and the PIN page now match the phone. Use the keys on screen or your keyboard;
  Esc goes back.
- **Windows:** a profile with a PIN now asks for it even if it was the last one used.
- **TV, seeking:** hold left or right to see the new time in large, how far you've jumped, and where the opening and
  ending are. It jumps a moment after you let go; OK jumps at once and Back cancels.
- **TV, audio and subtitles:** one menu with both lists, opening on the track in use and staying open until you press
  Back. Your default languages come first, and tracks for signs and songs say so when the file does.
- **TV, subtitles:** change their size, or show them earlier or later, while you watch.
- **Windows:** retrying a download the moment it failed could leave it stuck.
- Sync server 1.11.0 (update it with `server/update.sh`).

## 1.22.1: a tidier PIN page

- The PIN keys sit closer to the dots, without the empty space in between.

## 1.22.0: a new PIN page and app icon

- The PIN page and "Who's watching?" are rebuilt: near-black, with artwork from your Home screen blurred into a haze, a
  small picture, four dots and quiet keys. They're always dark, also when the app is in light mode.
- TVs get the same page with a soft haze in the profile's colour, without blur.
- A new app icon in the same style, on every device.

## 1.21.0: a watch page for the web

- Web: videos open on their own page, with the video's colours glowing around it, and Watchlist, Mark watched and
  Streams buttons, the episodes, the details and Watch next below or beside it.
- Web: go back and the video keeps playing in a small player while you look around. On a phone, swipe down for the small
  player and up for full screen.
- Web: Ambient mode can be switched under your profile picture, Playback. It's the same setting as on your phone.
- Web: fixed "The stream stopped working" that could appear when jumping ahead, and the player now reopens a video by
  itself when the browser drops it.
- Sync server 1.10.0 (update it with `server/update.sh`).

## 1.20.0: a more colourful watch page

- Phone: with Ambient mode on, the video's colours now glow into the status bar and over the page under the player.
- Phone: the title and the Episodes box stay in place under the player while the rest scrolls, without the fade. The
  box starts closed; tap it to pick an episode.
- Phone: new buttons under the title: Watchlist, Download, Mark watched and Play on (when another device is available).
- Web: Play and episodes start the top stream by themselves, within your filters. **Streams**, or an episode's menu,
  shows the full list.
- Sync server 1.9.0 (update it with `server/update.sh`).

## 1.19.1: Dolby sound in older Safari

- Web: files with Dolby Digital sound didn't play in Safari before version 26. They do now.
- Sync server 1.8.1.

## 1.19.0: skip intro, Up next and stream filters in the browser

- Web: anime episodes get Skip opening, ending, recap and preview buttons, with an X to keep watching. Playback settings
  can make it automatic or turn it off.
- Web: an Up next card appears at the credits and counts down to the next episode, with Cancel to stay.
- Web: the audio and subtitles you pick for a show are remembered, and shared with your phone, TV and PC.
- Web: your stream filters from the apps apply here too, and can be changed from the stream list. Streams are now in the
  order you chose there.
- Web: in Safari, the next episode starts by itself.
- Sync server 1.8.0 (update it with `server/update.sh`).

## 1.18.2: quicker starts through your server

- Web: when streams are allowed to go through your server, sites the browser can't read are no longer tried directly
  first each time. Some addons take ten seconds or more to look up a link, so this can halve the wait.
- Web: some addons' links lead to a different file each time they're looked up. A video now always comes from one file.
- Sync server 1.7.2.

## 1.18.1: gentler on addons in the browser

- Web: starting a video asked the addon for its link about six times, and again after every seek, which could get you
  rate limited. The link is now looked up once.
- Web: catalogs load as you scroll to them and are kept for an hour, and streams found for an episode are kept for ten
  minutes. (Refresh catalogs is under your profile picture.)
- Web: when a site asks for fewer requests, MaterialBox stops and says how long to wait.
- Web: HLS playlists (.m3u8) play in more browsers, and also through your server for sites that need it.
- Web: a stream that won't start says so after 30 seconds, and problems have a "Copy details" button.
- Sync server 1.7.1 (update it with `server/update.sh`).

## 1.18.0: MaterialBox in the browser

- MaterialBox now runs in a web browser, from your sync server: open your server's address and choose Watch. It works
  in Chrome, Edge and Safari, on computers and phones, with your profiles, addons, Continue watching, For you rows,
  watchlist and history.
- The browser player plays MKV files and Dolby Digital sound, which browsers can't do by themselves, and shows the
  subtitles inside the file. Audio, subtitles and speed can be switched while watching.
- Some sites don't let browsers read their files. Those can go through your own server if you allow it; it's off until
  you do.
- Sync server 1.7.0 (update it with `server/update.sh` to get the web version).

## 1.17.0: Windows downloads, calendar and watched marking

- Windows: download an episode or movie with the button next to a stream. Downloads carry on after a lost connection
  or closing the app, play offline, and are saved to Videos\MaterialBox (change it in Settings → Playback).
- Windows: the Library has a Calendar of new episodes of your shows, and a Downloads page.
- Windows: right-click an episode, or use its ⋮ button, to mark it, everything up to it, or the season as watched.
- Suggestions: models that think a lot no longer run out of room. If thinking uses up the answer, MaterialBox asks
  again without it.
- Windows: a smaller installer, and the app rests when nothing is playing.
- Sync server 1.6.0: updates are a quick download with `server/update.sh`, backups can be put back with
  `server/restore.sh`, and it restarts itself after running out of memory.

## 1.16.1: For you always shows on TV

- TV Home: the For you and Continue watching rows no longer end up out of sight above the catalogs when they load
  a moment later.

## 1.16.0: TV and Windows get the new design and AI suggestions

- Windows and TV now follow the same design as the phone: the same corners, headings, greys and pill buttons, plain
  backgrounds and one accent colour.
- Suggestions on TV and Windows: For you rows under Continue watching, Ask AI in Search, and Settings → Suggestions.
- Your OpenRouter key and model now sync through your own server, as TMDB, MDBList and anime-skip keys already did.
  Suggestions sync too, so one refresh serves all your devices. Removing the key removes it everywhere.
- TV: Down always leaves the search box, and the open side bar is a solid panel.

## 1.15.0: Suggestions from an AI model you choose (phone)

- Settings → Suggestions: add your own OpenRouter key and pick any of its models, with a rough cost for each.
- For you rows on Home, under Continue watching, based on what you've watched and saved. Tap their title to see
  why each was picked, refresh, or turn one down.
- Search: describe what you're in the mood for and tap Ask AI.
- Only titles your addons have are shown. Nothing is sent until you've added a key and chosen a model.

## 1.14.0: One design throughout

- Every screen now follows the same rules for colour, corners, glass, titles and margins (see docs/DESIGN.md).
- Home keeps your wallpaper's accent instead of changing colour with every banner. A title's own page and the
  player still take their colours from the artwork.
- Search has a title and plain genre tiles, and no longer saves half-typed words as recent searches.
- Pure black: cards and fields are easier to see, in the same few greys everywhere.
- Profile pictures and cast photos share one shape. Other decorative shapes are gone.

## 1.13.1: Cleaner profile and PIN pages

- The drifting shapes, outlines and mixed background colours are gone. Both pages now have one soft glow in the
  profile's colour.
- The keys are the same frosted glass as the navigation bar, and take the colour when you tap them.
- The fade behind the status bar is a little darker in dark mode.

## 1.13.0: "Who's watching?" matches the PIN page

- The same drifting shapes and greeting, with bigger pictures in turning halos that change shape when touched.
- The page takes on the colour of the profile you pick, and that colour washes over as the app opens.
- Unlocking another profile no longer flashes back to the picker while it loads.

## 1.12.0: A livelier PIN page

- The page takes the profile's colour, with shapes drifting behind it, a greeting and a picture that changes
  shape as you type.
- Each digit pops in as its own shape, and the tinted glass keys light up and morph when tapped.
- Sideways and on TVs, the picture and the keys sit side by side.

## 1.11.1

- Frosted sheets redone to match the navigation bar: only the sheet blurs, the app around it stays sharp,
  text is always readable, and lists no longer sit on black slabs.
- Every Home catalog is a row of posters again; one popular catalog keeps its top 10 numbers.

## 1.11.0: A fresh look, part three

- Menus and sheets are frosted glass, and the stream list puts the best match at the top.
- Cast photos, profile pictures and badges come in Material shapes; profiles and genre tiles change shape
  while you hold them.
- Less battery use: the ambient glow is blurred as a tiny image, colours change in a few steps, the screen can
  slow to the video's frame rate, and Battery Saver turns off blur, glow, trailers and idle animations.

## 1.10.0: A fresh look, part two

- Home rows no longer all look the same: a ranked top 10, a spotlight row of large cards, and wide cards
  between the poster rows.
- Continue watching has bigger artwork, a button that resumes straight away, and a long-press menu.
- Search opens as a browse page with recent searches, what's popular and colourful genre tiles.

## 1.9.0: A fresh look, part one

- Pages slide away with your finger when you swipe back, at full size, and slide in when opened.
- Redesigned details page: a glass header with the title and Play button once you scroll, a bigger Play
  button showing how much is left, connected actions, rating tiles and larger episode cards.
- New app icon on Android, TV, Windows and the web page.

## 1.0.0

The first stable release: the Android phone app, the Android TV interface, the Windows app and the sync server.

- Everything from the 0.x releases below, with version numbers following the usual pattern from here on
  (fixes 1.0.x, features 1.x.0).
- New README with screenshots and install instructions, and this changelog.

## 0.22.0: Polish

- An update banner slides down from the top when a new version is out, with download progress.
- A "What's new" sheet shows each version's notes once after updating, and from Settings → About & updates.
- Proper empty screens for Library, Downloads, History, Calendar and search; placeholder rows while Home and search load.
- Snackbars sit above the mini-player; player buttons announce properly in TalkBack.

## 0.21.0: Reliability

- Plain-language errors with Try again everywhere, including the stream list and search.
- Details pages work offline from a saved copy; Home and details reload when the connection returns.
- The player resumes by itself after a dropped connection, and has a Try again button.
- Saved lists are read entry by entry, so one damaged entry can't wipe a list.
- The screen stays awake only while playing; startup code is precompiled on install.

## 0.20.x: Windows app

- A Windows app (MSI installer, mpv bundled) sharing the phone's addon, sync and library code.
- A frameless title bar with drag-to-snap, accent colours, sharper artwork and TMDB backdrops.
- Larger TV catalog titles and artwork kept above the rows; a soft status-bar gradient on the phone.

## 0.19.0: Code sign-in

- TVs and PCs sign in with a short code approved on your phone or the server's web page.

## 0.17.x–0.18.x: Android TV

- A remote-friendly TV interface in the same APK, tuned for the onn 4K: top tab bar, D-pad rows, details with
  episodes, a full-screen player and a light mpv mode.
- Default audio and subtitle languages per content type, a refresh button, and per-processor APKs.
- Updates stream straight into the installer, so they need far less free space.

## 0.14.0–0.16.0: Accounts

- A self-hosted sync server with one account, profiles and PINs; progress, watchlist, watched episodes, addons and
  settings sync between devices.
- A web page for profiles, addons, library, settings, devices, password changes and backups.
- A "Who's watching?" screen at launch. Simkl became tracker only.

## 0.11.0–0.13.x: The player

- A YouTube-style player: fullscreen, a portrait watch view, and a frosted mini-player.
- Up Next in the watch view, picture-in-picture from anywhere, watched marking for episodes and seasons,
  voice search, and reorderable Home rows.
- A battery and performance pass.

## 0.5.0–0.10.x: Watching and library

- Downloads, the calendar, subtitle styling, an `mpv.conf` editor, anime-skip.com and Simkl on Home.
- Ambient mode, a hero focus-pull animation, Settings categories, predictive back, a pure black theme.
- Remembered audio and subtitle choices, playback speed, a sleep timer and lock-screen controls.
- Search filters and recent searches, "More like this", collections and MDBList ratings.
- Poster-to-details animations, a Continue watching widget, settings backup and trailer previews.

## 0.1.0–0.4.x: Foundations

- Stremio addon catalogs, search, details and streams; mpv for anime and ExoPlayer for everything else.
- Signed releases with an in-app updater, a crash screen, TMDB logos, a full-screen hero, a floating nav bar,
  player gestures and track menus, the Library tab, Up Next and skip intro.
