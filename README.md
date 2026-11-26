# Off-Zap

**Off-Zap turns an old WhatsApp backup into a permanent, offline, read-only chat archive on Android.**

Keep and browse old conversations without migrating your account and without keeping WhatsApp
installed. Off-Zap decrypts a local `msgstore.db.crypt15` backup once, copies the media files
into the app, and shows the chats in a familiar WhatsApp-like interface. Nothing ever leaves the
device: the app does not even have the Internet permission.

## Features

- **Import wizard.** Pick the backup, enter its 64-digit key (or pick the key file), and
  optionally pick the media folder and a contacts CSV. Each input is checked before the import
  starts.
- **Decrypt once.** The backup is decrypted a single time. The archive gets its own random
  encryption key, protected by Android Keystore, so Off-Zap never asks for the WhatsApp key again.
- **WhatsApp-like viewer.**
  - Chat list with names, group pictures and last messages, with filters for groups and
    archived chats.
  - Chats with sent and received bubbles, timestamps, date separators and group sender names.
  - Replies, reactions, forwarded and edited labels, deleted messages, calls, locations,
    contacts, polls, link previews and group events.
  - Images, videos, GIFs, voice messages, audio, documents and stickers, with a full-screen
    media viewer.
- **Search** across all chats or within one chat. Full-text search is used, with a substring
  fallback for languages written without spaces.
- **Contact names** come from your contacts CSV (Google Contacts, Outlook or a simple
  `Name,Phone` file), with WhatsApp's own display names as a fallback.
- **Several archives**, each with its own statistics. You can rename, export, check or delete
  each one.
- **Integrity first.**
  - Media files are verified against the SHA-256 that WhatsApp recorded.
  - The original WhatsApp database can be kept, encrypted, inside the archive.
  - Archives are never modified after the import, and "Check integrity" re-verifies everything.
- **Open export format.** An export is a ZIP file with plain-text transcripts, the original
  media files and, if kept, the WhatsApp database as a plain SQLite file. It can be imported
  into Off-Zap again.
- **Strictly read-only.** You cannot send, edit or delete messages, and the files you select
  are never modified.

## Requirements

- Android 6.0 (API 23) or newer. Root is not required.
- A **local** WhatsApp backup in the Crypt15 format (`msgstore.db.crypt15`, or a dated copy such
  as `msgstore-2024-01-31.1.db.crypt15`). A decrypted `msgstore.db` also works.
- The backup's **encryption key**. This is the 64-digit key WhatsApp showed when you turned on
  end-to-end encrypted backups with a 64-digit key. Alternatively, use the backup's
  `encrypted_backup.key` file.
- Optional: WhatsApp's **Media folder**. Without it, only the small previews stored in the
  backup are shown.
- Optional: a **contacts CSV** to show names instead of phone numbers. In Google Contacts, use
  Export, then Google CSV.

Where WhatsApp keeps the files:

| What | Android 11 and newer | Older phones |
|---|---|---|
| Backup | `Android/media/com.whatsapp/WhatsApp/Databases/` | `WhatsApp/Databases/` |
| Media | `Android/media/com.whatsapp/WhatsApp/Media/` | `WhatsApp/Media/` |

If Off-Zap runs on a different phone, copy these folders there first, using a cable or a memory
card.

## Install

> [!NOTE]
> **No APK has been published yet.** Until a maintainer builds the first release and adds it to
> [`apk/`](apk/), build the APK yourself as described in [docs/BUILDING.md](docs/BUILDING.md).

1. Download [`apk/Off-Zap.apk`](apk/) from this repository. To build it yourself, see
   [docs/BUILDING.md](docs/BUILDING.md).
2. Optionally check the download against `apk/Off-Zap.apk.sha256`:
   `sha256sum -c Off-Zap.apk.sha256`.
3. Open the file on the phone and allow installing apps from that source.

[apk/README.md](apk/README.md) explains how to verify the signature, and why you should export
your archives before switching to a build signed with a different key.

## Use

1. Tap **Import a backup** and follow the steps. The import runs in the background, and the
   wizard shows its progress and any warnings, such as missing media files.
2. When it finishes, open the archive and browse it like WhatsApp.
3. After a successful import, Off-Zap no longer needs the backup, the key or the media folder.
   Keeping the original files somewhere safe is still recommended.
4. Use **Export…** now and then to keep an unencrypted copy outside the app. Archives live in
   the app's private storage: uninstalling the app or resetting the phone deletes them.

## Privacy

- No network access: the `INTERNET` permission is removed from the app.
- No telemetry, analytics, advertising, crash reporting, accounts or cloud services.
- No logs of messages, keys, contacts or file names.
- The WhatsApp key is used only during the import and is never stored.
- Archive databases are encrypted with SQLCipher. Their keys are wrapped by Android Keystore.
- Archives are excluded from Android backups and device-to-device transfers.

Media files and exports are not encrypted by the app. Read [docs/PRIVACY.md](docs/PRIVACY.md)
for the complete picture.

## Limitations

- **Crypt15 only.** Older formats (`.crypt14`, `.crypt12`, …) are not supported. Neither are
  multi-file (incremental) backups.
- **Password or passkey backups.** For backups protected only by a password or passkey, Off-Zap
  needs the backup's encryption key file. It cannot derive the key from the password.
- **Google Drive backups** must first exist as a local file. Off-Zap has no network access.
- **Profile pictures.** Pictures of individual contacts are not part of WhatsApp's database
  backup. Group pictures are recovered from the group's change history when it contains them.
- **Statuses and channels** are shown only as far as the backup contains them.
- **Format knowledge.** WhatsApp's database format is undocumented and changes over time.
  Message and event types that Off-Zap does not recognise are shown as neutral placeholders or
  hidden, never guessed. See [docs/FORMAT_NOTES.md](docs/FORMAT_NOTES.md).
- **Language.** The interface is in English only.

## Documentation

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): modules, import pipeline, storage and security
  design.
- [docs/PRIVACY.md](docs/PRIVACY.md): what is stored, where, and how it is protected.
- [docs/BUILDING.md](docs/BUILDING.md): building, testing, signing and publishing the APK.
- [docs/FORMAT_NOTES.md](docs/FORMAT_NOTES.md): Crypt15, the WhatsApp database schemas and media
  association, with sources.
- [docs/THIRD_PARTY_NOTICES.md](docs/THIRD_PARTY_NOTICES.md): libraries and their licenses.

## Contributing

Bug reports and pull requests are welcome. **Never attach a backup, a key, a database, contacts
or media files to an issue.** Even "test" chats contain personal data. Describe the problem
instead. Useful details are the WhatsApp version shown in the wizard, the Android version, and
the error message.

## License

Off-Zap is released under the [MIT License](LICENSE). The bundled libraries use MIT-compatible
licenses; see [docs/THIRD_PARTY_NOTICES.md](docs/THIRD_PARTY_NOTICES.md). The same notices are
shown in the app under **About**.

Off-Zap is an independent project. It is not affiliated with, endorsed by or sponsored by
WhatsApp LLC or Meta Platforms, Inc. "WhatsApp" is a trademark of WhatsApp LLC. Use Off-Zap
only with backups that you are entitled to access.
