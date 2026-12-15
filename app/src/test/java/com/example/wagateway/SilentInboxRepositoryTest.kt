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

        override suspend fun getRecentMessages(limit: Int): List<SilentMessageEntity> =
            rows.value.sortedByDescending { it.timestamp }.take(limit)

        override fun getMessagesForChatFlow(chatJid: String): Flow<List<SilentMessageEntity>> =
            rows.map { list -> list.filter { it.chatJid == chatJid }.sortedBy { it.timestamp } }

        override suspend fun getUnreadMessagesForChat(chatJid: String): List<SilentMessageEntity> =
            rows.value
                .filter { it.chatJid == chatJid && !it.isOutgoing && !it.isReadLocally }
                .sortedBy { it.timestamp }

        override suspend fun getPendingReadReceipts(chatJid: String): List<SilentMessageEntity> =
            rows.value
                .filter { it.chatJid == chatJid && !it.isOutgoing && !it.readReceiptSent && it.whatsappMessageId.isNotBlank() }
                .sortedBy { it.timestamp }

        override suspend fun markChatReadLocally(chatJid: String) {
            rows.value = rows.value.map {
                if (it.chatJid == chatJid) it.copy(isReadLocally = true) else it
            }
        }

        override suspend fun markAllReadLocally() {
            rows.value = rows.value.map {
                if (!it.isReadLocally) it.copy(isReadLocally = true) else it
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
        override var isGatewayConnected: Boolean = true,
        val displayNames: MutableMap<String, String> = mutableMapOf(),
        val phoneNumbers: MutableMap<String, String> = mutableMapOf(),
        val bios: MutableMap<String, String> = mutableMapOf()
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

        override suspend fun resolveDisplayName(jid: String): String =
            displayNames[jid].orEmpty()

        override suspend fun resolvePhoneNumber(jid: String): String =
            phoneNumbers[jid].orEmpty()

        override suspend fun resolveBio(jid: String): String =
            bios[jid].orEmpty()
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
        assertEquals("", summaries[0].displayPhone)
        assertEquals("[Dokumen] laporan.pdf", summaries[0].lastMessagePreview)
        assertEquals("+62 812-3456-789", summaries[1].displayTitle)
        assertEquals("", summaries[1].displayPhone)

        assertEquals(1, SilentInboxLogic.filterSummaries(summaries, SilentInboxFilter.UNREAD, "").size)
        assertEquals(1, SilentInboxLogic.filterSummaries(summaries, SilentInboxFilter.GROUP, "").size)
        assertEquals(1, SilentInboxLogic.filterSummaries(summaries, SilentInboxFilter.PRIVATE, "").size)
        assertEquals(1, SilentInboxLogic.filterSummaries(summaries, SilentInboxFilter.ALL, "laporan").size)
        assertEquals(1, SilentInboxLogic.filterSummaries(summaries, SilentInboxFilter.ALL, "08123456").size)
        assertEquals(1_700_000_100_000L, SilentInboxLogic.normalizeTimestampMs(1_700_000_100L))
    }

    @Test
    fun resolvesContactNameAndInternationalPhoneForLidWithoutFakePhoneFormatting() = runTest {
        val dao = FakeSilentMessageDao()
        val lidJid = "219847192837412@lid"
        val unresolvedLid = "998877665544332@lid"
        val groupJid = "120363999000@g.us"
        val memberLid = "112233445566778@lid"

        val gateway = FakeSilentGatewayOps(
            isGatewayConnected = true,
            displayNames = mutableMapOf(
                lidJid to "Budi Santoso",
                groupJid to "Grup Keluarga",
                memberLid to "Siti Aminah"
            ),
            phoneNumbers = mutableMapOf(
                lidJid to "6281234567890",
                memberLid to "628561122334"
            ),
            bios = mutableMapOf(
                lidJid to "Sedang di kantor · Fast response",
                groupJid to "Koordinasi acara keluarga besar"
            )
        )
        val tempDir = Files.createTempDirectory("silent_identity_test").toFile()
        val repo = SilentInboxRepository(dao, gateway, tempDir)

        // 1. LID with resolved name + phone + bio -> shows contact name, formatted phone, and WhatsApp bio
        val savedKnown = repo.recordIncomingText(
            sender = lidJid,
            chat = lidJid,
            isGroup = false,
            text = "Halo bang",
            whatsappMessageId = "m_lid_1",
            timestamp = 1_700_001_000L,
            readReceiptSent = false
        )
        assertEquals("Budi Santoso", savedKnown.chatName)
        assertEquals("+62 812-3456-7890", savedKnown.chatPhone)
        assertEquals("Sedang di kantor · Fast response", savedKnown.chatBio)
        assertEquals(0, gateway.markedRead.size)

        // 2. Completely unmapped LID -> NEVER formats LID digits as "+998877665544332"
        val savedUnknown = repo.recordIncomingText(
            sender = unresolvedLid,
            chat = unresolvedLid,
            isGroup = false,
            text = "Siapa ini?",
            whatsappMessageId = "m_lid_2",
            timestamp = 1_700_001_100L,
            readReceiptSent = false
        )
        assertEquals("", savedUnknown.chatPhone)

        // 3. Group message from a LID participant -> resolves group subject + description + participant name & phone
        val savedGroup = repo.recordIncomingText(
            sender = memberLid,
            chat = groupJid,
            isGroup = true,
            text = "Jangan lupa makan",
            whatsappMessageId = "m_grp_1",
            timestamp = 1_700_001_200L,
            readReceiptSent = false
        )
        assertEquals("Grup Keluarga", savedGroup.chatName)
        assertEquals("Koordinasi acara keluarga besar", savedGroup.chatBio)
        assertEquals("Siti Aminah", savedGroup.senderName)
        assertEquals("+62 856-1122-334", savedGroup.senderPhone)
        assertEquals(
            "Siti Aminah · +62 856-1122-334",
            SilentInboxLogic.formatSenderLabel(savedGroup.senderName, savedGroup.senderPhone, savedGroup.senderJid)
        )

        val summaries = repo.conversationsFlow.first().associateBy { it.chatJid }
        assertEquals("Budi Santoso", summaries.getValue(lidJid).displayTitle)
        assertEquals("+62 812-3456-7890", summaries.getValue(lidJid).displayPhone)
        assertEquals("Sedang di kantor · Fast response", summaries.getValue(lidJid).displayBio)
        assertEquals("Kontak WA (LID)", summaries.getValue(unresolvedLid).displayTitle)
        assertEquals("", summaries.getValue(unresolvedLid).displayPhone)
        assertEquals("Grup Keluarga", summaries.getValue(groupJid).displayTitle)
        assertEquals("", summaries.getValue(groupJid).displayPhone)
        assertEquals("Koordinasi acara keluarga besar", summaries.getValue(groupJid).displayBio)

        // Searching by contact name, international digits, Indonesian local "08...", or WhatsApp bio works
        val allSummaries = summaries.values.toList()
        assertEquals(1, SilentInboxLogic.filterSummaries(allSummaries, SilentInboxFilter.ALL, "Budi").size)
        assertEquals(1, SilentInboxLogic.filterSummaries(allSummaries, SilentInboxFilter.ALL, "+62 812").size)
        assertEquals(1, SilentInboxLogic.filterSummaries(allSummaries, SilentInboxFilter.ALL, "08123456").size)
        assertEquals(1, SilentInboxLogic.filterSummaries(allSummaries, SilentInboxFilter.ALL, "Fast response").size)
        assertEquals(1, SilentInboxLogic.filterSummaries(allSummaries, SilentInboxFilter.GROUP, "Keluarga").size)

        // Raw non-ID international number formatting (+1...)
        assertEquals("+14155552671", SilentInboxLogic.formatInternationalPhone("14155552671@s.whatsapp.net"))
        assertEquals("", SilentInboxLogic.formatInternationalPhone("219847192837412@lid"))

        tempDir.deleteRecursively()
    }

    @Test
    fun widgetSnapshotAndMarkAllReadLocallyKeepBlueTicksWithheld() = runTest {
        val dao = FakeSilentMessageDao()
        val gateway = FakeSilentGatewayOps(
            isGatewayConnected = true,
            displayNames = mutableMapOf(
                "628111111111@s.whatsapp.net" to "Andi",
                "628222222222@s.whatsapp.net" to "Rina"
            )
        )
        val tempDir = Files.createTempDirectory("silent_widget_test").toFile()
        val repo = SilentInboxRepository(dao, gateway, tempDir)

        val chat1 = "628111111111@s.whatsapp.net"
        val chat2 = "628222222222@s.whatsapp.net"
        repo.recordIncomingText(chat1, chat1, false, "Pesan pertama", "w1", 1_700_002_000L, readReceiptSent = false)
        repo.recordIncomingText(chat1, chat1, false, "Pesan kedua", "w2", 1_700_002_100L, readReceiptSent = false)
        repo.recordIncomingText(chat2, chat2, false, "Halo Rina di sini", "w3", 1_700_002_200L, readReceiptSent = false)

        // Unread messages snapshot for Silent notification MessagingStyle
        val unreadChat1 = repo.getUnreadMessagesForChat(chat1)
        assertEquals(2, unreadChat1.size)
        assertEquals(listOf("Pesan pertama", "Pesan kedua"), unreadChat1.map { it.content })

        // Widget summary snapshot sorted newest-first
        val summariesBefore = repo.getRecentSummaries()
        assertEquals(2, summariesBefore.size)
        assertEquals("Rina", summariesBefore[0].displayTitle)
        assertEquals("Andi", summariesBefore[1].displayTitle)
        assertEquals(2, summariesBefore[1].localUnreadCount)

        // Tapping "Tandai Dibaca (Silent)" on the widget clears all local unread badges with ZERO blue ticks
        repo.markAllReadLocally()
        assertEquals(0, repo.totalLocalUnreadFlow.first())
        assertEquals(0, gateway.markedRead.size)

        val summariesAfter = repo.getRecentSummaries().associateBy { it.chatJid }
        assertEquals(0, summariesAfter.getValue(chat1).localUnreadCount)
        assertEquals(2, summariesAfter.getValue(chat1).pendingReceiptCount)
        assertEquals(0, summariesAfter.getValue(chat2).localUnreadCount)
        assertEquals(1, summariesAfter.getValue(chat2).pendingReceiptCount)

        // Notification IDs are stable and non-overlapping with service (1001) / summary (2000)
        val notifId1 = SilentNotificationHelper.notificationIdForChat(chat1)
        val notifId2 = SilentNotificationHelper.notificationIdForChat(chat2)
        assertTrue(notifId1 >= 2100)
        assertTrue(notifId2 >= 2100)
        assertEquals(notifId1, SilentNotificationHelper.notificationIdForChat(chat1))

        tempDir.deleteRecursively()
    }
}
