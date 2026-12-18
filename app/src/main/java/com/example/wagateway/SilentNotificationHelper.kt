package com.example.wagateway

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.agent.storage.entity.SilentMessageEntity
import kotlin.math.abs

/**
 * Posts and manages high-priority Android notifications for incoming WhatsApp messages
 * while Silent Read Mode is active.
 *
 * Users can read full incoming messages directly in the notification shade (via
 * [NotificationCompat.MessagingStyle]), mark them as read locally without triggering a
 * WhatsApp blue tick, or reply directly from the notification (which intentionally restores
 * normal WhatsApp read receipts for that chat).
 */
object SilentNotificationHelper {

    const val CHANNEL_ID = "silent_inbox_messages"
    const val GROUP_KEY = "com.example.wagateway.SILENT_INBOX_GROUP"
    private const val SUMMARY_NOTIFICATION_ID = 2000

    const val EXTRA_OPEN_SILENT_INBOX = "com.example.wagateway.EXTRA_OPEN_SILENT_INBOX"
    const val EXTRA_OPEN_SILENT_CHAT_JID = "com.example.wagateway.EXTRA_OPEN_SILENT_CHAT_JID"

    const val ACTION_MARK_READ_SILENT = "com.example.wagateway.ACTION_MARK_READ_SILENT"
    const val ACTION_DIRECT_REPLY = "com.example.wagateway.ACTION_DIRECT_REPLY"
    const val KEY_DIRECT_REPLY_TEXT = "com.example.wagateway.KEY_DIRECT_REPLY_TEXT"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Pesan Masuk Silent Mode",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifikasi pesan masuk WhatsApp saat Silent Mode aktif (baca diam-diam tanpa centang biru)"
                enableVibration(true)
                setShowBadge(true)
            }
            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun notificationIdForChat(chatJid: String): Int {
        // Stable positive ID outside the service (1001) and summary (2000) range
        return 2100 + (abs(chatJid.hashCode()) % 50_000)
    }

    /**
     * Displays (or updates) a Silent Mode notification for [latestMessage], accumulating
     * the recent locally-unread messages in that chat so the user can read them without
     * opening the app or sending blue ticks.
     */
    fun notifyIncomingSilentMessage(
        context: Context,
        latestMessage: SilentMessageEntity,
        unreadMessagesInChat: List<SilentMessageEntity>
    ) {
        if (latestMessage.isOutgoing) return
        ensureChannel(context)
        if (!canPostNotifications(context)) return

        val chatJid = latestMessage.chatJid
        val allInThread = if (unreadMessagesInChat.isNotEmpty()) {
            unreadMessagesInChat
        } else {
            listOf(latestMessage)
        }
        val isGroup = latestMessage.isGroup || chatJid.endsWith("@g.us")
        val identity = SilentInboxLogic.resolveConversationIdentity(chatJid, isGroup, allInThread)
        val notifId = notificationIdForChat(chatJid)

        // Tap notification -> open Silent Inbox straight to this conversation
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_SILENT_INBOX, true)
            putExtra(EXTRA_OPEN_SILENT_CHAT_JID, chatJid)
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Action 1: Mark locally read (ZERO WhatsApp blue tick)
        val markSilentIntent = Intent(context, SilentNotificationActionReceiver::class.java).apply {
            action = ACTION_MARK_READ_SILENT
            putExtra(EXTRA_OPEN_SILENT_CHAT_JID, chatJid)
        }
        val markSilentPendingIntent = PendingIntent.getBroadcast(
            context,
            notifId + 100_000,
            markSilentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Action 2: Direct Reply from notification shade (restores normal blue tick on reply)
        val remoteInput = RemoteInput.Builder(KEY_DIRECT_REPLY_TEXT)
            .setLabel("Balas (aktifkan centang biru)...")
            .build()
        val replyIntent = Intent(context, SilentNotificationActionReceiver::class.java).apply {
            action = ACTION_DIRECT_REPLY
            putExtra(EXTRA_OPEN_SILENT_CHAT_JID, chatJid)
        }
        val replyFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val replyPendingIntent = PendingIntent.getBroadcast(
            context,
            notifId + 200_000,
            replyIntent,
            replyFlags
        )
        val replyAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_send,
            "Balas",
            replyPendingIntent
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(false)
            .build()

        // MessagingStyle accumulates up to 6 recent unread messages in this chat
        val mePerson = Person.Builder().setName("Anda").build()
        val messagingStyle = NotificationCompat.MessagingStyle(mePerson)
            .setGroupConversation(isGroup)
            .setConversationTitle(
                if (isGroup) identity.displayTitle
                else if (identity.displayPhone.isNotBlank()) "${identity.displayTitle} (${identity.displayPhone})"
                else identity.displayTitle
            )

        for (msg in allInThread.takeLast(6)) {
            val senderDisplay = if (isGroup) {
                SilentInboxLogic.formatSenderLabel(msg.senderName, msg.senderPhone, msg.senderJid)
            } else {
                identity.displayTitle
            }
            val senderPerson = Person.Builder()
                .setKey(msg.senderJid)
                .setName(senderDisplay)
                .build()
            messagingStyle.addMessage(
                SilentInboxLogic.formatMessagePreview(msg),
                msg.timestamp,
                senderPerson
            )
        }

        val isCallEvent = latestMessage.mediaType == SilentMessageEntity.MEDIA_TYPE_CALL
        val subText = buildString {
            append(if (isCallEvent) "Panggilan WhatsApp · Silent Mode" else "Silent Mode · Tanpa centang biru")
            if (!isGroup && identity.displayPhone.isNotBlank()) {
                append(" · ")
                append(identity.displayPhone)
            }
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(if (isCallEvent) android.R.drawable.sym_call_incoming else android.R.drawable.stat_notify_chat)
            .setContentTitle(identity.displayTitle)
            .setContentText(SilentInboxLogic.formatMessagePreview(latestMessage))
            .setSubText(subText)
            .setStyle(messagingStyle)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (isCallEvent) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setWhen(latestMessage.timestamp)
            .setShowWhen(true)
            .setGroup(GROUP_KEY)
            .setContentIntent(openPendingIntent)
            .addAction(
                android.R.drawable.ic_menu_view,
                "Dibaca (Silent)",
                markSilentPendingIntent
            )
            .addAction(replyAction)
            .build()

        try {
            val nm = NotificationManagerCompat.from(context)
            nm.notify(notifId, notification)

            // Post a group summary notification so multiple Silent chats collapse cleanly
            val summaryOpenIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_OPEN_SILENT_INBOX, true)
            }
            val summaryPendingIntent = PendingIntent.getActivity(
                context,
                SUMMARY_NOTIFICATION_ID,
                summaryOpenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val summaryNotification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle("Silent Inbox WhatsApp")
                .setContentText("Pesan baru masuk tanpa centang biru")
                .setGroup(GROUP_KEY)
                .setGroupSummary(true)
                .setAutoCancel(true)
                .setContentIntent(summaryPendingIntent)
                .build()
            nm.notify(SUMMARY_NOTIFICATION_ID, summaryNotification)
        } catch (_: SecurityException) {
            // Permission revoked at runtime
        }
    }

    /** Cancels the Silent notification for a specific chat (e.g. after reading locally or replying). */
    fun cancelChatNotification(context: Context, chatJid: String) {
        if (chatJid.isBlank()) return
        try {
            NotificationManagerCompat.from(context).cancel(notificationIdForChat(chatJid))
        } catch (_: Exception) {
        }
    }

    /** Cancels all Silent Mode notifications (e.g. after "Mark All Read Locally" or clearing inbox). */
    fun cancelAllSilentNotifications(context: Context) {
        try {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (manager != null) {
                manager.activeNotifications
                    .filter { sbn ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            sbn.notification.channelId == CHANNEL_ID
                        } else {
                            sbn.notification.group == GROUP_KEY
                        }
                    }
                    .forEach { manager.cancel(it.id) }
            }
            NotificationManagerCompat.from(context).cancel(SUMMARY_NOTIFICATION_ID)
        } catch (_: Exception) {
        }
    }
}
