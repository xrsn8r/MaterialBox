# MaterialBox for Windows

A Compose Desktop app that shares the phone app's addon, sync and track-choice code
(`../shared`). It signs in to the same MaterialBox server, so profiles, progress, the
watchlist and addons follow you between phone, TV and PC.

- **Player:** mpv inside the app window with MaterialBox's controls, driven over mpv's IPC pipe. The installer bundles
  mpv; Settings → Playback can point at another `mpv.exe`.
- **Install:** download `MaterialBox-<version>.msi` from the latest GitHub release. It
  installs for your user only (no admin prompt). The installer isn't code-signed, so
  Windows SmartScreen warns the first time: choose **More info → Run anyway**.
- **Updates:** Settings → Updates checks GitHub Releases, verifies the MSI against
  `SHA256SUMS.txt` and installs it.
- **Data:** `%APPDATA%\MaterialBox`. Downloads go to `Videos\MaterialBox` unless changed in Settings → Playback.
- **Icons:** only the icons named in the code are shipped (the `usedIcons` task); use new ones as normal.

## Building

From the repository root:

```bash
./gradlew -p desktop test               # unit tests (set MB_E2E_SERVER/MB_E2E_PASSWORD for sync tests)
./gradlew -p desktop run                # run from source (uses mpv from PATH)
./gradlew -p desktop packageMsi         # Windows only; put mpv in app-resources/windows/mpv first
```

The release workflow builds the MSI on a Windows runner with mpv bundled.
