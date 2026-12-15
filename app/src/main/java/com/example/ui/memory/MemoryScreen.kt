package com.example.ui.memory

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.agent.model.AgentSession
import com.example.agent.storage.entity.MemoryItemEntity
import com.example.ui.components.AppScreenHeader
import com.example.ui.components.AppSurfaceCard
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MetricTile
import com.example.ui.theme.AgentAmber
import com.example.ui.theme.AgentEmerald
import com.example.wagateway.WaGatewayViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun MemoryItemCard(
    item: MemoryItemEntity,
    onDelete: (() -> Unit)? = null,
    actions: @Composable (() -> Unit)? = null
) {
    val itemTimeFormat = remember { SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()) }
    val statusColor = when (item.status) {
        MemoryItemEntity.STATUS_CANDIDATE -> AgentAmber
        MemoryItemEntity.STATUS_OBSOLETE -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.primary
    }

    AppSurfaceCard(
        modifier = Modifier.testTag("memory_item_${item.id}"),
        contentPadding = 14.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = buildString {
                        append(item.type.lowercase().replaceFirstChar { it.uppercase() })
                        if (!item.conversationId.isNullOrBlank()) {
                            append(" · ")
                            append(item.conversationId)
                        }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onDelete != null) {
                IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Hapus memori",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = item.content,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = buildString {
                append(item.source.ifBlank { "manual" })
                append(" · ")
                append(itemTimeFormat.format(Date(item.updatedAt)))
                if (item.useCount > 0) append(" · dipakai ${item.useCount}x")
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (actions != null) {
            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                actions()
            }
        }
    }
}

enum class MemoryCategory(val label: String, val icon: ImageVector) {
    SESSIONS("Sesi", Icons.AutoMirrored.Filled.Chat),
    EPISODIC("Episodik", Icons.Default.History),
    KNOWLEDGE("Pengetahuan", Icons.Default.Psychology),
    SKILLS("Skills", Icons.Default.AutoAwesome),
    LEARNING("Belajar", Icons.Default.Lightbulb)
}

private const val MAX_MEMORY_INPUT_CHARS = 4_000

