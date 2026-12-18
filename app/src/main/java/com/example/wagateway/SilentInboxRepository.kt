package com.example.wagateway

import com.example.agent.storage.dao.SilentChatMetaDao
import com.example.agent.storage.dao.SilentMessageDao
import com.example.agent.storage.entity.SilentChatMetaEntity
import com.example.agent.storage.entity.SilentMessageEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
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
    val avatarPath: String = "",
    val isGroup: Boolean,
    val lastMessagePreview: String,
    val lastTimestamp: Long,
    val localUnreadCount: Int,
    /** Number of incoming messages whose WhatsApp read receipt (blue tick) is still withheld. */
    val pendingReceiptCount: Int,
    val totalMessages: Int,
    val isPinned: Boolean = false,
    val pinnedAt: Long = 0L
)

/** Resolved display title, optional international phone subtitle, and WhatsApp Bio/About for a conversation. */
data class SilentConversationIdentity(
    val displayTitle: String,
    val displayPhone: String,
    val displayBio: String = ""
)

/** Single historical text version recorded before a message was edited by the sender. */
data class SilentEditHistoryEntry(
    val text: String,
    val timestamp: Long
)

/** Single emoji reaction attached to a WhatsApp message. */
data class SilentReactionEntry(
    val sender: String,
    val emoji: String,
    val timestamp: Long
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
    suspend fun sendTextReply(
        target: String,
        text: String,
        quotedMsgId: String,
        quotedParticipant: String,
        quotedText: String
    ): Result<String> = sendText(target, text)
    suspend fun sendReaction(
        chat: String,
        sender: String,
        targetMsgId: String,
        emoji: String
    ): Result<Unit> = Result.success(Unit)
    suspend fun sendImage(target: String, data: ByteArray, mimetype: String, caption: String): Result<String> =
        Result.failure(UnsupportedOperationException("sendImage not implemented"))
    suspend fun sendVideo(target: String, data: ByteArray, mimetype: String, caption: String): Result<String> =
        Result.failure(UnsupportedOperationException("sendVideo not implemented"))
    suspend fun sendAudio(target: String, data: ByteArray, mimetype: String, voiceNote: Boolean): Result<String> =
        Result.failure(UnsupportedOperationException("sendAudio not implemented"))
    suspend fun sendDocument(target: String, data: ByteArray, mimetype: String, filename: String): Result<String> =
        Result.failure(UnsupportedOperationException("sendDocument not implemented"))
    suspend fun downloadMedia(payload: ByteArray): Result<ByteArray>
    suspend fun downloadMediaToFile(payload: ByteArray, destFile: File): Result<Unit> =
        downloadMedia(payload).map { bytes ->
            destFile.parentFile?.mkdirs()
            destFile.writeBytes(bytes)
        }
    suspend fun resolveDisplayName(jid: String): String = ""
    suspend fun resolvePhoneNumber(jid: String): String = ""
    suspend fun resolveBio(jid: String): String = ""
    suspend fun fetchContacts(): List<WaContactItem> = emptyList()
    suspend fun downloadProfilePicture(
        jid: String,
        destFile: File,
        preview: Boolean = true
    ): Result<String> = Result.success("")
}

/**
 * Pure functions for Silent Inbox aggregation, filtering, formatting, normalization, and timestamp handling.
 * Decoupled from Room and Android UI so every edge case is verified by fast JVM unit tests.
 */
object SilentInboxLogic {

    /**
     * WhatsApp Status/Stories (`status@broadcast`), broadcast system lists (`@broadcast`),
     * and WhatsApp Channels (`@newsletter`) are excluded from Silent Inbox chat sessions.
     */
    fun isIgnoredSystemJid(jid: String): Boolean {
        val lower = jid.trim().lowercase()
        if (lower.isEmpty()) return false
        return lower == "status@broadcast" ||
            lower.endsWith("@broadcast") ||
            lower.endsWith("@newsletter")
    }

