# Roadmap

## Next: MaterialBox accounts (self-hosted)

A small sync server on the owner's VPS, so the phone (and later a TV app) share one library.

### Decisions so far

- **One account, with profiles.** No public sign-up. Each profile has its own history,
  progress, watched episodes and watchlist.
- **The server is the source of truth** for all tracking: resume points and progress,
  watched episodes, watch history, watchlist and Continue watching. Addons and settings sync too.
- **Simkl is tracker only.** The app pushes to Simkl (episodes and movies watched, watchlist
  adds) but never reads from it. The "Watching on Simkl" row and Simkl lists in Library go away.
- **Start fresh.** Nothing is imported from Simkl. The account builds from what's watched in
  MaterialBox (the phone's existing local library can be uploaded on first sign-in).
- **HTTPS with a real domain** pointed at the VPS, so certificates renew automatically.

### Status

- Server: built (`server/`), running on the VPS (Ubuntu 24.04, Docker) behind Caddy.
- App 0.14.0: sign-in, profiles and sync in Settings → Accounts; Simkl is tracker only.
- Next: a profile picker at launch, and a TV app.

### Sketch

- Server: Docker Compose stack (API + database + reverse proxy with automatic HTTPS).
- App: a sign-in screen and profile picker; the data layer (`data/Repositories.kt`) syncs
  behind the existing library, so screens don't change. Works offline and syncs when back.

## Much later

- A TV app (Android TV / Google TV) on the same account.
