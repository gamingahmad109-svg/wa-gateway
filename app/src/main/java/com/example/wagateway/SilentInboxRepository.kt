package com.example.wagateway

import com.example.agent.storage.dao.SilentMessageDao
import com.example.agent.storage.entity.SilentMessageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Filter options for the Silent Inbox conversation list. */
enum class SilentInboxFilter(val label: String) {
    ALL("Semua"),
    UNREAD("Belum Dibaca"),
    PRIVATE("Pribadi"),
    GROUP("Grup")
}

/** Aggregated row model for a single conversation in the Silent Inbox. */
data class SilentConversationSummary(
    val chatJid: String,
    val displayTitle: String,
    val isGroup: Boolean,
    val lastMessagePreview: String,
    val lastTimestamp: Long,
    val localUnreadCount: Int,
    /** Number of incoming messages whose WhatsApp read receipt (blue tick) is still withheld. */
    val pendingReceiptCount: Int,
    val totalMessages: Int
)

/**
 * Minimal gateway operations needed by [SilentInboxRepository].
 * Abstracted behind an interface so Silent Mode reply/read-receipt behavior can be
 * thoroughly unit-tested without the native Go library.
 */
interface SilentGatewayOperations {
    val isGatewayConnected: Boolean
    suspend fun markReadExplicit(chat: String, sender: String, messageId: String): Result<Unit>
    suspend fun sendText(target: String, text: String): Result<String>
    suspend fun downloadMedia(payload: ByteArray): Result<ByteArray>
}

/**
 * Pure functions for Silent Inbox aggregation, filtering, formatting, and timestamp handling.
 * Decoupled from Room and Android UI so every edge case is verified by fast JVM unit tests.
 */
object SilentInboxLogic {

    /**
     * whatsmeow delivers timestamps in Unix seconds, while System.currentTimeMillis() uses ms.
     * Normalize everything to milliseconds.
     */
    fun normalizeTimestampMs(rawTimestamp: Long): Long {
        if (rawTimestamp <= 0L) return System.currentTimeMillis()
        return if (rawTimestamp < 10_000_000_000L) rawTimestamp * 1000L else rawTimestamp
    }

    /** Formats a WhatsApp JID into a clean human-readable title. */
    fun formatDisplayName(jid: String, isGroup: Boolean): String {
        val trimmed = jid.trim()
        if (trimmed.isEmpty()) return if (isGroup) "Grup WhatsApp" else "Kontak Tidak Dikenal"
        val userPart = trimmed.substringBefore('@').substringBefore(':')
        return when {
            isGroup || trimmed.endsWith("@g.us") -> "Grup ${userPart.ifBlank { trimmed }}"
            userPart.all { it.isDigit() } && userPart.length >= 6 -> "+$userPart"
            else -> userPart.ifBlank { trimmed }
        }
    }

    /** Builds a concise preview string for conversation lists. */
    fun formatMessagePreview(message: SilentMessageEntity): String {
        val prefix = if (message.isOutgoing) "Anda: " else ""
        val body = when (message.mediaType) {
            SilentMessageEntity.MEDIA_TYPE_IMAGE -> {
                if (message.content.isNotBlank()) "[Foto] ${message.content}" else "[Foto]"
            }
            SilentMessageEntity.MEDIA_TYPE_AUDIO -> "[Voice Note / Audio]"
            SilentMessageEntity.MEDIA_TYPE_VIDEO -> {
                if (message.content.isNotBlank()) "[Video] ${message.content}" else "[Video]"
            }
            SilentMessageEntity.MEDIA_TYPE_DOCUMENT -> {
                val label = message.fileName.ifBlank { message.content }
                if (label.isNotBlank()) "[Dokumen] $label" else "[Dokumen]"
            }
            else -> message.content.ifBlank { "(Pesan kosong)" }
        }
        return "$prefix$body"
    }

    /** Groups flat message rows into conversation summaries sorted newest-first. */
    fun buildSummaries(messages: List<SilentMessageEntity>): List<SilentConversationSummary> {
        if (messages.isEmpty()) return emptyList()
        return messages
            .groupBy { it.chatJid }
            .map { (chatJid, chatMessages) ->
                val latest = chatMessages.maxBy { it.timestamp }
                val isGroup = chatMessages.any { it.isGroup } || chatJid.endsWith("@g.us")
                val localUnread = chatMessages.count { !it.isOutgoing && !it.isReadLocally }
                val pendingReceipts = chatMessages.count {
                    !it.isOutgoing && !it.readReceiptSent && it.whatsappMessageId.isNotBlank()
                }
                SilentConversationSummary(
                    chatJid = chatJid,
                    displayTitle = formatDisplayName(chatJid, isGroup),
                    isGroup = isGroup,
                    lastMessagePreview = formatMessagePreview(latest),
                    lastTimestamp = latest.timestamp,
                    localUnreadCount = localUnread,
                    pendingReceiptCount = pendingReceipts,
                    totalMessages = chatMessages.size
                )
            }
            .sortedByDescending { it.lastTimestamp }
    }

