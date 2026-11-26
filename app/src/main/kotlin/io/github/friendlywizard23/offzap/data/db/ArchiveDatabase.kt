package io.github.friendlywizard23.offzap.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File

/**
 * The encrypted database of one archive. Version 1 is the first archive format; increase the
 * version only together with a migration, because archives are meant to be kept for years.
 */
@Database(
    entities = [
        ChatEntity::class,
        MessageEntity::class,
        MessageFtsEntity::class,
        ThumbnailEntity::class,
        AvatarEntity::class,
        ParticipantEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class ArchiveDatabase : RoomDatabase() {
    abstract fun dao(): ArchiveDao

    abstract fun writer(): ArchiveWriterDao

    companion object {
        /**
         * Builds (but does not open) the database at [file]. [passphrase] is the SQLCipher raw key;
         * the factory keeps a reference to it, so it must not be wiped while the database is used.
         */
        fun build(context: Context, file: File, passphrase: ByteArray): ArchiveDatabase =
            Room.databaseBuilder(context.applicationContext, ArchiveDatabase::class.java, file.absolutePath)
                .openHelperFactory(SupportOpenHelperFactory(passphrase))
                // A rollback journal, not WAL: WAL needs -wal/-shm files next to the database at
                // all times, which conflicts with the write-protected database folder.
                .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                .build()
    }
}
