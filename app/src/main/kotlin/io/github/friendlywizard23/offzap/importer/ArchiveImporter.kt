package io.github.friendlywizard23.offzap.importer

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.WorkerThread
import io.github.friendlywizard23.offzap.BuildConfig
import io.github.friendlywizard23.offzap.core.archive.ArchiveBuilder
import io.github.friendlywizard23.offzap.core.archive.ArchiveManifest
import io.github.friendlywizard23.offzap.core.archive.ImportCancelledException
import io.github.friendlywizard23.offzap.core.archive.ImportReport
import io.github.friendlywizard23.offzap.core.archive.MediaArchiver
import io.github.friendlywizard23.offzap.core.contacts.ContactBook
import io.github.friendlywizard23.offzap.core.contacts.ContactsCsvImporter
import io.github.friendlywizard23.offzap.core.contacts.ContactsCsvResult
import io.github.friendlywizard23.offzap.core.contacts.NameResolver
import io.github.friendlywizard23.offzap.core.contacts.PhoneMatcher
import io.github.friendlywizard23.offzap.core.crypto.Crypt15Decryptor
import io.github.friendlywizard23.offzap.core.crypto.Crypt15Exception
import io.github.friendlywizard23.offzap.core.crypto.Crypt15Header
import io.github.friendlywizard23.offzap.core.crypto.FileSignatures
import io.github.friendlywizard23.offzap.core.media.MediaIndex
import io.github.friendlywizard23.offzap.core.msgstore.MsgstoreReader
import io.github.friendlywizard23.offzap.core.msgstore.UnsupportedDatabaseException
import io.github.friendlywizard23.offzap.data.ArchiveFiles
import io.github.friendlywizard23.offzap.data.ArchiveStore
import io.github.friendlywizard23.offzap.data.DatabaseGuard
import io.github.friendlywizard23.offzap.data.db.ArchiveDatabase
import io.github.friendlywizard23.offzap.data.db.RoomArchiveSink
import io.github.friendlywizard23.offzap.data.sql.PlainDatabase
import io.github.friendlywizard23.offzap.data.sql.SqlCipher
import io.github.friendlywizard23.offzap.data.sql.SupportSqlSource
import io.github.friendlywizard23.offzap.data.sql.quickCheck
import io.github.friendlywizard23.offzap.security.KeyVault
import io.github.friendlywizard23.offzap.security.KeyVaultException
import io.github.friendlywizard23.offzap.util.Documents
import io.github.friendlywizard23.offzap.util.Format
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID

/**
 * Builds a new archive from the files chosen in the import wizard.
 *
 * The steps, all on the device:
 * 1. a random 256-bit key is created for the archive database and stored wrapped by Android
 *    Keystore (key.bin); it is read back once to prove it can be unwrapped;
 * 2. the backup is decrypted (or the plain database copied) into a private working folder;
 * 3. the database is checked with SQLite's `quick_check` and recognized as a WhatsApp database;
 * 4. optionally, an encrypted copy of it is kept in the archive (db/source.db);
 * 5. names are resolved with the contacts CSV, media files are found in the media folder and
 *    copied, and every message is written into the encrypted archive database;
 * 6. the new database is checked, the working folder is deleted, and the archive is moved into
 *    place in one rename. Until then nothing is visible, and any failure removes everything.
 *
 * The user's files are only ever read.
 */