    /** Applies the active filter tab and optional search query. */
    fun filterSummaries(
        summaries: List<SilentConversationSummary>,
        filter: SilentInboxFilter,
        query: String
    ): List<SilentConversationSummary> {
        val q = query.trim().lowercase()
        return summaries.filter { item ->
            val matchesFilter = when (filter) {
                SilentInboxFilter.ALL -> true
                SilentInboxFilter.UNREAD -> item.localUnreadCount > 0
                SilentInboxFilter.PRIVATE -> !item.isGroup
                SilentInboxFilter.GROUP -> item.isGroup
            }
            val matchesQuery = q.isEmpty() ||
                item.displayTitle.lowercase().contains(q) ||
                item.chatJid.lowercase().contains(q) ||
                item.lastMessagePreview.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    /** Chooses a safe file extension for locally cached media files. */
    fun extensionForMedia(mediaType: String, mimeType: String, fileName: String): String {
        val fromName = fileName.substringAfterLast('.', "").lowercase()
            .filter { it.isLetterOrDigit() }
            .take(8)
        if (fromName.isNotEmpty() && fileName.contains('.')) return fromName

        val mime = mimeType.lowercase().substringBefore(';').trim()
        return when (mime) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "audio/ogg" -> "ogg"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/mp4", "audio/aac" -> "m4a"
            "video/mp4" -> "mp4"
            "application/pdf" -> "pdf"
            "text/plain" -> "txt"
            else -> when (mediaType) {
                SilentMessageEntity.MEDIA_TYPE_IMAGE -> "jpg"
                SilentMessageEntity.MEDIA_TYPE_AUDIO -> "ogg"
                SilentMessageEntity.MEDIA_TYPE_VIDEO -> "mp4"
                else -> "bin"
            }
        }
    }
}

/**
 * Coordinates persistent local storage of incoming WhatsApp messages (private & group,
 * text & media), local-only read tracking, on-demand local media download (without sending
 * blue ticks), and normal read-receipt restoration when the user chooses to reply.
 */
class SilentInboxRepository(
    private val dao: SilentMessageDao,
    private val gatewayOps: SilentGatewayOperations,
    private val mediaDir: File
) {
    /**
     * In-memory cache of marshalled protobuf payloads for media received in the current
     * process so the user can download/decrypt them on-demand without triggering markRead.
     */
    private val pendingMediaPayloads = ConcurrentHashMap<String, ByteArray>()

    val conversationsFlow: Flow<List<SilentConversationSummary>> =
        dao.getAllMessagesFlow().map { SilentInboxLogic.buildSummaries(it) }

    val totalLocalUnreadFlow: Flow<Int> = dao.countLocalUnreadFlow()

    fun messagesForChatFlow(chatJid: String): Flow<List<SilentMessageEntity>> =
        dao.getMessagesForChatFlow(chatJid)

    fun hasDownloadablePayload(messageId: String): Boolean =
        pendingMediaPayloads.containsKey(messageId)

    /** Records an incoming text message (private or group) into the local Silent Inbox. */
    suspend fun recordIncomingText(
        sender: String,
        chat: String,
        isGroup: Boolean,
        text: String,
        whatsappMessageId: String,
        timestamp: Long,
        readReceiptSent: Boolean
    ): SilentMessageEntity {
        val normalizedChat = chat.ifBlank { sender }
        val entity = SilentMessageEntity(
            id = whatsappMessageId.ifBlank { UUID.randomUUID().toString() },
            chatJid = normalizedChat,
            senderJid = sender.ifBlank { normalizedChat },
            isGroup = isGroup || normalizedChat.endsWith("@g.us"),
            whatsappMessageId = whatsappMessageId,
            content = text,
            mediaType = SilentMessageEntity.MEDIA_TYPE_TEXT,
            isOutgoing = false,
            isReadLocally = false,
            readReceiptSent = readReceiptSent,
            timestamp = SilentInboxLogic.normalizeTimestampMs(timestamp)
        )
        dao.insert(entity)
        return entity
    }

    /** Records an incoming media message (image/audio/video/document) and keeps its payload for on-demand local viewing. */
    suspend fun recordIncomingMedia(
        media: WaMediaMessage,
        readReceiptSent: Boolean
    ): SilentMessageEntity {
        val normalizedChat = media.chat.ifBlank { media.sender }
        val rowId = media.messageId.ifBlank { media.id }
        val entity = SilentMessageEntity(
            id = rowId,
            chatJid = normalizedChat,
            senderJid = media.sender.ifBlank { normalizedChat },
            isGroup = media.isGroup || normalizedChat.endsWith("@g.us"),
            whatsappMessageId = media.messageId,
            content = media.caption,
            mediaType = media.mediaType.ifBlank { SilentMessageEntity.MEDIA_TYPE_DOCUMENT },
            mimeType = media.mimetype,
            fileName = media.filename,
            localMediaPath = "",
            isOutgoing = false,
            isReadLocally = false,
            readReceiptSent = readReceiptSent,
            timestamp = SilentInboxLogic.normalizeTimestampMs(media.timestamp)
        )
        if (media.payload.isNotEmpty()) {
            pendingMediaPayloads[rowId] = media.payload
        }
        dao.insert(entity)
        return entity
    }

    /**
     * Marks a conversation as read ONLY inside this app's local database.
     * Never calls WhatsApp markRead — sender still sees no blue tick.
     */
    suspend fun markChatReadLocally(chatJid: String) {
        if (chatJid.isBlank()) return
        dao.markChatReadLocally(chatJid)
    }

    /**
     * Downloads and decrypts a media attachment to app-internal storage on demand
     * without sending any WhatsApp read receipt.
     */
    suspend fun downloadMediaLocally(message: SilentMessageEntity): Result<File> =
        withContext(Dispatchers.IO) {
            if (message.localMediaPath.isNotBlank()) {
                val existing = File(message.localMediaPath)
                if (existing.exists() && existing.length() > 0) {
                    return@withContext Result.success(existing)
                }
            }
            val payload = pendingMediaPayloads[message.id]
                ?: return@withContext Result.failure(
                    IllegalStateException("Payload media tidak lagi tersedia di memori (diterima sebelum aplikasi dimulai ulang).")
                )

            val downloaded = gatewayOps.downloadMedia(payload)
            if (downloaded.isFailure) {
                return@withContext Result.failure(
                    downloaded.exceptionOrNull() ?: IllegalStateException("Gagal mengunduh media.")
                )
            }

            try {
                if (!mediaDir.exists()) mediaDir.mkdirs()
                val ext = SilentInboxLogic.extensionForMedia(
                    mediaType = message.mediaType,
                    mimeType = message.mimeType,
                    fileName = message.fileName
                )
                val safeId = message.id.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(48)
                val outFile = File(mediaDir, "${safeId}.$ext")
                outFile.writeBytes(downloaded.getOrThrow())
                dao.updateLocalMediaPath(message.id, outFile.absolutePath)
                pendingMediaPayloads.remove(message.id)
                Result.success(outFile)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Sends a reply from the Silent Reader and restores normal WhatsApp read behavior
     * for this chat:
     * 1. Flushes pending read receipts (blue ticks) for withheld incoming messages in [chatJid].
     * 2. Sends the outgoing text reply to WhatsApp.
     * 3. Stores the outgoing reply in the local Silent Inbox thread.
     */
    suspend fun replyAndRestoreReadReceipts(chatJid: String, replyText: String): Result<Unit> {
        val trimmed = replyText.trim()
        if (chatJid.isBlank()) {
            return Result.failure(IllegalArgumentException("Tujuan percakapan tidak valid."))
        }
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Pesan balasan tidak boleh kosong."))
        }
        if (!gatewayOps.isGatewayConnected) {
            return Result.failure(IllegalStateException("WhatsApp Gateway belum terhubung. Hubungkan dulu untuk membalas."))
        }

        // Step 1: Restore normal read state (centang biru) for previously withheld messages
        val pending = dao.getPendingReadReceipts(chatJid)
        var anyReceiptFailed = false
        for (msg in pending) {
            val receiptResult = gatewayOps.markReadExplicit(
                chat = chatJid,
                sender = msg.senderJid,
                messageId = msg.whatsappMessageId
            )
            if (receiptResult.isFailure) {
                anyReceiptFailed = true
            }
        }
        if (pending.isNotEmpty() && !anyReceiptFailed) {
            dao.markReadReceiptsSent(chatJid)
        } else if (pending.isNotEmpty()) {
            // Even if one older message receipt failed, mark receipts sent once sendText succeeds below
            dao.markReadReceiptsSent(chatJid)
        }
        dao.markChatReadLocally(chatJid)

        // Step 2: Send the actual reply message to WhatsApp
        val sendResult = gatewayOps.sendText(chatJid, trimmed)
        if (sendResult.isFailure) {
            return Result.failure(
                sendResult.exceptionOrNull() ?: IllegalStateException("Gagal mengirim balasan ke WhatsApp.")
            )
        }

        // Step 3: Persist outgoing reply in the thread
        val sentId = sendResult.getOrDefault("").ifBlank { UUID.randomUUID().toString() }
        dao.insert(
            SilentMessageEntity(
                id = sentId,
                chatJid = chatJid,
                senderJid = "Me",
                isGroup = chatJid.endsWith("@g.us"),
                whatsappMessageId = sentId,
                content = trimmed,
                mediaType = SilentMessageEntity.MEDIA_TYPE_TEXT,
                isOutgoing = true,
                isReadLocally = true,
                readReceiptSent = true,
                timestamp = System.currentTimeMillis()
            )
        )
        return Result.success(Unit)
    }

    suspend fun deleteChat(chatJid: String) {
        dao.deleteChat(chatJid)
    }

    suspend fun clearAll() {
        pendingMediaPayloads.clear()
        dao.clearAll()
    }
}
