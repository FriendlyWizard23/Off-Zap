# Privacy

Off-Zap handles some of the most personal data people have: years of private conversations,
photos, voice messages, phone numbers and the key that unlocks them. Its privacy model is
simple. **Everything stays on the device, and the app is built so that it cannot do otherwise.**

## What Off-Zap never does

- **No network.**
  - The app has no Internet permission. The manifest removes `INTERNET`,
    `ACCESS_NETWORK_STATE` and `ACCESS_WIFI_STATE`, so even a library cannot add them, and
    Android refuses network sockets to the app.
  - The image loader has no network module, and the media player only plays local files.
- **No tracking.** There is no telemetry, analytics, crash reporting, advertising, account,
  cloud service or Google Play services dependency.
- **No logging of personal data.** Off-Zap's own code writes nothing to the system log. Libraries
  may log technical errors, such as an SQLite error code, but the app never passes them message
  contents, names, numbers or keys.
- **No changes to your files.** The backup, key file, media folder and contacts file are only
  read. Off-Zap never modifies, moves or deletes them.
- **No broad permissions.**
  - The only permissions are `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_DATA_SYNC`. They keep
    a long import or export running while you use another app.
  - There is no storage, contacts or notification permission. Files are chosen in the system
    file picker, which grants access to those items only.

## The WhatsApp key

- The 64-digit key, or the `encrypted_backup.key` file, is needed only to decrypt the backup
  during the import. It is kept in memory, wiped after use and **never stored**: not in files,
  not in settings and not in Android Keystore.
- The key field is hidden by default and uses a password keyboard with autocorrect off, so
  keyboards should not learn it.
- After a successful import, the key is never needed again.

## What is stored, and where

Everything Off-Zap keeps is in its private app storage, which other apps cannot read.

| Item | Location | Protection |
|---|---|---|
| Archive database: messages, chat names, phone numbers, contact names of people in your chats, previews, group pictures | `files/archives/<id>/db/archive.db` | Encrypted with SQLCipher (AES-256) using a random per-archive key |
| Copy of the original WhatsApp database (optional, on by default) | `files/archives/<id>/db/source.db` | Encrypted with the same archive key |
| Archive key | `files/archives/<id>/key.bin` | Wrapped (AES-256-GCM) by a non-exportable Android Keystore key |
| Media files: photos, videos, voice messages, documents, stickers | `files/archives/<id>/media/` | **Not encrypted by Off-Zap**; protected by the app sandbox and the device's own storage encryption |
| Archive description: name, source file name, WhatsApp version, phone model, counts, date range | `files/archives/<id>/manifest.properties` | Not encrypted; contains no messages or contacts |

Only the names of people who appear in the archive are stored. The rest of the contacts file is
discarded after the import.

Media files are not encrypted by the app for practical reasons. They can be very large, and
they must be playable and seekable. Android also encrypts app storage itself on devices with
storage encryption, which is mandatory for devices that ship with Android 10 or later.

### Temporary files

| Item | Location | When it is deleted |
|---|---|---|
| The decrypted WhatsApp database during an import | `files/archives/.incoming-<id>/work/` | At the end of the import, whether it succeeds or not, or at the next start if the app was killed |
| The plain WhatsApp database during an export | `cache/export/` | When the export ends, and at every start |
| Copies of files opened with another app ("Open with…") | `cache/shared/` | At every start of the app |

## Encryption and the device

- Archive keys are protected by Android Keystore. A copy of the app's files is therefore useless
  on another device.
- Anyone who can unlock your phone and open Off-Zap can read your archives. Off-Zap has no
  separate app lock, so protect the phone itself with a screen lock.
- If the device's Keystore keys are lost, the archives cannot be decrypted any more. This
  happens after a factory reset, and has been reported on some devices after system updates.
  **Keep an export** of every archive you care about.

## Backups and transfers

Archives are excluded from Android's cloud backups and device-to-device transfers. The app sets
`allowBackup="false"` and excludes everything in `backup_rules.xml` and
`data_extraction_rules.xml`. To move an archive to another phone, export it and import the
export there.

## Exports

An export is **not encrypted**, so that it remains readable in decades without Off-Zap. This
includes the plain WhatsApp database, the transcripts and the media files. The app says so
before exporting, and the export's `README.txt` repeats it.

Store exports somewhere you trust, for example an encrypted disk.

## Sharing files

**Open with…** hands a single file to an app you choose. The file is copied into `cache/shared/`
and shared through a content URI limited to that folder. Archives themselves are never shared.

## Screenshots

Off-Zap does not block screenshots or screen recording. This lets you keep pictures of
conversations. As a consequence, Android may also keep a preview of the app's screen for the
recent-apps view.

## Removing data

- **Delete** in the archive menu removes that archive completely: database, key and media.
- Uninstalling Off-Zap removes all archives and its Keystore key. Export first if you want to
  keep anything.
- Off-Zap never deletes the original backup or media folder; delete them yourself if you no
  longer need them.

## Reporting a problem

When you report a bug, **never attach backups, keys, databases, contacts or media files**, not
even from a test chat. Describe the problem and include the error message, the Android version
and the WhatsApp version shown in the import wizard.
