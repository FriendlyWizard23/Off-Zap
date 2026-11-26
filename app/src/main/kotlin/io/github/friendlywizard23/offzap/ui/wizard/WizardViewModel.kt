package io.github.friendlywizard23.offzap.ui.wizard

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.friendlywizard23.offzap.AppGraph
import io.github.friendlywizard23.offzap.core.contacts.ContactsCsvImporter
import io.github.friendlywizard23.offzap.core.crypto.Crypt15Exception
import io.github.friendlywizard23.offzap.core.crypto.Crypt15Key
import io.github.friendlywizard23.offzap.importer.ImportErrors
import io.github.friendlywizard23.offzap.importer.ImportRequest
import io.github.friendlywizard23.offzap.importer.ImportState
import io.github.friendlywizard23.offzap.importer.SourceFormat
import io.github.friendlywizard23.offzap.importer.SourceInspection
import io.github.friendlywizard23.offzap.importer.SourceInspector
import io.github.friendlywizard23.offzap.util.Documents
import io.github.friendlywizard23.offzap.util.Format
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The database file selected in the first step. */
sealed interface DatabaseState {
    data object None : DatabaseState
    data object Inspecting : DatabaseState
    class Ready(val uri: Uri, val inspection: SourceInspection) : DatabaseState
    class Invalid(val message: String) : DatabaseState
}

enum class KeyStatus {
    /** The selected database is not encrypted. */
    NOT_NEEDED,
    EMPTY,
    INCOMPLETE,
    INVALID,

    /** A well-formed key that is checked as soon as the backup is selected. */
    UNCHECKED,
    CHECKING,
    MATCHES,
    WRONG,
    FAILED,
}

/** The optional media folder or contacts file, checked after selection. */
sealed interface OptionalInput {
    data object None : OptionalInput
    data object Checking : OptionalInput
    class Ready(val uri: Uri, val label: String, val summary: String, val warning: Boolean) : OptionalInput
    class Invalid(val message: String) : OptionalInput
}

/**
 * State of the import wizard. Keys are kept as [Crypt15Key]s that are wiped as soon as they are
 * no longer needed; the import receives its own copy and wipes it when it ends.
 */
class WizardViewModel(private val graph: AppGraph) : ViewModel() {
    private val resolver = graph.context.contentResolver

    val importState: StateFlow<ImportState> = graph.importer.state

    var database by mutableStateOf<DatabaseState>(DatabaseState.None)
        private set
    var keyText by mutableStateOf("")
        private set
    var keyFileName by mutableStateOf<String?>(null)
        private set
    var keyStatus by mutableStateOf(KeyStatus.EMPTY)
        private set
    var keyMessage by mutableStateOf<String?>(null)
        private set
    var media by mutableStateOf<OptionalInput>(OptionalInput.None)
        private set
    var contacts by mutableStateOf<OptionalInput>(OptionalInput.None)
        private set
    var name by mutableStateOf(DEFAULT_NAME)
        private set
    var keepSource by mutableStateOf(true)
        private set

    /** A problem with the last action, shown once by the screen. */
    var notice by mutableStateOf<String?>(null)
        private set

    private var fileKey: Crypt15Key? = null
    private var verifiedKey: Crypt15Key? = null
    private var databaseJob: Job? = null
    private var keyJob: Job? = null
    private var mediaJob: Job? = null
    private var contactsJob: Job? = null

    val digitCount: Int get() = Crypt15Key.countHexDigits(keyText)

    val canStart: Boolean
        get() {
            val db = database as? DatabaseState.Ready ?: return false
            val keyReady = db.inspection.format == SourceFormat.SQLITE || keyStatus == KeyStatus.MATCHES
            return keyReady && name.isNotBlank() &&
                media !is OptionalInput.Checking && contacts !is OptionalInput.Checking
        }

