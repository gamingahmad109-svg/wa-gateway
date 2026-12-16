package com.example.wagateway

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.example.R
import com.example.agent.storage.db.AgentDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Provides the scrollable list of recent Silent Inbox conversations for
 * [SilentInboxWidgetProvider], allowing users to read incoming messages directly
 * on the Android Home Screen without opening the app or sending blue ticks.
 */
class SilentInboxWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return SilentInboxRemoteViewsFactory(applicationContext)
    }
}

private class SilentInboxRemoteViewsFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {

    private var items: List<SilentConversationSummary> = emptyList()

    override fun onCreate() {
        loadData()
    }

    override fun onDataSetChanged() {
        loadData()
    }

    private fun loadData() {
        items = try {
            runBlocking(Dispatchers.IO) {
                val db = AgentDatabase.getInstance(context)
                val recent = db.silentMessageDao().getRecentMessages(200)
                val meta = db.silentChatMetaDao().getAll()
                SilentInboxLogic.buildSummaries(recent, meta).take(15)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    override fun onDestroy() {
        items = emptyList()
    }

    override fun getCount(): Int = items.size

    override fun getViewAt(position: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_silent_inbox_item)
        if (position !in items.indices) return views

        val item = items[position]
        views.setTextViewText(R.id.widget_item_title, item.displayTitle)
        views.setTextViewText(R.id.widget_item_time, formatWidgetTime(item.lastTimestamp))
        views.setTextViewText(R.id.widget_item_preview, item.lastMessagePreview)

        val subtitle = item.displayPhone.ifBlank { item.displayBio }
        if (subtitle.isNotBlank()) {
            views.setViewVisibility(R.id.widget_item_subtitle, View.VISIBLE)
            views.setTextViewText(R.id.widget_item_subtitle, subtitle)
        } else {
            views.setViewVisibility(R.id.widget_item_subtitle, View.GONE)
        }

        if (item.pendingReceiptCount > 0) {
            views.setViewVisibility(R.id.widget_item_silent_tag, View.VISIBLE)
        } else {
            views.setViewVisibility(R.id.widget_item_silent_tag, View.GONE)
        }

        if (item.localUnreadCount > 0) {
            views.setViewVisibility(R.id.widget_item_unread_badge, View.VISIBLE)
            views.setTextViewText(
                R.id.widget_item_unread_badge,
                if (item.localUnreadCount > 99) "99+" else item.localUnreadCount.toString()
            )
        } else {
            views.setViewVisibility(R.id.widget_item_unread_badge, View.GONE)
        }

        val fillInIntent = Intent().apply {
            putExtra(SilentNotificationHelper.EXTRA_OPEN_SILENT_INBOX, true)
            putExtra(SilentNotificationHelper.EXTRA_OPEN_SILENT_CHAT_JID, item.chatJid)
        }
        views.setOnClickFillInIntent(R.id.widget_item_root, fillInIntent)
        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long =
        items.getOrNull(position)?.chatJid?.hashCode()?.toLong() ?: position.toLong()

    override fun hasStableIds(): Boolean = true

    private fun formatWidgetTime(timestampMs: Long): String {
        val diff = System.currentTimeMillis() - timestampMs
        val pattern = if (diff < 24L * 60L * 60L * 1000L) "HH:mm" else "dd MMM"
        return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(timestampMs))
    }
}
