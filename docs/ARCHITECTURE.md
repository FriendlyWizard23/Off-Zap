# Architecture

Off-Zap is a read-only viewer for WhatsApp backups. Its design follows the project's
priorities, in this order:

1. **Data integrity.** Nothing the user selects is ever modified. An archive is complete or it
   does not exist. Archives are never written after the import. Every step that can lose data
   is guarded.
2. **Privacy.** Everything happens on the device. The app cannot reach the network. Secrets are
   kept only as long as needed.
3. **Long-term preservation.** The archive format is versioned. The original WhatsApp database
   can be kept. Exports use universal formats: ZIP, UTF-8 text and SQLite.

## Modules

| Module | Kind | Contents |
|---|---|---|
| `:core` | Pure Kotlin/JVM library, no Android code | Crypt15 decryption, WhatsApp database readers, contacts CSV, media matching, archive building, transcripts. Tested on the JVM with real SQLite (`sqlite-jdbc`). |
| `:app` | Android application | Import wizard, archive storage, encryption at rest, Room database, viewer UI, export. |

Keeping the format knowledge in `:core` makes it testable without a device and keeps it free of
Android-specific assumptions. The app supplies the Android parts through small interfaces:

- `SqlSource` gives SQL access. It is implemented with SQLCipher on Android and with JDBC in
  tests.
- `MediaOpener` opens files from the media folder. It is implemented with the Storage Access
  Framework on Android.
- `ArchiveSink` receives archive records. It is implemented with Room DAOs on Android.

### Package map

`:core`, package `io.github.friendlywizard23.offzap.core`:

| Package | Responsibility |
|---|---|
| `crypto` | `Crypt15Header` (protobuf prefix), `Crypt15Key` (hex text and key files, HKDF), `Crypt15Decryptor` (streaming AES-GCM, MD5 trailer, zlib), `FileSignatures`, a minimal protobuf reader. |
| `msgstore` | `MsgstoreReader.open` detects the schema. `ModernMsgstoreReader` and `LegacyMsgstoreReader` read it. `MessageClassifier` maps message types. `SystemEventFormatter` renders group events. `Jid` handles WhatsApp addresses. |
| `contacts` | `CsvParser` (RFC 4180, encodings, delimiters), `ContactsCsvImporter` (Google, Outlook and simple layouts), `PhoneMatcher` (libphonenumber), `NameResolver`. |
| `media` | `MediaIndex` finds a message's file in the user's media folder. |
| `archive` | `ArchiveBuilder` streams a WhatsApp database into archive records. `MediaArchiver` stores media by content hash. `MediaVerifier` re-checks it. `ArchiveManifest` describes an archive. `FtsQuery` and `SearchQuery` build searches. |
| `export` | `TranscriptFormatter` writes chats as plain text. |
| `db`, `util` | The `SqlSource` abstraction, plus hex and Base64 helpers that also work on Android 6. |

`:app`, package `io.github.friendlywizard23.offzap`:

