package io.github.friendlywizard23.offzap.export

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.annotation.WorkerThread
import io.github.friendlywizard23.offzap.core.archive.ArchiveManifest
import io.github.friendlywizard23.offzap.core.archive.FieldCodec
import io.github.friendlywizard23.offzap.core.archive.MediaState
import io.github.friendlywizard23.offzap.core.archive.StoredNames
import io.github.friendlywizard23.offzap.core.export.TranscriptEntry
import io.github.friendlywizard23.offzap.core.export.TranscriptFormatter
import io.github.friendlywizard23.offzap.core.msgstore.ChatKind
import io.github.friendlywizard23.offzap.core.msgstore.MessageKind
import io.github.friendlywizard23.offzap.core.msgstore.MessagePreview
import io.github.friendlywizard23.offzap.data.ArchiveSessions
import io.github.friendlywizard23.offzap.data.ArchiveStore
import io.github.friendlywizard23.offzap.data.db.ArchiveDao
import io.github.friendlywizard23.offzap.data.db.ChatEntity
import io.github.friendlywizard23.offzap.data.db.MessageEntity
import io.github.friendlywizard23.offzap.data.sql.SqlCipher
import io.github.friendlywizard23.offzap.importer.ArchiveImporter
import io.github.friendlywizard23.offzap.util.Format
import java.io.BufferedWriter
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import java.time.ZoneId
import java.util.Locale

class ExportException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** What an export contains. */
class ExportSummary(
    val chats: Int,
    val messages: Long,
    val mediaFiles: Int,
    /** Archived media files that could not be included because they are gone from the archive. */
    val mediaMissing: Int,
    /** Only for whole-archive exports: why the WhatsApp database is not included, or null if it is. */
    val databaseProblem: String?,
)

/**
 * Exports archives into files chosen by the user (Storage Access Framework). The export is meant
 * for long-term keeping outside the app, so it only uses universal formats: a ZIP file with plain
 * UTF-8 transcripts, the original media files and, when the archive kept it, the WhatsApp
 * database as a plain SQLite file. The result is NOT encrypted; the screens say so before.
 */