    /**
     * Normalizes a user-supplied phone number ("0812-3456-789", "+62 812...", "62812...")
     * or JID ("62812...@s.whatsapp.net", "120363...@g.us") into a valid WhatsApp JID.
     * Leading Indonesian '0' (e.g. 08...) is normalized to '62...'.
     * Returns null when the input cannot form a valid chat target.
     */
    fun normalizeTargetJid(rawInput: String): String? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty() || isIgnoredSystemJid(trimmed)) return null

        if (trimmed.contains('@')) {
            val lower = trimmed.lowercase()
            val userPart = trimmed.substringBefore('@').substringBefore(':').trim()
            val server = lower.substringAfter('@').trim()
            if (userPart.isEmpty() || server.isEmpty()) return null
            return when (server) {
                "s.whatsapp.net" -> {
                    val digits = userPart.filter { it.isDigit() }
                    if (digits.length !in 7..15) null else "$digits@s.whatsapp.net"
                }
                "g.us", "lid" -> "$userPart@$server"
                else -> null
            }
        }

        val digits = trimmed.filter { it.isDigit() }
        if (digits.length !in 7..15) return null
        val international = if (digits.startsWith("0")) {
            "62" + digits.substring(1)
        } else {
            digits
        }
        if (international.length !in 7..15) return null
        return "$international@s.whatsapp.net"
    }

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
     * Explicitly refuses to format "@lid", "@g.us", "@broadcast", or "@newsletter" identifiers.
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
        if (digits.length !in 7..15) return ""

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
        if ((isGroup || trimmed.endsWith("@g.us")) && !isIgnoredSystemJid(trimmed)) {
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
     * using persisted messages and optional [meta] (prefers the newest non-blank name/phone).
     */
    fun resolveConversationIdentity(
        chatJid: String,
        isGroup: Boolean,
        messages: List<SilentMessageEntity>,
        meta: SilentChatMetaEntity? = null
    ): SilentConversationIdentity {
        val orderedNewestFirst = messages.sortedByDescending { it.timestamp }
        val bestName = orderedNewestFirst
            .firstOrNull { it.chatName.isNotBlank() }?.chatName?.trim()
            ?: meta?.customTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (!isGroup) {
                orderedNewestFirst
                    .firstOrNull { !it.isOutgoing && it.senderName.isNotBlank() }
                    ?.senderName?.trim()
                    .orEmpty()
            } else {
                ""
            }

        val bestBio = orderedNewestFirst
            .firstOrNull { it.chatBio.isNotBlank() }?.chatBio?.trim()
            ?: meta?.chatBio?.trim().orEmpty()

        if ((isGroup || chatJid.endsWith("@g.us")) && !isIgnoredSystemJid(chatJid)) {
            val title = formatDisplayName(chatJid, isGroup = true, contactName = bestName)
            return SilentConversationIdentity(displayTitle = title, displayPhone = "", displayBio = bestBio)
        }

        val rawBestPhone = orderedNewestFirst
            .firstOrNull { it.chatPhone.isNotBlank() }?.chatPhone
            ?: orderedNewestFirst
                .firstOrNull { !it.isOutgoing && it.senderPhone.isNotBlank() }?.senderPhone
            ?: meta?.chatPhone?.takeIf { it.isNotBlank() }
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

    fun formatCallTitle(callType: String, callStatus: String): String {
        val kind = if (callType.equals("video", ignoreCase = true)) "Panggilan Video" else "Panggilan Suara"
        val statusLabel = when (callStatus.lowercase()) {
            "missed" -> "Tak Terjawab"
            "ended" -> "Selesai"
            "incoming" -> "Masuk"
            else -> ""
        }
        return if (statusLabel.isNotBlank()) "$kind · $statusLabel" else kind
    }

    /** Builds a concise preview string for conversation lists, quotes, and notifications. */
    fun formatMessagePreview(message: SilentMessageEntity): String {
        if (message.mediaType == SilentMessageEntity.MEDIA_TYPE_CALL) {
            return "[${formatCallTitle(message.callType, message.callStatus)}]"
        }
        val prefix = if (message.isOutgoing) "Anda: " else ""
        val deletedTag = if (message.isDeletedBySender) "[Dihapus] " else ""
        val viewOnceTag = if (message.isViewOnce) "Sekali Lihat · " else ""
        val body = when (message.mediaType) {
            SilentMessageEntity.MEDIA_TYPE_IMAGE -> {
                if (message.content.isNotBlank()) "[${viewOnceTag}Foto] ${message.content}" else "[${viewOnceTag}Foto]"
            }
            SilentMessageEntity.MEDIA_TYPE_AUDIO -> "[${viewOnceTag}Voice Note / Audio]"
            SilentMessageEntity.MEDIA_TYPE_VIDEO -> {
                if (message.content.isNotBlank()) "[${viewOnceTag}Video] ${message.content}" else "[${viewOnceTag}Video]"
            }
            SilentMessageEntity.MEDIA_TYPE_STICKER -> "[Stiker]"
            SilentMessageEntity.MEDIA_TYPE_DOCUMENT -> {
                val label = message.fileName.ifBlank { message.content }
                if (label.isNotBlank()) "[${viewOnceTag}Dokumen] $label" else "[${viewOnceTag}Dokumen]"
            }
            else -> message.content.ifBlank { "(Pesan kosong)" }
        }
        return "$deletedTag$prefix$body"
    }

    fun jsonEscape(value: String): String = buildString(value.length + 8) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> if (ch.code < 0x20) {
                    append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    append(ch)
                }
            }
        }
    }

    /** Lightweight, zero-dependency parser for flat JSON arrays of objects (`[{...}, ...]`). */
    fun parseJsonObjects(rawJson: String): List<Map<String, String>> {
        val src = rawJson.trim()
        if (src.isEmpty() || !src.startsWith("[")) return emptyList()
        val result = mutableListOf<Map<String, String>>()
        var i = 0
        val n = src.length

        fun skipWs() {
            while (i < n && src[i].isWhitespace()) i++
        }

        fun readString(): String {
            if (i >= n || src[i] != '"') return ""
            i++ // skip opening quote
            val sb = StringBuilder()
            while (i < n) {
                val c = src[i++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' && i < n -> {
                        when (val esc = src[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> if (i + 4 <= n) {
                                val hex = src.substring(i, i + 4)
                                val code = hex.toIntOrNull(16)
                                if (code != null) sb.append(code.toChar())
                                i += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            return sb.toString()
        }

        fun skipNestedValue() {
            skipWs()
            if (i >= n) return
            when (src[i]) {
                '"' -> readString()
                '{' -> {
                    var depth = 0
                    while (i < n) {
                        val c = src[i]
                        if (c == '"') {
                            readString()
                        } else {
                            if (c == '{') depth++
                            else if (c == '}') {
                                depth--
                                i++
                                if (depth <= 0) break
                                continue
                            }
                            i++
                        }
                    }
                }
                '[' -> {
                    var depth = 0
                    while (i < n) {
                        val c = src[i]
                        if (c == '"') {
                            readString()
                        } else {
                            if (c == '[') depth++
                            else if (c == ']') {
                                depth--
                                i++
                                if (depth <= 0) break
                                continue
                            }
                            i++
                        }
                    }
                }
                else -> {
                    while (i < n && src[i] != ',' && src[i] != '}' && src[i] != ']') i++
                }
            }
        }

        i++ // skip '['
        while (i < n) {
            skipWs()
            if (i >= n || src[i] == ']') break
            if (src[i] == ',') {
                i++
                continue
            }
            if (src[i] != '{') {
                skipNestedValue()
                continue
            }
            i++ // skip '{'
            val map = linkedMapOf<String, String>()
            while (i < n) {
                skipWs()
                if (i >= n) break
                if (src[i] == '}') {
                    i++
                    break
                }
                if (src[i] == ',') {
                    i++
                    continue
                }
                val key = if (src[i] == '"') readString() else break
                skipWs()
                if (i < n && src[i] == ':') i++ else break
                skipWs()
                if (i >= n) break
                val value = when (src[i]) {
                    '"' -> readString()
                    '{', '[' -> {
                        skipNestedValue()
                        ""
                    }
                    else -> {
                        val start = i
                        while (i < n && src[i] != ',' && src[i] != '}' && !src[i].isWhitespace()) i++
                        val token = src.substring(start, i)
                        if (token == "null") "" else token
                    }
                }
                map[key] = value
            }
            result.add(map)
        }
        return result
    }

    fun parseContactsJson(json: String): List<WaContactItem> {
        if (json.isBlank()) return emptyList()
        return parseJsonObjects(json)
            .mapNotNull { obj ->
                val jid = obj["jid"].orEmpty().trim()
                if (jid.isEmpty() || isIgnoredSystemJid(jid)) return@mapNotNull null
                WaContactItem(
                    jid = jid,
                    name = obj["name"].orEmpty().trim(),
                    phone = obj["phone"].orEmpty().trim(),
                    businessName = obj["businessName"].orEmpty().trim()
                )
            }
    }

    fun parseEditHistory(json: String): List<SilentEditHistoryEntry> {
        if (json.isBlank()) return emptyList()
        return parseJsonObjects(json).mapNotNull { obj ->
            val text = obj["text"] ?: return@mapNotNull null
            val ts = obj["ts"]?.toLongOrNull() ?: 0L
            SilentEditHistoryEntry(text = text, timestamp = ts)
        }
    }

    fun appendEditHistory(existingJson: String, previousText: String, editedAtMs: Long): String {
        val current = parseEditHistory(existingJson).toMutableList()
        val last = current.lastOrNull()
        if (last == null || last.text != previousText) {
            current.add(SilentEditHistoryEntry(text = previousText, timestamp = editedAtMs))
        }
        return current.joinToString(prefix = "[", postfix = "]", separator = ",") { entry ->
            "{\"text\":\"${jsonEscape(entry.text)}\",\"ts\":${entry.timestamp}}"
        }
    }

    fun parseReactions(json: String): List<SilentReactionEntry> {
        if (json.isBlank()) return emptyList()
        return parseJsonObjects(json).mapNotNull { obj ->
            val emoji = obj["emoji"].orEmpty().trim()
            if (emoji.isEmpty()) return@mapNotNull null
            SilentReactionEntry(
                sender = obj["sender"].orEmpty().trim(),
                emoji = emoji,
                timestamp = obj["ts"]?.toLongOrNull() ?: 0L
            )
        }
    }

    fun applyReaction(
        existingJson: String,
        sender: String,
        emoji: String,
        timestampMs: Long
    ): String {
        val cleanSender = sender.trim().ifBlank { "unknown" }
        val cleanEmoji = emoji.trim()
        val filtered = parseReactions(existingJson)
            .filterNot { it.sender.equals(cleanSender, ignoreCase = true) }
            .toMutableList()
        if (cleanEmoji.isNotEmpty()) {
            filtered.add(SilentReactionEntry(sender = cleanSender, emoji = cleanEmoji, timestamp = timestampMs))
        }
        if (filtered.isEmpty()) return ""
        return filtered.joinToString(prefix = "[", postfix = "]", separator = ",") { entry ->
            "{\"sender\":\"${jsonEscape(entry.sender)}\",\"emoji\":\"${jsonEscape(entry.emoji)}\",\"ts\":${entry.timestamp}}"
        }
    }

    fun summarizeReactions(json: String): List<Pair<String, Int>> {
        val list = parseReactions(json)
        if (list.isEmpty()) return emptyList()
        val counts = linkedMapOf<String, Int>()
        for (item in list) {
            counts[item.emoji] = (counts[item.emoji] ?: 0) + 1
        }
        return counts.entries.map { it.key to it.value }
    }

    /**
     * Groups flat message rows and initiated chat metadata into conversation summaries.
     * Excludes WhatsApp Status (`@broadcast`) and Channels (`@newsletter`) and keeps pinned chats on top.
     */
    fun buildSummaries(
        messages: List<SilentMessageEntity>,
        chatMetaList: List<SilentChatMetaEntity> = emptyList()
    ): List<SilentConversationSummary> {
        val metaByJid = chatMetaList
            .filterNot { isIgnoredSystemJid(it.chatJid) }
            .associateBy { it.chatJid }

        val grouped = messages
            .filterNot { isIgnoredSystemJid(it.chatJid) }
            .groupBy { it.chatJid }

        val allJids = (grouped.keys + metaByJid.keys).distinct()
        if (allJids.isEmpty()) return emptyList()

        return allJids
            .map { chatJid ->
                val chatMessages = grouped[chatJid].orEmpty()
                val meta = metaByJid[chatJid]
                val isGroup = (chatMessages.any { it.isGroup } || meta?.isGroup == true || chatJid.endsWith("@g.us")) &&
                    !isIgnoredSystemJid(chatJid)
                val identity = resolveConversationIdentity(chatJid, isGroup, chatMessages, meta)

                if (chatMessages.isEmpty()) {
                    SilentConversationSummary(
                        chatJid = chatJid,
                        displayTitle = identity.displayTitle,
                        displayPhone = identity.displayPhone,
                        displayBio = identity.displayBio,
                        avatarPath = meta?.avatarPath.orEmpty(),
                        isGroup = isGroup,
                        lastMessagePreview = "Belum ada pesan — ketuk untuk mulai chat",
                        lastTimestamp = meta?.createdAt ?: 0L,
                        localUnreadCount = 0,
                        pendingReceiptCount = 0,
                        totalMessages = 0,
                        isPinned = meta?.isPinned == true,
                        pinnedAt = meta?.pinnedAt ?: 0L
                    )
                } else {
                    val latest = chatMessages.maxBy { it.timestamp }
                    val localUnread = chatMessages.count { !it.isOutgoing && !it.isReadLocally }
                    val pendingReceipts = chatMessages.count {
                        !it.isOutgoing && !it.readReceiptSent && it.whatsappMessageId.isNotBlank() &&
                            it.mediaType != SilentMessageEntity.MEDIA_TYPE_CALL
                    }
                    SilentConversationSummary(
                        chatJid = chatJid,
                        displayTitle = identity.displayTitle,
                        displayPhone = identity.displayPhone,
                        displayBio = identity.displayBio,
                        avatarPath = meta?.avatarPath.orEmpty(),
                        isGroup = isGroup,
                        lastMessagePreview = formatMessagePreview(latest),
                        lastTimestamp = latest.timestamp,
                        localUnreadCount = localUnread,
                        pendingReceiptCount = pendingReceipts,
                        totalMessages = chatMessages.size,
                        isPinned = meta?.isPinned == true,
                        pinnedAt = meta?.pinnedAt ?: 0L
                    )
                }
            }
            .sortedWith(
                compareByDescending<SilentConversationSummary> { it.isPinned }
                    .thenByDescending { it.pinnedAt }
                    .thenByDescending { it.lastTimestamp }
            )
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
            "audio/mp4", "audio/aac", "audio/x-m4a" -> "m4a"
            "video/mp4" -> "mp4"
            "video/3gpp" -> "3gp"
            "video/webm" -> "webm"
            "application/pdf" -> "pdf"
            "text/plain" -> "txt"
            else -> when (mediaType) {
                SilentMessageEntity.MEDIA_TYPE_IMAGE -> "jpg"
                SilentMessageEntity.MEDIA_TYPE_STICKER -> "webp"
                SilentMessageEntity.MEDIA_TYPE_AUDIO -> "ogg"
                SilentMessageEntity.MEDIA_TYPE_VIDEO -> "mp4"
                else -> "bin"
            }
        }
    }

    fun buildSafeFileName(
        messageId: String,
        mediaType: String,
        mimeType: String,
        originalFileName: String
    ): String {
        val ext = extensionForMedia(mediaType, mimeType, originalFileName)
        val rawBase = originalFileName.substringBeforeLast('.', "")
            .ifBlank { "${mediaType}_${messageId}" }
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "media" }
        val suffix = messageId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(10)
        return if (originalFileName.isNotBlank() && suffix.isNotBlank()) {
            "${rawBase}_${suffix}.$ext"
        } else {
            "${rawBase}.$ext"
        }
    }
}

/**
 * Coordinates persistent local storage of WhatsApp messages (private & group,
 * text & media), proactive chat initiation, session pinning, disk-backed media payloads,
 * fast deduplicated streaming downloads, outgoing media sending, local-only read tracking,
 * and normal read-receipt restoration when the user replies.
 */
class SilentInboxRepository(
    private val dao: SilentMessageDao,
    private val gatewayOps: SilentGatewayOperations,
    private val mediaDir: File,
    private val metaDao: SilentChatMetaDao? = null,
    private val mediaStore: SilentMediaStore = LocalDirMediaStore(mediaDir),
    private val pendingPayloadDir: File = File(mediaDir.parentFile ?: mediaDir, "silent_pending_payloads")
) {
    /**
     * In-memory cache + disk persistence of marshalled protobuf payloads for media
     * so users can download/decrypt media on-demand even across app restarts.
     */
    private val pendingMediaPayloads = ConcurrentHashMap<String, ByteArray>()
    private val inFlightDownloads = ConcurrentHashMap<String, CompletableDeferred<Result<String>>>()
    private val fallbackMetaFlow = MutableStateFlow<Map<String, SilentChatMetaEntity>>(emptyMap())

    val conversationsFlow: Flow<List<SilentConversationSummary>> = combine(
        dao.getAllMessagesFlow(),
        metaDao?.getAllFlow() ?: MutableStateFlow(emptyList()),
        fallbackMetaFlow
    ) { messages, persistedMeta, memMeta ->
        val mergedMeta = if (metaDao != null) persistedMeta else memMeta.values.toList()
        SilentInboxLogic.buildSummaries(messages, mergedMeta)
    }

    val totalLocalUnreadFlow: Flow<Int> = dao.countLocalUnreadFlow()

    fun messagesForChatFlow(chatJid: String): Flow<List<SilentMessageEntity>> =
        dao.getMessagesForChatFlow(chatJid)

    fun hasDownloadablePayload(messageId: String): Boolean {
        if (pendingMediaPayloads.containsKey(messageId)) return true
        return payloadFileFor(messageId).let { it.exists() && it.length() > 0L }
    }

    fun isMediaLocallyAvailable(localMediaPath: String): Boolean =
        mediaStore.isAvailable(localMediaPath)

    fun describeDownloadLocation(): String = mediaStore.describeLocation()

    private fun payloadFileFor(messageId: String): File {
        val safe = messageId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64).ifBlank { "payload" }
        return File(pendingPayloadDir, "$safe.pb")
    }

    private fun savePendingPayload(messageId: String, payload: ByteArray) {
        if (messageId.isBlank() || payload.isEmpty()) return
        pendingMediaPayloads[messageId] = payload
        try {
            if (!pendingPayloadDir.exists()) pendingPayloadDir.mkdirs()
            payloadFileFor(messageId).writeBytes(payload)
        } catch (_: Exception) {
            // In-memory cache remains active even if disk write fails
        }
    }

    private fun loadPendingPayload(messageId: String): ByteArray? {
        pendingMediaPayloads[messageId]?.let { return it }
        val file = payloadFileFor(messageId)
        if (!file.exists() || file.length() == 0L) return null
        return try {
            val bytes = file.readBytes()
            pendingMediaPayloads[messageId] = bytes
            bytes
        } catch (_: Exception) {
            null
        }
    }

    private fun clearPendingPayload(messageId: String) {
        pendingMediaPayloads.remove(messageId)
        runCatching { payloadFileFor(messageId).delete() }
    }

    /** Removes any stale Status (`@broadcast`) or Channel (`@newsletter`) rows from local storage. */
    suspend fun cleanupSystemNoiseChats() {
        dao.deleteSystemNoiseChats()
        metaDao?.deleteSystemNoiseChats()
    }

    private val avatarDir = File(mediaDir.parentFile ?: mediaDir, "silent_avatars")

    /** Records an incoming text message (private or group) into the local Silent Inbox. */
    suspend fun recordIncomingText(
        sender: String,
        chat: String,
        isGroup: Boolean,
        text: String,
        whatsappMessageId: String,
        timestamp: Long,
        readReceiptSent: Boolean,
        replyToMessageId: String = "",
        replyToSender: String = "",
        replyToPreview: String = ""
    ): SilentMessageEntity {
        val normalizedChat = chat.ifBlank { sender }
        val normalizedSender = sender.ifBlank { normalizedChat }
        if (SilentInboxLogic.isIgnoredSystemJid(normalizedChat) ||
            SilentInboxLogic.isIgnoredSystemJid(normalizedSender)
        ) {
            throw IllegalArgumentException("Status/Channel JID is ignored in Silent Inbox")
        }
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
            replyToMessageId = replyToMessageId,
            replyToSender = replyToSender,
            replyToPreview = replyToPreview,
            timestamp = SilentInboxLogic.normalizeTimestampMs(timestamp)
        )
        dao.insert(entity)
        runCatching { ensureChatAvatar(normalizedChat, forceRefresh = false) }
        return entity
    }

    /** Records an incoming media message (image/audio/video/document/sticker/view-once) and persists its payload locally. */
    suspend fun recordIncomingMedia(
        media: WaMediaMessage,
        readReceiptSent: Boolean
    ): SilentMessageEntity {
        val normalizedChat = media.chat.ifBlank { media.sender }
        val normalizedSender = media.sender.ifBlank { normalizedChat }
        if (SilentInboxLogic.isIgnoredSystemJid(normalizedChat) ||
            SilentInboxLogic.isIgnoredSystemJid(normalizedSender)
        ) {
            throw IllegalArgumentException("Status/Channel JID is ignored in Silent Inbox")
        }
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
            isViewOnce = media.isViewOnce,
            replyToMessageId = media.replyToId,
            replyToSender = media.replyToSender,
            replyToPreview = media.replyToPreview,
            timestamp = SilentInboxLogic.normalizeTimestampMs(media.timestamp)
        )
        if (media.payload.isNotEmpty()) {
            savePendingPayload(rowId, media.payload)
        }
        dao.insert(entity)
        runCatching { ensureChatAvatar(normalizedChat, forceRefresh = false) }
        return entity
    }

    /** Anti-Delete: flags a revoked message while keeping the original content and media intact locally. */
    suspend fun recordRevoke(
        chat: String,
        sender: String,
        targetMessageId: String,
        timestamp: Long
    ) {
        val normalizedChat = chat.ifBlank { sender }
        if (normalizedChat.isBlank() || targetMessageId.isBlank() || SilentInboxLogic.isIgnoredSystemJid(normalizedChat)) return
        val existing = dao.findByWhatsappMessageId(normalizedChat, targetMessageId)
            ?: dao.findById(targetMessageId)
            ?: return
        dao.markDeletedBySender(
            chatJid = existing.chatJid,
            whatsappMessageId = existing.whatsappMessageId.ifBlank { targetMessageId },
            deletedAt = SilentInboxLogic.normalizeTimestampMs(timestamp)
        )
    }

    /** Edit History: preserves prior text into [SilentMessageEntity.editHistoryJson] before updating to [newText]. */
    suspend fun recordEdit(
        chat: String,
        sender: String,
        targetMessageId: String,
        newText: String,
        timestamp: Long
    ) {
        val normalizedChat = chat.ifBlank { sender }
        if (normalizedChat.isBlank() || targetMessageId.isBlank() || SilentInboxLogic.isIgnoredSystemJid(normalizedChat)) return
        val existing = dao.findByWhatsappMessageId(normalizedChat, targetMessageId)
            ?: dao.findById(targetMessageId)
            ?: return
        if (existing.content == newText) return
        val prevTimestamp = existing.editedAt.takeIf { it > 0L } ?: existing.timestamp
        val updatedHistory = SilentInboxLogic.appendEditHistory(
            existingJson = existing.editHistoryJson,
            previousText = existing.content,
            editedAtMs = prevTimestamp
        )
        dao.applyMessageEdit(
            messageId = existing.id,
            newContent = newText,
            editedAt = SilentInboxLogic.normalizeTimestampMs(timestamp),
            editHistoryJson = updatedHistory
        )
    }

    /** Records (or clears when [emoji] is empty) an incoming or outgoing emoji reaction on a message. */
    suspend fun recordReaction(
        chat: String,
        sender: String,
        targetMessageId: String,
        emoji: String,
        timestamp: Long
    ) {
        val normalizedChat = chat.ifBlank { sender }
        if (normalizedChat.isBlank() || targetMessageId.isBlank() || SilentInboxLogic.isIgnoredSystemJid(normalizedChat)) return
        val existing = dao.findByWhatsappMessageId(normalizedChat, targetMessageId)
            ?: dao.findById(targetMessageId)
            ?: return
        val updatedJson = SilentInboxLogic.applyReaction(
            existingJson = existing.reactionsJson,
            sender = sender.ifBlank { normalizedChat },
            emoji = emoji,
            timestampMs = SilentInboxLogic.normalizeTimestampMs(timestamp)
        )
        dao.updateReactions(existing.id, updatedJson)
    }

    /** Logs an incoming/missed/ended WhatsApp voice or video call event into the Silent Inbox timeline. */
    suspend fun recordCallEvent(
        caller: String,
        chat: String,
        isVideo: Boolean,
        isGroup: Boolean,
        status: String,
        callId: String,
        timestamp: Long
    ): SilentMessageEntity? {
        val normalizedChat = chat.ifBlank { caller }
        val normalizedCaller = caller.ifBlank { normalizedChat }
        if (normalizedChat.isBlank() || SilentInboxLogic.isIgnoredSystemJid(normalizedChat) ||
            SilentInboxLogic.isIgnoredSystemJid(normalizedCaller)
        ) {
            return null
        }

        val cleanStatus = status.ifBlank { "incoming" }
        val callType = if (isVideo) "video" else "voice"
        val groupChat = isGroup || normalizedChat.endsWith("@g.us")

        if (callId.isNotBlank()) {
            val existing = dao.findByWhatsappMessageId(normalizedChat, callId)
                ?: dao.findById("call_$callId")
            if (existing != null) {
                val updated = existing.copy(
                    callStatus = cleanStatus,
                    content = SilentInboxLogic.formatCallTitle(callType, cleanStatus)
                )
                dao.insert(updated)
                return updated
            }
        }

        val resolvedSenderName = gatewayOps.resolveDisplayName(normalizedCaller)
        val resolvedChatName = if (groupChat) {
            gatewayOps.resolveDisplayName(normalizedChat)
        } else {
            gatewayOps.resolveDisplayName(normalizedChat).ifBlank { resolvedSenderName }
        }
        val resolvedSenderPhone = SilentInboxLogic.formatInternationalPhone(
            gatewayOps.resolvePhoneNumber(normalizedCaller).ifBlank { normalizedCaller }
        )
        val resolvedChatPhone = if (groupChat) {
            ""
        } else {
            SilentInboxLogic.formatInternationalPhone(
                gatewayOps.resolvePhoneNumber(normalizedChat).ifBlank { normalizedChat }
            ).ifBlank { resolvedSenderPhone }
        }

        val rowId = if (callId.isNotBlank()) "call_$callId" else "call_${UUID.randomUUID()}"
        val entity = SilentMessageEntity(
            id = rowId,
            chatJid = normalizedChat,
            senderJid = normalizedCaller,
            chatName = resolvedChatName,
            senderName = resolvedSenderName,
            chatPhone = resolvedChatPhone,
            senderPhone = resolvedSenderPhone,
            isGroup = groupChat,
            whatsappMessageId = callId,
            content = SilentInboxLogic.formatCallTitle(callType, cleanStatus),
            mediaType = SilentMessageEntity.MEDIA_TYPE_CALL,
            isOutgoing = false,
            isReadLocally = false,
            readReceiptSent = true,
            callType = callType,
            callStatus = cleanStatus,
            timestamp = SilentInboxLogic.normalizeTimestampMs(timestamp)
        )
        dao.insert(entity)
        runCatching { ensureChatAvatar(normalizedChat, forceRefresh = false) }
        return entity
    }

    /**
     * Proactively creates or opens a WhatsApp conversation so the user can start chatting
     * with a number first without waiting for an incoming message.
     */
    suspend fun startNewChat(rawTarget: String): Result<SilentChatMetaEntity> = withContext(Dispatchers.IO) {
        val jid = SilentInboxLogic.normalizeTargetJid(rawTarget)
            ?: return@withContext Result.failure(
                IllegalArgumentException("Nomor atau JID WhatsApp tidak valid. Contoh: 081234567890 atau 6281234567890.")
            )
        val existing = getMeta(jid)
        val isGroup = jid.endsWith("@g.us")
        val resolvedName = gatewayOps.resolveDisplayName(jid).ifBlank { existing?.customTitle.orEmpty() }
        val resolvedPhone = if (isGroup) {
            ""
        } else {
            SilentInboxLogic.formatInternationalPhone(
                gatewayOps.resolvePhoneNumber(jid).ifBlank { jid }
            ).ifBlank { existing?.chatPhone.orEmpty() }
        }
        val resolvedBio = gatewayOps.resolveBio(jid).ifBlank { existing?.chatBio.orEmpty() }
        val existingAvatar = existing?.avatarPath.orEmpty().takeIf { path ->
            path.isNotBlank() && File(path).let { it.exists() && it.length() > 0L }
        }.orEmpty()

        val meta = SilentChatMetaEntity(
            chatJid = jid,
            customTitle = resolvedName,
            chatPhone = resolvedPhone,
            chatBio = resolvedBio,
            avatarPath = existingAvatar,
            isGroup = isGroup,
            isPinned = existing?.isPinned ?: false,
            pinnedAt = existing?.pinnedAt ?: 0L,
            createdAt = existing?.createdAt ?: System.currentTimeMillis()
        )
        upsertMeta(meta)
        val fetchedAvatar = runCatching { ensureChatAvatar(jid, forceRefresh = false) }.getOrDefault("")
        Result.success(if (fetchedAvatar.isNotBlank()) meta.copy(avatarPath = fetchedAvatar) else meta)
    }

    /** Fetches synced WhatsApp contacts enriched with any locally cached profile picture paths. */
    suspend fun getSyncedContacts(): List<WaContactItem> = withContext(Dispatchers.IO) {
        val contacts = gatewayOps.fetchContacts()
        if (contacts.isEmpty()) return@withContext emptyList()
        val metaByJid = (metaDao?.getAll() ?: fallbackMetaFlow.value.values.toList())
            .associateBy { it.chatJid }
        contacts.map { contact ->
            val cachedMetaPath = metaByJid[contact.jid]?.avatarPath.orEmpty()
            val validPath = cachedMetaPath.takeIf {
                it.isNotBlank() && File(it).let { f -> f.exists() && f.length() > 0L }
            } ?: avatarFileFor(contact.jid).takeIf { it.exists() && it.length() > 0L }?.absolutePath.orEmpty()
            contact.copy(avatarPath = validPath)
        }
    }

    /** Ensures the profile/group picture for [chatJid] is cached locally without emitting read receipts. */
    suspend fun ensureChatAvatar(chatJid: String, forceRefresh: Boolean = false): String = withContext(Dispatchers.IO) {
        if (chatJid.isBlank() || SilentInboxLogic.isIgnoredSystemJid(chatJid)) return@withContext ""
        val existing = getMeta(chatJid)
        val currentPath = existing?.avatarPath.orEmpty()
        if (!forceRefresh && currentPath.isNotBlank() && File(currentPath).let { it.exists() && it.length() > 0L }) {
            return@withContext currentPath
        }
        val targetFile = avatarFileFor(chatJid)
        if (!forceRefresh && targetFile.exists() && targetFile.length() > 0L) {
            saveAvatarPathToMeta(chatJid, targetFile.absolutePath, existing)
            return@withContext targetFile.absolutePath
        }
        if (!gatewayOps.isGatewayConnected) return@withContext currentPath

        val dl = gatewayOps.downloadProfilePicture(chatJid, targetFile, preview = true)
        val savedPath = dl.getOrNull().orEmpty()
        if (savedPath.isNotBlank() && File(savedPath).let { it.exists() && it.length() > 0L }) {
            saveAvatarPathToMeta(chatJid, savedPath, existing)
            return@withContext savedPath
        }
        currentPath
    }

    private fun avatarFileFor(chatJid: String): File {
        val safe = chatJid.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(80).ifBlank { "avatar" }
        return File(avatarDir, "$safe.jpg")
    }

    private suspend fun saveAvatarPathToMeta(
        chatJid: String,
        avatarPath: String,
        existingMeta: SilentChatMetaEntity?
    ) {
        if (existingMeta != null) {
            if (metaDao != null) {
                metaDao.updateAvatarPath(chatJid, avatarPath)
            } else {
                fallbackMetaFlow.value = fallbackMetaFlow.value + (chatJid to existingMeta.copy(avatarPath = avatarPath))
            }
        } else {
            val isGroup = chatJid.endsWith("@g.us")
            upsertMeta(
                SilentChatMetaEntity(
                    chatJid = chatJid,
                    avatarPath = avatarPath,
                    isGroup = isGroup
                )
            )
        }
    }

    suspend fun setChatPinned(chatJid: String, pinned: Boolean) {
        if (chatJid.isBlank() || SilentInboxLogic.isIgnoredSystemJid(chatJid)) return
        val existing = getMeta(chatJid)
        val updated = (existing ?: SilentChatMetaEntity(
            chatJid = chatJid,
            isGroup = chatJid.endsWith("@g.us")
        )).copy(
            isPinned = pinned,
            pinnedAt = if (pinned) System.currentTimeMillis() else 0L
        )
        upsertMeta(updated)
    }

    suspend fun setChatsPinned(chatJids: Collection<String>, pinned: Boolean) {
        val baseTime = System.currentTimeMillis()
        chatJids.forEachIndexed { idx, jid ->
            if (jid.isNotBlank() && !SilentInboxLogic.isIgnoredSystemJid(jid)) {
                val existing = getMeta(jid)
                val updated = (existing ?: SilentChatMetaEntity(
                    chatJid = jid,
                    isGroup = jid.endsWith("@g.us")
                )).copy(
                    isPinned = pinned,
                    pinnedAt = if (pinned) baseTime + idx else 0L
                )
                upsertMeta(updated)
            }
        }
    }

    private suspend fun getMeta(chatJid: String): SilentChatMetaEntity? {
        return if (metaDao != null) {
            metaDao.getByChatJid(chatJid)
        } else {
            fallbackMetaFlow.value[chatJid]
        }
    }

    private suspend fun upsertMeta(meta: SilentChatMetaEntity) {
        if (metaDao != null) {
            metaDao.upsert(meta)
        } else {
            fallbackMetaFlow.value = fallbackMetaFlow.value + (meta.chatJid to meta)
        }
    }

    /**
     * Marks a conversation as read ONLY inside this app's local database.
     * Never calls WhatsApp markRead — sender still sees no blue tick.
     */
    suspend fun markChatReadLocally(chatJid: String) {
        if (chatJid.isBlank()) return
        dao.markChatReadLocally(chatJid)
    }

    suspend fun markChatsReadLocally(chatJids: List<String>) {
        if (chatJids.isEmpty()) return
        dao.markChatsReadLocally(chatJids)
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
        val meta = metaDao?.getAll() ?: fallbackMetaFlow.value.values.toList()
        return SilentInboxLogic.buildSummaries(recent, meta)
    }

    /** One-shot snapshot of locally unread incoming messages for a chat (used by Silent notifications). */
    suspend fun getUnreadMessagesForChat(chatJid: String): List<SilentMessageEntity> {
        if (chatJid.isBlank()) return emptyList()
        return dao.getUnreadMessagesForChat(chatJid)
    }

    /**
     * Downloads and decrypts a media attachment to the user's configured storage location
     * using streaming Go -> disk transfer and in-flight deduplication without sending blue ticks.
     * Returns the saved file path or `content://` URI string.
     */
    suspend fun downloadMediaLocally(message: SilentMessageEntity): Result<String> =
        withContext(Dispatchers.IO) {
            if (message.localMediaPath.isNotBlank() && mediaStore.isAvailable(message.localMediaPath)) {
                return@withContext Result.success(message.localMediaPath)
            }

            // Deduplicate concurrent download attempts for the same messageId
            val newDeferred = CompletableDeferred<Result<String>>()
            val existingDeferred = inFlightDownloads.putIfAbsent(message.id, newDeferred)
            if (existingDeferred != null) {
                return@withContext existingDeferred.await()
            }

            try {
                val payload = loadPendingPayload(message.id)
                if (payload == null) {
                    val fail = Result.failure<String>(
                        IllegalStateException("Payload media tidak ditemukan untuk diunduh ulang.")
                    )
                    newDeferred.complete(fail)
                    return@withContext fail
                }

                val fileName = SilentInboxLogic.buildSafeFileName(
                    messageId = message.id,
                    mediaType = message.mediaType,
                    mimeType = message.mimeType,
                    originalFileName = message.fileName
                )

                val directTarget = mediaStore.directTargetFileIfSupported(fileName)
                val savedResult: Result<String> = if (directTarget != null) {
                    val dlRes = gatewayOps.downloadMediaToFile(payload, directTarget)
                    if (dlRes.isSuccess && directTarget.exists() && directTarget.length() > 0L) {
                        Result.success(directTarget.absolutePath)
                    } else {
                        Result.failure(dlRes.exceptionOrNull() ?: IllegalStateException("Gagal mengunduh media."))
                    }
                } else {
                    val tempDir = File(mediaDir, ".tmp").apply { mkdirs() }
                    val tempFile = File(tempDir, "${UUID.randomUUID()}_$fileName")
                    try {
                        val dlRes = gatewayOps.downloadMediaToFile(payload, tempFile)
                        if (dlRes.isFailure || !tempFile.exists() || tempFile.length() == 0L) {
                            Result.failure(dlRes.exceptionOrNull() ?: IllegalStateException("Gagal mengunduh media."))
                        } else {
                            mediaStore.saveFromTempFile(
                                tempFile = tempFile,
                                fileName = fileName,
                                mimeType = message.mimeType,
                                mediaType = message.mediaType
                            )
                        }
                    } finally {
                        runCatching { tempFile.delete() }
                    }
                }

                if (savedResult.isSuccess) {
                    val savedPath = savedResult.getOrThrow()
                    dao.updateLocalMediaPath(message.id, savedPath)
                    clearPendingPayload(message.id)
                }
                newDeferred.complete(savedResult)
                savedResult
            } catch (e: Exception) {
                val fail = Result.failure<String>(e)
                newDeferred.complete(fail)
                fail
            } finally {
                inFlightDownloads.remove(message.id, newDeferred)
            }
        }

    /**
     * Exports a View-Once, Sticker, or media attachment permanently to the public Downloads/SAF folder
     * without emitting any read or view-once opened receipt.
     */
    suspend fun exportMediaToDownloads(message: SilentMessageEntity): Result<String> = withContext(Dispatchers.IO) {
        val sourcePath = if (message.localMediaPath.isNotBlank() && isMediaLocallyAvailable(message.localMediaPath)) {
            message.localMediaPath
        } else {
            val dl = downloadMediaLocally(message)
            if (dl.isFailure) return@withContext dl
            dl.getOrThrow()
        }
        val fileName = SilentInboxLogic.buildSafeFileName(
            messageId = message.id,
            mediaType = message.mediaType,
            mimeType = message.mimeType,
            originalFileName = message.fileName
        )
        mediaStore.exportToDownloads(
            sourcePathOrUri = sourcePath,
            fileName = fileName,
            mimeType = message.mimeType,
            mediaType = message.mediaType
        )
    }

    /**
     * Flushes any withheld read receipts for [chatJid] when sending a message/media/reaction,
     * restoring normal read behavior for that chat.
     */
    private suspend fun restoreReadReceiptsBeforeSend(chatJid: String) {
        val pending = dao.getPendingReadReceipts(chatJid)
        for (msg in pending) {
            gatewayOps.markReadExplicit(
                chat = chatJid,
                sender = msg.senderJid,
                messageId = msg.whatsappMessageId
            )
        }
        if (pending.isNotEmpty()) {
            dao.markReadReceiptsSent(chatJid)
        }
        dao.markChatReadLocally(chatJid)
    }

    /**
     * Sends a reply (or quoted reply) from the Silent Reader and restores normal WhatsApp read
     * behavior for this chat.
     */
    suspend fun replyAndRestoreReadReceipts(
        chatJid: String,
        replyText: String,
        replyTo: SilentMessageEntity? = null
    ): Result<Unit> {
        val trimmed = replyText.trim()
        if (chatJid.isBlank()) {
            return Result.failure(IllegalArgumentException("Tujuan percakapan tidak valid."))
        }
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Pesan tidak boleh kosong."))
        }
        if (!gatewayOps.isGatewayConnected) {
            return Result.failure(IllegalStateException("WhatsApp Gateway belum terhubung. Hubungkan dulu untuk mengirim pesan."))
        }

        restoreReadReceiptsBeforeSend(chatJid)

        val quotedId = replyTo?.whatsappMessageId.orEmpty()
        val quotedParticipant = replyTo?.senderJid.orEmpty()
        val quotedPreview = replyTo?.let {
            it.content.ifBlank { SilentInboxLogic.formatMessagePreview(it) }
        }.orEmpty()

        val sendResult = if (quotedId.isNotBlank()) {
            gatewayOps.sendTextReply(
                target = chatJid,
                text = trimmed,
                quotedMsgId = quotedId,
                quotedParticipant = quotedParticipant,
                quotedText = quotedPreview
            )
        } else {
            gatewayOps.sendText(chatJid, trimmed)
        }
        if (sendResult.isFailure) {
            return Result.failure(
                sendResult.exceptionOrNull() ?: IllegalStateException("Gagal mengirim pesan ke WhatsApp.")
            )
        }

        val sentId = sendResult.getOrDefault("").ifBlank { UUID.randomUUID().toString() }
        persistOutgoingEntity(
            chatJid = chatJid,
            sentId = sentId,
            content = trimmed,
            mediaType = SilentMessageEntity.MEDIA_TYPE_TEXT,
            mimeType = "",
            fileName = "",
            localMediaPath = "",
            replyToMessageId = quotedId,
            replyToSender = quotedParticipant,
            replyToPreview = quotedPreview
        )
        return Result.success(Unit)
    }

    /**
     * Sends (or removes) an emoji reaction to [message] on WhatsApp and updates the local row,
     * restoring normal read receipts for this chat.
     */
    suspend fun sendReactionAndRestoreReadReceipts(
        message: SilentMessageEntity,
        emoji: String
    ): Result<Unit> {
        val targetMsgId = message.whatsappMessageId
        if (targetMsgId.isBlank()) {
            return Result.failure(IllegalArgumentException("Pesan ini tidak memiliki ID WhatsApp untuk reaksi."))
        }
        if (!gatewayOps.isGatewayConnected) {
            return Result.failure(IllegalStateException("WhatsApp Gateway belum terhubung."))
        }

        restoreReadReceiptsBeforeSend(message.chatJid)

        val existingMine = SilentInboxLogic.parseReactions(message.reactionsJson)
            .firstOrNull { it.sender.equals("Me", ignoreCase = true) }
        val effectiveEmoji = if (existingMine?.emoji == emoji) "" else emoji

        val senderTarget = if (message.isOutgoing) "Me" else message.senderJid
        val res = gatewayOps.sendReaction(
            chat = message.chatJid,
            sender = senderTarget,
            targetMsgId = targetMsgId,
            emoji = effectiveEmoji
        )
        if (res.isFailure) {
            return Result.failure(res.exceptionOrNull() ?: IllegalStateException("Gagal mengirim reaksi."))
        }

        val updatedJson = SilentInboxLogic.applyReaction(
            existingJson = message.reactionsJson,
            sender = "Me",
            emoji = effectiveEmoji,
            timestampMs = System.currentTimeMillis()
        )
        dao.updateReactions(message.id, updatedJson)
        return Result.success(Unit)
    }

    /**
     * Sends media (image, video, audio/voice note, or document) to [chatJid], restores
     * read receipts for that chat, and saves a local copy so it renders/plays immediately inside the app.
     */
    suspend fun sendMediaAndRestoreReadReceipts(
        chatJid: String,
        mediaType: String,
        bytes: ByteArray,
        mimeType: String,
        fileName: String,
        caption: String = "",
        voiceNote: Boolean = false
    ): Result<SilentMessageEntity> {
        if (chatJid.isBlank()) {
            return Result.failure(IllegalArgumentException("Tujuan percakapan tidak valid."))
        }
        if (bytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("File media kosong atau gagal dibaca."))
        }
        if (!gatewayOps.isGatewayConnected) {
            return Result.failure(IllegalStateException("WhatsApp Gateway belum terhubung. Hubungkan dulu untuk mengirim media."))
        }

        restoreReadReceiptsBeforeSend(chatJid)

        val cleanCaption = caption.trim()
        val sendResult = when (mediaType) {
            SilentMessageEntity.MEDIA_TYPE_IMAGE ->
                gatewayOps.sendImage(chatJid, bytes, mimeType.ifBlank { "image/jpeg" }, cleanCaption)
            SilentMessageEntity.MEDIA_TYPE_VIDEO ->
                gatewayOps.sendVideo(chatJid, bytes, mimeType.ifBlank { "video/mp4" }, cleanCaption)
            SilentMessageEntity.MEDIA_TYPE_AUDIO ->
                gatewayOps.sendAudio(chatJid, bytes, mimeType.ifBlank { "audio/ogg" }, voiceNote)
            else ->
                gatewayOps.sendDocument(
                    chatJid,
                    bytes,
                    mimeType.ifBlank { "application/octet-stream" },
                    fileName.ifBlank { "dokumen" }
                )
        }
        if (sendResult.isFailure) {
            return Result.failure(
                sendResult.exceptionOrNull() ?: IllegalStateException("Gagal mengirim media ke WhatsApp.")
            )
        }

        val sentId = sendResult.getOrDefault("").ifBlank { UUID.randomUUID().toString() }
        val safeName = SilentInboxLogic.buildSafeFileName(
            messageId = sentId,
            mediaType = mediaType,
            mimeType = mimeType,
            originalFileName = fileName
        )
        val localCopy = mediaStore.saveBytes(bytes, safeName, mimeType, mediaType).getOrDefault("")
        val saved = persistOutgoingEntity(
            chatJid = chatJid,
            sentId = sentId,
            content = cleanCaption,
            mediaType = mediaType,
            mimeType = mimeType,
            fileName = fileName,
            localMediaPath = localCopy
        )
        return Result.success(saved)
    }

    private suspend fun persistOutgoingEntity(
        chatJid: String,
        sentId: String,
        content: String,
        mediaType: String,
        mimeType: String,
        fileName: String,
        localMediaPath: String,
        replyToMessageId: String = "",
        replyToSender: String = "",
        replyToPreview: String = ""
    ): SilentMessageEntity {
        val isGroupChat = chatJid.endsWith("@g.us")
        val existingMeta = getMeta(chatJid)
        val resolvedChatName = gatewayOps.resolveDisplayName(chatJid)
            .ifBlank { existingMeta?.customTitle.orEmpty() }
        val resolvedChatPhone = if (isGroupChat) {
            ""
        } else {
            SilentInboxLogic.formatInternationalPhone(
                gatewayOps.resolvePhoneNumber(chatJid).ifBlank { chatJid }
            ).ifBlank { existingMeta?.chatPhone.orEmpty() }
        }
        val resolvedChatBio = gatewayOps.resolveBio(chatJid)
            .ifBlank { existingMeta?.chatBio.orEmpty() }

        val entity = SilentMessageEntity(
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
            content = content,
            mediaType = mediaType,
            mimeType = mimeType,
            fileName = fileName,
            localMediaPath = localMediaPath,
            isOutgoing = true,
            isReadLocally = true,
            readReceiptSent = true,
            replyToMessageId = replyToMessageId,
            replyToSender = replyToSender,
            replyToPreview = replyToPreview,
            timestamp = System.currentTimeMillis()
        )
        dao.insert(entity)
        return entity
    }

    suspend fun deleteChat(chatJid: String) {
        dao.deleteChat(chatJid)
        metaDao?.deleteByChatJid(chatJid)
        fallbackMetaFlow.value = fallbackMetaFlow.value - chatJid
    }

    suspend fun deleteChats(chatJids: List<String>) {
        if (chatJids.isEmpty()) return
        dao.deleteChats(chatJids)
        metaDao?.deleteByChatJids(chatJids)
        fallbackMetaFlow.value = fallbackMetaFlow.value - chatJids.toSet()
    }

    suspend fun clearAll() {
        pendingMediaPayloads.clear()
        runCatching { pendingPayloadDir.deleteRecursively() }
        runCatching { avatarDir.deleteRecursively() }
        dao.clearAll()
        metaDao?.clearAll()
        fallbackMetaFlow.value = emptyMap()
    }
}
