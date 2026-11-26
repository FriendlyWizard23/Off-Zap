package io.github.friendlywizard23.offzap.importer

import io.github.friendlywizard23.offzap.core.archive.MediaStorageException
import io.github.friendlywizard23.offzap.core.crypto.Crypt15Exception
import io.github.friendlywizard23.offzap.core.msgstore.UnsupportedDatabaseException
import io.github.friendlywizard23.offzap.data.ArchiveUnavailableException
import io.github.friendlywizard23.offzap.security.KeyVaultException
import java.io.FileNotFoundException

/** Turns import failures into messages for the user. Messages never contain keys or file contents. */
object ImportErrors {
    private const val GENERIC = "The import failed for an unknown reason."

    fun message(e: Throwable): String = when {
        e is OutOfMemoryError ->
            "The device ran out of memory during the import. Close other apps and try again."
        ArchiveImporter.isOutOfSpace(e) || e is MediaStorageException ->
            "There is not enough free storage on the device to finish the import. Free up some space and try again."
        e is ImportException || e is Crypt15Exception || e is UnsupportedDatabaseException ||
            e is KeyVaultException || e is ArchiveUnavailableException -> sentence(e.message) ?: GENERIC
        e is SecurityException ->
            "Off-Zap lost access to a selected file or folder. Please select it again."
        e is FileNotFoundException ->
            "A selected file or folder is no longer available. Please select it again."
        else -> sentence(e.message)?.let { "The import failed: $it" } ?: GENERIC
    }

    private fun sentence(message: String?): String? {
        val text = message?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return if (text.endsWith('.') || text.endsWith('!') || text.endsWith('?')) text else "$text."
    }
}
