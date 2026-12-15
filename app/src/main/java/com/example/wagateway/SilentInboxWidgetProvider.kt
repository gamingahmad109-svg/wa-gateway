package com.example.wagateway

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.agent.bridge.WhatsAppAgentBridge
import com.example.agent.storage.db.AgentDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Interactive Home Screen Widget for Silent / Spy Read Mode.
 *
 * Lets the user:
 * - Read incoming WhatsApp messages (contact/profile name, international phone, multi-line preview)
 *   directly on the home screen without opening the app or sending blue ticks.
 * - Toggle Silent Mode ON/OFF with a single tap.
 * - Clear local unread badges & notifications ("Tandai Dibaca (Silent)") with zero blue ticks.
 * - Tap any message row to jump straight into that conversation inside Silent Reader if needed.
 */
class SilentInboxWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                updateWidgetsInternal(appContext, appWidgetManager, appWidgetIds)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action !in setOf(ACTION_TOGGLE_SILENT, ACTION_MARK_ALL_READ_SILENT, ACTION_REFRESH)) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val bridge = WhatsAppAgentBridge.getInstance(appContext)
                when (action) {
                    ACTION_TOGGLE_SILENT -> {
                        val nextState = !bridge.isSilentModeEnabled.value
                        bridge.setSilentModeEnabled(nextState)
                        if (nextState && !WaGatewayService.isRunning.value) {
                            WaGatewayService.start(appContext)
                        }
                    }

                    ACTION_MARK_ALL_READ_SILENT -> {
                        bridge.silentInboxRepository.markAllReadLocally()
                        SilentNotificationHelper.cancelAllSilentNotifications(appContext)
                    }

                    ACTION_REFRESH -> {
                        // Force refresh widget list and header below
                    }
                }
                val manager = AppWidgetManager.getInstance(appContext)
                val ids = manager.getAppWidgetIds(
                    ComponentName(appContext, SilentInboxWidgetProvider::class.java)
                )
                if (ids.isNotEmpty()) {
                    updateWidgetsInternal(appContext, manager, ids)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_TOGGLE_SILENT = "com.example.wagateway.WIDGET_TOGGLE_SILENT"
        const val ACTION_MARK_ALL_READ_SILENT = "com.example.wagateway.WIDGET_MARK_ALL_READ_SILENT"
        const val ACTION_REFRESH = "com.example.wagateway.WIDGET_REFRESH"

        /**
         * Requests an immediate refresh of all active Silent Inbox home screen widgets.
         * Safe to call from any thread or background service.
         */
        fun requestUpdate(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(appContext, SilentInboxWidgetProvider::class.java)
            )
            if (ids.isEmpty()) return

            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    updateWidgetsInternal(appContext, manager, ids)
                } catch (_: Exception) {
                }
            }
        }

        internal suspend fun updateWidgetsInternal(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray
        ) {
            val gateway = WaGatewayManager.getInstance(context)
            val isSilent = gateway.isSilentMode.value
            val isConnected = gateway.isGatewayConnected

            val dao = AgentDatabase.getInstance(context).silentMessageDao()
            val recentMessages = try {
                dao.getRecentMessages(200)
            } catch (_: Exception) {
                emptyList()
            }
            val summaries = SilentInboxLogic.buildSummaries(recentMessages)
            val unreadTotal = summaries.sumOf { it.localUnreadCount }

            val subtitleText = buildString {
                append(if (isConnected) "WA Terhubung" else "WA Terputus")
                if (unreadTotal > 0) {
                    append(" · $unreadTotal belum dibaca")
                } else {
                    append(if (isSilent) " · Tanpa centang biru" else " · Mode normal")
                }
            }

            for (widgetId in appWidgetIds) {
                val views = RemoteViews(context.packageName, R.layout.widget_silent_inbox)
                views.setTextViewText(R.id.widget_subtitle, subtitleText)
                views.setTextViewText(
                    R.id.widget_btn_toggle_silent,
                    if (isSilent) "Silent ON" else "Silent OFF"
                )
                views.setInt(
                    R.id.widget_btn_toggle_silent,
                    "setBackgroundResource",
                    if (isSilent) R.drawable.widget_silent_toggle_on else R.drawable.widget_silent_toggle_off
                )

                // Wire scrollable ListView via RemoteViewsService
                val serviceIntent = Intent(context, SilentInboxWidgetService::class.java).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                    data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
                }
                @Suppress("DEPRECATION")
                views.setRemoteAdapter(R.id.widget_list_messages, serviceIntent)
                views.setEmptyView(R.id.widget_list_messages, R.id.widget_empty_view)

                // Row click template -> launches MainActivity straight into that Silent Chat thread
                val rowTemplateIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(SilentNotificationHelper.EXTRA_OPEN_SILENT_INBOX, true)
                }
                val templateFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val rowTemplatePendingIntent = PendingIntent.getActivity(
                    context,
                    widgetId + 3000,
                    rowTemplateIntent,
                    templateFlags
                )
                views.setPendingIntentTemplate(R.id.widget_list_messages, rowTemplatePendingIntent)

                // Header & "Buka Inbox" -> opens app directly to Silent Inbox tab
                val openInboxIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(SilentNotificationHelper.EXTRA_OPEN_SILENT_INBOX, true)
                }
                val openInboxPendingIntent = PendingIntent.getActivity(
                    context,
                    widgetId + 4000,
                    openInboxIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_header_open, openInboxPendingIntent)
                views.setOnClickPendingIntent(R.id.widget_btn_open_inbox, openInboxPendingIntent)

                // Toggle Silent Mode button
                views.setOnClickPendingIntent(
                    R.id.widget_btn_toggle_silent,
                    broadcastActionPendingIntent(context, ACTION_TOGGLE_SILENT, widgetId + 5000)
                )

                // Refresh button
                views.setOnClickPendingIntent(
                    R.id.widget_btn_refresh,
                    broadcastActionPendingIntent(context, ACTION_REFRESH, widgetId + 6000)
                )

                // Mark All Read Locally (Silent - no blue ticks!)
                views.setOnClickPendingIntent(
                    R.id.widget_btn_mark_all_read,
                    broadcastActionPendingIntent(context, ACTION_MARK_ALL_READ_SILENT, widgetId + 7000)
                )

                appWidgetManager.updateAppWidget(widgetId, views)
            }

            // Trigger ListView items refresh across all active widgets
            @Suppress("DEPRECATION")
            appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_list_messages)
        }

        private fun broadcastActionPendingIntent(
            context: Context,
            action: String,
            requestCode: Int
        ): PendingIntent {
            val intent = Intent(context, SilentInboxWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