class ArchiveExporter(
    private val context: Context,
    private val store: ArchiveStore,
    private val sessions: ArchiveSessions,
) {
    private class Attachment(val name: String, val time: Long)

    private class ChatOutcome(val messages: Long, val mediaFiles: Int, val mediaMissing: Int)

    /** Counts exported messages and media files for the progress bar. */
    private class Counter(private val total: Long, private val report: (Float?, String?) -> Unit) {
        var done = 0L
        var label: String? = null

        fun add(units: Long) {
            done += units
            report(if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null, label)
        }
    }

    /**
     * Writes the whole archive [id] as a ZIP file into [target].
     * [report] receives the fraction done (or null) and a description of the current step.
     */
    @WorkerThread
    fun exportArchive(
        id: String,
        target: Uri,
        report: (Float?, String?) -> Unit,
        cancelled: () -> Boolean,
    ): ExportSummary {
        val entry = store.entry(id) ?: throw ExportException("This archive no longer exists.")
        val manifest = entry.manifest ?: throw ExportException("This archive is damaged and cannot be exported.")
        val files = entry.files
        val dao = sessions.databaseBlocking(id).dao()
        val chats = dao.allChatsBlocking()
        val temp = File(context.cacheDir, TEMP_DIRECTORY)
        temp.deleteRecursively()
        try {
            var source: File? = null
            var databaseProblem: String? = null
            if (manifest.hasSourceCopy && files.sourceDatabase.isFile) {
                report(null, "Preparing the WhatsApp database")
                try {
                    if (!temp.mkdirs()) throw IOException("Cannot create a temporary folder")
                    val plain = File(temp, SOURCE_FILE)
                    sessions.withPassphrase(id) { passphrase ->
                        SqlCipher.exportPlain(context, files.sourceDatabase, passphrase, plain)
                    }
                    source = plain
                } catch (e: Exception) {
                    temp.deleteRecursively()
                    databaseProblem = if (ArchiveImporter.isOutOfSpace(e)) {
                        "there was not enough free storage to prepare it"
                    } else {
                        "it could not be read from the archive"
                    }
                }
            } else {
                databaseProblem = "the archive was created without keeping it"
            }
            if (cancelled()) throw ExportCancelledException()

            val zone = ZoneId.systemDefault()
            val total = chats.sumOf { it.messageCount.toLong() + it.mediaCount }
            val counter = Counter(total, report)
            var messages = 0L
            var mediaFiles = 0
            var mediaMissing = 0
            writeDocument(target) { raw ->
                ZipWriter(raw).use { zip ->
                    val now = System.currentTimeMillis()
                    zip.text(README_FILE, archiveReadme(manifest, chats.size, databaseProblem, zone), now)
                    zip.file(ArchiveManifest.FILE_NAME, files.manifest, compress = true, time = now, cancelled = cancelled)
                    source?.let { plain ->
                        counter.label = "Adding the WhatsApp database"
                        report(null, counter.label)
                        zip.file(SOURCE_FILE, plain, compress = true, time = now, cancelled = cancelled)
                    }
                    for ((index, chat) in chats.withIndex()) {
                        counter.label = "Chat ${index + 1} of ${chats.size}"
                        val folder = "$CHATS_FOLDER/${ExportNames.chatFolder(chat.title, chat.id)}/"
                        val outcome = writeChat(
                            zip, dao, chat, files.mediaDirectory, folder,
                            includeMedia = true, zone = zone, counter = counter, cancelled = cancelled,
                        )
                        messages += outcome.messages
                        mediaFiles += outcome.mediaFiles
                        mediaMissing += outcome.mediaMissing
                    }
                    zip.finish()
                }
            }
            return ExportSummary(chats.size, messages, mediaFiles, mediaMissing, databaseProblem)
        } finally {
            temp.deleteRecursively()
        }
    }

    /**
     * Writes one chat into [target]: a ZIP file with the transcript and the media files when
     * [includeMedia] is set, otherwise the transcript as a plain text file.
     */
    @WorkerThread
    fun exportChat(
        id: String,
        chatId: Long,
        target: Uri,
        includeMedia: Boolean,
        report: (Float?, String?) -> Unit,
        cancelled: () -> Boolean,
    ): ExportSummary {
        val entry = store.entry(id) ?: throw ExportException("This archive no longer exists.")
        val dao = sessions.databaseBlocking(id).dao()
        val chat = dao.chatBlocking(chatId) ?: throw ExportException("This chat no longer exists.")
        val zone = ZoneId.systemDefault()
        val total = chat.messageCount.toLong() + if (includeMedia) chat.mediaCount else 0
        val counter = Counter(total, report)
        counter.label = chat.title
        var outcome: ChatOutcome? = null
        writeDocument(target) { raw ->
            if (includeMedia) {
                ZipWriter(raw).use { zip ->
                    outcome = writeChat(
                        zip, dao, chat, entry.files.mediaDirectory, prefix = "",
                        includeMedia = true, zone = zone, counter = counter, cancelled = cancelled,
                    )
                    zip.finish()
                }
            } else {
                val writer = BufferedWriter(OutputStreamWriter(raw, Charsets.UTF_8), WRITER_BUFFER)
                val result = writeTranscript(writer, dao, chat, zone, counter, cancelled) { null }
                writer.flush()
                ZipWriter.syncQuietly(raw)
                outcome = ChatOutcome(result, 0, 0)
            }
        }
        val done = outcome ?: ChatOutcome(0, 0, 0)
        return ExportSummary(1, done.messages, done.mediaFiles, done.mediaMissing, null)
    }

    /** Opens [target] for writing, and deletes it again if the export fails or is cancelled. */
    private fun writeDocument(target: Uri, block: (OutputStream) -> Unit) {
        val resolver = context.contentResolver
        try {
            val output = resolver.openOutputStream(target, "w")
                ?: throw FileNotFoundException("The selected location cannot be written")
            output.use { block(it) }
        } catch (e: Throwable) {
            try {
                DocumentsContract.deleteDocument(resolver, target)
            } catch (ignored: Exception) {
                // The incomplete file stays; nothing else can be done about it here.
            }
            throw e
        }
    }

    private fun writeChat(
        zip: ZipWriter,
        dao: ArchiveDao,
        chat: ChatEntity,
        mediaDirectory: File,
        prefix: String,
        includeMedia: Boolean,
        zone: ZoneId,
        counter: Counter,
        cancelled: () -> Boolean,
    ): ChatOutcome {
        val attachments = LinkedHashMap<String, Attachment>()
        val taken = HashSet<String>()
        var missing = 0
        val messages = zip.entry(prefix + TRANSCRIPT_FILE, compress = true, time = chat.lastMessageAt ?: 0L) { out ->
            val writer = BufferedWriter(OutputStreamWriter(out, Charsets.UTF_8), WRITER_BUFFER)
            val count = writeTranscript(writer, dao, chat, zone, counter, cancelled) { message ->
                if (!includeMedia) return@writeTranscript null
                val stored = message.mediaFile
                if (stored == null || !MediaState.parse(message.mediaState).isArchived) return@writeTranscript null
                val known = attachments[stored]
                when {
                    known != null -> MEDIA_FOLDER + known.name
                    !File(mediaDirectory, stored).isFile -> {
                        missing++
                        null
                    }
                    else -> {
                        val name = ExportNames.unique(ExportNames.fileName(originalName(message, stored), "file"), taken)
                        attachments[stored] = Attachment(name, message.timestamp)
                        MEDIA_FOLDER + name
                    }
                }
            }
            writer.flush()
            count
        }
        var written = 0
        for ((stored, attachment) in attachments) {
            if (cancelled()) throw ExportCancelledException()
            try {
                zip.file(
                    prefix + MEDIA_FOLDER + attachment.name,
                    File(mediaDirectory, stored),
                    compress = false,
                    time = attachment.time,
                    cancelled = cancelled,
                )
                written++
            } catch (e: FileNotFoundException) {
                missing++
            }
            counter.add(1)
        }
        // Media the transcript counted on but that were not there.
        counter.add((chat.mediaCount - attachments.size).coerceAtLeast(0).toLong())
        return ChatOutcome(messages, written, missing)
    }

    /** Writes the transcript of [chat]; [attachment] returns the exported path of a message's file. */
    private fun writeTranscript(
        writer: Writer,
        dao: ArchiveDao,
        chat: ChatEntity,
        zone: ZoneId,
        counter: Counter,
        cancelled: () -> Boolean,
        attachment: (MessageEntity) -> String?,
    ): Long {
        writer.write(TranscriptFormatter.header(chat.title, zone))
        val individual = StoredNames.chatKind(chat.kind) == ChatKind.INDIVIDUAL
        var afterSortKey = Long.MIN_VALUE
        var afterId = Long.MIN_VALUE
        var count = 0L
        while (true) {
            if (cancelled()) throw ExportCancelledException()
            val batch = dao.exportBatch(chat.id, afterSortKey, afterId, BATCH_SIZE)
            if (batch.isEmpty()) break
            for (message in batch) {
                val entry = transcriptEntry(chat, individual, message, attachment(message))
                writer.write(TranscriptFormatter.format(entry, zone))
                writer.write("\n")
            }
            count += batch.size
            counter.add(batch.size.toLong())
            val last = batch[batch.size - 1]
            afterSortKey = last.sortKey
            afterId = last.id
        }
        return count
    }

    private fun transcriptEntry(
        chat: ChatEntity,
        individual: Boolean,
        message: MessageEntity,
        attachment: String?,
    ): TranscriptEntry {
        val kind = StoredNames.messageKind(message.kind)
        val author = when {
            kind == MessageKind.SYSTEM -> null
            message.fromMe -> "You"
            individual -> chat.title
            else -> message.senderName ?: message.senderJid?.substringBefore('@') ?: "Unknown"
        }
        val text = if (kind == MessageKind.SYSTEM) message.systemText ?: message.text else message.text
        val detail = when (kind) {
            MessageKind.CALL -> MessagePreview.callText(message.callVideo, message.callDuration ?: 0, message.fromMe)
            MessageKind.LOCATION, MessageKind.LIVE_LOCATION -> location(message)
            MessageKind.CONTACT -> FieldCodec.decodeVcards(message.vcards).joinToString("\n").ifBlank { null }
            MessageKind.POLL -> FieldCodec.decodePoll(message.pollOptions)
                .joinToString("\n") { "- ${it.name}: ${Format.plural(it.votes, "vote", "votes")}" }
                .ifEmpty { null }
            else -> null
        }
        return TranscriptEntry(message.timestamp, author, kind, text, attachment, detail)
    }

    private fun location(message: MessageEntity): String? {
        val latitude = message.latitude
        val longitude = message.longitude
        val parts = ArrayList<String>(3)
        if (latitude != null && longitude != null) {
            parts += String.format(Locale.ROOT, "Location: %.6f, %.6f", latitude, longitude)
        }
        message.placeName?.takeIf { it.isNotBlank() }?.let { parts += it }
        message.placeAddress?.takeIf { it.isNotBlank() }?.let { parts += it }
        return parts.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    /** The name WhatsApp gave the file, so that the export looks familiar and can be imported again. */
    private fun originalName(message: MessageEntity, stored: String): String {
        val fromPath = message.mediaOriginalPath
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.takeIf { it.isNotBlank() }
        val documentName = message.mediaName?.takeIf { it.isNotBlank() }
        val storedName = stored.substringAfterLast('/')
        val preferred = if (StoredNames.messageKind(message.kind) == MessageKind.DOCUMENT) {
            documentName ?: fromPath
        } else {
            fromPath ?: documentName
        }
        return preferred ?: storedName
    }

    private fun archiveReadme(manifest: ArchiveManifest, chats: Int, databaseProblem: String?, zone: ZoneId): String {
        val first = manifest.firstMessageAt
        val last = manifest.lastMessageAt
        val period = if (first != null && last != null) "${Format.date(first)} – ${Format.date(last)}" else "unknown"
        val database = if (databaseProblem == null) {
            "- $SOURCE_FILE: the original WhatsApp database, decrypted (SQLite format)\n"
        } else {
            ""
        }
        val reimport = if (databaseProblem == null) {
            """
            |To open this export in Off-Zap again:
            |1. Extract the ZIP file into a folder.
            |2. In Off-Zap, add an archive and select "$SOURCE_FILE" as the database. No key is needed.
            |3. Select the extracted "$CHATS_FOLDER" folder as the media folder.
            |4. Optionally select your contacts CSV file again.
            """.trimMargin()
        } else {
            "The WhatsApp database is not included because $databaseProblem, so this export cannot be\n" +
                "opened in Off-Zap again. The transcripts and media files are complete."
        }
        return """
            |Off-Zap archive export
            |======================
            |
            |Archive:  ${manifest.name}
            |Exported: ${Format.dateTime(System.currentTimeMillis())} (times are in ${zone.id})
            |Chats:    $chats
            |Messages: ${Format.count(manifest.messages)}
            |Period:   $period
            |
            |WARNING: THIS FILE IS NOT ENCRYPTED. Anyone who has it can read your messages and see
            |your media files. Keep it somewhere safe.
            |
            |Contents:
            |- $CHATS_FOLDER/<chat> (<number>)/$TRANSCRIPT_FILE: every message of the chat as text
            |- $CHATS_FOLDER/<chat> (<number>)/$MEDIA_FOLDER: the photos, videos, voice messages and documents of the chat
            |$database- ${ArchiveManifest.FILE_NAME}: details about the archive
            |
            |
            """.trimMargin() + reimport + "\n"
    }

    companion object {
        /** Folder in the app's cache for the decrypted WhatsApp database during an export. */
        const val TEMP_DIRECTORY = "export"

        private const val README_FILE = "README.txt"
        private const val SOURCE_FILE = "msgstore.db"
        private const val CHATS_FOLDER = "chats"
        private const val TRANSCRIPT_FILE = "chat.txt"
        private const val MEDIA_FOLDER = "media/"
        private const val BATCH_SIZE = 500
        private const val WRITER_BUFFER = 64 * 1024
    }
}
