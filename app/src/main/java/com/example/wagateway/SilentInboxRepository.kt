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
    /** International phone number shown as secondary subtitle when [displayTitle] is a contact name. */
    val displayPhone: String = "",
    /** WhatsApp profile About/Bio ("Status") or group description when available. */
    val displayBio: String = "",
    val isGroup: Boolean,
    val lastMessagePreview: String,
    val lastTimestamp: Long,
    val localUnreadCount: Int,
    /** Number of incoming messages whose WhatsApp read receipt (blue tick) is still withheld. */
    val pendingReceiptCount: Int,
    val totalMessages: Int
)

/** Resolved display title, optional international phone subtitle, and WhatsApp Bio/About for a conversation. */
data class SilentConversationIdentity(
    val displayTitle: String,
    val displayPhone: String,
    val displayBio: String = ""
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
    suspend fun resolveDisplayName(jid: String): String = ""
    suspend fun resolvePhoneNumber(jid: String): String = ""
    suspend fun resolveBio(jid: String): String = ""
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

    /** Returns true if the JID is a WhatsApp Hidden User / Linked Identifier (@lid). */
    fun isLidJid(jid: String): Boolean = jid.trim().lowercase().endsWith("@lid")

    /**
     * Formats an international phone number (either raw digits like "628123456789" or a
     * standard "@s.whatsapp.net" JID) into a clean human-readable international format
     * (e.g. "+62 812-3456-789").
     *
     * Explicitly refuses to format "@lid" or "@g.us" identifiers so opaque WhatsApp LIDs
     * are never misrepresented as fake phone numbers.
     */
    fun formatInternationalPhone(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val lower = trimmed.lowercase()
        if (lower.endsWith("@lid") || lower.endsWith("@g.us") || lower.endsWith("@broadcast") || lower.endsWith("@newsletter")) {
            return ""
        }
        val candidate = if (trimmed.contains('@')) {
            if (!lower.endsWith("@s.whatsapp.net")) return ""
            trimmed.substringBefore('@').substringBefore(':')
        } else {
            trimmed
        }
        val digits = candidate.filter { it.isDigit() }
        // E.164 international phone numbers contain between 7 and 15 digits
        if (digits.length !in 7..15) return ""

        // Clean readable grouping for Indonesian numbers (+62 812-3456-7890)
        if (digits.startsWith("62") && digits.length in 10..15) {
            val national = digits.substring(2)
            val part1 = national.take(3)
            val part2 = national.drop(3).take(4)
            val part3 = national.drop(7)
            return buildString {
                append("+62 ")
                append(part1)
                if (part2.isNotEmpty()) {
                    append('-')
                    append(part2)
                }
                if (part3.isNotEmpty()) {
                    append('-')
                    append(part3)
                }
            }
        }
        return "+$digits"
    }

    /** Formats a WhatsApp JID into a clean human-readable title, prioritizing contact/group names and international numbers. */
    fun formatDisplayName(
        jid: String,
        isGroup: Boolean,
        contactName: String = "",
        resolvedPhone: String = ""
    ): String {
        val cleanName = contactName.trim()
        if (cleanName.isNotEmpty()) return cleanName

        val trimmed = jid.trim()
        if (trimmed.isEmpty()) return if (isGroup) "Grup WhatsApp" else "Kontak Tidak Dikenal"
        val userPart = trimmed.substringBefore('@').substringBefore(':')
        if (isGroup || trimmed.endsWith("@g.us")) {
            return "Grup ${userPart.ifBlank { trimmed }}"
        }

        val phone = formatInternationalPhone(resolvedPhone)
            .ifBlank { formatInternationalPhone(trimmed) }
        if (phone.isNotEmpty()) return phone

        if (isLidJid(trimmed)) {
            return "Kontak WA (LID)"
        }
        return userPart.ifBlank { trimmed }
    }

    /**
     * Resolves the best display title and secondary international phone subtitle for a conversation
     * using all persisted messages in that thread (prefers the newest non-blank name/phone).
     */
    fun resolveConversationIdentity(
        chatJid: String,
        isGroup: Boolean,
        messages: List<SilentMessageEntity>
    ): SilentConversationIdentity {
        val orderedNewestFirst = messages.sortedByDescending { it.timestamp }
        val bestName = orderedNewestFirst
            .firstOrNull { it.chatName.isNotBlank() }?.chatName?.trim()
            ?: if (!isGroup) {
                orderedNewestFirst
                    .firstOrNull { !it.isOutgoing && it.senderName.isNotBlank() }
                    ?.senderName?.trim()
                    .orEmpty()
            } else {
                ""
            }

        val bestBio = orderedNewestFirst
            .firstOrNull { it.chatBio.isNotBlank() }?.chatBio?.trim().orEmpty()

        if (isGroup || chatJid.endsWith("@g.us")) {
            val title = formatDisplayName(chatJid, isGroup = true, contactName = bestName)
            return SilentConversationIdentity(displayTitle = title, displayPhone = "", displayBio = bestBio)
        }

        val rawBestPhone = orderedNewestFirst
            .firstOrNull { it.chatPhone.isNotBlank() }?.chatPhone
            ?: orderedNewestFirst
                .firstOrNull { !it.isOutgoing && it.senderPhone.isNotBlank() }?.senderPhone
            ?: chatJid
        val formattedPhone = formatInternationalPhone(rawBestPhone)
            .ifBlank { formatInternationalPhone(chatJid) }

        return if (bestName.isNotBlank()) {
            SilentConversationIdentity(
                displayTitle = bestName,
                displayPhone = if (formattedPhone.equals(bestName, ignoreCase = true)) "" else formattedPhone,
                displayBio = bestBio
            )
        } else if (formattedPhone.isNotBlank()) {
            SilentConversationIdentity(
                displayTitle = formattedPhone,
                displayPhone = "",
                displayBio = bestBio
            )
        } else {
            SilentConversationIdentity(
                displayTitle = formatDisplayName(chatJid, isGroup = false),
                displayPhone = "",
                displayBio = bestBio
            )
        }
    }

    /** Formats a group participant header label (e.g. "Budi Santoso · +62 812-3456-789"). */
    fun formatSenderLabel(senderName: String, senderPhone: String, senderJid: String): String {
        val cleanName = senderName.trim()
        val formattedPhone = formatInternationalPhone(senderPhone)
            .ifBlank { formatInternationalPhone(senderJid) }
        return when {
            cleanName.isNotEmpty() && formattedPhone.isNotEmpty() && !cleanName.equals(formattedPhone, ignoreCase = true) ->
                "$cleanName · $formattedPhone"
            cleanName.isNotEmpty() -> cleanName
            formattedPhone.isNotEmpty() -> formattedPhone
            isLidJid(senderJid) -> "Anggota WA"
            else -> formatDisplayName(senderJid, isGroup = false)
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
                val identity = resolveConversationIdentity(chatJid, isGroup, chatMessages)
                val localUnread = chatMessages.count { !it.isOutgoing && !it.isReadLocally }
                val pendingReceipts = chatMessages.count {
                    !it.isOutgoing && !it.readReceiptSent && it.whatsappMessageId.isNotBlank()
                }
                SilentConversationSummary(
                    chatJid = chatJid,
                    displayTitle = identity.displayTitle,
                    displayPhone = identity.displayPhone,
                    displayBio = identity.displayBio,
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

    /** Applies the active filter tab and optional search query (matches name, formatted/raw phone, bio, JID, and preview). */
    fun filterSummaries(
        summaries: List<SilentConversationSummary>,
        filter: SilentInboxFilter,
        query: String
    ): List<SilentConversationSummary> {
        val q = query.trim().lowercase()
        val queryDigits = q.filter { it.isDigit() }
        val normalizedLocalDigits = if (queryDigits.startsWith("0") && queryDigits.length >= 4) {
            "62" + queryDigits.substring(1)
        } else {
            ""
        }
        return summaries.filter { item ->
            val matchesFilter = when (filter) {
                SilentInboxFilter.ALL -> true
                SilentInboxFilter.UNREAD -> item.localUnreadCount > 0
                SilentInboxFilter.PRIVATE -> !item.isGroup
                SilentInboxFilter.GROUP -> item.isGroup
            }
            val matchesPhoneDigits = if (queryDigits.length >= 3) {
                val titleDigits = item.displayTitle.filter { it.isDigit() }
                val phoneDigits = item.displayPhone.filter { it.isDigit() }
                val jidDigits = item.chatJid.filter { it.isDigit() }
                titleDigits.contains(queryDigits) ||
                    phoneDigits.contains(queryDigits) ||
                    jidDigits.contains(queryDigits) ||
                    (normalizedLocalDigits.isNotEmpty() && (
                        titleDigits.contains(normalizedLocalDigits) ||
                            phoneDigits.contains(normalizedLocalDigits) ||
                            jidDigits.contains(normalizedLocalDigits)
                        ))
            } else {
                false
            }
            val matchesQuery = q.isEmpty() ||
                item.displayTitle.lowercase().contains(q) ||
                item.displayPhone.lowercase().contains(q) ||
                item.displayBio.lowercase().contains(q) ||
                item.chatJid.lowercase().contains(q) ||
                item.lastMessagePreview.lowercase().contains(q) ||
                matchesPhoneDigits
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
        val normalizedSender = sender.ifBlank { normalizedChat }
        val groupChat = isGroup || normalizedChat.endsWith("@g.us")

        val resolvedSenderName = gatewayOps.resolveDisplayName(normalizedSender)
        val resolvedChatName = if (groupChat) {
            gatewayOps.resolveDisplayName(normalizedChat)
        } else {
            gatewayOps.resolveDisplayName(normalizedChat).ifBlank { resolvedSenderName }
        }
        val resolvedSenderPhone = SilentInboxLogic.formatInternationalPhone(
            gatewayOps.resolvePhoneNumber(normalizedSender).ifBlank { normalizedSender }
        )
        val resolvedChatPhone = if (groupChat) {
            ""
        } else {
            SilentInboxLogic.formatInternationalPhone(
                gatewayOps.resolvePhoneNumber(normalizedChat).ifBlank { normalizedChat }
            ).ifBlank { resolvedSenderPhone }
        }
        val resolvedChatBio = gatewayOps.resolveBio(normalizedChat)
            .ifBlank { if (!groupChat) gatewayOps.resolveBio(normalizedSender) else "" }

        val entity = SilentMessageEntity(
            id = whatsappMessageId.ifBlank { UUID.randomUUID().toString() },
            chatJid = normalizedChat,
            senderJid = normalizedSender,
            chatName = resolvedChatName,
            senderName = resolvedSenderName,
            chatPhone = resolvedChatPhone,
            senderPhone = resolvedSenderPhone,
            chatBio = resolvedChatBio,
            isGroup = groupChat,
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
        val normalizedSender = media.sender.ifBlank { normalizedChat }
        val groupChat = media.isGroup || normalizedChat.endsWith("@g.us")
        val rowId = media.messageId.ifBlank { media.id }

        val resolvedSenderName = gatewayOps.resolveDisplayName(normalizedSender)
        val resolvedChatName = if (groupChat) {
            gatewayOps.resolveDisplayName(normalizedChat)
        } else {
            gatewayOps.resolveDisplayName(normalizedChat).ifBlank { resolvedSenderName }
        }
        val resolvedSenderPhone = SilentInboxLogic.formatInternationalPhone(
            gatewayOps.resolvePhoneNumber(normalizedSender).ifBlank { normalizedSender }
        )
        val resolvedChatPhone = if (groupChat) {
            ""
        } else {
            SilentInboxLogic.formatInternationalPhone(
                gatewayOps.resolvePhoneNumber(normalizedChat).ifBlank { normalizedChat }
            ).ifBlank { resolvedSenderPhone }
        }
        val resolvedChatBio = gatewayOps.resolveBio(normalizedChat)
            .ifBlank { if (!groupChat) gatewayOps.resolveBio(normalizedSender) else "" }

        val entity = SilentMessageEntity(
            id = rowId,
            chatJid = normalizedChat,
            senderJid = normalizedSender,
            chatName = resolvedChatName,
            senderName = resolvedSenderName,
            chatPhone = resolvedChatPhone,
            senderPhone = resolvedSenderPhone,
            chatBio = resolvedChatBio,
            isGroup = groupChat,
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
     * Marks all Silent Inbox conversations as read locally without sending any WhatsApp blue tick.
     */
    suspend fun markAllReadLocally() {
        dao.markAllReadLocally()
    }

    /** One-shot snapshot of recent conversation summaries for the home screen widget. */
    suspend fun getRecentSummaries(limitMessages: Int = 200): List<SilentConversationSummary> {
        val recent = dao.getRecentMessages(limitMessages)
        return SilentInboxLogic.buildSummaries(recent)
    }

    /** One-shot snapshot of locally unread incoming messages for a chat (used by Silent notifications). */
    suspend fun getUnreadMessagesForChat(chatJid: String): List<SilentMessageEntity> {
        if (chatJid.isBlank()) return emptyList()
        return dao.getUnreadMessagesForChat(chatJid)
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
        val isGroupChat = chatJid.endsWith("@g.us")
        val resolvedChatName = gatewayOps.resolveDisplayName(chatJid)
        val resolvedChatPhone = if (isGroupChat) {
            ""
        } else {
            SilentInboxLogic.formatInternationalPhone(
                gatewayOps.resolvePhoneNumber(chatJid).ifBlank { chatJid }
            )
        }
        val resolvedChatBio = gatewayOps.resolveBio(chatJid)
        dao.insert(
            SilentMessageEntity(
                id = sentId,
                chatJid = chatJid,
                senderJid = "Me",
                chatName = resolvedChatName,
                senderName = "Anda",
                chatPhone = resolvedChatPhone,
                senderPhone = "",
                chatBio = resolvedChatBio,
                isGroup = isGroupChat,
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
