package com.example.agent.storage.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.agent.storage.entity.SilentMessageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SilentMessageDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: SilentMessageEntity)

    @Query("SELECT * FROM silent_messages ORDER BY timestamp DESC")
    fun getAllMessagesFlow(): Flow<List<SilentMessageEntity>>

    @Query("SELECT * FROM silent_messages ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentMessages(limit: Int = 200): List<SilentMessageEntity>

    @Query("SELECT * FROM silent_messages WHERE chatJid = :chatJid ORDER BY timestamp ASC")
    fun getMessagesForChatFlow(chatJid: String): Flow<List<SilentMessageEntity>>

    @Query(
        "SELECT * FROM silent_messages " +
            "WHERE chatJid = :chatJid AND isOutgoing = 0 AND isReadLocally = 0 " +
            "ORDER BY timestamp ASC"
    )
    suspend fun getUnreadMessagesForChat(chatJid: String): List<SilentMessageEntity>

    @Query(
        "SELECT * FROM silent_messages " +
            "WHERE chatJid = :chatJid AND isOutgoing = 0 AND readReceiptSent = 0 AND whatsappMessageId != '' " +
            "ORDER BY timestamp ASC"
    )
    suspend fun getPendingReadReceipts(chatJid: String): List<SilentMessageEntity>

    @Query("UPDATE silent_messages SET isReadLocally = 1 WHERE chatJid = :chatJid AND isReadLocally = 0")
    suspend fun markChatReadLocally(chatJid: String)

    @Query("UPDATE silent_messages SET isReadLocally = 1 WHERE chatJid IN (:chatJids) AND isReadLocally = 0")
    suspend fun markChatsReadLocally(chatJids: List<String>)

    @Query("UPDATE silent_messages SET isReadLocally = 1 WHERE isReadLocally = 0")
    suspend fun markAllReadLocally()

    @Query("UPDATE silent_messages SET readReceiptSent = 1 WHERE chatJid = :chatJid AND isOutgoing = 0 AND readReceiptSent = 0")
    suspend fun markReadReceiptsSent(chatJid: String)

    @Query("UPDATE silent_messages SET localMediaPath = :localPath WHERE id = :messageId")
    suspend fun updateLocalMediaPath(messageId: String, localPath: String)

    @Query("SELECT COUNT(*) FROM silent_messages WHERE isOutgoing = 0 AND isReadLocally = 0")
    fun countLocalUnreadFlow(): Flow<Int>

    @Query("DELETE FROM silent_messages WHERE chatJid = :chatJid")
    suspend fun deleteChat(chatJid: String)

    @Query("DELETE FROM silent_messages WHERE chatJid IN (:chatJids)")
    suspend fun deleteChats(chatJids: List<String>)

    @Query("DELETE FROM silent_messages WHERE LOWER(chatJid) LIKE '%@broadcast' OR LOWER(chatJid) LIKE '%@newsletter'")
    suspend fun deleteSystemNoiseChats()

    @Query("DELETE FROM silent_messages")
    suspend fun clearAll()
}
