# Releasing

A tag `vX.Y.Z` on `main` runs `.github/workflows/release.yml`: it checks the tag against `versionName`, builds `:app:assembleRelease` signed with the release key, verifies the signature with `apksigner`, and publishes a GitHub release with `kateki-X.Y.Z.apk` and `SHA256SUMS`. Versions `0.x` and `-suffixed` ones are marked as pre-releases. The release notes are `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`, the same file F-Droid and IzzyOnDroid read.

## Steps

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`, add `changelogs/<versionCode>.txt` (500 characters at most), merge to `main`.
2. `git tag vX.Y.Z && git push origin vX.Y.Z`.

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
