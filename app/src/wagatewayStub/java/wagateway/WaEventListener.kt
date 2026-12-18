package wagateway

/**
 * Compile-only fallback stub used ONLY when `app/libs/wagateway.aar` is absent.
 * Excluded automatically whenever `app/libs/wagateway.aar` is present.
 */
interface WaEventListener {
    fun onQRCode(code: String)
    fun onPairingCode(code: String)
    fun onConnectionStatus(status: String)
    fun onMessage(
        sender: String,
        chat: String,
        isGroup: Boolean,
        text: String,
        messageId: String,
        timestamp: Long,
        replyToId: String,
        replyToSender: String,
        replyToPreview: String
    )
    fun onMedia(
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
    )
    fun onMessageRevoked(
        chat: String,
        sender: String,
        targetMessageId: String,
        isFromMe: Boolean,
        timestamp: Long
    )
    fun onMessageEdited(
        chat: String,
        sender: String,
        targetMessageId: String,
        newText: String,
        isFromMe: Boolean,
        timestamp: Long
    )
    fun onReaction(
        chat: String,
        sender: String,
        targetMessageId: String,
        emoji: String,
        isFromMe: Boolean,
        timestamp: Long
    )
    fun onCallEvent(
        caller: String,
        chat: String,
        isVideo: Boolean,
        isGroup: Boolean,
        status: String,
        callId: String,
        timestamp: Long
    )
}