    fun selectDatabase(uri: Uri) {
        databaseJob?.cancel()
        database = DatabaseState.Inspecting
        evaluateKey()
        databaseJob = viewModelScope.launch {
            database = try {
                DatabaseState.Ready(uri, withContext(Dispatchers.IO) { SourceInspector.inspect(resolver, uri) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DatabaseState.Invalid(ImportErrors.message(e))
            }
            evaluateKey()
        }
    }

    fun updateKeyText(text: String) {
        if (keyFileName != null) return
        // Generous: people paste the key with spaces, dashes or line breaks between the groups.
        keyText = text.take(MAX_KEY_TEXT)
        evaluateKey()
    }

    /** Reads a key file such as WhatsApp's `encrypted_backup.key`. */
    fun selectKeyFile(uri: Uri) {
        keyJob?.cancel()
        viewModelScope.launch {
            try {
                val (fileName, key) = withContext(Dispatchers.IO) {
                    val bytes = Documents.readAll(resolver, uri, MAX_KEY_FILE_BYTES)
                    try {
                        Documents.info(resolver, uri).name to Crypt15Key.fromKeyFile(bytes)
                    } finally {
                        bytes.fill(0)
                    }
                }
                fileKey?.wipe()
                fileKey = key
                keyFileName = fileName ?: "key file"
                keyText = ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = if (e is Crypt15Exception) e.message else "The key file could not be read."
            }
            evaluateKey()
        }
    }

    fun clearKeyFile() {
        fileKey?.wipe()
        fileKey = null
        keyFileName = null
        evaluateKey()
    }

    fun selectMediaFolder(uri: Uri) {
        mediaJob?.cancel()
        media = OptionalInput.Checking
        mediaJob = viewModelScope.launch {
            media = try {
                withContext(Dispatchers.IO) { inspectMediaFolder(uri) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                OptionalInput.Invalid("This folder cannot be read. Please select it again.")
            }
        }
    }

    fun clearMediaFolder() {
        mediaJob?.cancel()
        media = OptionalInput.None
    }

    fun selectContacts(uri: Uri) {
        contactsJob?.cancel()
        contacts = OptionalInput.Checking
        contactsJob = viewModelScope.launch {
            contacts = try {
                withContext(Dispatchers.IO) { inspectContacts(uri) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                OptionalInput.Invalid("This file cannot be read: ${e.message ?: "unknown error"}")
            }
        }
    }

    fun clearContacts() {
        contactsJob?.cancel()
        contacts = OptionalInput.None
    }

    fun updateName(value: String) {
        name = value.take(MAX_NAME)
    }

    fun updateKeepSource(value: Boolean) {
        keepSource = value
    }

    fun noticeShown() {
        notice = null
    }

    fun showNotice(text: String) {
        notice = text
    }

    /** Starts the import; returns false when it could not be started. */
    fun start(): Boolean {
        val db = database as? DatabaseState.Ready ?: return false
        if (!canStart) return false
        val key = if (db.inspection.format == SourceFormat.CRYPT15) {
            verifiedKey?.copy() ?: return false
        } else {
            null
        }
        val request = ImportRequest(
            databaseUri = db.uri,
            databaseName = db.inspection.name,
            format = db.inspection.format,
            key = key,
            mediaTreeUri = (media as? OptionalInput.Ready)?.uri,
            contactsUri = (contacts as? OptionalInput.Ready)?.uri,
            name = name.trim(),
            keepSource = keepSource,
        )
        val started = graph.importer.start(request)
        if (!started) notice = "Another import is still running. Wait until it has finished."
        return started
    }

    fun cancelImport() = graph.importer.cancel()

    /** Leaves the result of a failed or cancelled import and returns to the form, keeping it filled in. */
    fun editAgain() = graph.importer.acknowledge()

    /** Leaves the result of an import; the form starts empty next time. */
    fun finish() {
        graph.importer.acknowledge()
        reset()
    }

    private fun reset() {
        listOf(databaseJob, keyJob, mediaJob, contactsJob).forEach { it?.cancel() }
        wipeKeys()
        database = DatabaseState.None
        keyText = ""
        keyFileName = null
        media = OptionalInput.None
        contacts = OptionalInput.None
        name = DEFAULT_NAME
        keepSource = true
        evaluateKey()
    }

    /** Works out [keyStatus] and checks a complete key against the selected backup. */
    private fun evaluateKey() {
        keyJob?.cancel()
        verifiedKey?.wipe()
        verifiedKey = null
        keyMessage = null
        val db = database
        if (db is DatabaseState.Ready && db.inspection.format == SourceFormat.SQLITE) {
            keyStatus = KeyStatus.NOT_NEEDED
            return
        }
        val key = fileKey?.copy() ?: parseTypedKey() ?: return
        if (db !is DatabaseState.Ready) {
            key.wipe()
            keyStatus = KeyStatus.UNCHECKED
            return
        }
        keyStatus = KeyStatus.CHECKING
        keyJob = viewModelScope.launch {
            // The check gets its own copy; wiping it in finally is safe because a cancelled
            // withContext only resumes once the blocking check has returned.
            val probe = key.copy()
            var keep = false
            try {
                withContext(Dispatchers.IO) { SourceInspector.checkKey(resolver, db.uri, probe) }
                verifiedKey = key
                keep = true
                keyStatus = KeyStatus.MATCHES
            } catch (e: CancellationException) {
                throw e
            } catch (e: Crypt15Exception) {
                if (e.reason == Crypt15Exception.Reason.WRONG_KEY) {
                    keyStatus = KeyStatus.WRONG
                } else {
                    keyStatus = KeyStatus.FAILED
                    keyMessage = ImportErrors.message(e)
                }
            } catch (e: Exception) {
                keyStatus = KeyStatus.FAILED
                keyMessage = ImportErrors.message(e)
            } finally {
                probe.wipe()
                if (!keep) key.wipe()
            }
        }
    }

    private fun parseTypedKey(): Crypt15Key? {
        val text = keyText
        if (text.isBlank()) {
            keyStatus = KeyStatus.EMPTY
            return null
        }
        val normalized = Crypt15Key.normalizeHex(text)
        val digits = Crypt15Key.countHexDigits(text)
        if (digits != normalized.length || normalized.length > Crypt15Key.HEX_DIGITS) {
            keyStatus = KeyStatus.INVALID
            return null
        }
        if (normalized.length < Crypt15Key.HEX_DIGITS) {
            keyStatus = KeyStatus.INCOMPLETE
            return null
        }
        return try {
            Crypt15Key.fromHex(text)
        } catch (e: Crypt15Exception) {
            keyStatus = KeyStatus.INVALID
            null
        }
    }

    private fun inspectMediaFolder(uri: Uri): OptionalInput {
        val documentId = DocumentsContract.getTreeDocumentId(uri)
        val label = documentId.substringAfter(':').ifEmpty { documentId }.ifEmpty { "Selected folder" }
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, documentId)
        val names = ArrayList<String>()
        resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) c.getString(0)?.let { names += it }
        } ?: return OptionalInput.Invalid("This folder cannot be read. Please select it again.")
        val whatsappFolders = names.count { it.startsWith("WhatsApp ", ignoreCase = true) }
        return when {
            whatsappFolders > 0 -> OptionalInput.Ready(
                uri,
                label,
                "Contains ${Format.plural(whatsappFolders, "WhatsApp media folder", "WhatsApp media folders")}",
                warning = false,
            )
            names.any { it.equals("Media", ignoreCase = true) || it.equals("WhatsApp", ignoreCase = true) } ->
                OptionalInput.Ready(uri, label, "WhatsApp's media will be looked for inside this folder", warning = false)
            names.isEmpty() -> OptionalInput.Ready(uri, label, "This folder is empty", warning = true)
            else -> OptionalInput.Ready(
                uri,
                label,
                "This does not look like WhatsApp's Media folder; media files outside it will be missing",
                warning = true,
            )
        }
    }

    private fun inspectContacts(uri: Uri): OptionalInput {
        val info = Documents.info(resolver, uri)
        val bytes = Documents.readAll(resolver, uri, MAX_CSV_BYTES)
        val result = ContactsCsvImporter.parse(ContactsCsvImporter.decode(bytes))
        val label = info.name ?: "Contacts file"
        if (result.contacts.isEmpty()) {
            return OptionalInput.Invalid(
                "No names with phone numbers were found in “$label”. Export your contacts as CSV, for example " +
                    "from Google Contacts.",
            )
        }
        val summary = buildString {
            append(Format.plural(result.contacts.size, "contact", "contacts"))
            append(" with phone numbers")
            if (result.skippedRows > 0) {
                append(" (")
                append(Format.plural(result.skippedRows, "row", "rows"))
                append(" without a name or number skipped)")
            }
        }
        return OptionalInput.Ready(uri, label, summary, warning = false)
    }

    private fun wipeKeys() {
        fileKey?.wipe()
        fileKey = null
        verifiedKey?.wipe()
        verifiedKey = null
    }

    override fun onCleared() {
        wipeKeys()
    }

    companion object {
        const val DEFAULT_NAME = "WhatsApp archive"
        private const val MAX_NAME = 80
        private const val MAX_KEY_TEXT = 200
        private const val MAX_KEY_FILE_BYTES = 4096
        private const val MAX_CSV_BYTES = 32 * 1024 * 1024
    }
}
