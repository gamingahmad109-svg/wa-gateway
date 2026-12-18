package com.example.ui.chat

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallMissed
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MarkChatUnread
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.agent.storage.entity.SilentMessageEntity
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.AgentSilentIndigo
import com.example.ui.theme.AgentWhatsAppGreen
import com.example.wagateway.SilentConversationSummary
import com.example.wagateway.SilentInboxFilter
import com.example.wagateway.SilentInboxLogic
import com.example.wagateway.WaContactItem
import com.example.wagateway.WaGatewayViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val WhatsAppBlueTick = Color(0xFF38BDF8)
private val QuickReactionEmojis = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")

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
    val downloadConfig by viewModel.silentDownloadConfig.collectAsState()
    val syncedContacts by viewModel.syncedContacts.collectAsState()
    val isRefreshingContacts by viewModel.isRefreshingContacts.collectAsState()

    var showMenu by remember { mutableStateOf(false) }
    var showClearAllDialog by remember { mutableStateOf(false) }
    var showNewChatDialog by remember { mutableStateOf(false) }
    var showDeleteSelectedDialog by remember { mutableStateOf(false) }
    var selectedChatJids by remember { mutableStateOf(emptySet<String>()) }

    val isSelectionMode = selectedChatJids.isNotEmpty()

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.setCustomDownloadFolderUri(uri)
        }
    }

    LaunchedEffect(conversations) {
        if (selectedChatJids.isNotEmpty()) {
            val existing = conversations.map { it.chatJid }.toSet()
            val valid = selectedChatJids.intersect(existing)
            if (valid.size != selectedChatJids.size) {
                selectedChatJids = valid
            }
        }
    }

    val filteredConversations = remember(conversations, activeFilter, searchQuery) {
        SilentInboxLogic.filterSummaries(conversations, activeFilter, searchQuery)
    }

    if (showNewChatDialog) {
        LaunchedEffect(Unit) {
            if (syncedContacts.isEmpty() && isConnected) {
                viewModel.refreshContacts()
            }
        }
        StartNewChatDialog(
            isConnected = isConnected,
            contacts = syncedContacts,
            isRefreshingContacts = isRefreshingContacts,
            onRefreshContacts = { viewModel.refreshContacts() },
            onDismiss = { showNewChatDialog = false },
            onConfirm = { phone, initialMsg ->
                showNewChatDialog = false
                viewModel.startNewSilentChat(phone, initialMsg)
            }
        )
    }

    if (showDeleteSelectedDialog && selectedChatJids.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showDeleteSelectedDialog = false },
            title = { Text("Hapus ${selectedChatJids.size} percakapan lokal?") },
            text = {
                Text("Riwayat lokal untuk ${selectedChatJids.size} sesi yang dipilih akan dihapus dari perangkat ini. Chat di WhatsApp resmi tidak terpengaruh.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val targets = selectedChatJids
                        selectedChatJids = emptySet()
                        showDeleteSelectedDialog = false
                        viewModel.deleteSilentChats(targets)
                    }
                ) {
                    Text("Hapus", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteSelectedDialog = false }) {
                    Text("Batal")
                }
            }
        )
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
                        selectedChatJids = emptySet()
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

        // Multi-Select Contextual Toolbar OR Search & Action bar
        if (isSelectionMode) {
            val allSelectedPinned = remember(selectedChatJids, conversations) {
                selectedChatJids.isNotEmpty() && selectedChatJids.all { jid ->
                    conversations.find { it.chatJid == jid }?.isPinned == true
                }
            }
            val visibleJids = remember(filteredConversations) {
                filteredConversations.map { it.chatJid }.toSet()
            }

            Surface(
                color = AgentSilentIndigo.copy(alpha = 0.14f),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("silent_selection_toolbar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { selectedChatJids = emptySet() }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Batal pilih",
                            tint = AgentSilentIndigo
                        )
                    }

                    Text(
                        text = "${selectedChatJids.size} dipilih",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = AgentSilentIndigo,
                        modifier = Modifier.weight(1f)
                    )

                    IconButton(
                        onClick = {
                            selectedChatJids = if (visibleJids.isNotEmpty() && visibleJids.all { it in selectedChatJids }) {
                                emptySet()
                            } else {
                                selectedChatJids + visibleJids
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.SelectAll,
                            contentDescription = "Pilih semua",
                            tint = AgentSilentIndigo
                        )
                    }

                    IconButton(
                        onClick = {
                            val targets = selectedChatJids
                            selectedChatJids = emptySet()
                            viewModel.pinSilentChats(targets, !allSelectedPinned)
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.PushPin,
                            contentDescription = if (allSelectedPinned) "Lepas sematkan" else "Sematkan ke atas",
                            tint = AgentSilentIndigo
                        )
                    }

                    IconButton(
                        onClick = {
                            val targets = selectedChatJids
                            selectedChatJids = emptySet()
                            viewModel.markSilentChatsReadLocally(targets)
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.DoneAll,
                            contentDescription = "Tandai dibaca (Silent)",
                            tint = AgentSilentIndigo
                        )
                    }

                    IconButton(onClick = { showDeleteSelectedDialog = true }) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Hapus pilihan",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        } else {
            // Search, Start New Chat & Filter bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { viewModel.silentSearchQuery.value = it },
                        placeholder = { Text("Cari kontak, grup, pesan...", maxLines = 1) },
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

                    FilledTonalButton(
                        onClick = { showNewChatDialog = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(44.dp)
                            .testTag("silent_new_chat_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Chat Baru", style = MaterialTheme.typography.labelMedium)
                    }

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
                            if (conversations.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("Pilih Banyak Sesi") },
                                    onClick = {
                                        showMenu = false
                                        val first = filteredConversations.firstOrNull()?.chatJid
                                            ?: conversations.firstOrNull()?.chatJid
                                        if (first != null) {
                                            selectedChatJids = setOf(first)
                                        }
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.SelectAll,
                                            contentDescription = null,
                                            tint = AgentSilentIndigo
                                        )
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Ubah Folder Unduhan") },
                                onClick = {
                                    showMenu = false
                                    folderPickerLauncher.launch(null)
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.FolderOpen,
                                        contentDescription = null,
                                        tint = AgentSilentIndigo
                                    )
                                }
                            )
                            if (conversations.isNotEmpty()) {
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

                // Active Download Folder Indicator
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { folderPickerLauncher.launch(null) }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Lokasi unduhan: ${downloadConfig.describeTarget()} · Ketuk untuk ubah",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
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
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        EmptyStateCard(
                            icon = Icons.Outlined.MarkChatUnread,
                            title = "Belum ada pesan masuk",
                            subtitle = if (isConnected) {
                                "Semua pesan masuk WhatsApp (pribadi & grup, teks & media) akan otomatis tersimpan di sini, atau mulai chat baru ke nomor tujuan."
                            } else {
                                "Hubungkan WhatsApp Gateway di Beranda terlebih dahulu agar pesan masuk dapat direkam ke Silent Inbox."
                            }
                        )
                        Button(onClick = { showNewChatDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Mulai Chat Baru")
                        }
                    }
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
                    val isSelected = item.chatJid in selectedChatJids
                    SilentConversationRow(
                        summary = item,
                        isSelectionMode = isSelectionMode,
                        isSelected = isSelected,
                        onClick = {
                            if (isSelectionMode) {
                                selectedChatJids = if (isSelected) {
                                    selectedChatJids - item.chatJid
                                } else {
                                    selectedChatJids + item.chatJid
                                }
                            } else {
                                viewModel.openSilentChat(item.chatJid)
                            }
                        },
                        onLongClick = {
                            selectedChatJids = if (isSelected) {
                                selectedChatJids - item.chatJid
                            } else {
                                selectedChatJids + item.chatJid
                            }
                        }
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
private fun StartNewChatDialog(
    isConnected: Boolean,
    contacts: List<WaContactItem>,
    isRefreshingContacts: Boolean,
    onRefreshContacts: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (phoneOrJid: String, initialMessage: String) -> Unit
) {
    var targetInput by remember { mutableStateOf("") }
    var initialMsgInput by remember { mutableStateOf("") }
    val normalizedPreview = remember(targetInput) {
        SilentInboxLogic.normalizeTargetJid(targetInput)
    }
    val filteredContacts = remember(contacts, targetInput) {
        val q = targetInput.trim().lowercase()
        val digits = q.filter { it.isDigit() }
        val intlDigits = if (digits.startsWith("0") && digits.length >= 4) "62" + digits.substring(1) else digits
        if (q.isEmpty()) {
            contacts.take(40)
        } else {
            contacts.filter { c ->
                c.name.lowercase().contains(q) ||
                    c.businessName.lowercase().contains(q) ||
                    c.phone.contains(digits) ||
                    (intlDigits.isNotEmpty() && c.phone.contains(intlDigits)) ||
                    c.jid.lowercase().contains(q)
            }.take(40)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Mulai Chat WhatsApp Baru",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onRefreshContacts,
                    enabled = isConnected && !isRefreshingContacts,
                    modifier = Modifier.size(32.dp)
                ) {
                    if (isRefreshingContacts) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Muat ulang kontak WhatsApp",
                            modifier = Modifier.size(18.dp),
                            tint = AgentSilentIndigo
                        )
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Pilih dari kontak WhatsApp atau ketik nomor HP / nama untuk mencari.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = targetInput,
                    onValueChange = { targetInput = it },
                    label = { Text("Cari kontak / Nomor WA / JID") },
                    placeholder = { Text("Nama kontak atau 081234567890") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_chat_phone_input")
                )

                if (filteredContacts.isNotEmpty()) {
                    Text(
                        text = "Kontak Tersinkron (${filteredContacts.size})",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = AgentSilentIndigo
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 190.dp)
                    ) {
                        LazyColumn(contentPadding = PaddingValues(vertical = 4.dp)) {
                            items(filteredContacts, key = { it.jid }) { contact ->
                                val isPicked = normalizedPreview == contact.jid
                                val formattedPhone = SilentInboxLogic.formatInternationalPhone(contact.phone)
                                    .ifBlank { SilentInboxLogic.formatInternationalPhone(contact.jid) }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (isPicked) AgentSilentIndigo.copy(alpha = 0.14f) else Color.Transparent
                                        )
                                        .clickable { targetInput = contact.jid }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SilentAvatar(
                                        avatarPath = contact.avatarPath,
                                        isGroup = false,
                                        isSelected = isPicked,
                                        size = 34.dp
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = contact.name.ifBlank { formattedPhone.ifBlank { contact.jid } },
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (formattedPhone.isNotBlank()) {
                                            Text(
                                                text = formattedPhone,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (contacts.isEmpty() && isConnected && !isRefreshingContacts) {
                    Text(
                        text = "Belum ada daftar kontak lokal — ketuk ikon muat ulang atau ketik nomor manual.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (normalizedPreview != null) {
                    val formatted = SilentInboxLogic.formatInternationalPhone(normalizedPreview)
                        .ifBlank { normalizedPreview }
                    Text(
                        text = "Tujuan valid: $formatted",
                        style = MaterialTheme.typography.labelSmall,
                        color = AgentWhatsAppGreen
                    )
                } else if (targetInput.isNotBlank() && filteredContacts.isEmpty()) {
                    Text(
                        text = "Ketik nomor valid (minimal 7 digit) atau pilih kontak di atas.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                OutlinedTextField(
                    value = initialMsgInput,
                    onValueChange = { initialMsgInput = it },
                    label = { Text("Pesan pertama (opsional)") },
                    placeholder = {
                        Text(
                            if (isConnected) "Halo, permisi..."
                            else "Gateway terputus — Anda tetap bisa buka ruang chat dulu"
                        )
                    },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = normalizedPreview != null,
                onClick = { onConfirm(targetInput, initialMsgInput) }
            ) {
                Text(if (initialMsgInput.isNotBlank()) "Buka & Kirim" else "Buka Chat")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

@Composable
private fun SilentAvatar(
    avatarPath: String,
    isGroup: Boolean,
    isSelected: Boolean = false,
    size: Dp = 44.dp
) {
    val context = LocalContext.current
    val avatarBitmap by produceState<Bitmap?>(initialValue = null, key1 = avatarPath) {
        value = if (avatarPath.isNotBlank()) {
            withContext(Dispatchers.IO) {
                SilentMediaUriHelper.loadPreviewBitmap(context, avatarPath, maxDim = 256)
            }
        } else {
            null
        }
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(
                if (isSelected) AgentSilentIndigo
                else if (isGroup) MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f)
                else AgentSilentIndigo.copy(alpha = 0.14f)
            ),
        contentAlignment = Alignment.Center
    ) {
        when {
            isSelected -> Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(size * 0.5f)
            )
            avatarBitmap != null -> Image(
                bitmap = avatarBitmap!!.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            else -> Icon(
                imageVector = if (isGroup) Icons.Default.Group else Icons.Default.Person,
                contentDescription = null,
                tint = if (isGroup) MaterialTheme.colorScheme.secondary else AgentSilentIndigo,
                modifier = Modifier.size(size * 0.5f)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SilentConversationRow(
    summary: SilentConversationSummary,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val timeText = remember(summary.lastTimestamp) {
        if (summary.lastTimestamp > 0L) formatConversationTime(summary.lastTimestamp) else "Baru"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (isSelected) AgentSilentIndigo.copy(alpha = 0.10f) else Color.Transparent
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSelectionMode) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onClick() },
                modifier = Modifier.padding(end = 6.dp)
            )
        }

        SilentAvatar(
            avatarPath = summary.avatarPath,
            isGroup = summary.isGroup,
            isSelected = isSelected,
            size = 44.dp
        )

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
                Spacer(modifier = Modifier.width(6.dp))
                if (summary.isPinned) {
                    Icon(
                        imageVector = Icons.Default.PushPin,
                        contentDescription = "Disematkan",
                        tint = AgentSilentIndigo,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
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
    val context = LocalContext.current
    val conversations by viewModel.silentConversations.collectAsState()
    val messages by viewModel.selectedSilentMessages.collectAsState()
    val replyInput by viewModel.silentReplyInput.collectAsState()
    val isSending by viewModel.isSendingSilentReply.collectAsState()
    val isConnected by viewModel.isConnected.collectAsState()
    val downloadingIds by viewModel.downloadingSilentMediaIds.collectAsState()
    val statusMessage by viewModel.silentStatusMessage.collectAsState()
    val downloadConfig by viewModel.silentDownloadConfig.collectAsState()
    val replyingTo by viewModel.replyingToMessage.collectAsState()

    val currentSummary = remember(conversations, chatJid) {
        conversations.find { it.chatJid == chatJid }
    }
    val isPinned = currentSummary?.isPinned == true
    val avatarPath = currentSummary?.avatarPath.orEmpty()

    val isGroup = remember(chatJid, messages) {
        chatJid.endsWith("@g.us") || messages.any { it.isGroup }
    }
    val identity = remember(chatJid, isGroup, messages, currentSummary) {
        if (messages.isEmpty() && currentSummary != null) {
            com.example.wagateway.SilentConversationIdentity(
                displayTitle = currentSummary.displayTitle,
                displayPhone = currentSummary.displayPhone,
                displayBio = currentSummary.displayBio
            )
        } else {
            SilentInboxLogic.resolveConversationIdentity(chatJid, isGroup, messages)
        }
    }
    val displayTitle = identity.displayTitle
    val displayPhone = identity.displayPhone
    val displayBio = identity.displayBio
    val pendingReceiptCount = remember(messages) {
        messages.count {
            !it.isOutgoing && !it.readReceiptSent && it.whatsappMessageId.isNotBlank() &&
                it.mediaType != SilentMessageEntity.MEDIA_TYPE_CALL
        }
    }

    val listState = rememberLazyListState()
    val clipboardManager = LocalClipboardManager.current
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var editHistoryTarget by remember { mutableStateOf<SilentMessageEntity?>(null) }

    // Outgoing media attachment states
    var pendingPickerType by remember { mutableStateOf<String?>(null) }
    var pendingAttachmentUri by remember { mutableStateOf<Uri?>(null) }
    var pendingAttachmentType by remember { mutableStateOf<String?>(null) }
    var pendingAttachmentName by remember { mutableStateOf("") }
    var sendAsVoiceNote by remember { mutableStateOf(false) }
    var showAttachMenu by remember { mutableStateOf(false) }

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val pickedType = pendingPickerType
        if (uri != null && pickedType != null) {
            pendingAttachmentUri = uri
            pendingAttachmentType = pickedType
            pendingAttachmentName = SilentMediaUriHelper.resolveDisplayName(context, uri.toString(), "media")
            sendAsVoiceNote = pickedType == SilentMessageEntity.MEDIA_TYPE_AUDIO
        }
        pendingPickerType = null
    }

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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SilentAvatar(avatarPath = avatarPath, isGroup = isGroup, size = 54.dp)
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

    if (editHistoryTarget != null) {
        val targetMsg = editHistoryTarget!!
        val historyEntries = remember(targetMsg.editHistoryJson) {
            SilentInboxLogic.parseEditHistory(targetMsg.editHistoryJson)
        }
        AlertDialog(
            onDismissRequest = { editHistoryTarget = null },
            title = {
                Text(
                    text = "Riwayat Edit Pesan",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        color = AgentSilentIndigo.copy(alpha = 0.10f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "Versi Terbaru · ${formatEditTime(targetMsg.editedAt.takeIf { it > 0L } ?: targetMsg.timestamp)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = AgentSilentIndigo
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = targetMsg.content.ifBlank { "(Kosong)" },
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    historyEntries.reversed().forEachIndexed { idx, entry ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "Versi Sebelumnya #${historyEntries.size - idx} · ${formatEditTime(entry.timestamp)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = entry.text.ifBlank { "(Kosong)" },
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editHistoryTarget = null }) {
                    Text("Tutup")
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
                    SilentAvatar(
                        avatarPath = avatarPath,
                        isGroup = isGroup,
                        size = 36.dp
                    )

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

                IconButton(onClick = { viewModel.toggleSilentPin(chatJid, isPinned) }) {
                    Icon(
                        imageVector = Icons.Default.PushPin,
                        contentDescription = if (isPinned) "Lepas sematkan chat" else "Sematkan chat",
                        tint = if (isPinned) AgentSilentIndigo else MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
        if (messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                EmptyStateCard(
                    icon = Icons.Outlined.MarkChatUnread,
                    title = "Siap memulai chat",
                    subtitle = "Kirim pesan teks atau lampirkan foto, video, audio, maupun dokumen ke $displayTitle melalui panel di bawah."
                )
            }
        } else {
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
                        downloadLocationLabel = downloadConfig.describeTarget(),
                        onDownloadMedia = { viewModel.downloadSilentMedia(msg) },
                        onExportMedia = { viewModel.exportSilentMediaToDownloads(msg) },
                        onReplyTo = { viewModel.setReplyingTo(msg) },
                        onSendReaction = { emoji -> viewModel.sendSilentReaction(msg, emoji) },
                        onShowEditHistory = { editHistoryTarget = msg },
                        onCopyText = {
                            val copyable = msg.content.ifBlank { SilentInboxLogic.formatMessagePreview(msg) }
                            clipboardManager.setText(AnnotatedString(copyable))
                        }
                    )
                }
            }
        }

        // Reply & Media Composer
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
                        text = "Mengirim pesan akan menandai $pendingReceiptCount pesan masuk sebagai dibaca (centang biru normal)",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = AgentSilentIndigo,
                        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
                    )
                }

                // Quoted Reply Banner when user chooses "Balas" on a message bubble
                if (replyingTo != null) {
                    val target = replyingTo!!
                    val targetName = if (target.isOutgoing) {
                        "Anda"
                    } else {
                        SilentInboxLogic.formatSenderLabel(target.senderName, target.senderPhone, target.senderJid)
                    }
                    Surface(
                        color = AgentSilentIndigo.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(30.dp)
                                    .background(AgentSilentIndigo, RoundedCornerShape(2.dp))
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Membalas $targetName",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = AgentSilentIndigo
                                )
                                Text(
                                    text = target.content.ifBlank { SilentInboxLogic.formatMessagePreview(target) },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { viewModel.clearReplyingTo() },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Batalkan kutipan balasan",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                // Staged Media Attachment Preview Strip
                if (pendingAttachmentUri != null && pendingAttachmentType != null) {
                    Surface(
                        color = AgentSilentIndigo.copy(alpha = 0.10f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                val attachIcon = when (pendingAttachmentType) {
                                    SilentMessageEntity.MEDIA_TYPE_IMAGE -> Icons.Default.Image
                                    SilentMessageEntity.MEDIA_TYPE_VIDEO -> Icons.Default.Videocam
                                    SilentMessageEntity.MEDIA_TYPE_AUDIO -> Icons.Default.GraphicEq
                                    else -> Icons.Default.Description
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = attachIcon,
                                        contentDescription = null,
                                        tint = AgentSilentIndigo,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = pendingAttachmentName.ifBlank { "Media siap dikirim" },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        pendingAttachmentUri = null
                                        pendingAttachmentType = null
                                        pendingAttachmentName = ""
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Batalkan lampiran",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            if (pendingAttachmentType == SilentMessageEntity.MEDIA_TYPE_AUDIO) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Kirim sebagai Voice Note (PTT)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Switch(
                                        checked = sendAsVoiceNote,
                                        onCheckedChange = { sendAsVoiceNote = it }
                                    )
                                }
                            }
                        }
                    }
                }

                val hasOutgoingContent = replyInput.isNotBlank() || pendingAttachmentUri != null
                val sendAction = {
                    val stagedUri = pendingAttachmentUri
                    val stagedType = pendingAttachmentType
                    if (stagedUri != null && stagedType != null) {
                        pendingAttachmentUri = null
                        pendingAttachmentType = null
                        pendingAttachmentName = ""
                        viewModel.sendSilentMediaFromUri(
                            uri = stagedUri,
                            mediaType = stagedType,
                            caption = replyInput,
                            voiceNote = sendAsVoiceNote
                        )
                    } else if (replyInput.isNotBlank()) {
                        viewModel.sendSilentReply()
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        IconButton(
                            onClick = { showAttachMenu = true },
                            enabled = !isSending
                        ) {
                            Icon(
                                imageVector = Icons.Default.AttachFile,
                                contentDescription = "Lampirkan media",
                                tint = if (pendingAttachmentUri != null) AgentSilentIndigo
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        DropdownMenu(
                            expanded = showAttachMenu,
                            onDismissRequest = { showAttachMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Foto") },
                                onClick = {
                                    showAttachMenu = false
                                    pendingPickerType = SilentMessageEntity.MEDIA_TYPE_IMAGE
                                    mediaPickerLauncher.launch(arrayOf("image/*"))
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.Image, contentDescription = null, tint = AgentSilentIndigo)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Video") },
                                onClick = {
                                    showAttachMenu = false
                                    pendingPickerType = SilentMessageEntity.MEDIA_TYPE_VIDEO
                                    mediaPickerLauncher.launch(arrayOf("video/*"))
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.Videocam, contentDescription = null, tint = AgentSilentIndigo)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Audio / Voice Note") },
                                onClick = {
                                    showAttachMenu = false
                                    pendingPickerType = SilentMessageEntity.MEDIA_TYPE_AUDIO
                                    mediaPickerLauncher.launch(arrayOf("audio/*"))
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = AgentSilentIndigo)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Dokumen") },
                                onClick = {
                                    showAttachMenu = false
                                    pendingPickerType = SilentMessageEntity.MEDIA_TYPE_DOCUMENT
                                    mediaPickerLauncher.launch(arrayOf("*/*"))
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.Description, contentDescription = null, tint = AgentSilentIndigo)
                                }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = replyInput,
                        onValueChange = { viewModel.silentReplyInput.value = it },
                        placeholder = {
                            Text(
                                when {
                                    !isConnected -> "Gateway terputus — hubungkan untuk mengirim"
                                    pendingAttachmentUri != null -> "Tambah keterangan media (opsional)..."
                                    else -> "Tulis pesan ke WhatsApp..."
                                }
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
                                if (!isSending && hasOutgoingContent) sendAction()
                            }
                        )
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(
                                if (hasOutgoingContent && !isSending) AgentWhatsAppGreen
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                            .clickable(enabled = hasOutgoingContent && !isSending) {
                                sendAction()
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
                                contentDescription = "Kirim Pesan / Media",
                                tint = if (hasOutgoingContent) Color.White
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

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun SilentMessageBubble(
    message: SilentMessageEntity,
    showSenderLabel: Boolean,
    isDownloadingMedia: Boolean,
    canDownloadMedia: Boolean,
    downloadLocationLabel: String,
    onDownloadMedia: () -> Unit,
    onExportMedia: () -> Unit,
    onReplyTo: () -> Unit,
    onSendReaction: (String) -> Unit,
    onShowEditHistory: () -> Unit,
    onCopyText: () -> Unit
) {
    val timeText = remember(message.timestamp) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.timestamp))
    }

    // Dedicated Call Log Card inside chat timeline
    if (message.mediaType == SilentMessageEntity.MEDIA_TYPE_CALL) {
        val isMissed = message.callStatus.equals("missed", ignoreCase = true)
        val isVideo = message.callType.equals("video", ignoreCase = true)
        val callTint = if (isMissed) MaterialTheme.colorScheme.error else AgentWhatsAppGreen
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = callTint.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, callTint.copy(alpha = 0.30f)),
                modifier = Modifier.widthIn(max = 310.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = when {
                            isMissed -> Icons.Default.CallMissed
                            isVideo -> Icons.Default.Videocam
                            else -> Icons.Default.Call
                        },
                        contentDescription = null,
                        tint = callTint,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = SilentInboxLogic.formatCallTitle(message.callType, message.callStatus),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = callTint
                        )
                        val callerSub = SilentInboxLogic.formatSenderLabel(
                            message.senderName,
                            message.senderPhone,
                            message.senderJid
                        )
                        Text(
                            text = "$callerSub · $timeText",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        return
    }

    val isOutgoing = message.isOutgoing
    var showReactionBar by remember(message.id) { mutableStateOf(false) }
    val reactionSummary = remember(message.reactionsJson) {
        SilentInboxLogic.summarizeReactions(message.reactionsJson)
    }
    val myReactionEmoji = remember(message.reactionsJson) {
        SilentInboxLogic.parseReactions(message.reactionsJson)
            .firstOrNull { it.sender.equals("Me", ignoreCase = true) }?.emoji
    }
    val editHistory = remember(message.editHistoryJson) {
        SilentInboxLogic.parseEditHistory(message.editHistoryJson)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isOutgoing) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier.widthIn(max = 296.dp),
            horizontalAlignment = if (isOutgoing) Alignment.End else Alignment.Start
        ) {
            if (showReactionBar && message.whatsappMessageId.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 4.dp,
                    shadowElevation = 3.dp,
                    modifier = Modifier.padding(bottom = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        QuickReactionEmojis.forEach { emoji ->
                            val selected = myReactionEmoji == emoji
                            Text(
                                text = emoji,
                                fontSize = 17.sp,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(
                                        if (selected) AgentSilentIndigo.copy(alpha = 0.2f) else Color.Transparent
                                    )
                                    .clickable {
                                        showReactionBar = false
                                        onSendReaction(emoji)
                                    }
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                        IconButton(
                            onClick = { showReactionBar = false },
                            modifier = Modifier.size(22.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Tutup reaksi",
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(
                    topStart = 16.dp,
                    topEnd = 16.dp,
                    bottomStart = if (isOutgoing) 16.dp else 4.dp,
                    bottomEnd = if (isOutgoing) 4.dp else 16.dp
                ),
                color = when {
                    message.isDeletedBySender -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                    isOutgoing -> MaterialTheme.colorScheme.primaryContainer
                    else -> MaterialTheme.colorScheme.surfaceVariant
                },
                border = if (message.isDeletedBySender) {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
                } else null,
                tonalElevation = 1.dp,
                modifier = Modifier.combinedClickable(
                    onClick = {},
                    onLongClick = {
                        if (message.whatsappMessageId.isNotBlank()) {
                            showReactionBar = !showReactionBar
                        }
                    }
                )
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

                    // Anti-Delete banner preserving original deleted message locally
                    if (message.isDeletedBySender) {
                        Surface(
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "Dihapus pengirim · Pesan asli tersimpan",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }

                    // Quoted Reply snippet block
                    if (message.replyToMessageId.isNotBlank() || message.replyToPreview.isNotBlank()) {
                        val quotedSenderTitle = when {
                            message.replyToSender.equals("Me", ignoreCase = true) -> "Anda"
                            message.replyToSender.isNotBlank() ->
                                SilentInboxLogic.formatDisplayName(message.replyToSender, isGroup = false)
                            else -> "Pesan dibalas"
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(26.dp)
                                        .background(AgentSilentIndigo, RoundedCornerShape(2.dp))
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Column {
                                    Text(
                                        text = quotedSenderTitle,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        fontWeight = FontWeight.Bold,
                                        color = AgentSilentIndigo,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = message.replyToPreview.ifBlank { "Pesan" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // Media attachment block when not plain text
                    if (message.mediaType != SilentMessageEntity.MEDIA_TYPE_TEXT) {
                        SilentMediaAttachmentCard(
                            message = message,
                            isDownloading = isDownloadingMedia,
                            canDownload = canDownloadMedia,
                            downloadLocationLabel = downloadLocationLabel,
                            onDownload = onDownloadMedia,
                            onExport = onExportMedia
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

                    if (message.isEdited) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Surface(
                            color = AgentSilentIndigo.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.clickable(enabled = editHistory.isNotEmpty()) {
                                onShowEditHistory()
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.History,
                                    contentDescription = "Riwayat edit",
                                    tint = AgentSilentIndigo,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = if (editHistory.isNotEmpty()) {
                                        "Diedit (${editHistory.size}x) · Lihat riwayat"
                                    } else {
                                        "Diedit"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontStyle = FontStyle.Italic
                                    ),
                                    color = AgentSilentIndigo
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Row(
                        modifier = Modifier.align(Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (message.whatsappMessageId.isNotBlank()) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Reply,
                                contentDescription = "Balas kutip pesan ini",
                                tint = AgentSilentIndigo.copy(alpha = 0.85f),
                                modifier = Modifier
                                    .size(13.dp)
                                    .clickable { onReplyTo() }
                            )
                            Icon(
                                imageVector = Icons.Default.EmojiEmotions,
                                contentDescription = "Beri reaksi emoji",
                                tint = AgentSilentIndigo.copy(alpha = 0.85f),
                                modifier = Modifier
                                    .size(13.dp)
                                    .clickable { showReactionBar = !showReactionBar }
                            )
                        }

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

            if (reactionSummary.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 3.dp)
                ) {
                    reactionSummary.forEach { (emoji, count) ->
                        val mine = myReactionEmoji == emoji
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (mine) AgentSilentIndigo.copy(alpha = 0.18f)
                            else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (mine) AgentSilentIndigo else MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                            ),
                            modifier = Modifier.clickable(enabled = message.whatsappMessageId.isNotBlank()) {
                                onSendReaction(emoji)
                            }
                        ) {
                            Text(
                                text = if (count > 1) "$emoji $count" else emoji,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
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
    downloadLocationLabel: String,
    onDownload: () -> Unit,
    onExport: () -> Unit
) {
    val context = LocalContext.current
    val hasLocalFile = remember(message.localMediaPath) {
        SilentMediaUriHelper.isMediaReadable(context, message.localMediaPath)
    }
    val localDisplayName = remember(message.localMediaPath, message.fileName) {
        if (hasLocalFile) {
            SilentMediaUriHelper.resolveDisplayName(
                context = context,
                pathOrUri = message.localMediaPath,
                fallback = message.fileName.ifBlank { "media" }
            )
        } else {
            message.fileName
        }
    }

    var showImageViewer by remember { mutableStateOf(false) }
    var showVideoPlayer by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Highlight View-Once badge ("Sekali Lihat" preserved locally without blue ticks/view-once open receipt)
        if (message.isViewOnce) {
            Surface(
                color = AgentSilentIndigo.copy(alpha = 0.14f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Visibility,
                        contentDescription = null,
                        tint = AgentSilentIndigo,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = if (hasLocalFile) {
                            "Sekali Lihat · Tersimpan Lokal (Bisa dibuka berulang)"
                        } else {
                            "Pesan Sekali Lihat (Unduh lokal tanpa centang biru)"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = AgentSilentIndigo
                    )
                }
            }
        }

        // 0. Sticker Preview + Save Button
        if (message.mediaType == SilentMessageEntity.MEDIA_TYPE_STICKER && hasLocalFile) {
            val bitmap by produceState<Bitmap?>(initialValue = null, key1 = message.localMediaPath) {
                value = withContext(Dispatchers.IO) {
                    SilentMediaUriHelper.loadPreviewBitmap(context, message.localMediaPath, maxDim = 512)
                }
            }
            if (bitmap != null) {
                if (showImageViewer) {
                    InAppImageViewerDialog(
                        bitmap = bitmap!!,
                        pathOrUri = message.localMediaPath,
                        caption = "Stiker WhatsApp",
                        mimeType = message.mimeType,
                        onDismiss = { showImageViewer = false }
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Image(
                        bitmap = bitmap!!.asImageBitmap(),
                        contentDescription = "Stiker WhatsApp",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(136.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showImageViewer = true }
                    )
                    OutlinedButton(
                        onClick = onExport,
                        enabled = !isDownloading,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Save,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Simpan Stiker", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp))
                    }
                }
                return@Column
            }
        }

        // 1. In-app Image Preview + Fullscreen Viewer Dialog (+ View-Once controls)
        if (message.mediaType == SilentMessageEntity.MEDIA_TYPE_IMAGE && hasLocalFile) {
            val bitmap by produceState<Bitmap?>(initialValue = null, key1 = message.localMediaPath) {
                value = withContext(Dispatchers.IO) {
                    SilentMediaUriHelper.loadPreviewBitmap(context, message.localMediaPath)
                }
            }

            if (bitmap != null) {
                if (showImageViewer) {
                    InAppImageViewerDialog(
                        bitmap = bitmap!!,
                        pathOrUri = message.localMediaPath,
                        caption = message.content,
                        mimeType = message.mimeType,
                        onDismiss = { showImageViewer = false }
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Image(
                        bitmap = bitmap!!.asImageBitmap(),
                        contentDescription = message.content.ifBlank { "Foto" },
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showImageViewer = true }
                    )
                    if (message.isViewOnce) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                onClick = { showImageViewer = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Visibility,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Buka Foto", style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(
                                onClick = onExport,
                                enabled = !isDownloading,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Save,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Simpan", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    } else {
                        Text(
                            text = "Ketuk foto untuk memperbesar · ${localDisplayName.ifBlank { "Tersimpan" }}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                return@Column
            }
        }

        // 2. Inline Audio / Voice Note Player directly inside chat bubble
        if (message.mediaType == SilentMessageEntity.MEDIA_TYPE_AUDIO && hasLocalFile) {
            InAppAudioPlayer(
                pathOrUri = message.localMediaPath,
                mimeType = message.mimeType,
                title = localDisplayName.ifBlank { "Voice Note / Audio" }
            )
            if (message.isViewOnce) {
                OutlinedButton(
                    onClick = onExport,
                    enabled = !isDownloading,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Icon(imageVector = Icons.Default.Save, contentDescription = null, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Simpan Permanen", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp))
                }
            }
            return@Column
        }

        // 3. Video Card with In-App Video Player Dialog
        if (message.mediaType == SilentMessageEntity.MEDIA_TYPE_VIDEO && hasLocalFile) {
            if (showVideoPlayer) {
                InAppVideoPlayerDialog(
                    pathOrUri = message.localMediaPath,
                    title = localDisplayName.ifBlank { "Video" },
                    mimeType = message.mimeType,
                    onDismiss = { showVideoPlayer = false }
                )
            }
            Card(
                shape = RoundedCornerShape(10.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Videocam,
                            contentDescription = null,
                            tint = AgentSilentIndigo,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = localDisplayName.ifBlank { "Video" },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Tersimpan lokal · Siap diputar di dalam app",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = AgentWhatsAppGreen
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { showVideoPlayer = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Putar Video", style = MaterialTheme.typography.labelSmall)
                        }
                        if (message.isViewOnce) {
                            OutlinedButton(
                                onClick = onExport,
                                enabled = !isDownloading,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Save,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Simpan", style = MaterialTheme.typography.labelSmall)
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    SilentMediaUriHelper.openExternal(context, message.localMediaPath, message.mimeType)
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Buka Eksternal", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            return@Column
        }

        val (icon, label) = when (message.mediaType) {
            SilentMessageEntity.MEDIA_TYPE_IMAGE -> Icons.Default.Image to "Foto"
            SilentMessageEntity.MEDIA_TYPE_STICKER -> Icons.Default.EmojiEmotions to "Stiker"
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
                            text = localDisplayName.ifBlank { label },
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
                        text = "Tersimpan di $downloadLocationLabel: $localDisplayName",
                        style = MaterialTheme.typography.labelSmall,
                        color = AgentWhatsAppGreen,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    OutlinedButton(
                        onClick = {
                            SilentMediaUriHelper.openExternal(context, message.localMediaPath, message.mimeType)
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Buka Dokumen", style = MaterialTheme.typography.labelSmall)
                    }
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
                            Text("Mengunduh ke $downloadLocationLabel...", style = MaterialTheme.typography.labelSmall)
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
                        text = "Payload media tidak tersedia atau telah dihapus dari perangkat.",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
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

private fun formatEditTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return "-"
    return SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(timestampMs))
}
