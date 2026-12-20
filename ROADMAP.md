# Roadmap

## Later: MaterialBox accounts (self-hosted)

- A small sync server on the owner's VPS: accounts with profiles, syncing the watchlist,
  watched episodes, Continue watching progress, addons and settings between devices.
- The phone app signs in to it (alongside or instead of Simkl for these lists).
- Much later: a TV app (Android TV / Google TV) that uses the same account.

Groundwork already in the app: the library, watchlist, watched set and settings live in
the data layer (`data/Repositories.kt`), so a sync backend can be added behind them.
