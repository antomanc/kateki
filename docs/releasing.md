# Releasing

A tag `vX.Y.Z` on `main` runs `.github/workflows/release.yml`: it checks the tag against `versionName`, builds `:app:assembleRelease` signed with the release key, verifies the signature with `apksigner`, and publishes a GitHub release with `kateki-X.Y.Z.apk` and `SHA256SUMS`. Versions `0.x` and `-suffixed` ones are marked as pre-releases. The release notes are `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`, the same file F-Droid and IzzyOnDroid read.

On changes to release inputs, the read-only main workflow builds the unsigned GitHub variant and saves Gradle dependencies and cacheable task outputs. New pushes cancel superseded checks. Tag builds can reuse the latest completed main cache and build from scratch on a miss. Only the tag job signs and publishes, and it never saves its cache.

## Steps

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`, add `changelogs/<versionCode>.txt` (500 characters at most), merge to `main`.
2. Smoke-test a minified release APK before tagging (`scripts/verify.sh` and Roborazzi only run debug builds, so R8 shrinking/reflection issues like the 0.3.0 release-only camera crash are invisible to tests):
   - Build `./gradlew :app:assembleRelease`.
   - Sign the unsigned release APK locally with the debug keystore (`apksigner sign --ks ~/.android/debug.keystore ...`).
   - Install it on an Android 14+ emulator (e.g. `tameki_phone` via `device_open`) and verify opening the camera, a meal sheet, and Settings.
   - Retrace any crash stack trace using Android `cmdline-tools` `retrace` and `app/build/outputs/mapping/release/mapping.txt`.
3. `git tag vX.Y.Z && git push origin vX.Y.Z`.

## Signing key

The key is Kateki's own and must stay the same for every release: Android refuses an update signed with a different key. It lives outside the repository in `~/.config/kateki/` (mode 600, with an offline backup), and the workflow reads it from four repository secrets:

| Secret | Value |
| --- | --- |
| `KATEKI_KEYSTORE_BASE64` | the keystore, `base64 -w0` |
| `KATEKI_KEYSTORE_PASSWORD` | keystore password |
| `KATEKI_KEY_ALIAS` | key alias |
| `KATEKI_KEY_PASSWORD` | key password |

```sh
base64 -w0 ~/.config/kateki/kateki-release.jks | gh secret set KATEKI_KEYSTORE_BASE64
gh secret set KATEKI_KEYSTORE_PASSWORD   # and the other two
```

A local signed build reads the same names from the environment, with `KATEKI_KEYSTORE_PATH` pointing at the keystore. Without it, `assembleRelease` produces an unsigned APK; it is never signed with the debug key.

## Reproducible builds

The release APK should be rebuildable byte for byte from the tag, as IzzyOnDroid and F-Droid check. So the build carries no timestamps or machine paths, the AGP dependency metadata block is off (`dependenciesInfo`), and the Open Food Facts contact (`kateki.offContact`, from the builder's own Gradle properties) is not set on CI, so release builds leave it empty.

## Update channels

Only the GitHub release job sets `-Pkateki.githubUpdates=true` on a **release** build. Use that flag when reproducing a GitHub APK. Without it, including for independent distributors and debug builds, Kateki does not expose the updater or declare the install permission/provider. Do not set it for store builds. Obtainium can manage the GitHub channel with in-app checks off.

- Checks are manual by default. Opting in schedules one unique WorkManager job about once per day, when connected and battery is not low. Android decides the actual window. Missed checks wait for the next window. No requests to the release API while disabled unless the user taps Check.
- The check reads `https://api.github.com/repos/antomanc/kateki/releases/latest`. No prereleases, drafts or 0.x. Tags must be stable numeric `vX.Y.Z`. An installed beta can advance to its stable counterpart, never the reverse. Only the matching uploaded asset with its GitHub SHA-256 digest and canonical download URL is considered. No signed URL is persisted.
- Settings shows a version-specific notice, not a notification or a modal. Skipping survives restarts; manually checking again reconsiders that version. No food events are observed. Updates never install in the background.
- A foreground download follows at most one HTTPS redirect to GitHub's release asset CDN. It checks size, SHA-256, application ID, SDK, version name, increasing version code and the signing certificates of the existing installation. Keep the signing key stable. A rotated key needs a deliberate migration path.
- Android asks whether to allow installs from this source, and separately confirms the package. Denying either leaves the current app installed. If local policy prohibits APK installs, keep the current distribution channel.

Before publishing, check the candidate on a disposable Android 14+ device: a normal signed older build with sample diary data, an available update, skipping and explicitly rechecking, loss of connectivity, declining the permission and installer, and finally upgrading while retaining the sample entry. Never use a real diary or put a private key in a test. Confirm the direct GitHub asset still exposes a digest, and check the independent distribution manifest contains neither `REQUEST_INSTALL_PACKAGES` nor the release provider.
