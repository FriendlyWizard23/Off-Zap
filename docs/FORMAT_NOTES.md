# Format notes

This document records what Off-Zap knows about WhatsApp's backup format, message database and
media layout, and where that knowledge comes from. WhatsApp does not publish these formats.

**Off-Zap never invents a format.** Every rule below was checked against real data or
established, interoperable tools. Anything uncertain is marked as such and handled
conservatively: unknown values are shown neutrally or hidden, never guessed.

## Sources and method

The knowledge was gathered clean-room. The sources were read for understanding only; no code or
test data was copied into Off-Zap.

- [ElDavoo/wa-crypt-tools](https://github.com/ElDavoo/wa-crypt-tools) (GPL-3.0): the reference
  for the Crypt15 container, its protobuf prefix and key handling. Its sample backup from
  WhatsApp 2.26 was decrypted locally to confirm the layout and to inspect a real, current schema.
- [KnugiHK/WhatsApp-Chat-Exporter](https://github.com/KnugiHK/WhatsApp-Chat-Exporter) (MIT):
  message types, system events, media and vCard handling, for the modern and legacy schemas.
- Other community tools (`ZAPiXWEB`, `wakit`, `whatsapp-backup-tools`) were used to
  cross-check message type codes.
- The Bouncy Castle and SQLCipher sources were consulted for the exact library behaviour Off-Zap
  relies on.

Off-Zap's own tests run its readers against synthetic databases. The modern one follows the
table definitions of the real WhatsApp 2.26 database; the legacy one follows the definitions used
by the community tools above. All test data is invented.

## Crypt15 container

A `.crypt15` file is laid out as follows:

| Part | Size | Content |
|---|---|---|
| Prefix size | 1+ bytes | Protobuf varint: the length of the next part |
| `BackupPrefix` | prefix size | Protobuf message, see below (Off-Zap accepts up to 64 KiB) |
| Ciphertext | rest | AES-256-GCM encrypted payload |
| Tag | 16 bytes | GCM authentication tag |
| MD5 trailer | 16 bytes | MD5 of every preceding byte of the file. **Absent** in multi-file backups. |

`BackupPrefix` fields used by Off-Zap:

| Field | Name | Use |
|---|---|---|
| 1 | `key_type_deprecated` | Key type (older writers) |
| 2 | `wa_provided_key_data` | Present in Crypt14 files, which are rejected |
| 3 | `e2ee_key_data` | Field 1 is the 16-byte GCM IV |
| 4 | `backup_metadata` | Field 1 is the app version, 2 the device model, 3 the last digits of the phone number (`jid_suffix`), and 4 the backup version |
| 6 | `key_type_new` | Key type (newer writers) |

The key type enumeration defines 0 (key provided by WhatsApp), 1 (end-to-end, deprecated
marker), 2 (password), 3 (64-digit encryption key) and 4 (passkey).

### Key derivation

The user's 32-byte root key (the 64 hex digits) is turned into the AES key with HKDF-SHA256 (RFC
5869):

```text
PRK     = HMAC-SHA256(key = 32 zero bytes, message = root key)
AES key = HMAC-SHA256(key = PRK, message = "backup encryption" || 0x01)
```

Accepted key inputs:

- **64 hex digits.** Spaces, line breaks, `-`, `:` and `_` are ignored.
- **`encrypted_backup.key`.** This is a Java-serialized `byte[32]`. Its 27-byte header is
  `aced0005757200025b42acf317f8060854e0020000787000000020`, followed by the key.
- A file containing the raw 32 bytes, or a text file containing the hex digits.

For backups protected by a **password or passkey** (types 2 and 4), the root key is kept in
WhatsApp's server-side key vault and released only after the password or passkey is checked.
Off-Zap works offline and cannot do this, so it needs the key itself, for example the
`encrypted_backup.key` file of the phone that made the backup. The wizard warns when it detects
such a backup.

### Decryption and payload

1. Off-Zap decrypts with AES-256-GCM: the 16-byte IV from the prefix and a 128-bit tag. It
   streams the data and writes the plaintext to a temporary file in private storage.
2. GCM releases plaintext before it can check the tag, so the file is deleted unless the tag
   verifies at the end.
3. The last 16 bytes are held back until the end of the file. If they equal the MD5 of every
   byte before them, they are the MD5 trailer; otherwise they are the GCM tag itself. Either
   way, the GCM tag must verify.
4. The decrypted payload is normally a **zlib** stream, which is inflated; a raw SQLite database
   is accepted too. The result must start with `SQLite format 3\0`. A ZIP archive
   (`PK\x03\x04`), compressed or not, means an incremental or multi-file backup, which is not
   supported.
5. To check a key quickly in the wizard, Off-Zap decrypts up to the first megabyte, inflates it
   if needed, and looks for the SQLite header. This quick check does not authenticate the file;
   the import does.

### Not supported

- `.crypt14`, `.crypt12` and older files.
- Multi-file or incremental backups, whose payload is a ZIP file.
- Deriving the key from a backup password or passkey.
- The contacts database `wa.db`, which is a different database. It is recognised and rejected
  with an explanation.

## Message database (`msgstore.db`)

`MsgstoreReader.open` inspects the tables before reading anything. Every optional table and
column is checked first, because the schema differs between WhatsApp versions.

- **Modern schema.** Used when `message` (with `chat_row_id`), `chat` and `jid` exist.
- **Legacy schema.** Used when only `messages` (with `key_remote_jid`) exists, or when both
  exist but `message` is empty while `messages` has rows. Databases from the migration period
  contain both.
- **Neither.** The file is not a WhatsApp message database.

Off-Zap never opens the user's file as a database. It decrypts or copies it into a private
working copy and checks that copy first. After any "keep the original" copy has been made, the
reader may add helper indexes (`offzap_<table>_<column>`) and a helper table to the working copy.
The kept original and the user's file are never changed.

### Modern schema (roughly 2022 and later)

| Table | Read for |
|---|---|
| `jid` | Addresses (`user`, `server`, `raw_string`) |
| `chat` | Chats: address (`COALESCE(account_jid_row_id, jid_row_id)` where available), subject, archived and hidden flags, creation time |
| `message` | Messages: chat, sender, `from_me`, `key_id`, timestamps, `message_type`, `text_data`, `starred`, `origin`, `sort_id` (display order) |
| `message_media` | Attachments: `file_path`, `file_size`, `file_hash` (Base64 SHA-256), MIME type, name, caption, duration, dimensions, GIF attribution |
| `message_thumbnail` | Preview images, used when the media file is missing |
| `message_quoted`, `message_quoted_media` | Replies: the quoted message's key, text and type |
| `message_system` and its `message_system_*` side tables | Service messages: action, value changes, number changes, blocking, security code changes, privacy notices, participants, group picture changes |
| `message_ephemeral_setting` | Disappearing-message durations |
| `message_location` | Coordinates, place names and live location duration |
| `message_text` | Link previews |
| `message_revoked` | Deleted messages |
| `message_forwarded` | Forwarded messages |
| `message_edit_info` | Edited messages |
| `message_view_once_media` | View-once media |
| `message_call_log` → `call_log` | Calls: voice or video, direction, duration |
| `message_vcard` | Contact cards |
| `message_poll_option` | Poll options and vote counts |
| `message_add_on` + `message_add_on_reaction` | Reactions. An empty reaction means it was removed. |
| `group_participant_user` | Group members |
| `jid_map` | Maps LID addresses (`@lid`) to phone-number addresses |
| `lid_display_name` | Names WhatsApp shows for LID contacts that are not in the address book |

Most side tables are keyed by `message_row_id`, so Off-Zap reads messages in ranges of IDs and
joins their side tables. Some lookups were not indexed in the databases examined:
`message_row_id` in `message_vcard`, `message_poll_option` and `message_system_chat_participant`,
and `parent_message_row_id` in `message_add_on`. Off-Zap indexes them on its working copy.

**Cleared and deleted chats.**

- When a user clears a chat or deletes messages "for me", WhatsApp may keep the rows and remove
  them later through `deleted_chat_job`. Meanwhile it hides them through
  `available_message_view`.
- If that view exists and `deleted_chat_job` has rows, Off-Zap hides the same messages, as
  WhatsApp would. The kept original database still contains them.

**Group pictures.** The newest image in `message_system_photo_change.new_photo` becomes the
chat's picture, unless a later "icon deleted" event (action 7) removed it. Pictures of
individual contacts are not part of `msgstore.db`.

### Legacy schema (roughly before 2022)

| Table | Read for |
|---|---|
| `messages` | Messages, keyed to chats by the raw address in `key_remote_jid`. The pseudo-row `-1` is skipped. |
| `chat` + `jid` when present, otherwise `chat_list` | Chats |
| `messages_quotes` | Replies |
| `messages_vcards` | Contact cards |
| `group_participants` | Group members |
| `missed_call_logs` | Missed calls |
| `message_thumbnails` | Preview images |

Legacy rules:

- `media_wa_type` is the message type. It is sometimes stored as text, so it is cast to
  `INTEGER`.
- `status = 6` marks a service message.
- `edit_version = 7` with status 5 (sent) or 0 (received) marks a deleted message.
- Off-Zap does not read reactions, polls or link previews from this schema.

### Addresses (JIDs)

| Server | Meaning |
|---|---|
| `s.whatsapp.net` | A person, by phone number |
| `lid` | A person, by WhatsApp's privacy-preserving ID. It is mapped to a phone number through `jid_map` when possible. |
| `g.us` | A group |
| `broadcast` | `status@broadcast` holds status updates; other addresses are broadcast lists |
| `newsletter` | A channel |

Messages sent from the backed-up account (`from_me`, or `key_from_me` in the legacy schema) are
attributed to "You".

## Message types

The `message_type` values below are not officially documented. They agree across the community
tools listed above, which derived them from real databases. Values that are not listed fall back
to the attachment's file extension, then to plain text if there is a body, otherwise to a neutral
"unsupported message" placeholder.

| Code | Meaning in Off-Zap |
|---|---|
| 0 | Text |
| 1 | Image |
| 2 | Audio. It is a voice message if `origin = 1`, if the path contains `Voice Notes`, or if the file is `.opus`. |
| 3 | Video. It is a GIF if `gif_attribution > 0` or the path looks like a WhatsApp GIF. |
| 4 | Contact card |
| 5 | Location. It is a live location if a share duration is set. |
| 7 | Service message. In one-to-one chats, one without an action (or with action 1) is a deleted message. |
| 9 | Document |
| 13 | GIF |
| 14 | Several contact cards |
| 15 | Deleted message |
| 16 | Live location |
| 20 | Sticker |
| 28 | Video note (round video) |
| 42, 43 | View-once image, view-once video |
| 64 | Message deleted by a group admin |
| 66 | Poll |
| 81, 82 | View-once video note, view-once voice message |

A row in `message_revoked` also marks a deleted message, and a row in `message_call_log` marks a
call. A call without a duration is shown as "Missed …" when incoming and "Unanswered …" when
outgoing.

## Service messages (`message_system.action_type`)

These codes are not officially documented either; their meanings come from the community tools
listed above and from observed databases. Off-Zap renders them as short English sentences.
**Unknown codes are hidden** rather than shown with a possibly wrong meaning. The kept original
database still contains them.

| Code | Event |
|---|---|
| 1 | Group name changed (the new name is in `text_data`, the old one in `message_system_value_change.old_data`) |
| 4, 12 | Participant added, or joined |
| 5, 13 | Participant left |
| 6 | Group icon changed |
| 7 | Group icon deleted |
| 11 | Group created |
| 14 | Participant removed |
| 15 | Participant became an admin |
| 18, 129 | Encryption or security notice |
| 19, 56, 68 | Disappearing messages turned on, off or changed (duration from `message_ephemeral_setting`) |
| 20 | Participant is no longer an admin |
| 27 | Group description changed |
| 28 | Group description deleted |
| 58 | Only admins can send messages: on (`true`) or off (`false`) |
| 61, 69 | Chat with a business account |
| 67 | Initial privacy notice; a disappearing-message timer when its text is a number of seconds |
| 70 | Group call started |
| 79, 123 | Joined using the group's invite link |
| 124, 144 | Joined after admin approval |
| 127 | Group added to a community |
| 136 | Admin approval for new members turned on or off |
| 146 | Default disappearing-message timer |

Some events are recognised by their side table, whatever their action code:

- a phone number change (`message_system_number_change`);
- a security code change (`message_system_device_change`);
- blocking or unblocking a contact (`message_system_block_contact`).

## Media association

WhatsApp records each attachment's path in `message_media.file_path`, for example
`Media/WhatsApp Images/IMG-20240131-WA0001.jpg`. The path is sometimes absolute and sometimes
relative. WhatsApp usually also records `file_size` and `file_hash`, which is the Base64 SHA-256
of the file's content.

The user may select the `WhatsApp` folder, its `Media` subfolder or a copy stored elsewhere.
Off-Zap therefore matches files in these steps:

1. Index every file below the selected folder by name. This uses Storage Access Framework
   queries; the folder is only read.
2. For each attachment, rank the files with the same name: same size first, then the most shared
   trailing folders with the recorded path. The best four are considered.
3. If WhatsApp recorded a hash, the candidates are hashed in that order, and the first whose
   SHA-256 matches is archived. If none matches, files of exactly the recorded size are hashed to
   find a renamed copy. That search is skipped when more than 16 files share the size, to keep
   the import bounded.
4. If WhatsApp recorded no hash, the best candidate is archived, provided its size matches the
   recorded size (when there is one).
5. Each attachment ends in one of four states:

   | State | Meaning |
   |---|---|
   | **Verified** | The content matches WhatsApp's hash. |
   | **Unverified** | WhatsApp recorded no hash; the best match by name and size was archived. |
   | **Mismatched** | A file with the expected name and size exists, but its content differs. It is kept and flagged, so nothing that may belong to the chat is lost. |
   | **Missing** | No file was found. The preview from the database is shown if there is one. |

Archived files are stored once per content, as `media/<xy>/<sha256>.<ext>`, where `<xy>` is the
first two hex digits of the hash. "Check integrity" re-hashes every file and compares it with its
name. Exports give files their original WhatsApp names again.

## Contacts CSV and names

The CSV is decoded as UTF-8 (with or without BOM) or as UTF-16 with a BOM; anything else is read
as Windows-1252. Files are limited to 32 MiB. The delimiter (comma, semicolon or tab) is detected
automatically, and quoted fields follow RFC 4180.

Columns are recognised by their titles:

- Google Contacts: `Name`, `First Name`, `Phone 1 - Value`, … Several numbers in one cell are
  separated by ` ::: `.
- Outlook: `First Name`, `Last Name`, `Mobile Phone`, …
- Simple files: `Name,Phone`, plus several common titles in other languages.
- Files without a header: phone-like fields (at least 6 digits) are numbers, and the first other
  field is the name.

Numbers are normalised with libphonenumber to WhatsApp's form: country code plus national
number, digits only. For numbers without a country code, the region is guessed as the most
common country among the phone numbers in the backup, falling back to the device's region.

Some countries have alternative spellings of mobile numbers, which are also tried:

- Brazil: with or without the extra leading 9;
- Mexico: the mobile "1";
- Argentina: the mobile "9".

If there is no exact match, a unique match on the last 9 digits is used.

The name shown for an address is chosen in this order:

1. the CSV contact name;
2. WhatsApp's display name for a LID contact, shown as `~Name`, like WhatsApp shows people who
   are not in the address book;
3. the formatted phone number.

Group and channel names come from the database.
