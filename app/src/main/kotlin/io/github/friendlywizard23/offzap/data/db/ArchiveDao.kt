package io.github.friendlywizard23.offzap.data.db

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Query

/** Read-only queries of the viewer. Archives are never modified after the import. */
@Dao
interface ArchiveDao {

    @Query("SELECT * FROM chats WHERE listed = 1 ORDER BY lastMessageAt IS NULL, lastMessageAt DESC, id DESC")
    suspend fun chats(): List<ChatEntity>

    /** Every chat, including the ones WhatsApp hid, for exports. */
    @Query("SELECT * FROM chats ORDER BY lastMessageAt IS NULL, lastMessageAt DESC, id DESC")
    fun allChatsBlocking(): List<ChatEntity>

    @Query("SELECT * FROM chats WHERE id = :id")
    suspend fun chat(id: Long): ChatEntity?

    @Query("SELECT * FROM chats WHERE id = :id")
    fun chatBlocking(id: Long): ChatEntity?

    /** Messages of a chat, newest first (the chat screen uses a reversed list). */
    @Query("SELECT * FROM messages WHERE chatId = :chatId AND visible = 1 ORDER BY sortKey DESC, id DESC")
    fun messages(chatId: Long): PagingSource<Int, MessageEntity>

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun message(id: Long): MessageEntity?

    /** Index of a message in [messages]: the number of visible messages after it. */
    @Query(
        "SELECT COUNT(*) FROM messages WHERE chatId = :chatId AND visible = 1 " +
            "AND (sortKey > :sortKey OR (sortKey = :sortKey AND id > :id))",
    )
    suspend fun positionOf(chatId: Long, sortKey: Long, id: Long): Int

    @Query("SELECT id FROM messages WHERE chatId = :chatId AND keyId = :keyId AND visible = 1 LIMIT 1")
    suspend fun idForKey(chatId: Long, keyId: String): Long?

    @Query("SELECT * FROM participants WHERE chatId = :chatId ORDER BY name COLLATE NOCASE")
    suspend fun participants(chatId: Long): List<ParticipantEntity>

    @Query("SELECT data FROM thumbnails WHERE messageId = :messageId")
    fun thumbnail(messageId: Long): ByteArray?

    @Query("SELECT data FROM avatars WHERE chatId = :chatId")
    fun avatar(chatId: Long): ByteArray?

    /** Images and videos of a chat, oldest first, for the media viewer. */
    @Query(
        "SELECT * FROM messages WHERE chatId = :chatId AND visible = 1 AND mediaFile IS NOT NULL " +
            "AND kind IN ('IMAGE', 'VIDEO', 'VIDEO_NOTE', 'GIF') ORDER BY sortKey, id",
    )
    fun media(chatId: Long): PagingSource<Int, MessageEntity>

    /** Index of a message in [media]. */
    @Query(
        "SELECT COUNT(*) FROM messages WHERE chatId = :chatId AND visible = 1 AND mediaFile IS NOT NULL " +
            "AND kind IN ('IMAGE', 'VIDEO', 'VIDEO_NOTE', 'GIF') " +
            "AND (sortKey < :sortKey OR (sortKey = :sortKey AND id < :id))",
    )
    suspend fun mediaPosition(chatId: Long, sortKey: Long, id: Long): Int

    /** The newest rows of [media], for a chat's info page. */
    @Query(
        "SELECT * FROM messages WHERE chatId = :chatId AND visible = 1 AND mediaFile IS NOT NULL " +
            "AND kind IN ('IMAGE', 'VIDEO', 'VIDEO_NOTE', 'GIF') ORDER BY sortKey DESC, id DESC LIMIT :limit",
    )
    suspend fun recentMedia(chatId: Long, limit: Int): List<MessageEntity>

    /** Number of rows of [media]. */
    @Query(
        "SELECT COUNT(*) FROM messages WHERE chatId = :chatId AND visible = 1 AND mediaFile IS NOT NULL " +
            "AND kind IN ('IMAGE', 'VIDEO', 'VIDEO_NOTE', 'GIF')",
    )
    suspend fun mediaCount(chatId: Long): Int

    /** Time of the first message of a chat. */
    @Query("SELECT timestamp FROM messages WHERE chatId = :chatId AND visible = 1 ORDER BY sortKey, id LIMIT 1")
    suspend fun firstMessageAt(chatId: Long): Long?

    /**
     * Full-text search. [match] is an FTS4 MATCH expression built by FtsQuery; [chatId] limits
     * the search to one chat when not null.
     */
    @Query(
        "SELECT m.id AS id, m.chatId AS chatId, m.sortKey AS sortKey, m.timestamp AS timestamp, " +
            "m.fromMe AS fromMe, m.senderName AS senderName, m.kind AS kind, m.preview AS preview " +
            "FROM messages m WHERE m.id IN (SELECT docid FROM messages_fts WHERE messages_fts MATCH :match) " +
            "AND m.visible = 1 AND (:chatId IS NULL OR m.chatId = :chatId) " +
            "ORDER BY m.timestamp DESC, m.id DESC LIMIT :limit",
    )
    suspend fun searchFullText(match: String, chatId: Long?, limit: Int): List<SearchHit>

    /** Highlighted excerpts for results of [searchFullText]. */
    @Query(
        "SELECT docid AS id, snippet(messages_fts, char(2), char(3), '…', -1, 12) AS snippet " +
            "FROM messages_fts WHERE messages_fts MATCH :match AND docid IN (:ids)",
    )
    suspend fun snippets(match: String, ids: List<Long>): List<SearchSnippet>

    /**
     * Substring search for scripts the full-text tokenizer cannot split into words (Chinese,
     * Japanese, Thai…). [pattern] is a LIKE pattern escaped with a backslash.
     */
    @Query(
        "SELECT id, chatId, sortKey, timestamp, fromMe, senderName, kind, preview FROM messages " +
            "WHERE visible = 1 AND searchText LIKE :pattern ESCAPE '\\' AND (:chatId IS NULL OR chatId = :chatId) " +
            "ORDER BY timestamp DESC, id DESC LIMIT :limit",
    )
    suspend fun searchSubstring(pattern: String, chatId: Long?, limit: Int): List<SearchHit>

    /** The searchable text of results of [searchSubstring], to show where they matched. */
    @Query("SELECT id, searchText AS snippet FROM messages WHERE id IN (:ids)")
    suspend fun searchTexts(ids: List<Long>): List<SearchSnippet>

    /** Messages of a chat in order, after the given position (keyset pagination for exports). */
    @Query(
        "SELECT * FROM messages WHERE chatId = :chatId AND visible = 1 " +
            "AND (sortKey > :afterSortKey OR (sortKey = :afterSortKey AND id > :afterId)) " +
            "ORDER BY sortKey, id LIMIT :limit",
    )
    fun exportBatch(chatId: Long, afterSortKey: Long, afterId: Long, limit: Int): List<MessageEntity>

    @Query("SELECT DISTINCT mediaFile FROM messages WHERE mediaFile IS NOT NULL")
    fun mediaFiles(): List<String>

    @Query("SELECT DISTINCT mediaFile FROM messages WHERE chatId = :chatId AND mediaFile IS NOT NULL")
    fun mediaFilesOf(chatId: Long): List<String>
}
