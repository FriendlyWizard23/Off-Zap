package io.github.friendlywizard23.offzap.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Transaction

/** Inserts used only while an archive is being built. */
@Dao
abstract class ArchiveWriterDao {

    /** Message ids are WhatsApp's row ids: a duplicate means a bug, so it aborts the import. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract fun insertMessages(messages: List<MessageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract fun insertThumbnails(thumbnails: List<ThumbnailEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract fun insertAvatars(avatars: List<AvatarEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract fun insertChats(chats: List<ChatEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract fun insertParticipants(participants: List<ParticipantEntity>)

    @Transaction
    open fun insertBatch(messages: List<MessageEntity>, thumbnails: List<ThumbnailEntity>) {
        insertMessages(messages)
        if (thumbnails.isNotEmpty()) insertThumbnails(thumbnails)
    }
}
