package com.example.agent.storage.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Per-conversation metadata for the Silent Inbox: stores user-initiated empty chats,
 * resolved contact details, and pin state/timestamp so pinned chats stay on top.
 */
@Entity(tableName = "silent_chat_meta")
data class SilentChatMetaEntity(
    @PrimaryKey
    val chatJid: String,
    val customTitle: String = "",
    val chatPhone: String = "",
    val chatBio: String = "",
    val avatarPath: String = "",
    val isGroup: Boolean = false,
    val isPinned: Boolean = false,
    val pinnedAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)
