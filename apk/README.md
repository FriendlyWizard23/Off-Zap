# Off-Zap APK

This folder holds the signed release APK of Off-Zap and its SHA-256 checksum.

> [!IMPORTANT]
> **No APK has been published here yet.** The APK could not be built in the environment where
> this repository was created. A maintainer adds it as described in
> [docs/BUILDING.md](../docs/BUILDING.md#putting-the-apk-into-the-repository). Until then, you
> can build it yourself with the same instructions.

| File | Content |
|---|---|
| `Off-Zap.apk` | The signed release APK |
| `Off-Zap.apk.sha256` | Its SHA-256 checksum, in `sha256sum` format |

## Current build

| | |
|---|---|
| Version | Not yet published |
| Source commit | Not yet published |
| APK SHA-256 | Not yet published |
| Signing certificate SHA-256 | Not yet published |

## Install

Off-Zap needs Android 6.0 (API 23) or newer.

1. Download `Off-Zap.apk`, and `Off-Zap.apk.sha256` if you want to check it.
2. Open the APK on the phone. Android asks you to allow the app you opened it with, such as the
   browser or the file manager, to install apps.
3. Confirm the installation.

## Verify the download

Check that the file arrived intact:

```sh
sha256sum -c Off-Zap.apk.sha256
```

Check who signed it, using `apksigner` from the Android SDK build tools:

```sh
apksigner verify --print-certs Off-Zap.apk
```

The "Signer #1 certificate SHA-256 digest" must match the signing certificate in the table
above. The checksum only proves that the download is complete; the certificate proves that the
APK comes from the same signer as earlier releases.

## Updates and signing keys

Android installs an update only if it is signed with the same key as the installed app.
Switching between builds signed with different keys requires uninstalling first, for example
when you move from your own build to the published one.

**Uninstalling deletes every archive stored in the app.** Before switching:

1. On the archives screen, open each archive's menu and choose **Export…**. Keep the ZIP files
   somewhere safe.
2. Uninstall Off-Zap and install the other build.
3. To restore an archive, unzip its export and import it again. Select the `msgstore.db` from
   the export as the backup (no key is needed), its `chats` folder as the media folder and,
   optionally, your contacts CSV file again. The export's `README.txt` repeats these steps.

The `msgstore.db` file is only included if the archive kept the original database. This is
the default.

Debug builds use a different application ID (`io.github.friendlywizard23.offzap.debug`). They
install next to the release build and keep their own archives.
