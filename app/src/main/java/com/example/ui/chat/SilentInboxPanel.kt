package com.example.ui.chat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MarkChatUnread
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.agent.storage.entity.SilentMessageEntity
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.AgentSilentIndigo
import com.example.ui.theme.AgentWhatsAppGreen
import com.example.wagateway.SilentConversationSummary
import com.example.wagateway.SilentInboxFilter
import com.example.wagateway.SilentInboxLogic
import com.example.wagateway.WaGatewayViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val WhatsAppBlueTick = Color(0xFF38BDF8)

@Composable
fun SilentInboxPanel(
    viewModel: WaGatewayViewModel,
    modifier: Modifier = Modifier
) {
    val selectedChatJid by viewModel.selectedSilentChatJid.collectAsState()

    if (selectedChatJid != null) {
        SilentThreadView(
            chatJid = selectedChatJid!!,
            viewModel = viewModel,
            modifier = modifier
        )
    } else {
        SilentInboxListView(
            viewModel = viewModel,
            modifier = modifier
        )
    }
}

@Composable
private fun SilentInboxListView(
    viewModel: WaGatewayViewModel,
    modifier: Modifier = Modifier
) {
    val isSilentMode by viewModel.isSilentModeEnabled.collectAsState()
    val isConnected by viewModel.isConnected.collectAsState()
    val conversations by viewModel.silentConversations.collectAsState()
    val activeFilter by viewModel.silentFilter.collectAsState()
    val searchQuery by viewModel.silentSearchQuery.collectAsState()
    val statusMessage by viewModel.silentStatusMessage.collectAsState()

    var showMenu by remember { mutableStateOf(false) }
    var showClearAllDialog by remember { mutableStateOf(false) }

    val filteredConversations = remember(conversations, activeFilter, searchQuery) {
        SilentInboxLogic.filterSummaries(conversations, activeFilter, searchQuery)
    }

    if (showClearAllDialog) {
        AlertDialog(
            onDismissRequest = { showClearAllDialog = false },
            title = { Text("Bersihkan Silent Inbox?") },
            text = {
                Text("Semua riwayat pesan lokal di Silent Inbox akan dihapus dari perangkat ini. Pesan di WhatsApp resmi tidak terpengaruh.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearAllDialog = false
                        viewModel.clearAllSilentInbox()
                    }
                ) {
                    Text("Hapus Semua", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllDialog = false }) {
                    Text("Batal")
                }
            }
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Silent Mode Privacy Control Strip
        Surface(
            color = if (isSilentMode) AgentSilentIndigo.copy(alpha = 0.12f)
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("silent_mode_banner")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.VisibilityOff,
                        contentDescription = null,
                        tint = if (isSilentMode) AgentSilentIndigo else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = if (isSilentMode) "Silent Mode Aktif" else "Silent Mode Nonaktif",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isSilentMode) AgentSilentIndigo else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (isSilentMode) {
                                "Baca diam-diam tanpa centang biru · Membalas mengembalikan status normal"
                            } else {
                                "Aktifkan untuk menahan centang biru & status mengetik saat pesan masuk"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Switch(
                    checked = isSilentMode,
                    onCheckedChange = { viewModel.setSilentModeEnabled(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = AgentSilentIndigo
                    ),
                    modifier = Modifier.testTag("silent_inbox_mode_switch")
                )
            }
        }

        // Inline feedback notice
        if (!statusMessage.isNullOrBlank()) {
            SilentStatusBanner(
                message = statusMessage!!,
                onDismiss = { viewModel.clearSilentStatusMessage() }
            )
        }

        // Search & Filter bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { viewModel.silentSearchQuery.value = it },
                    placeholder = { Text("Cari kontak, grup, atau isi pesan...", maxLines = 1) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.silentSearchQuery.value = "" }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Hapus pencarian",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("silent_search_field")
                )

                if (conversations.isNotEmpty()) {
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Opsi Silent Inbox"
                            )
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Bersihkan Semua Inbox") },
                                onClick = {
                                    showMenu = false
                                    showClearAllDialog = true
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            )
                        }
                    }
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SilentInboxFilter.entries) { filter ->
                    FilterChip(
                        selected = activeFilter == filter,
                        onClick = { viewModel.silentFilter.value = filter },
                        label = { Text(filter.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AgentSilentIndigo.copy(alpha = 0.16f),
                            selectedLabelColor = AgentSilentIndigo
                        )
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f))

        // Conversation List
        if (filteredConversations.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                if (conversations.isEmpty()) {
                    EmptyStateCard(
                        icon = Icons.Outlined.MarkChatUnread,
                        title = "Belum ada pesan masuk",
                        subtitle = if (isConnected) {
                            "Semua pesan masuk WhatsApp (pribadi & grup, teks & media) akan otomatis tersimpan di sini untuk dibaca diam-diam."
                        } else {
                            "Hubungkan WhatsApp Gateway di Beranda terlebih dahulu agar pesan masuk dapat direkam ke Silent Inbox."
                        }
                    )
                } else {
                    EmptyStateCard(
                        icon = Icons.Default.Search,
                        title = "Tidak ditemukan",
                        subtitle = "Tidak ada percakapan yang cocok dengan filter atau kata kunci saat ini."
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                items(filteredConversations, key = { it.chatJid }) { item ->
                    SilentConversationRow(
                        summary = item,
                        onClick = { viewModel.openSilentChat(item.chatJid) }
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.12f),
                        modifier = Modifier.padding(start = 70.dp, end = 16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SilentConversationRow(
    summary: SilentConversationSummary,
    onClick: () -> Unit
) {
    val timeText = remember(summary.lastTimestamp) {
        formatConversationTime(summary.lastTimestamp)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Avatar
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(
                    if (summary.isGroup) MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f)
                    else AgentSilentIndigo.copy(alpha = 0.14f)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (summary.isGroup) Icons.Default.Group else Icons.Default.Person,
                contentDescription = null,
                tint = if (summary.isGroup) MaterialTheme.colorScheme.secondary else AgentSilentIndigo,
                modifier = Modifier.size(22.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = summary.displayTitle,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (summary.localUnreadCount > 0) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (summary.localUnreadCount > 0) AgentSilentIndigo
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            val secondarySubtitle = summary.displayPhone.ifBlank { summary.displayBio }
            if (secondarySubtitle.isNotBlank()) {
                Text(
                    text = secondarySubtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(3.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = summary.lastMessagePreview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Spacer(modifier = Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (summary.pendingReceiptCount > 0) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(AgentSilentIndigo.copy(alpha = 0.12f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.VisibilityOff,
                                contentDescription = "Centang biru ditahan",
                                tint = AgentSilentIndigo,
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "Silent",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = AgentSilentIndigo,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    if (summary.localUnreadCount > 0) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(AgentSilentIndigo),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (summary.localUnreadCount > 99) "99+" else summary.localUnreadCount.toString(),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SilentThreadView(
    chatJid: String,
    viewModel: WaGatewayViewModel,
    modifier: Modifier = Modifier
) {
    val messages by viewModel.selectedSilentMessages.collectAsState()
    val replyInput by viewModel.silentReplyInput.collectAsState()
    val isSending by viewModel.isSendingSilentReply.collectAsState()
    val isConnected by viewModel.isConnected.collectAsState()
    val downloadingIds by viewModel.downloadingSilentMediaIds.collectAsState()
    val statusMessage by viewModel.silentStatusMessage.collectAsState()

    val isGroup = remember(chatJid, messages) {
        chatJid.endsWith("@g.us") || messages.any { it.isGroup }
    }
    val identity = remember(chatJid, isGroup, messages) {
        SilentInboxLogic.resolveConversationIdentity(chatJid, isGroup, messages)
    }
    val displayTitle = identity.displayTitle
    val displayPhone = identity.displayPhone
    val displayBio = identity.displayBio
    val pendingReceiptCount = remember(messages) {
        messages.count { !it.isOutgoing && !it.readReceiptSent && it.whatsappMessageId.isNotBlank() }
    }

    val listState = rememberLazyListState()
    val clipboardManager = LocalClipboardManager.current
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showProfileDialog by remember { mutableStateOf(false) }

    // Scroll to newest message and keep local unread cleared while viewing this thread
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
            viewModel.openSilentChat(chatJid)
        }
    }

    if (showProfileDialog) {
        val copyablePhone = displayPhone.ifBlank {
            SilentInboxLogic.formatInternationalPhone(chatJid)
        }
        AlertDialog(
            onDismissRequest = { showProfileDialog = false },
            title = {
                Text(
                    text = if (isGroup) "Info Grup (Silent)" else "Info Profil WhatsApp (Silent)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column {
                        Text(
                            text = if (isGroup) "Nama Grup" else "Nama Profil / Kontak",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    if (!isGroup && copyablePhone.isNotBlank()) {
                        Column {
                            Text(
                                text = "Nomor Internasional",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = copyablePhone,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Salin nomor",
                                    tint = AgentSilentIndigo,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable {
                                            clipboardManager.setText(AnnotatedString(copyablePhone))
                                        }
                                )
                            }
                        }
                    }

                    Column {
                        Text(
                            text = if (isGroup) "Deskripsi Grup" else "Bio / Info WhatsApp",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = displayBio.ifBlank {
                                if (isGroup) "Belum ada deskripsi grup."
                                else "Bio kosong atau disembunyikan oleh pengaturan privasi kontak."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (displayBio.isNotBlank()) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Text(
                        text = "Dibaca diam-diam tanpa mengirim centang biru.",
                        style = MaterialTheme.typography.labelSmall,
                        color = AgentSilentIndigo
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showProfileDialog = false }) {
                    Text("Tutup")
                }
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Hapus riwayat lokal?") },
            text = {
                Text("Riwayat percakapan \"$displayTitle\" akan dihapus dari Silent Inbox di perangkat ini. Chat di WhatsApp resmi tidak berubah.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        viewModel.deleteSilentChat(chatJid)
                    }
                ) {
                    Text("Hapus", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Batal")
                }
            }
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Thread Header
        Surface(
            tonalElevation = 1.dp,
            shadowElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { viewModel.closeSilentChat() }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Kembali ke Silent Inbox"
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { showProfileDialog = true }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(
                                if (isGroup) MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f)
                                else AgentSilentIndigo.copy(alpha = 0.14f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isGroup) Icons.Default.Group else Icons.Default.Person,
                            contentDescription = null,
                            tint = if (isGroup) MaterialTheme.colorScheme.secondary else AgentSilentIndigo,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                if (displayPhone.isNotBlank()) {
                                    append(displayPhone)
                                } else {
                                    append(if (isGroup) "Grup WhatsApp" else "Chat Pribadi")
                                }
                                if (pendingReceiptCount > 0) {
                                    append(" · $pendingReceiptCount belum centang biru")
                                } else {
                                    append(" · Status baca normal")
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (pendingReceiptCount > 0) AgentSilentIndigo
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(onClick = { showDeleteDialog = true }) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Hapus riwayat percakapan lokal"
                    )
                }
            }
        }

        // WhatsApp Profile Bio / Group Description strip when available
        if (displayBio.isNotBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showProfileDialog = true }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isGroup) "Deskripsi: " else "Bio: ",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = displayBio,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Privacy status reminder strip
        Surface(
            color = if (pendingReceiptCount > 0) AgentSilentIndigo.copy(alpha = 0.10f)
            else AgentWhatsAppGreen.copy(alpha = 0.10f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (pendingReceiptCount > 0) Icons.Default.VisibilityOff else Icons.Default.DoneAll,
                    contentDescription = null,
                    tint = if (pendingReceiptCount > 0) AgentSilentIndigo else AgentWhatsAppGreen,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (pendingReceiptCount > 0) {
                        "Membaca diam-diam (tanpa centang biru). Mengirim balasan di bawah akan mengembalikan tanda dibaca normal untuk chat ini."
                    } else {
                        "Chat ini dalam status baca normal di WhatsApp."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (!statusMessage.isNullOrBlank()) {
            SilentStatusBanner(
                message = statusMessage!!,
                onDismiss = { viewModel.clearSilentStatusMessage() }
            )
        }

        // Messages list
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                SilentMessageBubble(
                    message = msg,
                    showSenderLabel = isGroup && !msg.isOutgoing,
                    isDownloadingMedia = downloadingIds.contains(msg.id),
                    canDownloadMedia = msg.localMediaPath.isNotBlank() || viewModel.hasDownloadableSilentMedia(msg.id),
                    onDownloadMedia = { viewModel.downloadSilentMedia(msg) },
                    onCopyText = {
                        val copyable = msg.content.ifBlank { SilentInboxLogic.formatMessagePreview(msg) }
                        clipboardManager.setText(AnnotatedString(copyable))
                    }
                )
            }
        }

        // Reply Input Composer
        Surface(
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                if (pendingReceiptCount > 0) {
                    Text(
                        text = "Mengirim balasan akan menandai $pendingReceiptCount pesan masuk sebagai dibaca (centang biru normal)",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = AgentSilentIndigo,
                        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = replyInput,
                        onValueChange = { viewModel.silentReplyInput.value = it },
                        placeholder = {
                            Text(
                                if (isConnected) "Balas ke WhatsApp (aktifkan centang biru)..."
                                else "Gateway terputus — hubungkan untuk membalas"
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("silent_reply_input"),
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AgentSilentIndigo,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface
                        ),
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (!isSending && replyInput.isNotBlank()) viewModel.sendSilentReply()
                            }
                        )
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(
                                if (replyInput.isNotBlank() && !isSending) AgentWhatsAppGreen
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                            .clickable(enabled = replyInput.isNotBlank() && !isSending) {
                                viewModel.sendSilentReply()
                            }
                            .testTag("silent_reply_send_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSending) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Send,
                                contentDescription = "Kirim Balasan",
                                tint = if (replyInput.isNotBlank()) Color.White
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SilentMessageBubble(
    message: SilentMessageEntity,
    showSenderLabel: Boolean,
    isDownloadingMedia: Boolean,
    canDownloadMedia: Boolean,
    onDownloadMedia: () -> Unit,
    onCopyText: () -> Unit
) {
    val isOutgoing = message.isOutgoing
    val timeText = remember(message.timestamp) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.timestamp))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isOutgoing) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier.widthIn(max = 290.dp),
            horizontalAlignment = if (isOutgoing) Alignment.End else Alignment.Start
        ) {
            Surface(
                shape = RoundedCornerShape(
                    topStart = 16.dp,
                    topEnd = 16.dp,
                    bottomStart = if (isOutgoing) 16.dp else 4.dp,
                    bottomEnd = if (isOutgoing) 4.dp else 16.dp
                ),
                color = if (isOutgoing) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
                tonalElevation = 1.dp
            ) {
                Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                    if (showSenderLabel) {
                        Text(
                            text = SilentInboxLogic.formatSenderLabel(
                                senderName = message.senderName,
                                senderPhone = message.senderPhone,
                                senderJid = message.senderJid
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = AgentSilentIndigo
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                    }

                    // Media attachment block when not plain text
                    if (message.mediaType != SilentMessageEntity.MEDIA_TYPE_TEXT) {
                        SilentMediaAttachmentCard(
                            message = message,
                            isDownloading = isDownloadingMedia,
                            canDownload = canDownloadMedia,
                            onDownload = onDownloadMedia
                        )
                        if (message.content.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }

                    if (message.content.isNotBlank() || message.mediaType == SilentMessageEntity.MEDIA_TYPE_TEXT) {
                        Text(
                            text = message.content.ifBlank { "(Pesan kosong)" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isOutgoing) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Row(
                        modifier = Modifier.align(Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (!isOutgoing) {
                            if (!message.readReceiptSent) {
                                Icon(
                                    imageVector = Icons.Default.VisibilityOff,
                                    contentDescription = "Belum dikirim centang biru",
                                    tint = AgentSilentIndigo,
                                    modifier = Modifier.size(12.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.DoneAll,
                                    contentDescription = "Centang biru normal terkirim",
                                    tint = WhatsAppBlueTick,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Default.DoneAll,
                                contentDescription = "Terkirim",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                                modifier = Modifier.size(13.dp)
                            )
                        }

                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )

                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Salin",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier
                                .size(12.dp)
                                .clickable { onCopyText() }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SilentMediaAttachmentCard(
    message: SilentMessageEntity,
    isDownloading: Boolean,
    canDownload: Boolean,
    onDownload: () -> Unit
) {
    val localFile = remember(message.localMediaPath) {
        if (message.localMediaPath.isNotBlank()) File(message.localMediaPath) else null
    }
    val hasLocalFile = localFile != null && localFile.exists() && localFile.length() > 0L

    if (message.mediaType == SilentMessageEntity.MEDIA_TYPE_IMAGE && hasLocalFile) {
        val bitmap by produceState<Bitmap?>(initialValue = null, key1 = message.localMediaPath) {
            value = withContext(Dispatchers.IO) {
                try {
                    BitmapFactory.decodeFile(message.localMediaPath)
                } catch (_: Exception) {
                    null
                }
            }
        }

        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = message.content.ifBlank { "Foto masuk" },
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
            return
        }
    }

    val (icon, label) = when (message.mediaType) {
        SilentMessageEntity.MEDIA_TYPE_IMAGE -> Icons.Default.Image to "Foto"
        SilentMessageEntity.MEDIA_TYPE_AUDIO -> Icons.Default.GraphicEq to "Voice Note / Audio"
        SilentMessageEntity.MEDIA_TYPE_VIDEO -> Icons.Default.Videocam to "Video"
        else -> Icons.Default.Description to (message.fileName.ifBlank { "Dokumen" })
    }

    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = AgentSilentIndigo,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (message.mimeType.isNotBlank()) {
                        Text(
                            text = message.mimeType,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (hasLocalFile) {
                Text(
                    text = "Tersimpan lokal: ${localFile!!.name}",
                    style = MaterialTheme.typography.labelSmall,
                    color = AgentWhatsAppGreen
                )
            } else if (canDownload) {
                OutlinedButton(
                    onClick = onDownload,
                    enabled = !isDownloading,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AgentSilentIndigo),
                    modifier = Modifier.height(32.dp)
                ) {
                    if (isDownloading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = AgentSilentIndigo
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Mengunduh...", style = MaterialTheme.typography.labelSmall)
                    } else {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Unduh Lokal (Tanpa Centang Biru)", style = MaterialTheme.typography.labelSmall)
                    }
                }
            } else {
                Text(
                    text = "Media diterima pada sesi sebelumnya (unduh hanya tersedia pada sesi aktif).",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SilentStatusBanner(
    message: String,
    onDismiss: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Tutup pesan status",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
    }
}

private fun formatConversationTime(timestampMs: Long): String {
    val now = System.currentTimeMillis()
    val diff = now - timestampMs
    val pattern = if (diff < 24L * 60L * 60L * 1000L) "HH:mm" else "dd MMM"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(timestampMs))
}
