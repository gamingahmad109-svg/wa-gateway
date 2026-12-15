package com.example.wagateway

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.example.agent.bridge.WhatsAppAgentBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles interactive notification buttons for Silent Mode notifications:
 * - [SilentNotificationHelper.ACTION_MARK_READ_SILENT]: marks the chat read locally (NO blue tick)
 * - [SilentNotificationHelper.ACTION_DIRECT_REPLY]: sends a reply via WhatsApp and restores normal read receipts
 */
class SilentNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val chatJid = intent.getStringExtra(SilentNotificationHelper.EXTRA_OPEN_SILENT_CHAT_JID)
            ?.trim()
            .orEmpty()
        if (chatJid.isEmpty()) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        scope.launch {
            try {
                val bridge = WhatsAppAgentBridge.getInstance(appContext)
                when (action) {
                    SilentNotificationHelper.ACTION_MARK_READ_SILENT -> {
                        bridge.silentInboxRepository.markChatReadLocally(chatJid)
                        SilentNotificationHelper.cancelChatNotification(appContext, chatJid)
                        SilentInboxWidgetProvider.requestUpdate(appContext)
                    }

                    SilentNotificationHelper.ACTION_DIRECT_REPLY -> {
                        val remoteInput = RemoteInput.getResultsFromIntent(intent)
                        val replyText = remoteInput
                            ?.getCharSequence(SilentNotificationHelper.KEY_DIRECT_REPLY_TEXT)
                            ?.toString()
                            ?.trim()
                            .orEmpty()

                        if (replyText.isNotEmpty()) {
                            val result = bridge.silentInboxRepository.replyAndRestoreReadReceipts(
                                chatJid = chatJid,
                                replyText = replyText
                            )
                            if (result.isSuccess) {
                                SilentNotificationHelper.cancelChatNotification(appContext, chatJid)
                                SilentInboxWidgetProvider.requestUpdate(appContext)
                            }
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