@Composable
fun MemoryScreen(
    viewModel: WaGatewayViewModel,
    onNavigateToChatSession: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val sessions by viewModel.sessions.collectAsState()
    val episodicMemories by viewModel.episodicMemories.collectAsState()
    val knowledgeMemories by viewModel.knowledgeMemories.collectAsState()
    val learnings by viewModel.learnings.collectAsState()
    val skills by viewModel.skills.collectAsState()
    val newMemoryInput by viewModel.newMemoryInput.collectAsState()
    val systemPrompt by viewModel.agentSystemPrompt.collectAsState()
    val useEchoFallback by viewModel.useEchoFallback.collectAsState()
    val isConnected by viewModel.isConnected.collectAsState()
    val apiKey by viewModel.agentApiKey.collectAsState()
    val compactingSessionId by viewModel.compactingSessionId.collectAsState()
    val feedback by viewModel.sendFeedback.collectAsState()

    var selectedTab by remember { mutableStateOf(MemoryCategory.SESSIONS) }
    var sessionToDelete by remember { mutableStateOf<AgentSession?>(null) }
    var sessionToClear by remember { mutableStateOf<AgentSession?>(null) }
    var showCompactPicker by remember { mutableStateOf(false) }
    var showPersonaPreview by remember { mutableStateOf(false) }

    val timeFormat = remember { SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(top = 12.dp)
    ) {
        // 1. Clean Header
        AppScreenHeader(
            title = "Memori & Sesi",
            subtitle = "Penyimpanan SQLite lokal tanpa cloud",
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Spacer(modifier = Modifier.height(10.dp))

        // 2. Interactive 4-Metric Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MetricTile(
                value = sessions.size.toString(),
                label = "Sesi",
                valueColor = if (selectedTab == MemoryCategory.SESSIONS) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                onClick = { selectedTab = MemoryCategory.SESSIONS },
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                value = episodicMemories.size.toString(),
                label = "Episodik",
                valueColor = if (selectedTab == MemoryCategory.EPISODIC) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                onClick = { selectedTab = MemoryCategory.EPISODIC },
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                value = knowledgeMemories.size.toString(),
                label = "Fakta",
                valueColor = if (selectedTab == MemoryCategory.KNOWLEDGE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                onClick = { selectedTab = MemoryCategory.KNOWLEDGE },
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                value = learnings.size.toString(),
                label = "Belajar",
                valueColor = if (selectedTab == MemoryCategory.LEARNING) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                onClick = { selectedTab = MemoryCategory.LEARNING },
                modifier = Modifier.weight(1f)
            )
        }

        if (feedback != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = feedback!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { viewModel.clearFeedback() },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("Tutup", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 3. Category Tabs
        ScrollableTabRow(
            selectedTabIndex = selectedTab.ordinal,
            edgePadding = 16.dp,
            containerColor = MaterialTheme.colorScheme.background,
            divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) }
        ) {
            MemoryCategory.entries.forEach { category ->
                Tab(
                    selected = selectedTab == category,
                    onClick = { selectedTab = category },
                    text = {
                        Text(
                            text = category.label,
                            style = MaterialTheme.typography.labelLarge
                        )
                    },
                    icon = {
                        Icon(
                            imageVector = category.icon,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                )
            }
        }

        // 4. Tab Content
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            when (selectedTab) {
                MemoryCategory.SESSIONS -> {
                    if (sessions.isEmpty()) {
                        EmptyStateCard(
                            icon = Icons.Outlined.Storage,
                            title = "Belum ada percakapan tersimpan",
                            subtitle = "Sesi percakapan WhatsApp dan chat langsung akan otomatis tercatat di sini."
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 16.dp)
                        ) {
                            items(sessions, key = { it.sessionId }) { session ->
                                val isCompacting = compactingSessionId == session.sessionId
                                AppSurfaceCard(
                                    modifier = Modifier.testTag("memory_session_${session.sessionId}"),
                                    contentPadding = 14.dp
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(AgentEmerald)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = session.conversationId.ifBlank { "Sesi ${session.sessionId.take(6)}" },
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "${session.messageCount} pesan",
                                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(6.dp))

                                    Text(
                                        text = session.lastMessagePreview?.ifBlank { "(Belum ada pesan)" } ?: "(Belum ada pesan)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    Spacer(modifier = Modifier.height(10.dp))
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    Spacer(modifier = Modifier.height(6.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = timeFormat.format(Date(session.updatedAt)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )

                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            TextButton(
                                                onClick = { viewModel.compactSession(session.sessionId) },
                                                enabled = !isCompacting && session.messageCount >= 3,
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                            ) {
                                                if (isCompacting) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(14.dp),
                                                        strokeWidth = 2.dp
                                                    )
                                                } else {
                                                    Text("Ringkas", style = MaterialTheme.typography.labelMedium)
                                                }
                                            }

                                            TextButton(
                                                onClick = {
                                                    viewModel.selectSession(session.sessionId)
                                                    onNavigateToChatSession(session.sessionId)
                                                },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                            ) {
                                                Text("Buka Chat", style = MaterialTheme.typography.labelMedium)
                                            }

                                            IconButton(
                                                onClick = { sessionToClear = session },
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.DeleteSweep,
                                                    contentDescription = "Bersihkan",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }

                                            IconButton(
                                                onClick = { sessionToDelete = session },
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.DeleteOutline,
                                                    contentDescription = "Hapus",
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                MemoryCategory.EPISODIC -> {
                    val compactableSessions = sessions.filter { it.messageCount >= 3 }
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        // Manual Episodic Compaction Action Card
                        item {
                            AppSurfaceCard(
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f),
                                contentPadding = 14.dp
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Compress,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Ringkas Percakapan ke Episodik",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Berjalan otomatis saat batas konteks tercapai, atau picu manual lewat tombol ini / perintah /compact.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (compactableSessions.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    FilledTonalButton(
                                        onClick = { showCompactPicker = true },
                                        enabled = compactingSessionId == null,
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        if (compactingSessionId != null) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(15.dp),
                                                strokeWidth = 2.dp
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Meringkas sesi…")
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.Compress,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Ringkas Sesi Sekarang")
                                        }
                                    }
                                }
                            }
                        }

                        if (episodicMemories.isEmpty()) {
                            item {
                                EmptyStateCard(
                                    icon = Icons.Default.History,
                                    title = "Belum ada memori episodik",
                                    subtitle = "Ringkasan percakapan panjang (auto-compact atau /compact) akan tersimpan di sini agar agent tetap mengingat konteks lama."
                                )
                            }
                        } else {
                            items(episodicMemories, key = { it.id }) { item ->
                                MemoryItemCard(
                                    item = item,
                                    onDelete = { viewModel.deleteMemory(item.id) }
                                )
                            }
                        }
                    }
                }

                MemoryCategory.KNOWLEDGE -> {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        // Pinned composer so typing long facts never pushes Save off-screen
                        AppSurfaceCard(contentPadding = 14.dp) {
                            Text(
                                text = "Tambah Fakta Jangka Panjang",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = newMemoryInput,
                                onValueChange = { viewModel.newMemoryInput.value = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 140.dp)
                                    .testTag("memory_input"),
                                shape = RoundedCornerShape(12.dp),
                                placeholder = { Text("Contoh: Nama istri saya Sari, ulang tahun 12 Maret.") },
                                minLines = 2
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${newMemoryInput.length} / $MAX_MEMORY_INPUT_CHARS",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = if (newMemoryInput.length > MAX_MEMORY_INPUT_CHARS) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                Button(
                                    onClick = { viewModel.saveMemory() },
                                    enabled = newMemoryInput.isNotBlank(),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.testTag("memory_save_button")
                                ) {
                                    Text("Simpan Memori")
                                }
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Collapsible Persona Preview
                            AppSurfaceCard(contentPadding = 0.dp) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showPersonaPreview = !showPersonaPreview }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "System Prompt & Persona Aktif",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Icon(
                                        imageVector = if (showPersonaPreview) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                AnimatedVisibility(visible = showPersonaPreview) {
                                    Column {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        Text(
                                            text = systemPrompt,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(14.dp)
                                        )
                                    }
                                }
                            }

                            if (knowledgeMemories.isEmpty()) {
                                EmptyStateCard(
                                    icon = Icons.Default.Psychology,
                                    title = "Belum ada fakta tersimpan",
                                    subtitle = "Tambahkan fakta di atas atau kirim /remember <fakta> di chat."
                                )
                            } else {
                                Text(
                                    text = "Fakta tersimpan (${knowledgeMemories.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                knowledgeMemories.forEach { item ->
                                    MemoryItemCard(
                                        item = item,
                                        onDelete = { viewModel.deleteMemory(item.id) }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                }

                MemoryCategory.SKILLS -> {
                    LaunchedEffect(Unit) { viewModel.refreshSkills() }

                    val runtimeStatus = listOf(
                        Triple(
                            "WhatsApp Gateway (whatsmeow)",
                            "Koneksi perangkat tertaut melalui Go bridge",
                            isConnected
                        ),
                        Triple(
                            "Room SQLite Persistence",
                            "Sesi, memori episodik, dan konfigurasi lokal",
                            true
                        ),
                        Triple(
                            "Model Provider (OpenAI Compatible)",
                            if (apiKey.isBlank()) "API Key belum diisi" else "API Key tersimpan & terenkripsi",
                            apiKey.isNotBlank()
                        ),
                        Triple(
                            "Echo Fallback",
                            "Menjawab secara lokal saat provider tidak tersedia",
                            useEchoFallback
                        )
                    )

                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        if (skills.isEmpty()) {
                            item {
                                EmptyStateCard(
                                    icon = Icons.Default.AutoAwesome,
                                    title = "Belum ada skill markdown",
                                    subtitle = "Agent menyimpan prosedur sebagai file .md di folder skills/ workspace melalui tool save_skill."
                                )
                            }
                        } else {
                            item {
                                Text(
                                    text = "${skills.size} skill tersedia",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            items(skills, key = { it.path }) { skill ->
                                AppSurfaceCard(contentPadding = 14.dp) {
                                    Text(
                                        text = skill.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (skill.description.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = skill.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = skill.path,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        item {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Status Komponen Runtime",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        item {
                            AppSurfaceCard(contentPadding = 0.dp) {
                                runtimeStatus.forEachIndexed { index, (name, desc, active) ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = if (active) AgentEmerald else MaterialTheme.colorScheme.outline,
                                            modifier = Modifier.size(19.dp)
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = desc,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (index < runtimeStatus.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(horizontal = 14.dp),
                                            color = MaterialTheme.colorScheme.outlineVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                MemoryCategory.LEARNING -> {
                    val candidates = learnings.filter { it.status == MemoryItemEntity.STATUS_CANDIDATE }
                    val active = learnings.filter { it.status == MemoryItemEntity.STATUS_ACTIVE }
                    if (learnings.isEmpty()) {
                        EmptyStateCard(
                            icon = Icons.Default.Info,
                            title = "Belum ada pembelajaran",
                            subtitle = "Agent mencatat pelajaran melalui refleksi; kandidat akan muncul di sini untuk disetujui."
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 16.dp)
                        ) {
                            item {
                                Text(
                                    text = "${active.size} aktif · ${candidates.size} menunggu review",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            items(learnings, key = { it.id }) { item ->
                                MemoryItemCard(
                                    item = item,
                                    onDelete = { viewModel.rejectLearning(item.id) },
                                    actions = if (item.status == MemoryItemEntity.STATUS_CANDIDATE) {
                                        {
                                            FilledTonalButton(
                                                onClick = { viewModel.promoteLearning(item.id) },
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Text("Aktifkan", style = MaterialTheme.typography.labelMedium)
                                            }
                                            OutlinedButton(
                                                onClick = { viewModel.rejectLearning(item.id) },
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                                                colors = ButtonDefaults.outlinedButtonColors(
                                                    contentColor = MaterialTheme.colorScheme.error
                                                )
                                            ) {
                                                Text("Tolak", style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    } else {
                                        null
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Manual Compact Session Picker Dialog
    if (showCompactPicker) {
        val compactable = sessions.filter { it.messageCount >= 3 }
        AlertDialog(
            onDismissRequest = { showCompactPicker = false },
            title = { Text("Pilih Sesi untuk Diringkas") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Pesan lama dari sesi terpilih akan diringkas ke Memori Episodik tanpa menghapus pesan terbarunya.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    compactable.forEach { session ->
                        Surface(
                            onClick = {
                                showCompactPicker = false
                                viewModel.compactSession(session.sessionId)
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = session.conversationId.ifBlank { "Sesi ${session.sessionId.take(6)}" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${session.messageCount} pesan",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showCompactPicker = false }) {
                    Text("Batal")
                }
            }
        )
    }

    // Confirmation Dialogs
    if (sessionToDelete != null) {
        val s = sessionToDelete!!
        AlertDialog(
            onDismissRequest = { sessionToDelete = null },
            title = { Text("Hapus Sesi Percakapan?") },
            text = { Text("Semua pesan dalam sesi \"${s.conversationId}\" akan dihapus permanen dari Room Database.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteSession(s.sessionId)
                        sessionToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { sessionToDelete = null }) {
                    Text("Batal")
                }
            }
        )
    }

    if (sessionToClear != null) {
        val s = sessionToClear!!
        AlertDialog(
            onDismissRequest = { sessionToClear = null },
            title = { Text("Bersihkan Riwayat Pesan?") },
            text = { Text("Semua pesan dalam sesi \"${s.conversationId}\" akan dikosongkan.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearSessionHistory(s.sessionId)
                        sessionToClear = null
                    }
                ) {
                    Text("Bersihkan")
                }
            },
            dismissButton = {
                TextButton(onClick = { sessionToClear = null }) {
                    Text("Batal")
                }
            }
        )
    }
}
