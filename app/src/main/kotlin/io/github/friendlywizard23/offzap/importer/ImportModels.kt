package io.github.friendlywizard23.offzap.importer

import android.net.Uri
import io.github.friendlywizard23.offzap.core.archive.ArchiveManifest
import io.github.friendlywizard23.offzap.core.archive.ImportReport
import io.github.friendlywizard23.offzap.core.crypto.Crypt15Key

/** The kind of database file the user selected. */
enum class SourceFormat {
    /** An end-to-end encrypted WhatsApp backup, `msgstore.db.crypt15`. */
    CRYPT15,

    /** An already decrypted `msgstore.db` (for example from an earlier Off-Zap export). */
    SQLITE,
}

/** Everything the import wizard collected. */
class ImportRequest(
    val databaseUri: Uri,
    val databaseName: String?,
    val format: SourceFormat,
    /** The backup key for [SourceFormat.CRYPT15]. The import wipes it when it ends. */
    val key: Crypt15Key?,
    /** The WhatsApp media folder, chosen with ACTION_OPEN_DOCUMENT_TREE; optional. */
    val mediaTreeUri: Uri?,
    /** The contacts CSV file; optional. */
    val contactsUri: Uri?,
    /** Name of the new archive. */
    val name: String,
    /** Keep an encrypted copy of the original WhatsApp database inside the archive. */
    val keepSource: Boolean = true,
)

enum class ImportStage(val label: String) {
    PREPARING("Preparing"),
    DECRYPTING("Decrypting the backup"),
    COPYING("Copying the database"),
    CHECKING("Checking the database"),
    SAVING_SOURCE("Keeping a copy of the original database"),
    READING_CONTACTS("Reading contacts"),
    SCANNING_MEDIA("Looking for media files"),
    BUILDING("Building the archive"),
    FINISHING("Finishing"),
}

/** [fraction] is between 0 and 1, or null when the duration of the stage is unknown. */
class ImportProgress(val stage: ImportStage, val fraction: Float?, val detail: String?)

class ImportResult(
    val archiveId: String,
    val manifest: ArchiveManifest,
    val report: ImportReport,
    /** Things the user should know about, such as missing media files. */
    val warnings: List<String>,
)

/** The import failed; the message is meant for the user. */
class ImportException(message: String, cause: Throwable? = null) : Exception(message, cause)
