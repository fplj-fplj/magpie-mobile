package cc.fplj.magpiemobile.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "conversation")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val updatedAt: Long,
    val legacy: Boolean = false,
)

@Entity(
    tableName = "operation",
    foreignKeys = [ForeignKey(
        entity = ConversationEntity::class, parentColumns = ["id"],
        childColumns = ["conversationId"], onDelete = ForeignKey.RESTRICT,
    )],
    indices = [Index(value = ["conversationId"]), Index(value = ["runningConversationId"], unique = true)],
)
data class ChatOperationEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val state: String,
    val startedAt: Long,
    val finishedAt: Long? = null,
    // SQLite permits many NULLs but only one non-NULL value per conversation.
    // This also enforces the single-RUNNING invariant across repository instances.
    val runningConversationId: String? = null,
)

@Entity(
    tableName = "message",
    foreignKeys = [
        ForeignKey(entity = ConversationEntity::class, parentColumns = ["id"],
            childColumns = ["conversationId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = ChatOperationEntity::class, parentColumns = ["id"],
            childColumns = ["operationId"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index(value = ["conversationId"]), Index(value = ["operationId"]),
        Index(value = ["operationId", "role"], unique = true)],
)
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: String,
    val operationId: String?,
    val role: String,
    val text: String,
    val engine: String,
    val ts: Long,
    @ColumnInfo(defaultValue = "''")
    val reasoning: String = "",
)

@Entity(tableName = "metadata")
data class ChatMetadataEntity(@PrimaryKey val key: String, val value: String)

/** Only full, successful pairs can be selected by the context query. */
data class SuccessfulChatPair(val userText: String, val assistantText: String)

/** At most one result per chat. Never fetch reasoning or the full body for a result list. */
data class HistoryMatch(
    @Embedded val conversation: ConversationSummary,
    val messageId: Long? = null,
    val excerpt: String? = null,
)

@Dao
interface ChatDao {
    @Insert fun insertConversation(conversation: ConversationEntity)
    @Insert fun insertOperation(operation: ChatOperationEntity)
    @Insert fun insertMessage(message: ChatMessageEntity): Long
    @Insert fun insertMetadata(metadata: ChatMetadataEntity)

    @Query("SELECT * FROM conversation ORDER BY updatedAt DESC, id DESC LIMIT :limit OFFSET :offset")
    fun conversations(offset: Int, limit: Int): List<ConversationEntity>

    @Query("SELECT * FROM conversation WHERE id = :id")
    fun conversation(id: String): ConversationEntity?

    // instr keeps %, _ and backslashes literal. Anchor the excerpt at the most recent hit.
    @Query("""
        SELECT c.*, m.id AS messageId,
               substr(m.text, max(1, instr(lower(m.text), lower(:term)) - 14), 96) AS excerpt
        FROM conversation c
        LEFT JOIN message m ON m.id = (
            SELECT hit.id FROM message hit
            WHERE hit.conversationId = c.id AND hit.role IN ('user', 'assistant')
              AND instr(lower(hit.text), lower(:term)) > 0
            ORDER BY hit.id DESC LIMIT 1
        )
        WHERE m.id IS NOT NULL OR instr(lower(c.title), lower(:term)) > 0
        ORDER BY c.updatedAt DESC, c.id DESC LIMIT :limit OFFSET :offset
    """)
    suspend fun searchHistory(term: String, offset: Int, limit: Int): List<HistoryMatch>

    // Message IDs are global, not contiguous within a conversation.
    @Query("""
        SELECT id FROM message WHERE conversationId = :conversationId AND id > :anchor
        ORDER BY id LIMIT 1 OFFSET 24
    """)
    fun searchWindowEnd(conversationId: String, anchor: Long): Long?

    @Query("UPDATE conversation SET updatedAt = MAX(updatedAt, :ts) WHERE id = :id")
    fun touchConversation(id: String, ts: Long)

    @Query("UPDATE conversation SET title = :title, updatedAt = MAX(updatedAt, :ts) WHERE id = :id")
    fun nameConversation(id: String, title: String, ts: Long)

    @Query("SELECT COUNT(*) FROM message WHERE conversationId = :conversationId")
    fun messageCount(conversationId: String): Int

    @Query("SELECT * FROM operation WHERE id = :id")
    fun operation(id: String): ChatOperationEntity?

    @Query("SELECT * FROM operation WHERE conversationId = :conversationId AND state = 'RUNNING'")
    fun runningOperation(conversationId: String): ChatOperationEntity?

    @Query("SELECT * FROM message WHERE operationId = :operationId ORDER BY id")
    fun operationMessages(operationId: String): List<ChatMessageEntity>

    @Query("""
        UPDATE operation SET state = :state, finishedAt = :ts, runningConversationId = NULL
        WHERE id = :id AND conversationId = :conversationId AND state = 'RUNNING'
          AND runningConversationId = :conversationId
    """)
    fun finishOperation(id: String, conversationId: String, state: String, ts: Long): Int

    @Query("""
        UPDATE operation SET state = 'INTERRUPTED', finishedAt = :ts, runningConversationId = NULL
        WHERE state = 'RUNNING'
    """)
    fun recoverPending(ts: Long): Int

    @Query("""
        SELECT m.id, m.role, m.text, m.reasoning, m.engine, m.ts,
               COALESCE(o.state, 'LEGACY') AS state
        FROM message m LEFT JOIN operation o ON o.id = m.operationId
        WHERE m.conversationId = :conversationId AND (:beforeId IS NULL OR m.id < :beforeId)
        ORDER BY m.id DESC LIMIT :limit
    """)
    fun messages(conversationId: String, beforeId: Long?, limit: Int): List<StoredChatMessage>

    @Query("""
        SELECT u.text AS userText, a.text AS assistantText
        FROM operation o
        INNER JOIN message u ON u.operationId = o.id AND u.conversationId = o.conversationId AND u.role = 'user'
        INNER JOIN message a ON a.operationId = o.id AND a.conversationId = o.conversationId AND a.role = 'assistant'
        WHERE o.conversationId = :conversationId AND o.state = 'SUCCEEDED'
        ORDER BY u.id ASC LIMIT :limit
    """)
    fun successfulPairs(conversationId: String, limit: Int): List<SuccessfulChatPair>

    @Query("SELECT * FROM metadata WHERE `key` = :key")
    fun metadata(key: String): ChatMetadataEntity?

    @Query("DELETE FROM conversation WHERE id = :id AND legacy = 0")
    fun deleteConversationRow(id: String): Int

    @Query("DELETE FROM message WHERE conversationId = :conversationId")
    fun deleteConversationMessages(conversationId: String): Int

    @Query("DELETE FROM operation WHERE conversationId = :conversationId")
    fun deleteConversationOperations(conversationId: String): Int
}

@Database(
    entities = [ConversationEntity::class, ChatMessageEntity::class,
        ChatOperationEntity::class, ChatMetadataEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class ChatDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
}

/** v2 appends reasoning to assistant rows; existing messages receive an empty value. */
internal val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("ALTER TABLE `message` ADD COLUMN `reasoning` TEXT NOT NULL DEFAULT ''")
    }
}
