package wagateway

import java.util.UUID

/**
 * Compile-only fallback stub used ONLY when `app/libs/wagateway.aar` is absent.
 * Excluded automatically whenever `app/libs/wagateway.aar` is present (including CI).
 */
class Client(
    private val dbPath: String,
    private val listener: WaEventListener?
) {
    var isLoggedIn: Boolean = false
        private set

    var isConnected: Boolean = false
        private set

    fun hasSession(): Boolean = isLoggedIn

    fun connect() {
        if (isLoggedIn) {
            isConnected = true
            listener?.onConnectionStatus("Connected")
        } else {
            isConnected = false
            listener?.onConnectionStatus("Waiting for QR")
            listener?.onQRCode("2@wa_gateway_demo_pairing_code_${System.currentTimeMillis()}")
        }
    }

    fun disconnect() {
        isConnected = false
        listener?.onConnectionStatus("Disconnected")
    }

    fun pairPhone(phone: String): String {
        val code = "1234-5678"
        listener?.onConnectionStatus("Waiting for code entry")
        listener?.onPairingCode(code)
        return code
    }

    fun sendText(target: String, text: String): String {
        return "msg_" + UUID.randomUUID().toString()
    }

    fun sendTextReply(
        target: String,
        text: String,
        quotedMsgId: String,
        quotedParticipant: String,
        quotedText: String
    ): String {
        return "msg_reply_" + UUID.randomUUID().toString()
    }

    fun sendReaction(chat: String, sender: String, targetMsgId: String, emoji: String) {
    }

    fun editText(target: String, messageId: String, text: String) {
        // Stub edit message
    }

    fun sendImage(target: String, data: ByteArray, mimetype: String, caption: String): String {
        return "img_" + UUID.randomUUID().toString()
    }

    fun sendDocument(target: String, data: ByteArray, mimetype: String, filename: String): String {
        return "doc_" + UUID.randomUUID().toString()
    }

    fun sendAudio(target: String, data: ByteArray, mimetype: String, voiceNote: Boolean): String {
        return "audio_" + UUID.randomUUID().toString()
    }

    fun sendVideo(target: String, data: ByteArray, mimetype: String, caption: String): String {
        return "video_" + UUID.randomUUID().toString()
    }

    fun downloadMedia(payload: ByteArray): ByteArray {
        return payload
    }

    fun downloadMediaToFile(payload: ByteArray, destPath: String) {
        val outFile = java.io.File(destPath)
        outFile.parentFile?.mkdirs()
        outFile.writeBytes(payload)
    }

    fun markRead(chat: String, sender: String, messageId: String) {
    }

    fun setTyping(chat: String, typing: Boolean) {
    }

    fun getDisplayName(jid: String): String = ""

    fun getBio(jid: String): String = ""

    fun getContactsJSON(): String = "[]"

    fun downloadProfilePicture(jid: String, destPath: String, preview: Boolean): String = ""

    fun resolvePhone(jid: String): String {
        val trimmed = jid.trim()
        if (!trimmed.endsWith("@s.whatsapp.net")) return ""
        val digits = trimmed.substringBefore('@').substringBefore(':')
        return if (digits.all { it.isDigit() } && digits.length >= 6) digits else ""
    }

    fun resetSession() {
        isLoggedIn = false
        isConnected = false
        listener?.onConnectionStatus("Logged out")
    }

    fun logout() {
        resetSession()
    }

    fun close() {
        disconnect()
    }
}
