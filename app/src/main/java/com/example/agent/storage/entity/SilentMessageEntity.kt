package com.example.agent.storage.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Persistent record of WhatsApp messages captured for the Silent / Spy Read Inbox.
 * Kept separate from [AgentMessageEntity] so casual / group messages never pollute
 * the AI Agent's LLM context or long-term memory.
 */
@Entity(
    tableName = "silent_messages",
    indices = [
        Index("chatJid"),
        Index("timestamp"),
        Index("isReadLocally"),
        Index("readReceiptSent")
    ]
)
data class SilentMessageEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    /** Conversation JID (contact JID for private chats, group JID ending in @g.us for groups). */
    val chatJid: String,
    /** Author JID (participant inside a group, or same as [chatJid] in a direct chat). */
    val senderJid: String,
    /** Human-readable chat title (saved contact name / pushName for private chats, or group subject). */
    val chatName: String = "",
    /** Human-readable sender name (saved contact name / pushName, especially useful inside groups). */
    val senderName: String = "",
    /** Normalized international phone number for private chats (e.g. +62 812-3456-789); empty for groups. */
    val chatPhone: String = "",
    /** Normalized international phone number for the message author (e.g. +62 812-3456-789). */
    val senderPhone: String = "",
    /** WhatsApp profile About/Bio ("Status") for private chats, or group description for groups. */
    val chatBio: String = "",
    val isGroup: Boolean = false,
    /** WhatsApp server message ID (Info.ID), required when restoring read receipts on reply. */
    val whatsappMessageId: String = "",
    /** Plain text body or media caption. */
    val content: String = "",
    /** One of [MEDIA_TYPE_TEXT], [MEDIA_TYPE_IMAGE], [MEDIA_TYPE_AUDIO], [MEDIA_TYPE_VIDEO], [MEDIA_TYPE_DOCUMENT]. */
    val mediaType: String = MEDIA_TYPE_TEXT,
    val mimeType: String = "",
    val fileName: String = "",
    /** Path inside app-internal storage once downloaded/decrypted locally on demand. */
    val localMediaPath: String = "",
    val isOutgoing: Boolean = false,
    /** Local-only read flag for badges inside this app; never transmitted to WhatsApp. */
    val isReadLocally: Boolean = false,
    /** Whether a WhatsApp read receipt (blue tick) was sent for this message. */
    val readReceiptSent: Boolean = false,
    /** Unix timestamp in milliseconds. */
    val timestamp: Long = System.currentTimeMillis()
) {
    companion object {
        const val MEDIA_TYPE_TEXT = "text"
        const val MEDIA_TYPE_IMAGE = "image"
        const val MEDIA_TYPE_AUDIO = "audio"
        const val MEDIA_TYPE_VIDEO = "video"
        const val MEDIA_TYPE_DOCUMENT = "document"
    }
}
