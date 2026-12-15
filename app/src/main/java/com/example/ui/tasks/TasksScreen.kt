package com.example.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.agent.loop.AgentState
import com.example.agent.storage.entity.AgentTaskEntity
import com.example.ui.components.AppScreenHeader
import com.example.ui.components.AppSurfaceCard
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MetricTile
import com.example.ui.theme.AgentAmber
import com.example.ui.theme.AgentDanger
import com.example.ui.theme.AgentEmerald
import com.example.ui.theme.AgentSilentIndigo
import com.example.ui.theme.AgentSky
import com.example.wagateway.WaGatewayViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class TaskFilter(val label: String) {
    ALL("Semua"),
    RUNNING("Berjalan"),
    WAITING("Menunggu"),
    SCHEDULED("Terjadwal"),
    COMPLETED("Selesai"),
    FAILED("Gagal")
}

data class AgentTaskRecord(
    val id: String,
    val title: String,
    val prompt: String,
    val agentName: String = "Personal AI Agent",
    val modelId: String,
    val tools: List<String> = emptyList(),
    val status: TaskFilter,
    val timeline: String,
    val result: String? = null,
    val error: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksScreen(
    viewModel: WaGatewayViewModel,
    modifier: Modifier = Modifier
) {
    val agentState by viewModel.agentState.collectAsState()
    val agentLastError by viewModel.agentLastError.collectAsState()
    val agentLogs by viewModel.agentLogs.collectAsState()
    val modelId by viewModel.agentModelId.collectAsState()
    val sessions by viewModel.sessions.collectAsState()
    val subAgentTasks by viewModel.subAgentTasks.collectAsState()
    val scheduledTasks by viewModel.scheduledTasks.collectAsState()

    var selectedFilter by remember { mutableStateOf(TaskFilter.ALL) }
    var selectedTask by remember { mutableStateOf<AgentTaskRecord?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    val tasks = remember(
        agentState,
        agentLogs,
        sessions,
        agentLastError,
        modelId,
        subAgentTasks,
        scheduledTasks
    ) {
        val list = mutableListOf<AgentTaskRecord>()

        when (agentState) {
            AgentState.THINKING -> list.add(
                AgentTaskRecord(
                    id = "active-task",
                    title = "Memproses pesan",
                    prompt = "Memanggil model provider untuk menyusun balasan",
                    modelId = modelId.ifBlank { "gpt-4o-mini" },
                    status = TaskFilter.RUNNING,
                    timeline = timeFormat.format(Date())
                )
            )

            AgentState.RETRYING, AgentState.FALLBACK -> list.add(
                AgentTaskRecord(
                    id = "active-task",
                    title = if (agentState == AgentState.RETRYING) "Mencoba ulang model" else "Beralih ke model fallback",
                    prompt = "Pemulihan otomatis setelah kegagalan provider",
                    modelId = modelId.ifBlank { "gpt-4o-mini" },
                    status = TaskFilter.RUNNING,
                    timeline = timeFormat.format(Date())
                )
            )

            AgentState.WAITING_APPROVAL, AgentState.WAITING_TOOL -> list.add(
                AgentTaskRecord(
                    id = "waiting-task",
                    title = "Menunggu persetujuan",
                    prompt = "Menunggu keputusan pengguna sebelum melanjutkan",
                    modelId = modelId.ifBlank { "gpt-4o-mini" },
                    status = TaskFilter.WAITING,
                    timeline = timeFormat.format(Date())
                )
            )

            else -> Unit
        }

        sessions.forEach { session ->
            if (session.messageCount > 0) {
                list.add(
                    AgentTaskRecord(
                        id = "sess-${session.sessionId}",
                        title = "Percakapan: ${session.conversationId}",
                        prompt = session.lastMessagePreview?.ifBlank { "(tanpa pesan)" } ?: "(tanpa pesan)",
                        modelId = modelId.ifBlank { "gpt-4o-mini" },
                        status = TaskFilter.COMPLETED,
                        timeline = timeFormat.format(Date(session.updatedAt))
                    )
                )
            }
        }

        subAgentTasks.forEach { sub ->
            val status = when (sub.status) {
                AgentTaskEntity.STATUS_QUEUED,
                AgentTaskEntity.STATUS_RUNNING -> TaskFilter.RUNNING
                AgentTaskEntity.STATUS_COMPLETED -> TaskFilter.COMPLETED
                AgentTaskEntity.STATUS_FAILED, AgentTaskEntity.STATUS_CANCELLED -> TaskFilter.FAILED
                else -> TaskFilter.ALL
            }
            list.add(
                AgentTaskRecord(
                    id = "sub-${sub.id}",
                    title = "Sub-agent: ${sub.name}",
                    prompt = sub.task,
                    agentName = sub.agentName,
                    modelId = sub.modelId.ifBlank { "(model utama)" },
                    tools = if (sub.toolsEnabled) listOf("tools") else emptyList(),
                    status = status,
                    timeline = timeFormat.format(
                        Date(sub.completedAt ?: sub.startedAt ?: sub.createdAt)
                    ),
                    result = sub.result,
                    error = sub.error
                )
            )
        }

        scheduledTasks.forEach { scheduled ->
            list.add(
                AgentTaskRecord(
                    id = "sched-${scheduled.id}",
                    title = "Terjadwal: ${scheduled.name}",
                    prompt = if (scheduled.enabled) {
                        scheduled.prompt
                    } else {
                        "(nonaktif) ${scheduled.prompt}"
                    },
                    modelId = modelId.ifBlank { "(model utama)" },
                    status = TaskFilter.SCHEDULED,
                    timeline = scheduled.nextRunAt?.let { "Berikutnya " + timeFormat.format(Date(it)) }
                        ?: "Belum dijadwalkan",
                    result = scheduled.lastResult,
                    error = scheduled.lastError
                )
            )
        }

        if (agentLastError != null) {
            list.add(
                AgentTaskRecord(
                    id = "last-error-task",
                    title = "Eksekusi gagal",
                    prompt = "Permintaan inferensi ke model provider",
                    modelId = modelId.ifBlank { "gpt-4o-mini" },
                    status = TaskFilter.FAILED,
                    timeline = timeFormat.format(Date()),
                    error = agentLastError
                )
            )
        }

        list
    }

    val runningCount = tasks.count { it.status == TaskFilter.RUNNING || it.status == TaskFilter.WAITING }
    val scheduledCount = scheduledTasks.size
    val completedCount = tasks.count { it.status == TaskFilter.COMPLETED }

    val filteredTasks = tasks.filter {
        selectedFilter == TaskFilter.ALL || it.status == selectedFilter
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(top = 12.dp)
    ) {
        AppScreenHeader(
            title = "Pekerjaan Agent",
            subtitle = "Pantau eksekusi sub-agent, jadwal, dan riwayat",
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Spacer(modifier = Modifier.height(10.dp))

        // 3-Metric Summary Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MetricTile(
                value = runningCount.toString(),
                label = "Aktif",
                valueColor = if (runningCount > 0) AgentSky else MaterialTheme.colorScheme.onSurface,
                onClick = { selectedFilter = TaskFilter.RUNNING },
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                value = scheduledCount.toString(),
                label = "Terjadwal",
                valueColor = if (scheduledCount > 0) AgentSilentIndigo else MaterialTheme.colorScheme.onSurface,
                onClick = { selectedFilter = TaskFilter.SCHEDULED },
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                value = completedCount.toString(),
                label = "Selesai",
                valueColor = if (completedCount > 0) AgentEmerald else MaterialTheme.colorScheme.onSurface,
                onClick = { selectedFilter = TaskFilter.COMPLETED },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Filter Chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(TaskFilter.entries) { filter ->
                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = { selectedFilter = filter },
                    label = {
                        Text(
                            text = filter.label,
                            style = MaterialTheme.typography.labelMedium
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (filteredTasks.isEmpty() && !(selectedFilter == TaskFilter.SCHEDULED && scheduledTasks.isNotEmpty())) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                val (emptyTitle, emptySubtitle) = when (selectedFilter) {
                    TaskFilter.ALL ->
                        "Belum ada task aktif" to "Tugas yang sedang berjalan, jadwal, atau riwayat percakapan akan tampil di sini."
                    TaskFilter.RUNNING ->
                        "Tidak ada task berjalan" to "Task akan tampil saat agent sedang memproses pesan atau sub-agent."
                    TaskFilter.WAITING ->
                        "Tidak ada task menunggu" to "Permintaan persetujuan tool destruktif akan muncul di sini."
                    TaskFilter.SCHEDULED ->
                        "Belum ada task terjadwal" to "Buat jadwal lewat chat, mis. \"ingatkan saya tiap jam untuk cek email\"."
                    TaskFilter.COMPLETED ->
                        "Belum ada tugas selesai" to "Riwayat percakapan dan sub-agent selesai akan tampil di sini."
                    TaskFilter.FAILED ->
                        "Tidak ada kegagalan" to "Error saat memproses pesan akan tercatat di sini."
                }
                EmptyStateCard(
                    icon = Icons.Outlined.Checklist,
                    title = emptyTitle,
                    subtitle = emptySubtitle
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (selectedFilter == TaskFilter.SCHEDULED && scheduledTasks.isNotEmpty()) {
                    items(scheduledTasks, key = { "ctrl-${it.id}" }) { scheduled ->
                        AppSurfaceCard(
                            modifier = Modifier.testTag("scheduled_task_${scheduled.id}"),
                            contentPadding = 14.dp
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = scheduled.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (scheduled.enabled) "Aktif" else "Nonaktif",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (scheduled.enabled) AgentEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = scheduled.schedule + (scheduled.lastStatus?.let { " · terakhir: $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { viewModel.runScheduledTaskNow(scheduled.id) }) {
                                    Text("Jalankan", style = MaterialTheme.typography.labelMedium)
                                }
                                TextButton(
                                    onClick = {
                                        viewModel.setScheduledTaskEnabled(scheduled.id, !scheduled.enabled)
                                    }
                                ) {
                                    Text(
                                        if (scheduled.enabled) "Jeda" else "Aktifkan",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                TextButton(onClick = { viewModel.deleteScheduledTask(scheduled.id) }) {
                                    Text(
                                        "Hapus",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }

                items(filteredTasks, key = { it.id }) { task ->
                    TaskCard(
                        task = task,
                        onClick = { selectedTask = task }
                    )
                }

                item { Spacer(modifier = Modifier.height(12.dp)) }
            }
        }
    }

    // Scrollable Detail Bottom Sheet
    if (selectedTask != null) {
        val task = selectedTask!!
        ModalBottomSheet(
            onDismissRequest = { selectedTask = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Detail Task",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    IconButton(onClick = { selectedTask = null }) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Tutup")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    TaskStatusBadge(status = task.status)
                }

                Column {
                    Text(
                        text = "Prompt / Instruksi",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    ) {
                        Text(
                            text = task.prompt,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Agent",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = task.agentName,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Model",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = task.modelId,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Waktu",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = task.timeline,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (task.tools.isNotEmpty()) {
                    Column {
                        Text(
                            text = "Tools Terlibat",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            task.tools.forEach { toolName ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        text = toolName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (task.result != null) {
                    Column {
                        Text(
                            text = "Hasil",
                            style = MaterialTheme.typography.labelMedium,
                            color = AgentEmerald
                        )
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = AgentEmerald.copy(alpha = 0.1f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                        ) {
                            Text(
                                text = task.result,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }

                if (task.error != null) {
                    Column {
                        Text(
                            text = "Pesan Error",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                        ) {
                            Text(
                                text = task.error,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun TaskCard(
    task: AgentTaskRecord,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    AppSurfaceCard(
        modifier = modifier.testTag("task_item_${task.id}"),
        contentPadding = 14.dp,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = task.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(8.dp))
            TaskStatusBadge(status = task.status)
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = task.prompt,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.AccessTime,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = task.timeline,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = task.modelId,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun TaskStatusBadge(status: TaskFilter) {
    val (label, color) = when (status) {
        TaskFilter.ALL -> "Semua" to MaterialTheme.colorScheme.onSurfaceVariant
        TaskFilter.RUNNING -> "Berjalan" to AgentSky
        TaskFilter.WAITING -> "Menunggu" to AgentAmber
        TaskFilter.SCHEDULED -> "Terjadwal" to AgentSilentIndigo
        TaskFilter.COMPLETED -> "Selesai" to AgentEmerald
        TaskFilter.FAILED -> "Gagal" to AgentDanger
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
    }
}
