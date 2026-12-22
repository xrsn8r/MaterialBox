# Releasing MaterialBox

Releases are built by GitHub Actions (`.github/workflows/release.yml`). The tests, the signed APKs and the Windows
installer run side by side, and the release appears only once all of them are done, with every file attached.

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

### Optional: Simkl client ID

Simkl sync needs a Simkl app. Create one at https://simkl.com/settings/developer/ (any redirect URI; the app signs in with a
code), then either paste its Client ID in the app (Settings → Simkl) or bake it into
releases with a fifth secret:

```
gh secret set MB_SIMKL_CLIENT_ID --repo xrsn8r/MaterialBox
```

The client ID isn't a password, but keeping it in a secret keeps it out of the repository.

## Cutting a release

The app's version lives in `version.txt` at the repo root. Any of these publishes a release:

- **Bump `version.txt` on `main`** (e.g. `0.1.0` → `0.1.1`) and push, or edit it in GitHub's web editor.
  The Release workflow sees a version that hasn't been released, builds it and creates the `v0.1.1` tag.
  Pushes that don't change `version.txt`, or that set an already-released version, publish nothing.
- **Actions → Release → Run workflow** with a version such as `0.2.0`.
- **Push a tag** such as `v0.2.0`.

Each version becomes versionName `0.2.0` and versionCode `200` (`major*10000 + minor*100 + patch`), and must be higher
than the last release for the in-app updater to offer it. Versions with a suffix (for example `0.3.0-beta1`) are
published as pre-releases, which the updater skips.

Note: anyone who can push to `main` can publish a release this way. Releases are always signed with the key in the
repository secrets, so an APK signed by anyone else can never update an installed copy.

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

## Library updates

Every version used by the three builds is in `gradle/libs.versions.toml`, and they share the Gradle wrapper in the
repository root (`./gradlew -p desktop …`, `./gradlew -p server …`). Once a month Dependabot opens one pull request
with the updates that have been out for at least two weeks. If its checks are green it can be merged; the updates go
out with the next release.
