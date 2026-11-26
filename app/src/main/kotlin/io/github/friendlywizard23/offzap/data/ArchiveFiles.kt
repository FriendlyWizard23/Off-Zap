package io.github.friendlywizard23.offzap.data

import io.github.friendlywizard23.offzap.core.archive.ArchiveManifest
import java.io.File

/**
 * Layout of one archive folder (`files/archives/<id>/`):
 *
 * ```
 * manifest.properties   description of the archive (ArchiveManifest)
 * key.bin               the database key, wrapped by Android Keystore (KeyVault)
 * archive.db            symbolic link to db/archive.db (see DatabaseGuard)
 * db/archive.db         the archive database (SQLCipher, Room)
 * db/source.db          optional encrypted copy of the original WhatsApp database
 * media/                media files, named by content hash
 * ```
 *
 * New archives are built in `.incoming-<id>/` and renamed when complete; archives being deleted
 * are first renamed to `.deleting-<id>/`. Both kinds of leftovers are removed at startup.
 */
class ArchiveFiles(val id: String, val directory: File) {
    val manifest: File get() = File(directory, ArchiveManifest.FILE_NAME)
    val keyFile: File get() = File(directory, KEY_FILE)
    val databaseDirectory: File get() = File(directory, DATABASE_DIRECTORY)
    val database: File get() = File(databaseDirectory, DATABASE_FILE)
    val sourceDatabase: File get() = File(databaseDirectory, SOURCE_FILE)
    val databaseLink: File get() = File(directory, DATABASE_FILE)
    val mediaDirectory: File get() = File(directory, MEDIA_DIRECTORY)

    /** Scratch space of an import (the decrypted WhatsApp database); never part of an archive. */
    val workDirectory: File get() = File(directory, WORK_DIRECTORY)

    companion object {
        const val KEY_FILE = "key.bin"
        const val DATABASE_DIRECTORY = "db"
        const val DATABASE_FILE = "archive.db"
        const val SOURCE_FILE = "source.db"
        const val MEDIA_DIRECTORY = "media"
        const val WORK_DIRECTORY = "work"
    }
}
