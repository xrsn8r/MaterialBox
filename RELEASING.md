# Releasing MaterialBox

Releases are built by GitHub Actions (`.github/workflows/release.yml`) when a version tag is pushed.
Each release publishes a signed `MaterialBox-<version>.apk` (arm64, for the Pixel 9 Pro) and `SHA256SUMS.txt`.

## One-time setup: signing key

Android only installs an update if it is signed with the **same key** as the installed app.
Create the key once, keep a backup somewhere safe (password manager, encrypted drive), and never commit it.

```bash
keytool -genkeypair -v -keystore materialbox-release.jks -alias materialbox \
  -keyalg RSA -keysize 4096 -validity 36500
```

Then add four repository secrets (GitHub → Settings → Secrets and variables → Actions), or with the GitHub CLI:

```bash
base64 -w0 materialbox-release.jks | gh secret set MB_KEYSTORE_BASE64 --repo xrsn8r/MaterialBox
```

```bash
gh secret set MB_KEYSTORE_PASSWORD --repo xrsn8r/MaterialBox
```

```bash
gh secret set MB_KEY_ALIAS --repo xrsn8r/MaterialBox --body materialbox
```

```bash
gh secret set MB_KEY_PASSWORD --repo xrsn8r/MaterialBox
```

(On macOS use `base64 -i materialbox-release.jks` instead of `base64 -w0`.)

The release workflow refuses to publish if any secret is missing, so a release can never go out signed with a throwaway key.

## Cutting a release

Make sure `main` is green in CI, then either:

- **From GitHub (no tools needed):** Actions → **Release** → **Run workflow**, enter a version such as `0.1.0`,
  and run it. The workflow creates the `v0.1.0` tag on the latest `main` commit.
- **From git:** push a tag.

```bash
git tag v0.1.0
```

```bash
git push origin v0.1.0
```

The version becomes versionName `0.1.0` and versionCode `100` (`major*10000 + minor*100 + patch`), and must be higher
than the last release for the in-app updater to offer it. Versions with a suffix (for example `0.2.0-beta1`) are
published as pre-releases, which the updater skips.

## Local release builds

Put the same values in `keystore.properties` at the repo root (gitignored):

```
MB_KEYSTORE_PATH=/path/to/materialbox-release.jks
MB_KEYSTORE_PASSWORD=...
MB_KEY_ALIAS=materialbox
MB_KEY_PASSWORD=...
```

then run `./gradlew :app:assembleRelease`. Without it, local release builds fall back to the debug key (fine for testing,
but such an APK can't update a store-signed install).
