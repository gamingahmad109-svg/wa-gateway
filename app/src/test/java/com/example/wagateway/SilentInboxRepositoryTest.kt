package com.example.wagateway

import com.example.agent.storage.dao.SilentMessageDao
import com.example.agent.storage.entity.SilentMessageEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SilentInboxRepositoryTest {

    private class FakeSilentMessageDao : SilentMessageDao {
        private val rows = MutableStateFlow<List<SilentMessageEntity>>(emptyList())

        override suspend fun insert(message: SilentMessageEntity) {
            rows.value = rows.value.filterNot { it.id == message.id } + message
        }

        override fun getAllMessagesFlow(): Flow<List<SilentMessageEntity>> =
            rows.map { list -> list.sortedByDescending { it.timestamp } }

        override fun getMessagesForChatFlow(chatJid: String): Flow<List<SilentMessageEntity>> =
            rows.map { list -> list.filter { it.chatJid == chatJid }.sortedBy { it.timestamp } }

        override suspend fun getPendingReadReceipts(chatJid: String): List<SilentMessageEntity> =
            rows.value
                .filter { it.chatJid == chatJid && !it.isOutgoing && !it.readReceiptSent && it.whatsappMessageId.isNotBlank() }
                .sortedBy { it.timestamp }

        override suspend fun markChatReadLocally(chatJid: String) {
            rows.value = rows.value.map {
                if (it.chatJid == chatJid) it.copy(isReadLocally = true) else it
            }
        }

        override suspend fun markReadReceiptsSent(chatJid: String) {
            rows.value = rows.value.map {
                if (it.chatJid == chatJid && !it.isOutgoing) it.copy(readReceiptSent = true) else it
            }
        }

        override suspend fun updateLocalMediaPath(messageId: String, localPath: String) {
            rows.value = rows.value.map {
                if (it.id == messageId) it.copy(localMediaPath = localPath) else it
            }
        }

        override fun countLocalUnreadFlow(): Flow<Int> =
            rows.map { list -> list.count { !it.isOutgoing && !it.isReadLocally } }

        override suspend fun deleteChat(chatJid: String) {
            rows.value = rows.value.filterNot { it.chatJid == chatJid }
        }

        override suspend fun clearAll() {
            rows.value = emptyList()
        }
    }

    private class FakeSilentGatewayOps(
        override var isGatewayConnected: Boolean = true
    ) : SilentGatewayOperations {
        val markedRead = mutableListOf<Triple<String, String, String>>()
        val sentTexts = mutableListOf<Pair<String, String>>()

        override suspend fun markReadExplicit(
            chat: String,
            sender: String,
            messageId: String
        ): Result<Unit> {
            markedRead.add(Triple(chat, sender, messageId))
            return Result.success(Unit)
        }

        override suspend fun sendText(target: String, text: String): Result<String> {
            sentTexts.add(target to text)
            return Result.success("out_${sentTexts.size}")
        }

        override suspend fun downloadMedia(payload: ByteArray): Result<ByteArray> =
            Result.success(payload)
    }

    @Test
    fun readingLocallyClearsUnreadBadgeWithoutSendingWhatsAppReadReceipt() = runTest {
        val dao = FakeSilentMessageDao()
        val gateway = FakeSilentGatewayOps(isGatewayConnected = true)
        val tempDir = Files.createTempDirectory("silent_media_test").toFile()
        val repo = SilentInboxRepository(dao, gateway, tempDir)

        val chatJid = "628123456789@s.whatsapp.net"
        repo.recordIncomingText(
            sender = chatJid,
            chat = chatJid,
            isGroup = false,
            text = "Halo, lagi sibuk?",
            whatsappMessageId = "wa_msg_1",
            timestamp = 1_700_000_100L,
            readReceiptSent = false
        )

        assertEquals(1, repo.totalLocalUnreadFlow.first())
        assertEquals(0, gateway.markedRead.size)

        // User opens chat in Silent Reader -> local unread clears, STILL zero markRead calls!
        repo.markChatReadLocally(chatJid)

        assertEquals(0, repo.totalLocalUnreadFlow.first())
        assertEquals(0, gateway.markedRead.size)

        val summary = repo.conversationsFlow.first().single()
        assertEquals(0, summary.localUnreadCount)
        assertEquals(1, summary.pendingReceiptCount)

        tempDir.deleteRecursively()
    }

    @Test
    fun replyingRestoresNormalReadReceiptsOnlyForRepliedChat() = runTest {
        val dao = FakeSilentMessageDao()
        val gateway = FakeSilentGatewayOps(isGatewayConnected = true)
        val tempDir = Files.createTempDirectory("silent_media_reply_test").toFile()
        val repo = SilentInboxRepository(dao, gateway, tempDir)

        val chatA = "628111111111@s.whatsapp.net"
        val chatB = "120363999888@g.us"
        val memberB = "628222222222@s.whatsapp.net"

        repo.recordIncomingText(chatA, chatA, false, "Pesan 1", "wa_a1", 1_700_000_100L, readReceiptSent = false)
        repo.recordIncomingText(chatA, chatA, false, "Pesan 2", "wa_a2", 1_700_000_200L, readReceiptSent = false)
        repo.recordIncomingText(memberB, chatB, true, "Halo grup", "wa_b1", 1_700_000_300L, readReceiptSent = false)

        // User replies ONLY to chatA
        val result = repo.replyAndRestoreReadReceipts(chatA, "Halo, baru sempat balas!")
        assertTrue(result.isSuccess)

        // Both withheld messages in chatA received markRead (centang biru restored)
        assertEquals(
            listOf(
                Triple(chatA, chatA, "wa_a1"),
                Triple(chatA, chatA, "wa_a2")
            ),
            gateway.markedRead
        )
        // Reply was sent to chatA
        assertEquals(listOf(chatA to "Halo, baru sempat balas!"), gateway.sentTexts)

        // chatA now has 0 pending receipts and 3 messages (2 incoming + 1 outgoing);
        // chatB (group) STILL has its read receipt withheld!
        val summaries = repo.conversationsFlow.first().associateBy { it.chatJid }
        assertEquals(0, summaries.getValue(chatA).pendingReceiptCount)
        assertEquals(3, summaries.getValue(chatA).totalMessages)
        assertEquals(1, summaries.getValue(chatB).pendingReceiptCount)

        tempDir.deleteRecursively()
    }

    @Test
    fun replyingWhileDisconnectedFailsWithoutSendingReceipts() = runTest {
        val dao = FakeSilentMessageDao()
        val gateway = FakeSilentGatewayOps(isGatewayConnected = false)
        val tempDir = Files.createTempDirectory("silent_media_offline_test").toFile()
        val repo = SilentInboxRepository(dao, gateway, tempDir)

        val chatJid = "628123456789@s.whatsapp.net"
        repo.recordIncomingText(chatJid, chatJid, false, "Tes", "wa_1", 1_700_000_100L, readReceiptSent = false)

        val result = repo.replyAndRestoreReadReceipts(chatJid, "Balas")
        assertTrue(result.isFailure)
        assertEquals(0, gateway.markedRead.size)
        assertEquals(0, gateway.sentTexts.size)

        tempDir.deleteRecursively()
    }

    @Test
    fun downloadingMediaLocallyDoesNotTriggerReadReceipt() = runTest {
        val dao = FakeSilentMessageDao()
        val gateway = FakeSilentGatewayOps(isGatewayConnected = true)
        val tempDir = Files.createTempDirectory("silent_media_dl_test").toFile()
        val repo = SilentInboxRepository(dao, gateway, tempDir)

        val fakeImageBytes = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val media = WaMediaMessage(
            sender = "628555555555@s.whatsapp.net",
            chat = "628555555555@s.whatsapp.net",
            isGroup = false,
            mediaType = SilentMessageEntity.MEDIA_TYPE_IMAGE,
            mimetype = "image/jpeg",
            caption = "Bukti transfer",
            filename = "",
            messageId = "wa_img_1",
            timestamp = 1_700_000_500L,
            payload = fakeImageBytes
        )

        val saved = repo.recordIncomingMedia(media, readReceiptSent = false)
        assertTrue(repo.hasDownloadablePayload(saved.id))

        val fileResult = repo.downloadMediaLocally(saved)
        assertTrue(fileResult.isSuccess)
        val file: File = fileResult.getOrThrow()
        assertTrue(file.exists())
        assertEquals(4L, file.length())
        assertEquals(0, gateway.markedRead.size)
        assertFalse(repo.hasDownloadablePayload(saved.id))

        val persisted = repo.messagesForChatFlow(media.chat).first().single()
        assertEquals(file.absolutePath, persisted.localMediaPath)
        assertFalse(persisted.readReceiptSent)

        tempDir.deleteRecursively()
    }

    @Test
    fun summaryFormattingAndFilteringHandlePrivateAndGroupChats() {
        val messages = listOf(
            SilentMessageEntity(
                id = "1",
                chatJid = "628123456789@s.whatsapp.net",
                senderJid = "628123456789@s.whatsapp.net",
                isGroup = false,
                whatsappMessageId = "m1",
                content = "Besok jadi ketemu?",
                isReadLocally = false,
                readReceiptSent = false,
                timestamp = 1_700_000_100_000L
            ),
            SilentMessageEntity(
                id = "2",
                chatJid = "120363001234@g.us",
                senderJid = "628999999999@s.whatsapp.net",
                isGroup = true,
                whatsappMessageId = "m2",
                content = "Laporan bulanan",
                mediaType = SilentMessageEntity.MEDIA_TYPE_DOCUMENT,
                fileName = "laporan.pdf",
                isReadLocally = true,
                readReceiptSent = false,
                timestamp = 1_700_000_200_000L
            )
        )

        val summaries = SilentInboxLogic.buildSummaries(messages)
        assertEquals(2, summaries.size)
        // Newest first (group message)
        assertEquals("Grup 120363001234", summaries[0].displayTitle)
        assertEquals("[Dokumen] laporan.pdf", summaries[0].lastMessagePreview)
        assertEquals("+628123456789", summaries[1].displayTitle)

        assertEquals(1, SilentInboxLogic.filterSummaries(summaries, SilentInboxFilter.UNREAD, "").size)
        assertEquals(1, SilentInboxLogic.filterSummaries(summaries, SilentInboxFilter.GROUP, "").size)
        assertEquals(1, SilentInboxLogic.filterSummaries(summaries, SilentInboxFilter.PRIVATE, "").size)
        assertEquals(1, SilentInboxLogic.filterSummaries(summaries, SilentInboxFilter.ALL, "laporan").size)
        assertEquals(1_700_000_100_000L, SilentInboxLogic.normalizeTimestampMs(1_700_000_100L))
    }
}
