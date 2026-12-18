package com.example.agent.storage.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.agent.storage.entity.SilentChatMetaEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SilentChatMetaDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(meta: SilentChatMetaEntity)

    @Query("SELECT * FROM silent_chat_meta")
    fun getAllFlow(): Flow<List<SilentChatMetaEntity>>

    @Query("SELECT * FROM silent_chat_meta")
    suspend fun getAll(): List<SilentChatMetaEntity>

    @Query("SELECT * FROM silent_chat_meta WHERE chatJid = :chatJid LIMIT 1")
    suspend fun getByChatJid(chatJid: String): SilentChatMetaEntity?

    @Query("UPDATE silent_chat_meta SET avatarPath = :avatarPath WHERE chatJid = :chatJid")
    suspend fun updateAvatarPath(chatJid: String, avatarPath: String)

    @Query("DELETE FROM silent_chat_meta WHERE chatJid = :chatJid")
    suspend fun deleteByChatJid(chatJid: String)

    @Query("DELETE FROM silent_chat_meta WHERE chatJid IN (:chatJids)")
    suspend fun deleteByChatJids(chatJids: List<String>)

    @Query("DELETE FROM silent_chat_meta WHERE LOWER(chatJid) LIKE '%@broadcast' OR LOWER(chatJid) LIKE '%@newsletter'")
    suspend fun deleteSystemNoiseChats()

    @Query("DELETE FROM silent_chat_meta")
    suspend fun clearAll()
}