| Package | Responsibility |
|---|---|
| `security` | `KeyVault`: Android Keystore wrapping of archive keys. |
| `data` | `ArchiveStore` (list, create, rename, delete), `ArchiveFiles` (folder layout), `ArchiveSessions` (open databases), `DatabaseGuard` (protects archives from SQLite's corruption handler). |
| `data.db` | Room entities, DAOs and `ArchiveDatabase`; `RoomArchiveSink`. |
| `data.sql` | SQLCipher bootstrap (`SqlCipher`) and the `SqlSource` adapter. |
| `importer` | `ArchiveImporter` (the pipeline below), `ImportController`, `SourceInspector` (wizard checks), `SafMediaSource` (indexes the media folder), `GuardedReader` (skips preview images too large for an Android cursor instead of failing). |
| `export` | `ArchiveExporter` (ZIP and text exports), `ArchiveTasks` (export, integrity check), `ZipWriter`, `ExportNames`. |
| `work` | `ForegroundWork` and `ArchiveWorkService`: keep long operations alive with a foreground service. |
| `ui.*` | Compose screens: `wizard`, `archives`, `chats`, `chat`, `media`, `search`, `info`, `about`, plus `common`, `images` (Coil fetchers) and `theme`. |
| root | `OffZapApp` (the application) and `AppGraph` (hand-written dependency graph). |

## Import pipeline

`ImportController` runs `ArchiveImporter` in the app-wide scope. `ForegroundWork` keeps a
`dataSync` foreground service running while it works, so leaving the wizard does not stop the
import.

1. **Prepare.**
   - Create `files/archives/.incoming-<id>/`.
   - Check that there is free space for the decrypted database plus a margin.
   - Read the contacts CSV.
2. **Archive key.**
   - Generate a random 256-bit key and wrap it with `KeyVault`.
   - Write the wrapped key to `key.bin`, fsync it, then unwrap it once to prove that it can be
     recovered.
   - Pass the key to SQLCipher as a raw key (`x'…'`), so no password derivation is involved.
3. **Decrypt.**
   - Stream the Crypt15 file through AES-256-GCM, then inflate it into `work/msgstore.db`.
   - The authentication tag and the MD5 trailer are verified. The output is deleted if either
     fails.
   - A plain SQLite file is copied instead.
4. **Check.**
   - Run SQLite's `quick_check`; damage produces a warning.
   - `MsgstoreReader.open` recognises the schema. A file that is not a message database, such
     as `wa.db`, is rejected.
5. **Keep the original (optional, on by default).**
   - `sqlcipher_export` copies the untouched WhatsApp database into `db/source.db`, encrypted
     with the archive key.
   - Only after that does the reader add helper indexes to the private working copy.
6. **Build.**
   - Resolve names: the CSV first, then WhatsApp's display names for LID contacts, then
     formatted phone numbers.
   - `SafMediaSource` indexes the media folder.
   - `ArchiveBuilder` streams messages in batches into the Room database. `MediaArchiver`
     copies media files into the archive and verifies their hashes.
7. **Verify.** Run FTS `optimize`, then `quick_check` on the new database. A failure aborts the
   import.
8. **Publish.**
   - Close the database, delete `work/` and create the `archive.db` link.
   - Write `manifest.properties` atomically and write-protect `db/`.
   - Rename `.incoming-<id>` to `<id>`.

   Until this rename, nothing is visible. Any failure or cancellation deletes the incoming
   folder.

The URI permissions for the selected files and folder are released after the import, and again
at every start in case the app was killed.

## Archive storage

All archives live in the app's private storage, under `files/archives/<id>/`:

```text
manifest.properties   description and statistics (readable without the key)
key.bin               archive key, wrapped by Android Keystore
archive.db            symbolic link to db/archive.db (see DatabaseGuard)
db/archive.db         the archive database: Room on SQLCipher
db/source.db          optional encrypted copy of the original WhatsApp database
media/ab/<sha256>.ext media files, named after their SHA-256 and stored once
```

- **Manifest.**
  - `manifest.properties` is a plain Java properties file. It carries a `formatVersion`
    (currently `1`), source information (file name, format, WhatsApp version, device model and
    schema), counts, and the media statistics.
  - Archives with a newer `formatVersion` are listed, but the app asks for an update instead of
    opening them.
  - The manifest is written to a temporary file and renamed into place.
- **Deletion and cleanup.** Deleting an archive first renames it to `.deleting-<id>`, so a half
  deleted archive never looks valid. At startup, `ArchiveStore.cleanUp` removes `.incoming-*`
  and `.deleting-*` leftovers.

### Encryption at rest

- Each archive database is encrypted with its own random 256-bit key. SQLCipher uses AES-256.
- `KeyVault` wraps that key with AES-256-GCM, using a non-exportable Android Keystore key with
  the alias `offzap.archive-keys`.
  - The wrapped format is `[version=1][ivLength][iv][ciphertext+tag]`.
  - An existing Keystore key is never replaced, because that would make every archive
    unreadable.
- The raw key is wiped once it has been turned into the SQLCipher passphrase.
- The WhatsApp backup key is never stored.
- Media files are stored unencrypted inside the app's private storage, protected by the Android
  sandbox and the device's file-based encryption. See [PRIVACY.md](PRIVACY.md).

### DatabaseGuard

When Android's SQLite layer, or SQLCipher's copy of it, meets a file it cannot read, its default
`DatabaseErrorHandler` deletes the database. During an open, it also silently creates an empty
database in its place. A damaged page or a Keystore problem must never destroy an archive, so
`DatabaseGuard` adds two protections:

1. Room opens the database through the `archive.db` symbolic link. If the handler fires, it
   deletes only the link. The guard detects the empty replacement, removes it and restores the
   link.
2. The `db/` folder is write-protected, so the real files cannot be deleted. Only when an open
   fails without SQLite rejecting the file is the folder made writable for one more attempt,
   because SQLite may need a journal to roll back an interrupted write.

The archive database uses the `TRUNCATE` journal mode, not WAL. Archives are never written after
the import, so they work inside a write-protected folder.

### Room schema and migrations

- The Room database (`ArchiveDatabase`, version 1) is part of the archive format.
- Its entities are chats, messages, a full-text index of messages (FTS4, `unicode61` tokenizer),
  message previews, chat pictures and group participants.
- The schema is exported to `app/schemas/`; commit those files. A future version that changes
  the schema must:
  - increase the database version and provide a tested `Migration`;
  - never use destructive migrations, because that would delete the user's archives;
  - write the migrated database to a new file and switch to it only on success, since
    archives are otherwise read-only;
  - increase the manifest's `formatVersion` if older app versions cannot read the result.

## Viewer

- `ArchiveSessions` opens an archive on demand (unwrapping its key) and keeps it open while the
  app runs.
- Screens get their data through `ViewModel`s. The chat screen pages messages with Paging 3,
  newest first, in a list laid out bottom-up like WhatsApp's.
- Images go through Coil 3 with custom fetchers. Message previews and chat pictures are read
  from the encrypted database, and media files from the archive folder. Decoded images are
  cached in memory only: there is no disk cache and no network module.
- Audio and video play with Media3 ExoPlayer.
- **Open with…** copies a file into `cache/shared/`, which is emptied at every start, and hands
  it out through a `FileProvider` limited to that folder.
- **Search.**
  - Search uses the FTS4 index: every word must appear as the start of a word, ignoring case
    and accents. User input is quoted, so FTS operators are searched as text.
  - Text in scripts written without spaces (Chinese, Japanese, Thai, …) falls back to a
    `LIKE` substring search.

## Export

`ArchiveExporter` writes to a file chosen with the Storage Access Framework. A failed or
cancelled export deletes the partial file.

- **Whole archive.** A ZIP file containing:
  - `README.txt`, which warns that the export is not encrypted;
  - `manifest.properties`;
  - `msgstore.db`, the original WhatsApp database as plain SQLite, if the archive kept it. It
    is decrypted with `sqlcipher_export` into `cache/export/`, which is deleted afterwards and
    at every start;
  - `chats/<title> (<id>)/chat.txt` and `media/` with WhatsApp's original file names.

  The ZIP can be imported again: select `msgstore.db`, for which no key is needed, and the
  `chats` folder as the media folder.
- **One chat.** `chat.txt` alone, or a ZIP with the chat's media.

**Check integrity** runs `quick_check` on the archive database and re-hashes every media file
with `MediaVerifier`.

## Background work

Imports, exports and integrity checks run in `AppGraph.scope`. While one runs, `ForegroundWork`
keeps `ArchiveWorkService` in the foreground (type `dataSync`) with a progress notification.

The app does not request the notification permission. On Android 13 and later, the notification
may therefore appear only in the list of running apps, but the service works either way.
Operations can be cancelled, and cancellation removes partial results.

## Compatibility

- **Android versions.** `minSdk` is 23 (Android 6.0). `java.time` is available through core
  library desugaring. `:core` avoids APIs missing on Android 6, such as `java.util.Base64` and
  `java.nio.file`.
- **SQLite.** SQLCipher ships its own modern SQLite, so old devices read new WhatsApp databases
  with the same engine as new devices.
- **Language.** The interface is English-only in this version. Its text lives in the Compose
  code, so translation would first require moving it into string resources. Lint's
  `MissingTranslation` check is disabled for this reason.

## Testing

| Suite | Command | What it covers |
|---|---|---|
| `:core` unit tests | `gradle :core:test` | Crypt15 header and key parsing; modern and legacy readers against synthetic databases (the modern one follows a real WhatsApp 2.26 schema); classification; contacts and phone matching; media matching and archiving; transcripts. |
| `:app` unit tests | `gradle :app:testDebugUnitTest` | Text formatting, search highlights, vCards, export names, ZIP writing, license texts. |
| Instrumented tests | `gradle :app:connectedDebugAndroidTest` | `KeyVault` with the real Android Keystore. The encrypted Room database stays searchable after reopening, and a wrong key never deletes it (`DatabaseGuard`). |

Run the instrumented tests on several Android versions, for example API 23, 29 and the latest.
Before a release, also test with real backups (large databases, missing media, legacy schemas)
on real devices.
