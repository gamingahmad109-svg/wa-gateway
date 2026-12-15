package com.example.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.agent.loop.AgentState
import com.example.agent.storage.entity.AgentTaskEntity
import com.example.ui.components.AgentStatusBadge
import com.example.ui.components.AppScreenHeader
import com.example.ui.components.AppSurfaceCard
import com.example.ui.components.SectionHeader
import com.example.ui.theme.AgentAmber
import com.example.ui.theme.AgentEmerald
import com.example.ui.theme.AgentSilentIndigo
import com.example.ui.theme.AgentWhatsAppGreen
import com.example.wagateway.WaGatewayViewModel

@Composable
fun HomeScreen(
    viewModel: WaGatewayViewModel,
    onNavigateToChat: () -> Unit,
    onNavigateToSilentInbox: () -> Unit = onNavigateToChat,
    onNavigateToGateway: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToTasks: () -> Unit,
    modifier: Modifier = Modifier
) {
    val agentState by viewModel.agentState.collectAsState()
    val isAutoReply by viewModel.isAgentAutoReply.collectAsState()
    val isSilentMode by viewModel.isSilentModeEnabled.collectAsState()
    val silentTotalUnread by viewModel.silentTotalUnread.collectAsState()
    val isConnected by viewModel.isConnected.collectAsState()
    val connectionStatus by viewModel.connectionStatus.collectAsState()
    val modelId by viewModel.agentModelId.collectAsState()
    val apiKey by viewModel.agentApiKey.collectAsState()
    val useEchoFallback by viewModel.useEchoFallback.collectAsState()
    val agentLogs by viewModel.agentLogs.collectAsState()
    val whitelistMode by viewModel.whitelistMode.collectAsState()
    val pendingApprovals by viewModel.pendingApprovals.collectAsState()
    val subAgentTasks by viewModel.subAgentTasks.collectAsState()
    val scheduledTasks by viewModel.scheduledTasks.collectAsState()

    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Clean Top Header with Live Agent Status
        AppScreenHeader(
            title = "Personal AI Agent",
            subtitle = "Asisten lokal & WhatsApp Gateway",
            trailing = { AgentStatusBadge(state = agentState) }
        )

        // 2. Unified Hero Control Panel (Auto-Reply + Silent Read Mode)
        AppSurfaceCard(
            modifier = Modifier.testTag("home_agent_status_card"),
            borderColor = when {
                isSilentMode -> AgentSilentIndigo.copy(alpha = 0.45f)
                isAutoReply -> AgentEmerald.copy(alpha = 0.4f)
                else -> MaterialTheme.colorScheme.outlineVariant
            },
            contentPadding = 0.dp
        ) {
            // Auto-Reply Control Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AgentEmerald.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Psychology,
                        contentDescription = null,
                        tint = AgentEmerald,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-Reply WhatsApp",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isAutoReply) {
                            "Aktif • Agent membalas pesan masuk otomatis"
                        } else {
                            "Standby • Hanya membalas lewat chat manual"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isAutoReply) AgentEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = isAutoReply,
                    onCheckedChange = { viewModel.toggleAgentAutoReply() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = AgentEmerald
                    )
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Silent Read Mode Control Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home_silent_mode_card")
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AgentSilentIndigo.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.VisibilityOff,
                        contentDescription = null,
                        tint = AgentSilentIndigo,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Silent Read Mode",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isSilentMode) {
                            "Aktif • Baca pesan tanpa centang 2/biru"
                        } else {
                            "Nonaktif • Status baca dikirim normal"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isSilentMode) AgentSilentIndigo else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = isSilentMode,
                    onCheckedChange = { viewModel.setSilentModeEnabled(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = AgentSilentIndigo
                    ),
                    modifier = Modifier.testTag("home_silent_mode_switch")
                )
            }
        }

        // 3. Two-Column Quick Access Grid: WhatsApp Gateway & Silent Inbox
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // WhatsApp Gateway Tile
            Card(
                onClick = onNavigateToGateway,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .testTag("home_whatsapp_card"),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isConnected) {
                        AgentWhatsAppGreen.copy(alpha = 0.4f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(AgentWhatsAppGreen.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Phone,
                                contentDescription = null,
                                tint = AgentWhatsAppGreen,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isConnected) AgentWhatsAppGreen
                                    else MaterialTheme.colorScheme.outline
                                )
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Column {
                        Text(
                            text = "WhatsApp",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isConnected) "Terhubung" else connectionStatus.ifBlank { "Belum terhubung" },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isConnected) AgentWhatsAppGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Silent Inbox Tile
            Card(
                onClick = onNavigateToSilentInbox,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .testTag("home_open_silent_inbox"),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (silentTotalUnread > 0 || isSilentMode) {
                        AgentSilentIndigo.copy(alpha = 0.4f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(AgentSilentIndigo.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.VisibilityOff,
                                contentDescription = null,
                                tint = AgentSilentIndigo,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = silentTotalUnread.toString(),
                            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold,
                            color = if (silentTotalUnread > 0) AgentSilentIndigo else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Column {
                        Text(
                            text = "Silent Inbox",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (silentTotalUnread > 0) "Pesan belum dibaca" else "Buka kotak masuk",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (silentTotalUnread > 0) AgentSilentIndigo else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 4. Compact Grouped Summary: Model AI & Keamanan
        AppSurfaceCard(contentPadding = 0.dp) {
            // Model Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onNavigateToSettings)
                    .testTag("home_model_card")
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (apiKey.isNotBlank()) {
                            modelId.ifBlank { "gpt-4o-mini" }
                        } else if (useEchoFallback) {
                            "Echo Test Fallback"
                        } else {
                            "OpenAI (${modelId.ifBlank { "gpt-4o-mini" }})"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (apiKey.isNotBlank()) "OpenAI Compatible API" else "API Key belum diisi",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = "Ubah Model",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(20.dp)
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Security & Background Summary Row
            val activeSubAgents = subAgentTasks.count {
                it.status == AgentTaskEntity.STATUS_RUNNING || it.status == AgentTaskEntity.STATUS_QUEUED
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onNavigateToSettings)
                    .testTag("home_security_card")
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            (if (pendingApprovals.isNotEmpty()) AgentAmber else MaterialTheme.colorScheme.primary)
                                .copy(alpha = 0.12f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = if (pendingApprovals.isNotEmpty()) AgentAmber else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (whitelistMode) "Whitelist Aktif" else "Akses Terbuka (Blacklist aktif)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (activeSubAgents > 0 || scheduledTasks.isNotEmpty() || pendingApprovals.isNotEmpty()) {
                            "Sub-agent: $activeSubAgents · Jadwal: ${scheduledTasks.size} · Izin: ${pendingApprovals.size}"
                        } else {
                            "Atur izin tool, whitelist & memori"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (pendingApprovals.isNotEmpty()) AgentAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = "Keamanan",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // 5. Active Task Status (lightweight strip)
        SectionHeader(
            title = "Status Tugas",
            icon = Icons.Outlined.CheckCircle,
            actionLabel = "Lihat Semua",
            onActionClick = onNavigateToTasks
        )

        val isTaskActive = agentState == AgentState.THINKING ||
            agentState == AgentState.CALLING_TOOL ||
            agentState == AgentState.WAITING_APPROVAL ||
            agentState == AgentState.DELEGATING

        AppSurfaceCard(
            contentPadding = 14.dp,
            borderColor = if (isTaskActive) {
                AgentAmber.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
            onClick = onNavigateToTasks
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (isTaskActive) AgentAmber else AgentEmerald)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when (agentState) {
                            AgentState.THINKING -> "Agent sedang menganalisis pesan…"
                            AgentState.CALLING_TOOL -> "Agent sedang menjalankan tool…"
                            AgentState.WAITING_APPROVAL -> "Menunggu persetujuan aksi pengguna…"
                            AgentState.DELEGATING -> "Mendelegasikan tugas ke sub-agent…"
                            else -> "Tidak ada tugas aktif"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isTaskActive) {
                            "Model: ${modelId.ifBlank { "gpt-4o-mini" }}"
                        } else {
                            "Siap menerima instruksi dari chat atau WhatsApp"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 6. Recent Activity (clean grouped hairline list)
        SectionHeader(
            title = "Aktivitas Terkini",
            icon = Icons.Outlined.History,
            actionLabel = "Mulai Chat",
            onActionClick = onNavigateToChat
        )

        val recentLogs = agentLogs.take(4)
        AppSurfaceCard(contentPadding = 0.dp) {
            if (recentLogs.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
                ) {
                    Text(
                        text = "Belum ada aktivitas tercatat",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Riwayat pesan masuk, pemanggilan tool, dan compact memori tampil di sini.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                recentLogs.forEachIndexed { index, logEntry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = logEntry,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (index < recentLogs.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}
