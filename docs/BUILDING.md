# Building Off-Zap

## Requirements

| Tool | Version | Notes |
|---|---|---|
| JDK | 17 or newer (21 recommended) | Gradle and the Android Gradle Plugin run on it. |
| Gradle | 9.7.1 or a newer 9.x | Needed once to generate the Gradle wrapper, see below. |
| Android SDK | Platform 37 (`compileSdk`), recent build tools | Android Studio installs these. Otherwise use `sdkmanager`. |

All library versions are pinned in [`gradle/libs.versions.toml`](../gradle/libs.versions.toml).
The build uses the Android Gradle Plugin 9.3 with its built-in Kotlin support (Kotlin 2.4), KSP
and Room.

Tell Gradle where the SDK is, using either of these:

- set the `ANDROID_HOME` environment variable;
- create `local.properties` with `sdk.dir=/path/to/Android/Sdk` (Git ignores this file).

The first build downloads the dependencies from Google's Maven repository and Maven Central.
After that, builds work offline (`--offline`).

## First build: create the Gradle wrapper

The repository does not contain the Gradle wrapper yet. Create it once with a locally installed
Gradle, for example installed with [SDKMAN!](https://sdkman.io/) (`sdk install gradle 9.7.1`)
or from <https://gradle.org/releases/>. Then commit the result:

```sh
gradle wrapper --gradle-version 9.7.1 --distribution-type bin
git add gradlew gradlew.bat gradle/wrapper/
git commit -m "Add Gradle wrapper"
```

From then on, use `./gradlew` (or `gradlew.bat` on Windows) instead of `gradle`, or open the
project in Android Studio.

## Common tasks

| Task | Command |
|---|---|
| Unit tests (`:core` and `:app`) | `./gradlew :core:test :app:testDebugUnitTest` |
| Debug APK (installable next to a release build) | `./gradlew :app:assembleDebug` |
| Release APK (minified with R8) | `./gradlew :app:assembleRelease` |
| Lint | `./gradlew :app:lintDebug` |
| Instrumented tests (needs a device or emulator) | `./gradlew :app:connectedDebugAndroidTest` |
| Install the debug build | `./gradlew :app:installDebug` |

Outputs are written to:

- `app/build/outputs/apk/debug/app-debug.apk`, with application ID
  `io.github.friendlywizard23.offzap.debug`;
- `app/build/outputs/apk/release/app-release.apk`, with application ID
  `io.github.friendlywizard23.offzap`.

Test reports are in `core/build/reports/` and `app/build/reports/`.

## Room schema files

The archive database schema is exported to `app/schemas/` during the build. **Commit these
files.** They describe the archive format of every released version and are needed to write and
test migrations. See [ARCHITECTURE.md](ARCHITECTURE.md#room-schema-and-migrations). After the
first successful build, the following file should exist; add it to Git:

```text
app/schemas/io.github.friendlywizard23.offzap.data.db.ArchiveDatabase/1.json
```

## Release signing

Android only installs an update if it is signed with the same key as the installed app.
Archives live in the app's private storage, and uninstalling deletes them. **Use one release key
for all published builds, keep it safe, and never lose it.**

The release build reads the signing configuration from environment variables:

| Variable | Meaning |
|---|---|
| `OFFZAP_KEYSTORE_PATH` | Path to the keystore file |
| `OFFZAP_KEYSTORE_PASSWORD` | Keystore password |
| `OFFZAP_KEY_ALIAS` | Key alias |
| `OFFZAP_KEY_PASSWORD` | Key password |

Without `OFFZAP_KEYSTORE_PATH`, the release build is signed with your local debug key. That is
fine for testing on your own phones, but not for publishing.

Create a key once:

```sh
keytool -genkeypair -v -keystore offzap-release.jks -alias offzap \
  -keyalg RSA -keysize 4096 -validity 36500
```

The JDK's default keystore type, PKCS12, uses the keystore password for the key as well. Use
the same value for both password variables.

Build with it without leaving the passwords in your shell history:

```sh
export OFFZAP_KEYSTORE_PATH="$HOME/keys/offzap-release.jks" OFFZAP_KEY_ALIAS=offzap
read -rs OFFZAP_KEYSTORE_PASSWORD && export OFFZAP_KEYSTORE_PASSWORD OFFZAP_KEY_PASSWORD="$OFFZAP_KEYSTORE_PASSWORD"
./gradlew :core:test :app:testDebugUnitTest :app:assembleRelease
```

Keep the following in mind:

- **Never commit a keystore.** `.gitignore` excludes `*.jks` and `*.keystore`. Anyone holding the
  key could publish an "update" that reads every archive.
- Keep at least two offline backups of the keystore and its password.
- Publish the certificate's SHA-256 fingerprint (see below), so that users can check that an APK
  is genuine.

## Putting the APK into the repository

The repository distributes the current APK in [`apk/`](../apk/). After building a signed release
APK, run these commands from the repository root:

```sh
cp app/build/outputs/apk/release/app-release.apk apk/Off-Zap.apk
(cd apk && sha256sum Off-Zap.apk > Off-Zap.apk.sha256)
"$ANDROID_HOME"/build-tools/<version>/apksigner verify --verbose --print-certs apk/Off-Zap.apk
```

Then complete these steps:

1. Update the table in [`apk/README.md`](../apk/README.md) with the version, the source commit,
   the APK SHA-256 and the "Signer #1 certificate SHA-256 digest" that `apksigner` printed. For
   the first release, also remove the "No APK has been published" notices from `apk/README.md`
   and from the Install section of the [README](../README.md#install).
2. Commit the APK, the checksum file and the updated READMEs together.

`.gitattributes` marks APKs as binary. Every APK version adds several megabytes to the
repository history, so update `apk/` only for real releases, not for every commit.

To publish a GitHub release as well:

```sh
git tag v1.0.0 && git push origin v1.0.0
gh release create v1.0.0 apk/Off-Zap.apk apk/Off-Zap.apk.sha256 --title "Off-Zap 1.0.0" --generate-notes
```

## Versioning

`versionCode` and `versionName` are set in [`app/build.gradle.kts`](../app/build.gradle.kts).
Increase `versionCode` for every published APK, and never reuse one.

If a version changes the archive database, it needs a Room migration. If it changes the archive
folder layout, it needs a new manifest `formatVersion`. See
[ARCHITECTURE.md](ARCHITECTURE.md#room-schema-and-migrations).

## Continuous integration

[`.github/workflows/build-apk.yml`](../.github/workflows/build-apk.yml) tests and builds the
project on GitHub's runners. It only runs when started by hand: **Actions → Build APK → Run
workflow**, or `gh workflow run build-apk.yml`. The workflow runs the unit tests and lint, then
builds the debug and release APKs. It uploads the APKs as the `off-zap-apks` artifact and the
test and lint reports as the `reports` artifact. The run summary lists each APK's SHA-256 and
signing certificate. Until the repository contains the Gradle wrapper and the Room schema files,
the workflow also generates them and uploads them as the `files-to-commit` artifact.

To sign the release APK with your release key, add these repository secrets under **Settings →
Secrets and variables → Actions**:

| Secret | Value |
|---|---|
| `OFFZAP_KEYSTORE_BASE64` | The keystore file, Base64-encoded (`base64 -w0 offzap-release.jks`) |
| `OFFZAP_KEYSTORE_PASSWORD` | Keystore password |
| `OFFZAP_KEY_ALIAS` | Key alias |
| `OFFZAP_KEY_PASSWORD` | Key password |

Without these secrets, the release APK is signed with the runner's debug key, which changes on
every run. Such an APK is fine for testing, but never publish it.

## Release checklist

1. Run `./gradlew :core:test :app:testDebugUnitTest :app:lintDebug`.
2. Run `./gradlew :app:connectedDebugAndroidTest` on emulators or devices with at least API 23,
   API 29 and the newest Android version.
3. Import real backups on real devices. Cover at least the following cases:
   - a recent backup;
   - a large one (several GB of media, hundreds of thousands of messages);
   - an old one with the legacy schema;
   - an import without the media folder, or with files missing from it;
   - a decrypted `msgstore.db` from an Off-Zap export.
4. Install the new APK over the previous release, and check that existing archives still open.
5. Increase `versionCode`, build the signed release, update `apk/` and tag the release.
