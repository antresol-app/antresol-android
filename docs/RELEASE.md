# Releasing the Android apps

## Release builds

    ./gradlew :tv:assembleRelease :mobile:assembleRelease   # APKs:  {tv,mobile}/build/outputs/apk/release/
    ./gradlew :tv:bundleRelease :mobile:bundleRelease       # AABs:  {tv,mobile}/build/outputs/bundle/release/

Both apps share one release setup in the root `build.gradle.kts`:

- **Version**: `versionName` is `antresolVersionName` in `gradle.properties` (1.0.0). `versionCode` is
  `antresolVersionCode` in the same file, for local builds and CI alike. Raise it once for each version: its Play upload
  and its GitHub release share the number, so do not raise it between them. Play needs a higher code for every upload, and the
  apps compare their own with the latest GitHub release's. The TV app adds 1 000 000 (`TV_VERSION_CODE_OFFSET`): both apps ship under the one Play
  package `app.antresol.mobile` (phone bundles on the main tracks, TV bundles on the Android TV tracks), and no
  two bundles of a package may share a version code. Until 29 December CI took its run number instead, up to 148 (Play was
  at 46), so the shared numbers begin at 200.
- **R8**: minification and resource shrinking. Keep rules: `ui-common/consumer-rules.pro` (API models and
  navigation routes) plus the rules that kotlinx.serialization, Media3, OkHttp, Coil and AndroidX ship in their
  artifacts. The R8 mapping is in `build/outputs/mapping/release/mapping.txt`; keep it for every published build
  to de-obfuscate crash stack traces.
- **Serialization check**: `verifyReleaseSerialization` runs with every `assembleRelease`/`bundleRelease`. It reads
  R8's `mapping.txt` and `usage.txt` and fails the build unless every `@Serializable` class in `app.antresol.**`
  kept its generated `$$serializer` and its `serializer()` unrenamed. It prints e.g.
  `Serialization keep rules OK: 72 serializable classes, 72 in the release build.`
- **Signing**: set these as environment variables or Gradle properties (for example in `~/.gradle/gradle.properties`):

  | Name | Meaning |
  |---|---|
  | `ANTRESOL_KEYSTORE_FILE` | path to the keystore (`.jks`), relative to the repo root or absolute |
  | `ANTRESOL_KEYSTORE_PASSWORD` | keystore password |
  | `ANTRESOL_KEY_ALIAS` | key alias |
  | `ANTRESOL_KEY_PASSWORD` | key password (defaults to the keystore password) |

  Without `ANTRESOL_KEYSTORE_FILE` the outputs are unsigned (`*-release-unsigned.apk`, an unsigned `.aab`). For Google
  Play, use Play App Signing and sign the bundle with the upload key.

  Create a key once (keep the file and passwords safe and out of the repo):

      keytool -genkeypair -v -keystore antresol-upload.jks -alias antresol -keyalg RSA -keysize 4096 -validity 10000

## CI (`.github/workflows/ci.yml`)

- Every push and pull request: unit tests (a job each for the TV app, the phone app and the two libraries) and
  debug builds.
- Push to `main` and tags: also release APKs and AABs, a job for each app, side by side with the tests. Workflow
  artifacts: `debug-apks` (both debug APKs) and `release` (release APKs, AABs and R8 mappings).
- A newer push to `main` (or to a pull request) stops the run of the push before it, so a commit that was pushed over
  has no artifacts of its own.
- A tag does not repeat the tests when the run of `main` for the same commit was green. Still running, stopped or failed:
  the tag tests the commit itself. Tag a commit after its run on `main` has ended.
- A tag whose `antresolVersionCode` is not above every release's is not built (`scripts/check-version-code.sh`). Raise the
  code, push, and give the new commit the next tag, or remove the refused one first: `git push --delete origin <tag> && git tag -d <tag>`.
- Lint (`lintDebug` of both apps and `ui-common`) is a job of its own; its report is the artifact `lint-report` of a red run.
- Tags `v*` (for example `v1.0.0`): a GitHub Release with the release and debug APKs and the AABs, its notes taken
  from `mobile/fastlane/metadata/android/en-US/changelogs/<tag>.txt` (for example `v1.0.0-b24.txt`), or without that
  file the list of the commits since the tag before (`gh release create` with `GITHUB_TOKEN`, the job has
  `contents: write`).
- The actions are pinned to commits; Dependabot offers newer ones once a month (`.github/dependabot.yml`).
- Signing uses these repository secrets (Settings → Secrets and variables → Actions); without them the release
  files are unsigned and named `*-unsigned.*`:

  | Secret | Value |
  |---|---|
  | `ANTRESOL_KEYSTORE_BASE64` | the keystore file, `base64 -w0 antresol-upload.jks` |
  | `ANTRESOL_KEYSTORE_PASSWORD` | keystore password |
  | `ANTRESOL_KEY_ALIAS` | key alias |
  | `ANTRESOL_KEY_PASSWORD` | key password |

## The release and «Доступно обновление»

The apps learn of a new version from their own server, not from Play (a closed test's testers and sideloaded installs
hear nothing from Play): the server reads this repository's **latest GitHub release** (at most every 6 hours) and its
`/api/about` gives the apps `androidApp` `{version, versionCode, tvVersionCode, page}`. An app whose installed version
code is lower shows «Доступно обновление (1.0.0 · 200)» on Home; «Обновить» opens the Play page (phone: Play's own
update flow when Play offers one), or this release's page for an install not from Play.

The check is exact because the release says its version code. The `github-release` job writes it as the last line of
the release's text, from `antresolVersionCode` of the tagged commit:

    versionCode: 200 (TV 1000200)

and titles the release `Antresol for Android v1.0.0 (200)`. A release without that line is not offered. Edit the text if
you like, but keep the line; a release replaced by hand must carry the version code of its APKs.

The bundles carry every language in the base APK (`bundle { language { enableSplit = false } }` in the root build file):
the interface language is the profile's, and with Play's language splits a device set to English got no Russian strings.
APKs installed by hand always had them, so such a fault shows only on installs from Play (`bundletool extract-apks` with
an `en-US` device spec shows what Play would install).

To release:

1. Raise `antresolVersionCode` (and `antresolVersionName` for a new version name) in `gradle.properties`, add the changelogs
   (Play: `docs/PLAY_STORE.md`; GitHub: `changelogs/<tag>.txt`, optional), push to `main`.
2. Play first: build that commit locally with the upload key set (Signing, above),
   `./gradlew :mobile:bundleRelease :tv:bundleRelease`, upload the two AABs and wait until Play offers the version. An app from
   Play is told of the GitHub release too and its «Обновить» opens Play, so a tag before that sends its users to a page
   without the update.
3. Tag the same code: `git tag v1.0.0 && git push origin v1.0.0`. CI builds the tag (and tests it, unless the run of `main`
   for that commit was green), and its `github-release` job creates the GitHub Release with the APKs and AABs (unsigned: CI
   has no signing secrets) and the `versionCode` line.
4. Sign CI's release APKs locally with the upload key, for example
   `apksigner sign --ks antresol-upload.jks --out antresol-mobile-1.0.0.apk antresol-mobile-1.0.0-unsigned.apk`,
   then attach them: `gh release upload v1.0.0 antresol-mobile-1.0.0.apk antresol-tv-1.0.0.apk`.
5. Servers offer the update within 6 hours (a server restart reads it at once).

An upload to Play alone needs a raised code as well; a release on GitHub alone is offered to the installs from Play, which cannot
get it.
