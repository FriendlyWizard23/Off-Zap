package io.github.friendlywizard23.offzap.importer

import android.content.ContentResolver
import android.net.Uri
import androidx.annotation.WorkerThread
import io.github.friendlywizard23.offzap.core.crypto.Crypt15Decryptor
import io.github.friendlywizard23.offzap.core.crypto.Crypt15Exception
import io.github.friendlywizard23.offzap.core.crypto.Crypt15Header
import io.github.friendlywizard23.offzap.core.crypto.Crypt15Key
import io.github.friendlywizard23.offzap.core.crypto.FileSignatures
import io.github.friendlywizard23.offzap.util.Documents
import java.io.ByteArrayInputStream

/** What the selected database file is, determined from its first bytes. */
class SourceInspection(
    val format: SourceFormat,
    /** The unencrypted header of a `.crypt15` backup; null for a plain database. */
    val header: Crypt15Header?,
    val name: String?,
    val size: Long?,
) {
    /**
     * True when WhatsApp protected the backup with a password or a passkey. The key of such a
     * backup is kept in WhatsApp's server-side key vault, so the password alone cannot decrypt it.
     */
    val protectedByAccountSecret: Boolean
        get() = header?.keyType == Crypt15Header.KEY_TYPE_E2EE_PASSWORD ||
            header?.keyType == Crypt15Header.KEY_TYPE_E2EE_PASSKEY
}

/** Recognizes the database file selected in the wizard and checks keys against it. */
object SourceInspector {
    /** Enough for the largest header [Crypt15Header] accepts. */
    private const val HEAD_BYTES = 72 * 1024

    /**
     * Reads the beginning of [uri].
     * @throws Crypt15Exception when the file is neither a crypt15 backup nor a SQLite database
     */
    @WorkerThread
    fun inspect(resolver: ContentResolver, uri: Uri): SourceInspection {
        val info = Documents.info(resolver, uri)
        val head = Documents.readHead(resolver, uri, HEAD_BYTES)
        if (head.isEmpty()) throw Crypt15Exception(Crypt15Exception.Reason.NOT_A_BACKUP, "The selected file is empty")
        if (FileSignatures.isSqlite(head)) return SourceInspection(SourceFormat.SQLITE, null, info.name, info.size)
        if (FileSignatures.isZip(head)) {
            throw Crypt15Exception(
                Crypt15Exception.Reason.UNSUPPORTED_MULTI_FILE,
                "This is a ZIP file, not a database. Select msgstore.db.crypt15 instead",
            )
        }
        val header = Crypt15Header.read(ByteArrayInputStream(head))
        return SourceInspection(SourceFormat.CRYPT15, header, info.name, info.size)
    }

    /**
     * Decrypts the beginning of the backup with [key] to find out quickly whether it is the right
     * key. The whole file is authenticated later, during the import.
     * @throws Crypt15Exception with reason WRONG_KEY when it is not
     */
    @WorkerThread
    fun checkKey(resolver: ContentResolver, uri: Uri, key: Crypt15Key): Crypt15Header =
        Documents.open(resolver, uri).use { input -> Crypt15Decryptor(key).checkKey(input.buffered()) }
}