class ArchiveImporter(
    private val context: Context,
    private val store: ArchiveStore,
    private val keyVault: KeyVault,
) {
    private val resolver: ContentResolver = context.contentResolver

    /**
     * Runs the import. Blocking; call on a background thread.
     * @throws ImportCancelledException when [cancelled] returned true
     * @throws ImportException and others on failure; [ImportErrors.message] turns them into user messages
     */
    @WorkerThread
    fun importArchive(
        request: ImportRequest,
        onProgress: (ImportProgress) -> Unit,
        cancelled: () -> Boolean,
    ): ImportResult {
        val progress = ProgressReporter(onProgress)
        progress.stage(ImportStage.PREPARING)
        val id = UUID.randomUUID().toString()
        val files = store.createIncoming(id)
        val warnings = ArrayList<String>()
        val permissions = UriPermissions(resolver)
        var passphrase: ByteArray? = null
        var plain: PlainDatabase? = null
        var archive: ArchiveDatabase? = null
        try {
            permissions.hold(request.databaseUri)
            permissions.hold(request.mediaTreeUri)
            permissions.hold(request.contactsUri)
            val sourceSize = Documents.info(resolver, request.databaseUri).size
            checkFreeSpace(sourceSize)
            val csv = request.contactsUri?.let { readContacts(it) }
            val key = createKey(files)
            passphrase = key
            checkCancelled(cancelled)

            val workDirectory = files.workDirectory
            if (!workDirectory.mkdirs()) throw IOException("Cannot create a working folder")
            val workingCopy = File(workDirectory, WORKING_COPY)
            val header = when (request.format) {
                SourceFormat.CRYPT15 -> decrypt(request, sourceSize, workingCopy, progress, cancelled)
                SourceFormat.SQLITE -> {
                    copy(request, sourceSize, workingCopy, progress, cancelled)
                    null
                }
            }
            checkCancelled(cancelled)

            progress.stage(ImportStage.CHECKING)
            val source = openWorkingCopy(workingCopy)
            plain = source
            checkWorkingCopy(source, warnings)
            checkCancelled(cancelled)

            var sourceKept = false
            if (request.keepSource) {
                progress.stage(ImportStage.SAVING_SOURCE)
                sourceKept = keepSource(source, files, key, warnings)
                checkCancelled(cancelled)
            }

            val reader = GuardedReader(
                MsgstoreReader.open(SupportSqlSource(source.db), MsgstoreReader.Options(prepareWorkingCopy = true)),
            )

            progress.stage(ImportStage.READING_CONTACTS)
            val phoneDigits = reader.phoneJids().mapNotNull { it.phoneDigits }
            val region = PhoneMatcher.inferRegion(phoneDigits, Locale.getDefault().country.takeIf { it.isNotEmpty() })
            val matcher = PhoneMatcher(region)
            val book = if (csv == null) ContactBook.EMPTY else ContactBook.build(csv.contacts, matcher)
            if (csv != null) {
                if (csv.contacts.isEmpty()) {
                    warnings += "No contacts were found in the contacts file, so names are shown as phone numbers."
                } else if (csv.skippedRows > 0) {
                    warnings += "${Format.plural(csv.skippedRows, "row", "rows")} of the contacts file had no " +
                        "usable name or phone number and were skipped."
                }
            }
            checkCancelled(cancelled)

            val mediaTree = request.mediaTreeUri
            var mediaSource: SafMediaSource? = null
            var mediaIndex: MediaIndex? = null
            if (mediaTree != null) {
                progress.stage(ImportStage.SCANNING_MEDIA)
                val scanner = SafMediaSource(resolver, mediaTree)
                val scan = scanner.scan(
                    onProgress = { count -> progress.update(ImportStage.SCANNING_MEDIA, null, "${Format.count(count)} files") },
                    cancelled = cancelled,
                )
                if (scan.files.isEmpty()) warnings += "No files were found in the selected media folder."
                if (scan.unreadableFolders > 0) {
                    warnings += "${Format.plural(scan.unreadableFolders, "folder", "folders")} of the media folder " +
                        "could not be read."
                }
                mediaSource = scanner
                mediaIndex = MediaIndex(scan.files)
            }
            checkCancelled(cancelled)

            progress.stage(ImportStage.BUILDING, 0f)
            val databaseDirectory = files.databaseDirectory
            if (!databaseDirectory.isDirectory && !databaseDirectory.mkdirs()) {
                throw IOException("Cannot create the archive folder")
            }
            val database = ArchiveDatabase.build(context, files.database, key)
            archive = database
            database.openHelper.writableDatabase
            val archiver = if (mediaIndex != null && mediaSource != null) {
                MediaArchiver(mediaIndex, mediaSource.opener(), files.mediaDirectory, cancelled)
            } else {
                null
            }
            val names = NameResolver(book, matcher)
            val report = ArchiveBuilder(reader, names, archiver, RoomArchiveSink(database), BATCH_SIZE).build(
                progress = { p ->
                    val fraction = if (p.totalRows > 0) (p.rows.toFloat() / p.totalRows).coerceIn(0f, 1f) else null
                    val detail = buildString {
                        append(Format.count(minOf(p.rows, p.totalRows))).append(" of ")
                        append(Format.plural(p.totalRows, "message", "messages"))
                        if (archiver != null) {
                            append(" · ").append(Format.plural(p.mediaFiles, "media file", "media files"))
                            append(" (").append(Format.bytes(p.mediaBytes)).append(')')
                        }
                    }
                    progress.update(ImportStage.BUILDING, fraction, detail)
                },
                cancelled = cancelled,
            )
            checkCancelled(cancelled)

            progress.stage(ImportStage.FINISHING)
            val written = database.openHelper.writableDatabase
            written.execSQL("INSERT INTO messages_fts(messages_fts) VALUES('optimize')")
            val problems = written.quickCheck()
            if (problems.isNotEmpty()) {
                throw ImportException("The new archive failed its integrity check, so it was not saved (${problems.first()}).")
            }
            archive = null
            database.close()
            plain = null
            source.close()
            DatabaseGuard.deleteTree(workDirectory)

            DatabaseGuard.createLink(files)
            val manifest = ArchiveManifest(
                id = id,
                name = request.name.trim().ifEmpty { DEFAULT_NAME },
                createdAt = System.currentTimeMillis(),
                appVersion = BuildConfig.VERSION_NAME,
                sourceFileName = request.databaseName,
                sourceFormat = if (request.format == SourceFormat.CRYPT15) {
                    ArchiveManifest.SOURCE_CRYPT15
                } else {
                    ArchiveManifest.SOURCE_SQLITE
                },
                whatsappVersion = header?.appVersion,
                deviceModel = header?.deviceModel,
                schema = reader.info.schema.name,
                chats = report.chats,
                messages = report.messages,
                people = report.people,
                namedFromContacts = report.namedFromContacts,
                contactsInCsv = csv?.contacts?.size ?: 0,
                mediaExpected = report.media.expected,
                mediaVerified = report.media.verified,
                mediaUnverified = report.media.unverified,
                mediaMismatched = report.media.mismatched,
                mediaMissing = report.media.missing,
                mediaBytes = report.media.bytes,
                firstMessageAt = report.firstMessageAt,
                lastMessageAt = report.lastMessageAt,
                hasSourceCopy = sourceKept,
            )
            store.writeManifest(files, manifest)
            DatabaseGuard.lock(databaseDirectory)
            store.commit(files)
            addReportWarnings(report, reader, mediaTree != null, warnings)
            return ImportResult(id, manifest, report, warnings)
        } catch (e: Throwable) {
            closeQuietly(archive)
            closeQuietly(plain)
            store.discard(files)
            throw e
        } finally {
            permissions.close()
            passphrase?.fill(0)
        }
    }

    private fun checkCancelled(cancelled: () -> Boolean) {
        if (cancelled()) throw ImportCancelledException()
    }

    /** Fails early when there is clearly not enough space: the decrypted database alone is larger than the backup. */
    private fun checkFreeSpace(sourceSize: Long?) {
        if (sourceSize == null) return
        val available = context.filesDir.usableSpace
        val needed = sourceSize + MIN_FREE_BYTES
        if (available < needed) {
            throw ImportException(
                "There is not enough free storage. The import needs well over ${Format.bytes(needed)}; " +
                    "${Format.bytes(available)} are free.",
            )
        }
    }

    private fun readContacts(uri: Uri): ContactsCsvResult {
        val bytes = try {
            Documents.readAll(resolver, uri, MAX_CSV_BYTES)
        } catch (e: IOException) {
            throw ImportException("The contacts file could not be read: ${e.message}", e)
        }
        return ContactsCsvImporter.parse(ContactsCsvImporter.decode(bytes))
    }

    /** Creates the archive key, stores it wrapped by Keystore and returns the SQLCipher passphrase. */
    private fun createKey(files: ArchiveFiles): ByteArray {
        val key = ByteArray(SqlCipher.KEY_BYTES)
        try {
            SecureRandom().nextBytes(key)
            val wrapped = keyVault.wrap(key)
            writeDurably(files.keyFile, wrapped)
            val check = keyVault.unwrap(files.keyFile.readBytes())
            try {
                if (!MessageDigest.isEqual(check, key)) {
                    throw ImportException("Android Keystore did not return the archive key correctly.")
                }
            } finally {
                check.fill(0)
            }
            return SqlCipher.rawKeyPassphrase(key)
        } catch (e: KeyVaultException) {
            throw ImportException(e.message ?: "Android Keystore could not protect the archive key.", e)
        } finally {
            key.fill(0)
        }
    }

    private fun decrypt(
        request: ImportRequest,
        sourceSize: Long?,
        target: File,
        progress: ProgressReporter,
        cancelled: () -> Boolean,
    ): Crypt15Header {
        val key = request.key ?: throw ImportException("The backup key is missing.")
        progress.stage(ImportStage.DECRYPTING, if (sourceSize != null) 0f else null)
        val result = try {
            Documents.open(resolver, request.databaseUri).use { raw ->
                FileOutputStream(target).use { file ->
                    val output = BufferedOutputStream(file, BUFFER_BYTES)
                    val result = Crypt15Decryptor(key).decrypt(BufferedInputStream(raw, BUFFER_BYTES), output) { read ->
                        if (cancelled()) throw ImportCancelledException()
                        progress.update(ImportStage.DECRYPTING, fraction(read, sourceSize), Format.bytes(read))
                    }
                    output.flush()
                    file.fd.sync()
                    result
                }
            }
        } catch (e: Crypt15Exception) {
            throw ImportException(e.message ?: "The backup could not be decrypted.", e)
        }
        return result.header
    }

    private fun copy(
        request: ImportRequest,
        sourceSize: Long?,
        target: File,
        progress: ProgressReporter,
        cancelled: () -> Boolean,
    ) {
        progress.stage(ImportStage.COPYING, if (sourceSize != null) 0f else null)
        Documents.open(resolver, request.databaseUri).use { input ->
            FileOutputStream(target).use { file ->
                val buffer = ByteArray(BUFFER_BYTES)
                var copied = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    file.write(buffer, 0, n)
                    copied += n
                    if (cancelled()) throw ImportCancelledException()
                    progress.update(ImportStage.COPYING, fraction(copied, sourceSize), Format.bytes(copied))
                }
                file.flush()
                file.fd.sync()
            }
        }
        val head = ByteArray(SQLITE_HEADER_BYTES)
        val complete = RandomAccessFile(target, "r").use { file ->
            file.length() >= head.size && file.read(head) == head.size
        }
        if (!complete || !FileSignatures.isSqlite(head)) throw ImportException("The selected file is not a SQLite database.")
    }

    private fun openWorkingCopy(file: File): PlainDatabase = try {
        SqlCipher.openPlain(context, file)
    } catch (e: RuntimeException) {
        throw ImportException("The WhatsApp database could not be opened. It is damaged or not a database.", e)
    }

    private fun checkWorkingCopy(source: PlainDatabase, warnings: MutableList<String>) {
        val problems = try {
            source.db.quickCheck()
        } catch (e: RuntimeException) {
            throw ImportException("The WhatsApp database is damaged and cannot be read.", e)
        }
        if (problems.isNotEmpty()) {
            warnings += "SQLite found damage in the WhatsApp database. Off-Zap imported what it could read; " +
                "some messages may be missing."
        }
        try {
            MsgstoreReader.open(SupportSqlSource(source.db))
        } catch (e: UnsupportedDatabaseException) {
            throw ImportException(
                "${e.message}. Select msgstore.db.crypt15 from WhatsApp's \"Databases\" or \"Backups\" folder.",
                e,
            )
        }
    }

    /** Keeps an encrypted copy of the original database; a failure only costs the copy. */
    private fun keepSource(
        source: PlainDatabase,
        files: ArchiveFiles,
        passphrase: ByteArray,
        warnings: MutableList<String>,
    ): Boolean {
        val target = files.sourceDatabase
        val folder = files.databaseDirectory
        try {
            if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Cannot create the archive folder")
            SqlCipher.exportEncrypted(source.db, target, passphrase)
            return true
        } catch (e: Exception) {
            target.delete()
            File(target.path + "-journal").delete()
            if (isOutOfSpace(e)) throw e
            warnings += "Off-Zap could not keep a copy of the original WhatsApp database. The archive itself is complete."
            return false
        }
    }

    private fun addReportWarnings(
        report: ImportReport,
        reader: GuardedReader,
        hadMediaFolder: Boolean,
        warnings: MutableList<String>,
    ) {
        val media = report.media
        if (!hadMediaFolder && media.expected > 0) {
            warnings += "No media folder was selected: ${Format.plural(media.expected, "photo, video or other file is",
                "photos, videos and other files are")} not part of the archive."
        } else if (media.missing > 0) {
            warnings += "${Format.plural(media.missing, "media file was", "media files were")} not found in the media " +
                "folder. These messages show a placeholder."
        }
        if (media.mismatched > 0) {
            warnings += "${Format.plural(media.mismatched, "media file differs", "media files differ")} from what " +
                "WhatsApp recorded. They were kept and are marked in the chat."
        }
        if (media.unreadable > 0) {
            warnings += "${Format.plural(media.unreadable, "file", "files")} of the media folder could not be read."
        }
        if (report.skippedMessages > 0) {
            warnings += "${Format.plural(report.skippedMessages, "message row", "message rows")} could not be " +
                "attributed to a chat and were left out."
        }
        if (reader.failedThumbnails > 0) {
            warnings += "${Format.plural(reader.failedThumbnails, "preview image", "preview images")} could not be read."
        }
        if (reader.groupPhotosFailed) warnings += "Group pictures could not be read."
    }

    private fun writeDurably(file: File, data: ByteArray) {
        FileOutputStream(file).use { output ->
            output.write(data)
            output.flush()
            output.fd.sync()
        }
    }

    private fun closeQuietly(database: ArchiveDatabase?) {
        try {
            database?.close()
        } catch (ignored: RuntimeException) {
        }
    }

    private fun closeQuietly(database: PlainDatabase?) {
        try {
            database?.close()
        } catch (ignored: RuntimeException) {
        }
    }

    private fun fraction(done: Long, total: Long?): Float? =
        if (total == null || total <= 0L) null else (done.toFloat() / total).coerceIn(0f, 1f)

    /** Holds read access to the chosen files for the whole import, even if the screen is closed. */
    private class UriPermissions(private val resolver: ContentResolver) {
        private val held = ArrayList<Uri>()

        fun hold(uri: Uri?) {
            if (uri == null) return
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                held += uri
            } catch (e: SecurityException) {
                // Not persistable; the grant from the file picker has to do.
            }
        }

        fun close() {
            for (uri in held) {
                try {
                    resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (ignored: SecurityException) {
                }
            }
            held.clear()
        }
    }

    /** Passes progress on at most every [INTERVAL_MS], and immediately when the stage changes. */
    private class ProgressReporter(private val sink: (ImportProgress) -> Unit) {
        private var stage: ImportStage? = null
        private var lastAt = 0L

        fun stage(stage: ImportStage, fraction: Float? = null, detail: String? = null) {
            this.stage = stage
            lastAt = SystemClock.elapsedRealtime()
            sink(ImportProgress(stage, fraction, detail))
        }

        fun update(stage: ImportStage, fraction: Float?, detail: String?) {
            val now = SystemClock.elapsedRealtime()
            if (stage == this.stage && now - lastAt < INTERVAL_MS) return
            this.stage = stage
            lastAt = now
            sink(ImportProgress(stage, fraction, detail))
        }

        companion object {
            const val INTERVAL_MS = 200L
        }
    }

    companion object {
        const val DEFAULT_NAME = "WhatsApp archive"
        private const val WORKING_COPY = "msgstore.db"
        private const val BUFFER_BYTES = 256 * 1024
        private const val BATCH_SIZE = 500
        private const val SQLITE_HEADER_BYTES = 16
        private const val MAX_CSV_BYTES = 32 * 1024 * 1024
        private const val MIN_FREE_BYTES = 64L * 1024 * 1024

        /** True when [e] (or a cause) reports a full disk. */
        fun isOutOfSpace(e: Throwable): Boolean {
            var current: Throwable? = e
            var depth = 0
            while (current != null && depth++ < 10) {
                if (current is android.database.sqlite.SQLiteFullException) return true
                val message = current.message.orEmpty()
                if ("ENOSPC" in message || "No space left" in message || "disk is full" in message) return true
                current = current.cause
            }
            return false
        }
    }
}
