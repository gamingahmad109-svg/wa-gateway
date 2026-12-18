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
    /** Path inside app-internal or SAF/Downloads storage once downloaded locally. */
    val localMediaPath: String = "",
    val isOutgoing: Boolean = false,
    /** Local-only read flag for badges inside this app; never transmitted to WhatsApp. */
    val isReadLocally: Boolean = false,
    /** Whether a WhatsApp read receipt (blue tick) was sent for this message. */
    val readReceiptSent: Boolean = false,
    /** Anti-Delete: true when sender deleted/revoked the message; original content stays intact locally. */
    val isDeletedBySender: Boolean = false,
    val deletedAt: Long = 0L,
    /** Edit History: true when sender edited this message after delivery. */
    val isEdited: Boolean = false,
    val editedAt: Long = 0L,
    /** JSON array of prior versions [{"text":"...", "ts":123456}] before the latest edit. */
    val editHistoryJson: String = "",
    /** View-Once ("sekali lihat") photo/video/audio unwrapped & preserved locally. */
    val isViewOnce: Boolean = false,
    /** Quoted reply metadata when this message replies to another message. */
    val replyToMessageId: String = "",
    val replyToSender: String = "",
    val replyToPreview: String = "",
    /** JSON array of emoji reactions [{"sender":"...", "emoji":"👍", "ts":12345}]. */
    val reactionsJson: String = "",
    /** For [MEDIA_TYPE_CALL]: "voice" or "video". */
    val callType: String = "",
    /** For [MEDIA_TYPE_CALL]: "incoming", "missed", or "ended". */
    val callStatus: String = "",
    /** Unix timestamp in milliseconds. */
    val timestamp: Long = System.currentTimeMillis()
) {
    companion object {
        const val MEDIA_TYPE_TEXT = "text"
        const val MEDIA_TYPE_IMAGE = "image"
        const val MEDIA_TYPE_AUDIO = "audio"
        const val MEDIA_TYPE_VIDEO = "video"
        const val MEDIA_TYPE_DOCUMENT = "document"
        const val MEDIA_TYPE_STICKER = "sticker"
        const val MEDIA_TYPE_CALL = "call"
    }
}
