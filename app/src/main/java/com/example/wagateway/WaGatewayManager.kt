package com.example.wagateway

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import wagateway.Client
import wagateway.WaEventListener
import wagateway.Wagateway
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * The subset of the gateway used to push text back to WhatsApp. It exists as an
 * interface so the channel adapter (edit-the-placeholder logic) can be unit tested
 * without the native gateway.
 */
interface OutgoingMessageSender {
    /** Sends a message and returns its WhatsApp message ID. */
    suspend fun sendText(target: String, text: String): Result<String>

    /** Replaces the content of a message we already sent. */
    suspend fun editText(target: String, messageId: String, text: String): Result<Unit>
}

class WaGatewayManager private constructor(context: Context) :
    WaEventListener, OutgoingMessageSender, SilentGatewayOperations {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val silentPrefs = appContext.getSharedPreferences(SILENT_PREFS_NAME, Context.MODE_PRIVATE)

    private var client: Client? = null
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private val _connectionStatus = MutableStateFlow("Disconnected")
    val connectionStatus: StateFlow<String> = _connectionStatus.asStateFlow()

    private val _qrCode = MutableStateFlow<String?>(null)
    val qrCode: StateFlow<String?> = _qrCode.asStateFlow()

    private val _pairingCode = MutableStateFlow<String?>(null)
    val pairingCode: StateFlow<String?> = _pairingCode.asStateFlow()

    /**
     * True when a linked WhatsApp session is stored on this device. This survives app
     * restarts (it is read from the SQLite session store), so it is what the UI uses to
     * decide between "hubungkan ulang" and "tautkan perangkat".
     */
    private val _isLoggedIn = MutableStateFlow(false)
    val isLoggedIn: StateFlow<Boolean> = _isLoggedIn.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    override val isGatewayConnected: Boolean
        get() = client?.isConnected == true || _isConnected.value

    /**
     * Loaded synchronously from SharedPreferences BEFORE initClient/connect runs,
     * preventing any startup race where queued messages get auto-marked as read
     * before Room finishes loading AgentConfigEntity.
     */
    private val _isSilentMode = MutableStateFlow(
        silentPrefs.getBoolean(KEY_SILENT_MODE_ENABLED, false)
    )
    val isSilentMode: StateFlow<Boolean> = _isSilentMode.asStateFlow()

    fun setSilentMode(enabled: Boolean) {
        if (_isSilentMode.value == enabled) return
        _isSilentMode.value = enabled
        silentPrefs.edit().putBoolean(KEY_SILENT_MODE_ENABLED, enabled).apply()
        addLog(
            if (enabled) "Silent Read Mode AKTIF — read receipt (centang biru) & status mengetik ditahan."
            else "Silent Read Mode NONAKTIF — read receipt kembali normal untuk pesan baru."
        )
    }

    private val _messages = MutableStateFlow<List<WaMessage>>(emptyList())
    val messages: StateFlow<List<WaMessage>> = _messages.asStateFlow()

    /** Media messages (image/audio/video/document) received from WhatsApp. */
    private val _mediaMessages = MutableStateFlow<List<WaMediaMessage>>(emptyList())
    val mediaMessages: StateFlow<List<WaMediaMessage>> = _mediaMessages.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    private val messageListeners = java.util.concurrent.CopyOnWriteArrayList<IncomingMessageListener>()
    private val mediaListeners = java.util.concurrent.CopyOnWriteArrayList<IncomingMediaListener>()
    private val revokeListeners = java.util.concurrent.CopyOnWriteArrayList<IncomingRevokeListener>()
    private val editListeners = java.util.concurrent.CopyOnWriteArrayList<IncomingEditListener>()
    private val reactionListeners = java.util.concurrent.CopyOnWriteArrayList<IncomingReactionListener>()
    private val callListeners = java.util.concurrent.CopyOnWriteArrayList<IncomingCallListener>()

    fun addMessageListener(listener: IncomingMessageListener) {
        messageListeners.add(listener)
    }

    fun removeMessageListener(listener: IncomingMessageListener) {
        messageListeners.remove(listener)
    }

    fun addMediaListener(listener: IncomingMediaListener) {
        mediaListeners.add(listener)
    }

    fun removeMediaListener(listener: IncomingMediaListener) {
        mediaListeners.remove(listener)
    }

    fun addRevokeListener(listener: IncomingRevokeListener) {
        revokeListeners.add(listener)
    }

    fun removeRevokeListener(listener: IncomingRevokeListener) {
        revokeListeners.remove(listener)
    }

    fun addEditListener(listener: IncomingEditListener) {
        editListeners.add(listener)
    }

    fun removeEditListener(listener: IncomingEditListener) {
        editListeners.remove(listener)
    }

    fun addReactionListener(listener: IncomingReactionListener) {
        reactionListeners.add(listener)
    }

    fun removeReactionListener(listener: IncomingReactionListener) {
        reactionListeners.remove(listener)
    }

    fun addCallListener(listener: IncomingCallListener) {
        callListeners.add(listener)
    }

    fun removeCallListener(listener: IncomingCallListener) {
        callListeners.remove(listener)
    }

    init {
        scope.launch(Dispatchers.IO) {
            initClient()
        }
    }

    @Synchronized
    private fun initClient() {
        try {
            go.Seq.setContext(appContext)
            appContext.filesDir.mkdirs()
            // App-specific internal storage for SQLite session database
            val dbFile = File(appContext.filesDir, "wagateway.db")
            addLog("Initializing WhatsApp Gateway with DB: ${dbFile.name}")

            client = Wagateway.newClient(dbFile.absolutePath, this)
            refreshState()

            if (_isLoggedIn.value) {
                addLog("Sesi WhatsApp tersimpan ditemukan — menyambung ulang otomatis (tanpa QR).")
                connect()
            } else {
                addLog("Belum ada sesi tersimpan — perlu tautkan perangkat (QR / kode pairing).")
            }
        } catch (e: Throwable) {
            // Throwable, not Exception: a missing/incompatible native library raises
            // UnsatisfiedLinkError, and the app must degrade to an error state instead
            // of crashing at startup.
            addLog("Error initializing client: ${e.message}")
            _connectionStatus.value = "Init Error: ${e.message}"
        }
    }

    /** Re-reads session/connection state from the native client. */
    private fun refreshState() {
        val c = client ?: return
        _isLoggedIn.value = c.hasSession() || c.isLoggedIn
        _isConnected.value = c.isConnected
    }

    fun connect(reason: String = "manual") {
        scope.launch(Dispatchers.IO) {
            try {
                if (client == null) {
                    initClient()
                }
                addLog("Connecting to WhatsApp ($reason)...")
                _connectionStatus.value = "Connecting..."
                client?.connect()
                refreshState()
            } catch (e: Throwable) {
                addLog("Connection failed: ${e.message}")
                _connectionStatus.value = "Connection Error: ${e.message}"
            }
        }
    }

    fun disconnect() {
        scope.launch(Dispatchers.IO) {
            try {
                addLog("Disconnecting...")
                client?.disconnect()
                _isConnected.value = false
                _connectionStatus.value = "Disconnected"
                _qrCode.value = null
                _pairingCode.value = null
            } catch (e: Throwable) {
                addLog("Disconnect error: ${e.message}")
            }
        }
    }

    suspend fun requestPairingCode(phone: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (client == null) {
                initClient()
            }
            val c = client ?: return@withContext Result.failure(IllegalStateException("Gateway client not initialized"))
            addLog("Requesting pairing code for phone: $phone")
            _connectionStatus.value = "Requesting pairing code..."
            val code = c.pairPhone(phone)
            _pairingCode.value = code
            addLog("Pairing code received: $code")
            Result.success(code)
        } catch (e: Throwable) {
            addLog("Pairing code error: ${e.message}")
            _connectionStatus.value = "Code Error: ${e.message}"
            Result.failure(e)
        }
    }

    /**
     * Sends a text message. Returns the WhatsApp message ID, which can later be passed
     * to [editText] (used for the "sedang berpikir" placeholder).
     */
    override suspend fun sendText(target: String, text: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val c = client ?: return@withContext Result.failure(IllegalStateException("Gateway not initialized"))
            if (!c.isConnected) {
                return@withContext Result.failure(IllegalStateException("Gateway is not connected to WhatsApp"))
            }
            val messageId = c.sendText(target, text)
            addLog("Message sent to $target (length=${text.length}, id=$messageId)")

            val outgoing = WaMessage(
                id = messageId.ifBlank { UUID.randomUUID().toString() },
                sender = "Me (Gateway)",
                text = text,
                timestamp = System.currentTimeMillis() / 1000,
                isOutgoing = true
            )
            _messages.value = listOf(outgoing) + _messages.value
            Result.success(messageId)
        } catch (e: Throwable) {
            addLog("Failed to send message: ${e.message}")
            Result.failure(e)
        }
    }

    override suspend fun sendTextReply(
        target: String,
        text: String,
        quotedMsgId: String,
        quotedParticipant: String,
        quotedText: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val c = client ?: return@withContext Result.failure(IllegalStateException("Gateway not initialized"))
            if (!c.isConnected) {
                return@withContext Result.failure(IllegalStateException("Gateway is not connected to WhatsApp"))
            }
            val messageId = c.sendTextReply(target, text, quotedMsgId, quotedParticipant, quotedText)
            addLog("Quoted reply sent to $target (quoted=$quotedMsgId, id=$messageId)")

            val outgoing = WaMessage(
                id = messageId.ifBlank { UUID.randomUUID().toString() },
                sender = "Me (Gateway)",
                text = text,
                timestamp = System.currentTimeMillis() / 1000,
                isOutgoing = true,
                replyToId = quotedMsgId,
                replyToSender = quotedParticipant,
                replyToPreview = quotedText
            )
            _messages.value = listOf(outgoing) + _messages.value
            Result.success(messageId)
        } catch (e: Throwable) {
            addLog("Failed to send quoted reply: ${e.message}")
            Result.failure(e)
        }
    }

    override suspend fun sendReaction(
        chat: String,
        sender: String,
        targetMsgId: String,
        emoji: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val c = client ?: return@withContext Result.failure(IllegalStateException("Gateway not initialized"))
            if (!c.isConnected) {
                return@withContext Result.failure(IllegalStateException("Gateway is not connected to WhatsApp"))
            }
            c.sendReaction(chat, sender, targetMsgId, emoji)
            addLog("Reaction '${emoji.ifBlank { "removed" }}' sent to $chat on $targetMsgId")
            Result.success(Unit)
        } catch (e: Throwable) {
            addLog("Failed to send reaction: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * Replaces the content of a message this device already sent. WhatsApp only allows
     * this for a limited time window after sending, so callers must treat a failure as
     * "fall back to sending a new message".
     */
    override suspend fun editText(target: String, messageId: String, text: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val c = client ?: return@withContext Result.failure(IllegalStateException("Gateway not initialized"))
                c.editText(target, messageId, text)
                Result.success(Unit)
            } catch (e: Throwable) {
                addLog("Failed to edit message $messageId: ${e.message}")
                Result.failure(e)
            }
        }

    /**
     * Sends a picture. caption may be empty. Returns the WhatsApp message ID.
     */
    override suspend fun sendImage(target: String, data: ByteArray, mimetype: String, caption: String): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val c = client ?: return@withContext Result.failure(IllegalStateException("Gateway not initialized"))
                if (!c.isConnected) {
                    return@withContext Result.failure(IllegalStateException("Gateway is not connected to WhatsApp"))
                }
                val messageId = c.sendImage(target, data, mimetype, caption)
                addLog("Image sent to $target (${data.size} B)")
                Result.success(messageId)
            } catch (e: Throwable) {
                addLog("Failed to send image: ${e.message}")
                Result.failure(e)
            }
        }

    /** Sends a document file. Returns the WhatsApp message ID. */
    override suspend fun sendDocument(target: String, data: ByteArray, mimetype: String, filename: String): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val c = client ?: return@withContext Result.failure(IllegalStateException("Gateway not initialized"))
                if (!c.isConnected) {
                    return@withContext Result.failure(IllegalStateException("Gateway is not connected to WhatsApp"))
                }
                val messageId = c.sendDocument(target, data, mimetype, filename)
                addLog("Document sent to $target (${data.size} B)")
                Result.success(messageId)
            } catch (e: Throwable) {
                addLog("Failed to send document: ${e.message}")
                Result.failure(e)
            }
        }

    /** Sends an audio clip (voice note when voiceNote = true). Returns the message ID. */
    override suspend fun sendAudio(target: String, data: ByteArray, mimetype: String, voiceNote: Boolean): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val c = client ?: return@withContext Result.failure(IllegalStateException("Gateway not initialized"))
                if (!c.isConnected) {
                    return@withContext Result.failure(IllegalStateException("Gateway is not connected to WhatsApp"))
                }
                val messageId = c.sendAudio(target, data, mimetype, voiceNote)
                addLog("Audio sent to $target (${data.size} B)")
                Result.success(messageId)
            } catch (e: Throwable) {
                addLog("Failed to send audio: ${e.message}")
                Result.failure(e)
            }
        }

    /** Sends a video clip. caption may be empty. Returns the message ID. */
    override suspend fun sendVideo(target: String, data: ByteArray, mimetype: String, caption: String): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val c = client ?: return@withContext Result.failure(IllegalStateException("Gateway not initialized"))
                if (!c.isConnected) {
                    return@withContext Result.failure(IllegalStateException("Gateway is not connected to WhatsApp"))
                }
                val messageId = c.sendVideo(target, data, mimetype, caption)
                addLog("Video sent to $target (${data.size} B)")
                Result.success(messageId)
            } catch (e: Throwable) {
                addLog("Failed to send video: ${e.message}")
                Result.failure(e)
            }
        }

    /**
     * Downloads and decrypts a received media payload (the bytes delivered to
     * [IncomingMediaListener]). Returns the raw file bytes.
     */
    override suspend fun downloadMedia(payload: ByteArray): Result<ByteArray> = withContext(Dispatchers.IO) {
        try {
            val c = client ?: return@withContext Result.failure(IllegalStateException("Gateway not initialized"))
            Result.success(c.downloadMedia(payload))
        } catch (e: Throwable) {
            addLog("Failed to download media: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * Streams and decrypts a received media payload directly to [destFile] to avoid
     * copying large buffers across the JNI boundary.
     */
    override suspend fun downloadMediaToFile(payload: ByteArray, destFile: File): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val c = client ?: return@withContext Result.failure(IllegalStateException("Gateway not initialized"))
                c.downloadMediaToFile(payload, destFile.absolutePath)
                Result.success(Unit)
            } catch (e: Throwable) {
                addLog("Failed to stream media to file: ${e.message}")
                Result.failure(e)
            }
        }

    /**
     * Resolves a human-readable contact name (saved WhatsApp name or PushName) or group subject
     * using the native gateway's local cache/store without sending any read receipt.
     */
    override suspend fun resolveDisplayName(jid: String): String = withContext(Dispatchers.IO) {
        if (jid.isBlank()) return@withContext ""
        try {
            client?.getDisplayName(jid)?.trim().orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    /**
     * Resolves international phone digits (e.g. "628123456789") for a user JID or LID
     * via whatsmeow's local LID->PN store without sending any read receipt.
     */
    override suspend fun resolvePhoneNumber(jid: String): String = withContext(Dispatchers.IO) {
        if (jid.isBlank()) return@withContext ""
        try {
            client?.resolvePhone(jid)?.trim().orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    /**
     * Fetches the contact's WhatsApp About/Bio ("Status") or group description ("Topic")
     * via read-only metadata lookup without sending any read receipt.
     */
    override suspend fun resolveBio(jid: String): String = withContext(Dispatchers.IO) {
        if (jid.isBlank()) return@withContext ""
        try {
            client?.getBio(jid)?.trim().orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    /**
     * Returns synced WhatsApp contacts from whatsmeow's local Contacts store without emitting
     * any read receipts or presence updates.
     */
    override suspend fun fetchContacts(): List<WaContactItem> = withContext(Dispatchers.IO) {
        try {
            val raw = client?.getContactsJSON().orEmpty()
            SilentInboxLogic.parseContactsJson(raw)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * Downloads and caches a WhatsApp contact or group profile picture into [destFile].
     * Returns the resulting local path (or "" if no picture is available).
     */
    override suspend fun downloadProfilePicture(
        jid: String,
        destFile: File,
        preview: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        if (jid.isBlank()) return@withContext Result.success("")
        try {
            val c = client ?: return@withContext Result.failure(IllegalStateException("Gateway not initialized"))
            if (!c.isConnected) {
                return@withContext Result.failure(IllegalStateException("Gateway is not connected"))
            }
            destFile.parentFile?.mkdirs()
            val savedPath = c.downloadProfilePicture(jid, destFile.absolutePath, preview).orEmpty()
            Result.success(savedPath)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /** Sends a read receipt (centang biru) for an incoming message when Silent Mode is OFF. */
    suspend fun markRead(chat: String, sender: String, messageId: String): Result<Unit> {
        if (_isSilentMode.value) {
            return Result.success(Unit)
        }
        return markReadExplicit(chat, sender, messageId)
    }

    /**
     * Explicitly sends a WhatsApp read receipt (centang biru) even while Silent Mode is ON.
     * Used exclusively when the user chooses to reply to a conversation from Silent Reader
     * so that conversation transitions back to normal read state.
     */
    override suspend fun markReadExplicit(chat: String, sender: String, messageId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val c = client ?: return@withContext Result.failure(IllegalStateException("Gateway not initialized"))
                if (!c.isConnected) {
                    return@withContext Result.failure(IllegalStateException("Gateway is not connected"))
                }
                c.markRead(chat, sender, messageId)
                Result.success(Unit)
            } catch (e: Throwable) {
                Result.failure(e)
            }
        }

    /** Shows or clears the "typing..." indicator in a chat. Suppressed while Silent Mode is active. */
    fun setTyping(chat: String, typing: Boolean) {
        if (_isSilentMode.value && typing) return
        scope.launch(Dispatchers.IO) {
            try {
                val c = client ?: return@launch
                if (!c.isConnected) return@launch
                c.setTyping(chat, typing)
            } catch (e: Throwable) {
                addLog("Typing indicator error: ${e.message}")
            }
        }
    }

    /** Unlinks the WhatsApp session so a device can be paired again from scratch. */
    fun resetSession() {
        scope.launch(Dispatchers.IO) {
            try {
                addLog("Unlinking stored WhatsApp session...")
                client?.resetSession()
                _isLoggedIn.value = false
                _isConnected.value = false
                _qrCode.value = null
                _pairingCode.value = null
                _connectionStatus.value = "Logged out"
                addLog("Sesi dihapus. Tautkan ulang dengan QR atau kode pairing.")
            } catch (e: Throwable) {
                addLog("Reset session error: ${e.message}")
            }
        }
    }

    fun logout() {
        scope.launch(Dispatchers.IO) {
            try {
                addLog("Logging out session...")
                client?.logout()
                _isLoggedIn.value = false
                _isConnected.value = false
                _qrCode.value = null
                _pairingCode.value = null
                _connectionStatus.value = "Logged out"
            } catch (e: Throwable) {
                addLog("Logout error: ${e.message}")
            }
        }
    }

    private fun addLog(message: String) {
        val entry = "[${timeFormat.format(Date())}] $message"
        _logs.value = listOf(entry) + _logs.value.take(99)
    }

    // Callbacks from Go WaEventListener interface
    override fun onQRCode(code: String) {
        scope.launch {
            _qrCode.value = code
            _isLoggedIn.value = false
            addLog("New QR code received for pairing")
        }
    }

    override fun onPairingCode(code: String) {
        scope.launch {
            _pairingCode.value = code
            _isLoggedIn.value = false
            addLog("Received pairing code")
        }
    }

    override fun onConnectionStatus(status: String) {
        scope.launch {
            _connectionStatus.value = status
            refreshState()
            if (status == "Connected") {
                _qrCode.value = null
                _pairingCode.value = null
            }
            addLog("Status updated: $status")
        }
    }

    override fun onMessage(
        sender: String,
        chat: String,
        isGroup: Boolean,
        text: String,
        messageId: String,
        timestamp: Long,
        replyToId: String,
        replyToSender: String,
        replyToPreview: String
    ) {
        if (SilentInboxLogic.isIgnoredSystemJid(chat) || SilentInboxLogic.isIgnoredSystemJid(sender)) {
            return
        }
        scope.launch {
            val msg = WaMessage(
                id = messageId.ifBlank { UUID.randomUUID().toString() },
                sender = sender,
                text = text,
                timestamp = timestamp,
                isOutgoing = false,
                replyToId = replyToId,
                replyToSender = replyToSender,
                replyToPreview = replyToPreview
            )
            _messages.value = listOf(msg) + _messages.value
            addLog("Received message from $sender${if (isGroup) " in group $chat" else ""}")

            // Mark as read only when Silent Read Mode is OFF.
            // When Silent Mode is ON, read receipts (centang biru) are withheld until the user replies.
            if (messageId.isNotBlank() && !_isSilentMode.value) {
                markReadExplicit(chat.ifBlank { sender }, sender, messageId)
                    .onFailure { addLog("Read receipt failed for $messageId: ${it.message}") }
            }

            for (listener in messageListeners) {
                try {
                    listener(sender, chat, isGroup, text, messageId, timestamp, replyToId, replyToSender, replyToPreview)
                } catch (e: Throwable) {
                    addLog("Error in message listener: ${e.message}")
                }
            }
        }
    }

    override fun onMedia(
        sender: String,
        chat: String,
        isGroup: Boolean,
        mediaType: String,
        mimetype: String,
        caption: String,
        filename: String,
        messageId: String,
        timestamp: Long,
        isViewOnce: Boolean,
        replyToId: String,
        replyToSender: String,
        replyToPreview: String,
        payload: ByteArray
    ) {
        if (SilentInboxLogic.isIgnoredSystemJid(chat) || SilentInboxLogic.isIgnoredSystemJid(sender)) {
            return
        }
        scope.launch {
            val media = WaMediaMessage(
                sender = sender,
                chat = chat.ifBlank { sender },
                isGroup = isGroup,
                mediaType = mediaType,
                mimetype = mimetype,
                caption = caption,
                filename = filename,
                messageId = messageId,
                timestamp = timestamp,
                payload = payload,
                isViewOnce = isViewOnce,
                replyToId = replyToId,
                replyToSender = replyToSender,
                replyToPreview = replyToPreview
            )
            _mediaMessages.value = listOf(media) + _mediaMessages.value.take(49)
            addLog(
                "Received ${if (isViewOnce) "view-once " else ""}$mediaType media from $sender (${payload.size} B protobuf)"
            )

            if (messageId.isNotBlank() && !_isSilentMode.value) {
                markReadExplicit(media.chat, sender, messageId)
                    .onFailure { addLog("Read receipt failed for media $messageId: ${it.message}") }
            }

            for (listener in mediaListeners) {
                try {
                    listener(media)
                } catch (e: Throwable) {
                    addLog("Error in media listener: ${e.message}")
                }
            }
        }
    }

    override fun onMessageRevoked(
        chat: String,
        sender: String,
        targetMessageId: String,
        isFromMe: Boolean,
        timestamp: Long
    ) {
        if (SilentInboxLogic.isIgnoredSystemJid(chat) || SilentInboxLogic.isIgnoredSystemJid(sender)) return
        scope.launch {
            addLog("Message revoked in $chat (id=$targetMessageId)")
            for (listener in revokeListeners) {
                try {
                    listener(chat, sender, targetMessageId, isFromMe, timestamp)
                } catch (e: Throwable) {
                    addLog("Error in revoke listener: ${e.message}")
                }
            }
        }
    }

    override fun onMessageEdited(
        chat: String,
        sender: String,
        targetMessageId: String,
        newText: String,
        isFromMe: Boolean,
        timestamp: Long
    ) {
        if (SilentInboxLogic.isIgnoredSystemJid(chat) || SilentInboxLogic.isIgnoredSystemJid(sender)) return
        scope.launch {
            addLog("Message edited in $chat (id=$targetMessageId)")
            for (listener in editListeners) {
                try {
                    listener(chat, sender, targetMessageId, newText, isFromMe, timestamp)
                } catch (e: Throwable) {
                    addLog("Error in edit listener: ${e.message}")
                }
            }
        }
    }

    override fun onReaction(
        chat: String,
        sender: String,
        targetMessageId: String,
        emoji: String,
        isFromMe: Boolean,
        timestamp: Long
    ) {
        if (SilentInboxLogic.isIgnoredSystemJid(chat) || SilentInboxLogic.isIgnoredSystemJid(sender)) return
        scope.launch {
            addLog("Reaction '$emoji' in $chat on $targetMessageId")
            for (listener in reactionListeners) {
                try {
                    listener(chat, sender, targetMessageId, emoji, isFromMe, timestamp)
                } catch (e: Throwable) {
                    addLog("Error in reaction listener: ${e.message}")
                }
            }
        }
    }

    override fun onCallEvent(
        caller: String,
        chat: String,
        isVideo: Boolean,
        isGroup: Boolean,
        status: String,
        callId: String,
        timestamp: Long
    ) {
        if (SilentInboxLogic.isIgnoredSystemJid(chat) || SilentInboxLogic.isIgnoredSystemJid(caller)) return
        scope.launch {
            addLog("Call event [$status] ${if (isVideo) "video" else "voice"} from $caller (id=$callId)")
            for (listener in callListeners) {
                try {
                    listener(caller, chat, isVideo, isGroup, status, callId, timestamp)
                } catch (e: Throwable) {
                    addLog("Error in call listener: ${e.message}")
                }
            }
        }
    }

    companion object {
        private const val SILENT_PREFS_NAME = "wa_gateway_silent_prefs"
        private const val KEY_SILENT_MODE_ENABLED = "silent_mode_enabled"

        @Volatile
        private var instance: WaGatewayManager? = null

        fun getInstance(context: Context): WaGatewayManager {
            return instance ?: synchronized(this) {
                instance ?: WaGatewayManager(context).also { instance = it }
            }
        }
    }
}

/**
 * Callback contract for incoming WhatsApp media messages (image/audio/video/document/sticker).
 * The payload can be downloaded via [WaGatewayManager.downloadMedia].
 */
typealias IncomingMediaListener = (media: WaMediaMessage) -> Unit

/**
 * Callback contract for incoming WhatsApp text messages (including quoted reply metadata).
 */
typealias IncomingMessageListener = (
    sender: String,
    chat: String,
    isGroup: Boolean,
    text: String,
    messageId: String,
    timestamp: Long,
    replyToId: String,
    replyToSender: String,
    replyToPreview: String
) -> Unit

typealias IncomingRevokeListener = (
    chat: String,
    sender: String,
    targetMessageId: String,
    isFromMe: Boolean,
    timestamp: Long
) -> Unit

typealias IncomingEditListener = (
    chat: String,
    sender: String,
    targetMessageId: String,
    newText: String,
    isFromMe: Boolean,
    timestamp: Long
) -> Unit

typealias IncomingReactionListener = (
    chat: String,
    sender: String,
    targetMessageId: String,
    emoji: String,
    isFromMe: Boolean,
    timestamp: Long
) -> Unit

typealias IncomingCallListener = (
    caller: String,
    chat: String,
    isVideo: Boolean,
    isGroup: Boolean,
    status: String,
    callId: String,
    timestamp: Long
) -> Unit
