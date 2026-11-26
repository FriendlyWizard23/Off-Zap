package io.github.friendlywizard23.offzap.core.archive

import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.util.Properties

/**
 * Plain-text description of an archive, stored next to its database as `manifest.properties`.
 * It can be read without the database key, so the archive list shows names and sizes without
 * opening every archive, and it documents where the archive came from.
 */
class ArchiveManifest(
    val formatVersion: Int = CURRENT_FORMAT,
    val id: String,
    val name: String,
    /** Milliseconds since the epoch. */
    val createdAt: Long,
    val appVersion: String,
    val sourceFileName: String?,
    /** [SOURCE_CRYPT15] or [SOURCE_SQLITE]. */
    val sourceFormat: String,
    val whatsappVersion: String?,
    val deviceModel: String?,
    /** "MODERN" or "LEGACY" (the msgstore schema generation). */
    val schema: String?,
    val chats: Int,
    val messages: Long,
    val people: Int,
    val namedFromContacts: Int,
    val contactsInCsv: Int,
    val mediaExpected: Int,
    val mediaVerified: Int,
    val mediaUnverified: Int,
    val mediaMismatched: Int,
    val mediaMissing: Int,
    val mediaBytes: Long,
    val firstMessageAt: Long?,
    val lastMessageAt: Long?,
    /** True when an encrypted copy of the original msgstore database is kept. */
    val hasSourceCopy: Boolean,
) {
    fun withName(newName: String): ArchiveManifest = ArchiveManifest(
        formatVersion, id, newName, createdAt, appVersion, sourceFileName, sourceFormat, whatsappVersion,
        deviceModel, schema, chats, messages, people, namedFromContacts, contactsInCsv, mediaExpected,
        mediaVerified, mediaUnverified, mediaMismatched, mediaMissing, mediaBytes, firstMessageAt, lastMessageAt, hasSourceCopy,
    )

    fun write(output: OutputStream) {
        val p = Properties()
        fun put(key: String, value: Any?) {
            if (value != null) p.setProperty(key, value.toString())
        }
        put("formatVersion", formatVersion)
        put("id", id)
        put("name", name)
        put("createdAt", createdAt)
        put("appVersion", appVersion)
        put("sourceFileName", sourceFileName)
        put("sourceFormat", sourceFormat)
        put("whatsappVersion", whatsappVersion)
        put("deviceModel", deviceModel)
        put("schema", schema)
        put("chats", chats)
        put("messages", messages)
        put("people", people)
        put("namedFromContacts", namedFromContacts)
        put("contactsInCsv", contactsInCsv)
        put("mediaExpected", mediaExpected)
        put("mediaVerified", mediaVerified)
        put("mediaUnverified", mediaUnverified)
        put("mediaMismatched", mediaMismatched)
        put("mediaMissing", mediaMissing)
        put("mediaBytes", mediaBytes)
        put("firstMessageAt", firstMessageAt)
        put("lastMessageAt", lastMessageAt)
        put("hasSourceCopy", hasSourceCopy)
        val writer = OutputStreamWriter(output, Charsets.UTF_8)
        p.store(writer, "Off-Zap archive manifest")
        writer.flush()
    }

    companion object {
        const val CURRENT_FORMAT = 1
        const val FILE_NAME = "manifest.properties"
        const val SOURCE_CRYPT15 = "crypt15"
        const val SOURCE_SQLITE = "sqlite"

        /** @throws IllegalArgumentException when required entries are missing or invalid. */
        fun read(input: InputStream): ArchiveManifest {
            val p = Properties()
            p.load(InputStreamReader(input, Charsets.UTF_8))
            fun str(key: String): String? = p.getProperty(key)?.takeIf { it.isNotEmpty() }
            fun req(key: String): String = requireNotNull(str(key)) { "Manifest entry $key is missing" }
            fun int(key: String): Int = str(key)?.toIntOrNull() ?: 0
            fun long(key: String): Long = str(key)?.toLongOrNull() ?: 0L
            val format = requireNotNull(req("formatVersion").toIntOrNull()) { "Invalid manifest format" }
            return ArchiveManifest(
                formatVersion = format,
                id = req("id"),
                name = str("name") ?: "WhatsApp archive",
                createdAt = long("createdAt"),
                appVersion = str("appVersion") ?: "",
                sourceFileName = str("sourceFileName"),
                sourceFormat = str("sourceFormat") ?: SOURCE_CRYPT15,
                whatsappVersion = str("whatsappVersion"),
                deviceModel = str("deviceModel"),
                schema = str("schema"),
                chats = int("chats"),
                messages = long("messages"),
                people = int("people"),
                namedFromContacts = int("namedFromContacts"),
                contactsInCsv = int("contactsInCsv"),
                mediaExpected = int("mediaExpected"),
                mediaVerified = int("mediaVerified"),
                mediaUnverified = int("mediaUnverified"),
                mediaMismatched = int("mediaMismatched"),
                mediaMissing = int("mediaMissing"),
                mediaBytes = long("mediaBytes"),
                firstMessageAt = str("firstMessageAt")?.toLongOrNull(),
                lastMessageAt = str("lastMessageAt")?.toLongOrNull(),
                hasSourceCopy = str("hasSourceCopy") == "true",
            )
        }
    }
}
