package com.example.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.components.AppScreenHeader
import com.example.ui.components.AppSurfaceCard
import com.example.ui.components.CollapsibleSectionCard
import com.example.ui.components.ConnectionStatusBadge
import com.example.ui.components.SectionHeader
import com.example.ui.components.SettingNavRow
import com.example.ui.theme.AgentAmber
import com.example.ui.theme.AgentEmerald
import com.example.ui.theme.AgentSilentIndigo
import com.example.ui.theme.AgentSky
import com.example.ui.theme.AgentWhatsAppGreen
import com.example.wagateway.DownloadLocationMode
import com.example.wagateway.WaGatewayViewModel

@Composable
fun SettingsScreen(
    viewModel: WaGatewayViewModel,
    onNavigateToGateway: () -> Unit,
    onNavigateToDebug: () -> Unit,
    onNavigateToTerminal: () -> Unit = {},
    onNavigateToBrowser: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val baseUrl by viewModel.agentBaseUrl.collectAsState()
    val terminalEnabled by viewModel.terminalEnabled.collectAsState()
    val browserEnabled by viewModel.browserEnabled.collectAsState()
    val browserSites by viewModel.browserSites.collectAsState()
    val browserUserAgent by viewModel.browserUserAgentInput.collectAsState()
    val browserSiteInput by viewModel.browserSiteInput.collectAsState()
    val browserLoginUrlInput by viewModel.browserLoginUrlInput.collectAsState()
    val browserUsernameInput by viewModel.browserUsernameInput.collectAsState()
    val browserPasswordInput by viewModel.browserPasswordInput.collectAsState()
    val apiKey by viewModel.agentApiKey.collectAsState()
    val apiKeyPool by viewModel.agentApiKeyPool.collectAsState()
    val autoReflectEnabled by viewModel.autoReflectEnabled.collectAsState()
    val autoReflectIntervalHours by viewModel.autoReflectIntervalHours.collectAsState()
    val mcpServers by viewModel.mcpServers.collectAsState()
    val mcpStatuses by viewModel.mcpStatuses.collectAsState()
    val mcpNameInput by viewModel.mcpNameInput.collectAsState()
    val mcpUrlInput by viewModel.mcpUrlInput.collectAsState()
    val mcpHeadersInput by viewModel.mcpHeadersInput.collectAsState()
    val modelId by viewModel.agentModelId.collectAsState()
    val systemPrompt by viewModel.agentSystemPrompt.collectAsState()
    val useEchoFallback by viewModel.useEchoFallback.collectAsState()
    val isConnected by viewModel.isConnected.collectAsState()
    val connectionStatus by viewModel.connectionStatus.collectAsState()
    val feedback by viewModel.sendFeedback.collectAsState()

    val whitelistMode by viewModel.whitelistMode.collectAsState()
    val whitelistContacts by viewModel.whitelistContacts.collectAsState()
    val blacklistContacts by viewModel.blacklistContacts.collectAsState()
    val contactNumberInput by viewModel.contactNumberInput.collectAsState()
    val contactLabelInput by viewModel.contactLabelInput.collectAsState()

    val longTermMemoryEnabled by viewModel.longTermMemoryEnabled.collectAsState()
    val autoCompactEnabled by viewModel.autoCompactEnabled.collectAsState()
    val maxContextMessages by viewModel.maxContextMessages.collectAsState()

    val approvalEnabled by viewModel.approvalEnabled.collectAsState()
    val pendingApprovals by viewModel.pendingApprovals.collectAsState()

    val visionBaseUrl by viewModel.visionBaseUrl.collectAsState()
    val visionApiKey by viewModel.visionApiKey.collectAsState()
    val visionModelId by viewModel.visionModelId.collectAsState()
    val visionGeminiNative by viewModel.visionGeminiNative.collectAsState()
    val downloadConfig by viewModel.silentDownloadConfig.collectAsState()
    val isSilentMode by viewModel.isSilentModeEnabled.collectAsState()
    val callBusyAutoReplyEnabled by viewModel.callBusyAutoReplyEnabled.collectAsState()
    val callBusyAutoReplyText by viewModel.callBusyAutoReplyText.collectAsState()

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.setCustomDownloadFolderUri(uri)
        }
    }

    // Separate visibility states so toggling API Key does not reveal Browser passwords
    var showApiKey by remember { mutableStateOf(false) }
    var showVisionKey by remember { mutableStateOf(false) }
    var showBrowserPassword by remember { mutableStateOf(false) }

    // Collapsible sections — Model starts open; others stay compact until tapped
    var expandModel by remember { mutableStateOf(true) }
    var expandPersona by remember { mutableStateOf(false) }
    var expandMediaStorage by remember { mutableStateOf(false) }
    var expandCallReply by remember { mutableStateOf(false) }
    var expandSecurity by remember { mutableStateOf(pendingApprovals.isNotEmpty()) }
    var expandMemory by remember { mutableStateOf(false) }
    var expandVision by remember { mutableStateOf(false) }
    var expandTools by remember { mutableStateOf(false) }
    var expandMcp by remember { mutableStateOf(false) }

    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AppScreenHeader(
            title = "Pengaturan",
            subtitle = "Model AI, saluran, memori, dan alat agent"
        )

        if (feedback != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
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

        // 1. Quick Access Sub-screens (Clean Grouped Card)
        SectionHeader(title = "Saluran & Utilitas")

        AppSurfaceCard(contentPadding = 0.dp) {
            SettingNavRow(
                icon = Icons.Default.Phone,
                iconTint = AgentWhatsAppGreen,
                title = "WhatsApp Gateway",
                subtitle = "QR, Pairing Code & Foreground Service",
                onClick = onNavigateToGateway,
                modifier = Modifier.testTag("settings_gateway_tile"),
                trailing = {
                    ConnectionStatusBadge(
                        isConnected = isConnected,
                        statusText = connectionStatus
                    )
                }
            )
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 14.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )
            SettingNavRow(
                icon = Icons.Default.Terminal,
                iconTint = AgentSky,
                title = "Terminal Workspace",
                subtitle = if (terminalEnabled) "Tool terminal aktif" else "Shell interaktif (tool agent nonaktif)",
                onClick = onNavigateToTerminal,
                modifier = Modifier.testTag("settings_open_terminal")
            )
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 14.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )
            SettingNavRow(
                icon = Icons.Default.Public,
                iconTint = AgentSilentIndigo,
                title = "Browser Automation",
                subtitle = if (browserEnabled) "Aktif · ${browserSites.size} akun tersimpan" else "WebView & handoff Captcha/2FA",
                onClick = onNavigateToBrowser,
                modifier = Modifier.testTag("settings_open_browser")
            )
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 14.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )
            SettingNavRow(
                icon = Icons.Default.BugReport,
                iconTint = MaterialTheme.colorScheme.primary,
                title = "Developer & Debug",
                subtitle = "Konsol uji, probe model, log & metrik",
                onClick = onNavigateToDebug,
                modifier = Modifier.testTag("settings_debug_tile")
            )
        }

        // 2. Collapsible Configuration Sections
        SectionHeader(title = "Konfigurasi Agent")

        // 2a. Model & Provider
        val modelSummary = buildString {
            append(modelId.ifBlank { "gpt-4o-mini" })
            append(" · ")
            append(if (apiKey.isNotBlank()) "API siap" else if (useEchoFallback) "Echo aktif" else "Tanpa API Key")
        }
        CollapsibleSectionCard(
            title = "Model & Provider",
            summary = modelSummary,
            icon = Icons.Default.AutoAwesome,
            expanded = expandModel,
            onToggle = { expandModel = !expandModel }
        ) {
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { viewModel.agentBaseUrl.value = it },
                label = { Text("Base URL") },
                placeholder = { Text("https://api.openai.com/v1") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_base_url"),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )

            OutlinedTextField(
                value = apiKey,
                onValueChange = { viewModel.agentApiKey.value = it },
                label = { Text("API Key") },
                placeholder = { Text("sk-...") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_api_key"),
                shape = RoundedCornerShape(12.dp),
                singleLine = true,
                visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showApiKey = !showApiKey }) {
                        Icon(
                            imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (showApiKey) "Sembunyikan" else "Tampilkan"
                        )
                    }
                }
            )

            OutlinedTextField(
                value = apiKeyPool,
                onValueChange = { viewModel.agentApiKeyPool.value = it },
                label = { Text("Keys Pool (opsional)") },
                placeholder = { Text("Satu kunci per baris") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_api_key_pool"),
                shape = RoundedCornerShape(12.dp),
                minLines = 2,
                maxLines = 4,
                supportingText = {
                    Text(
                        text = "Rotasi otomatis saat kunci utama kena limit (401/402/403/429).",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            )

            OutlinedTextField(
                value = modelId,
                onValueChange = { viewModel.agentModelId.value = it },
                label = { Text("Model ID") },
                placeholder = { Text("gpt-4o-mini") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_model_id"),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            SettingSwitchRow(
                title = "Echo Fallback Lokal",
                subtitle = "Jawab dengan engine lokal saat API Key kosong",
                checked = useEchoFallback,
                onCheckedChange = { viewModel.setUseEchoFallback(it) }
            )

            Button(
                onClick = { viewModel.saveAgentSettings() },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_save_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(imageVector = Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Simpan Model & Persona")
            }
        }

        // 2b. Persona & System Prompt
        CollapsibleSectionCard(
            title = "Persona & System Prompt",
            summary = systemPrompt.lineSequence().firstOrNull()?.take(56)?.ifBlank { "Default persona" } ?: "Default persona",
            icon = Icons.Default.Psychology,
            expanded = expandPersona,
            onToggle = { expandPersona = !expandPersona }
        ) {
            OutlinedTextField(
                value = systemPrompt,
                onValueChange = { viewModel.agentSystemPrompt.value = it },
                label = { Text("System Prompt") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_system_prompt"),
                shape = RoundedCornerShape(12.dp),
                minLines = 3,
                maxLines = 8
            )
            FilledTonalButton(
                onClick = { viewModel.saveAgentSettings() },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(imageVector = Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Simpan System Prompt")
            }
        }

        // 2b-extra. Penyimpanan & Unduhan Media Silent Mode
        CollapsibleSectionCard(
            title = "Folder Unduhan Media",
            summary = downloadConfig.describeTarget(),
            icon = Icons.Default.FolderOpen,
            accentColor = AgentSilentIndigo,
            expanded = expandMediaStorage,
            onToggle = { expandMediaStorage = !expandMediaStorage }
        ) {
            Text(
                text = "Lokasi aktif: ${downloadConfig.describeTarget()}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = AgentSilentIndigo
            )
            Text(
                text = "Foto, video, audio, dan dokumen yang diunduh di Silent Inbox akan disimpan ke lokasi ini tanpa mengirim centang biru.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = { folderPickerLauncher.launch(null) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(imageVector = Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pilih Folder Kustom")
                }
                OutlinedButton(
                    onClick = { viewModel.resetDownloadFolder() },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Default")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { viewModel.setDownloadLocationMode(DownloadLocationMode.PUBLIC_DOWNLOADS) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Downloads/WAGateway", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = { viewModel.setDownloadLocationMode(DownloadLocationMode.APP_INTERNAL) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Privat App", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            SettingSwitchRow(
                title = "Auto-Unduh Foto & Audio Kecil",
                subtitle = "Unduh foto dan voice note otomatis di latar belakang (tanpa centang biru) agar langsung bisa diputar/dilihat",
                checked = downloadConfig.autoDownloadSmallMedia,
                onCheckedChange = { viewModel.setAutoDownloadSmallMedia(it) }
            )
        }

        // 2b-call. Auto-Balas Panggilan Masuk (Log Panggilan)
        val callReplySummary = when {
            callBusyAutoReplyEnabled && isSilentMode -> "Aktif · Dijeda (Silent Mode)"
            callBusyAutoReplyEnabled -> "Aktif"
            else -> "Nonaktif"
        }
        CollapsibleSectionCard(
            title = "Auto-Balas Panggilan Masuk",
            summary = callReplySummary,
            icon = Icons.Default.Call,
            accentColor = AgentWhatsAppGreen,
            expanded = expandCallReply,
            onToggle = { expandCallReply = !expandCallReply }
        ) {
            SettingSwitchRow(
                title = "Balas Otomatis Saat Panggilan Masuk",
                subtitle = "Kirim pesan teks ke penelepon WhatsApp (otomatis dijeda saat Silent Mode aktif agar privasi tetap terjaga)",
                checked = callBusyAutoReplyEnabled,
                onCheckedChange = { viewModel.setCallBusyAutoReplyEnabled(it) },
                switchModifier = Modifier.testTag("settings_call_autoreply_switch")
            )

            OutlinedTextField(
                value = callBusyAutoReplyText,
                onValueChange = { viewModel.callBusyAutoReplyText.value = it },
                label = { Text("Teks Balasan Sibuk") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                minLines = 2,
                maxLines = 4
            )

            FilledTonalButton(
                onClick = { viewModel.saveCallBusyAutoReplyText() },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(imageVector = Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Simpan Pesan Panggilan")
            }
        }

        // 2c. Keamanan & Akses
        val securitySummary = buildString {
            append(if (whitelistMode) "Whitelist aktif" else "Akses terbuka")
            val totalRules = whitelistContacts.size + blacklistContacts.size
            if (totalRules > 0) append(" · $totalRules aturan")
            if (pendingApprovals.isNotEmpty()) append(" · ${pendingApprovals.size} menunggu izin")
        }
        CollapsibleSectionCard(
            title = "Keamanan & Akses",
            summary = securitySummary,
            icon = Icons.Default.Security,
            accentColor = if (pendingApprovals.isNotEmpty()) AgentAmber else MaterialTheme.colorScheme.primary,
            expanded = expandSecurity,
            onToggle = { expandSecurity = !expandSecurity },
            modifier = Modifier.testTag("settings_security_card")
        ) {
            SettingSwitchRow(
                title = "Mode Whitelist",
                subtitle = "Hanya nomor terdaftar yang dapat berinteraksi dengan agent",
                checked = whitelistMode,
                onCheckedChange = { viewModel.setWhitelistMode(it) },
                switchModifier = Modifier.testTag("settings_whitelist_switch")
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            SettingSwitchRow(
                title = "Persetujuan Tool Destruktif",
                subtitle = "Konfirmasi lewat chat sebelum menghapus atau mengubah data",
                checked = approvalEnabled,
                onCheckedChange = { viewModel.setApprovalEnabled(it) },
                switchModifier = Modifier.testTag("settings_approval_switch")
            )

            if (pendingApprovals.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = "Menunggu Persetujuan (${pendingApprovals.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = AgentAmber
                )
                pendingApprovals.forEach { request ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "${request.toolName} · ${request.id}",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                text = request.arguments.take(160),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { viewModel.approveRequest(request.id) },
                                    colors = ButtonDefaults.buttonColors(containerColor = AgentEmerald),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Setujui")
                                }
                                OutlinedButton(
                                    onClick = { viewModel.rejectRequest(request.id) },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Tolak")
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            OutlinedTextField(
                value = contactNumberInput,
                onValueChange = { viewModel.contactNumberInput.value = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_contact_number"),
                shape = RoundedCornerShape(12.dp),
                label = { Text("Nomor (format internasional, mis. 62812...)") },
                singleLine = true
            )
            OutlinedTextField(
                value = contactLabelInput,
                onValueChange = { viewModel.contactLabelInput.value = it },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                label = { Text("Label (opsional)") },
                singleLine = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { viewModel.addWhitelistContact() },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_add_whitelist"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Izinkan")
                }
                Button(
                    onClick = { viewModel.addBlacklistContact() },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Blokir")
                }
            }

            if (whitelistContacts.isNotEmpty() || blacklistContacts.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                whitelistContacts.forEach { rule ->
                    ContactRuleRow(
                        number = rule.contactId,
                        label = rule.label,
                        hint = "Whitelist",
                        onRemove = { viewModel.removeContactRule(rule.contactId) }
                    )
                }
                blacklistContacts.forEach { rule ->
                    ContactRuleRow(
                        number = rule.contactId,
                        label = rule.label,
                        hint = "Blacklist",
                        onRemove = { viewModel.removeContactRule(rule.contactId) }
                    )
                }
            }
        }

        // 2d. Memori, Auto-Compact & Refleksi
        val memorySummary = buildString {
            append(if (longTermMemoryEnabled) "RAG aktif" else "RAG nonaktif")
            append(" · ")
            append(if (autoCompactEnabled) "Compact $maxContextMessages pesan" else "Compact manual")
        }
        CollapsibleSectionCard(
            title = "Memori & Auto-Compact",
            summary = memorySummary,
            icon = Icons.Default.Memory,
            expanded = expandMemory,
            onToggle = { expandMemory = !expandMemory }
        ) {
            SettingSwitchRow(
                title = "Memori Jangka Panjang (RAG)",
                subtitle = "Sertakan fakta & memori episodik relevan ke konteks balasan",
                checked = longTermMemoryEnabled,
                onCheckedChange = { viewModel.setLongTermMemoryEnabled(it) }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            SettingSwitchRow(
                title = "Auto-Compact ke Episodik",
                subtitle = "Ringkas riwayat lama otomatis saat melampaui batas konteks",
                checked = autoCompactEnabled,
                onCheckedChange = { viewModel.setAutoCompactEnabled(it) }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Batas konteks per sesi",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { viewModel.setMaxContextMessages(maxContextMessages - 10) }) {
                        Text("−", fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "$maxContextMessages pesan",
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.primary
                    )
                    IconButton(onClick = { viewModel.setMaxContextMessages(maxContextMessages + 10) }) {
                        Text("+", fontWeight = FontWeight.Bold)
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            SettingSwitchRow(
                title = "Refleksi Otomatis Berkala",
                subtitle = "Tinjau riwayat terbaru dan usulkan pelajaran ke tab Belajar",
                checked = autoReflectEnabled,
                onCheckedChange = { viewModel.setAutoReflectEnabled(it) },
                switchModifier = Modifier.testTag("settings_auto_reflect_switch")
            )

            if (autoReflectEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = "Interval refleksi", style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            viewModel.setAutoReflectIntervalHours(autoReflectIntervalHours - 1)
                        }) { Text("−", fontWeight = FontWeight.Bold) }
                        Text(
                            text = "$autoReflectIntervalHours jam",
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
                        )
                        IconButton(onClick = {
                            viewModel.setAutoReflectIntervalHours(autoReflectIntervalHours + 1)
                        }) { Text("+", fontWeight = FontWeight.Bold) }
                    }
                }

                FilledTonalButton(
                    onClick = { viewModel.runAutoReflectionNow() },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Jalankan Refleksi Sekarang")
                }
            }
        }

        // 2e. Vision (Analisis Media)
        val visionSummary = if (visionApiKey.isNotBlank()) {
            visionModelId.ifBlank { "Vision aktif" } + if (visionGeminiNative) " · Gemini" else ""
        } else {
            "Belum dikonfigurasi"
        }
        CollapsibleSectionCard(
            title = "Vision (Analisis Media)",
            summary = visionSummary,
            icon = Icons.Default.Visibility,
            expanded = expandVision,
            onToggle = { expandVision = !expandVision }
        ) {
            OutlinedTextField(
                value = visionBaseUrl,
                onValueChange = { viewModel.visionBaseUrl.value = it },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                label = { Text("Vision Base URL") },
                singleLine = true
            )
            OutlinedTextField(
                value = visionApiKey,
                onValueChange = { viewModel.visionApiKey.value = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_vision_key"),
                shape = RoundedCornerShape(12.dp),
                label = { Text("Vision API Key") },
                singleLine = true,
                visualTransformation = if (showVisionKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showVisionKey = !showVisionKey }) {
                        Icon(
                            imageVector = if (showVisionKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = "Tampilkan API key"
                        )
                    }
                }
            )
            OutlinedTextField(
                value = visionModelId,
                onValueChange = { viewModel.visionModelId.value = it },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                label = { Text("Vision Model ID") },
                singleLine = true
            )
            SettingSwitchRow(
                title = "API Gemini Native",
                subtitle = "Aktifkan bila memakai endpoint generativelanguage.googleapis.com",
                checked = visionGeminiNative,
                onCheckedChange = { viewModel.visionGeminiNative.value = it }
            )
            FilledTonalButton(
                onClick = { viewModel.saveVisionSettings() },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_save_vision"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(imageVector = Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Simpan Konfigurasi Vision")
            }
        }

        // 2f. Terminal & Browser Automation
        val toolsSummary = "Terminal: ${if (terminalEnabled) "ON" else "OFF"} · Browser: ${if (browserEnabled) "ON" else "OFF"}"
        CollapsibleSectionCard(
            title = "Terminal & Browser",
            summary = toolsSummary,
            icon = Icons.Default.Terminal,
            accentColor = AgentSky,
            expanded = expandTools,
            onToggle = { expandTools = !expandTools },
            modifier = Modifier.testTag("settings_terminal_card")
        ) {
            SettingSwitchRow(
                title = "Tool Terminal Agent",
                subtitle = "Jalankan curl/wget dan skrip di dalam workspace (aksi destruktif minta izin)",
                checked = terminalEnabled,
                onCheckedChange = { viewModel.setTerminalEnabled(it) },
                switchModifier = Modifier.testTag("settings_terminal_switch")
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            SettingSwitchRow(
                title = "Browser Automation",
                subtitle = "Agent membuka halaman, mengisi form, dan handoff captcha/2FA ke Anda",
                checked = browserEnabled,
                onCheckedChange = { viewModel.setBrowserEnabled(it) },
                switchModifier = Modifier.testTag("settings_browser_switch")
            )

            OutlinedTextField(
                value = browserUserAgent,
                onValueChange = { viewModel.browserUserAgentInput.value = it },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                label = { Text("User-Agent kustom (opsional)") },
                singleLine = true
            )
            OutlinedButton(
                onClick = { viewModel.saveBrowserUserAgent() },
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Simpan User-Agent")
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text(
                text = "Akun Tersimpan (${browserSites.size})",
                style = MaterialTheme.typography.titleSmall
            )

            browserSites.forEach { site ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = site.site, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            text = site.username.ifBlank { "(tanpa username)" } +
                                (if (site.loginUrl.isBlank()) "" else " · ${site.loginUrl}"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { viewModel.removeBrowserSite(site.site) }) {
                        Text("×", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            OutlinedTextField(
                value = browserSiteInput,
                onValueChange = { viewModel.browserSiteInput.value = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_browser_site"),
                shape = RoundedCornerShape(12.dp),
                label = { Text("Nama situs (contoh: instagram)") },
                singleLine = true
            )
            OutlinedTextField(
                value = browserLoginUrlInput,
                onValueChange = { viewModel.browserLoginUrlInput.value = it },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                label = { Text("URL halaman login (opsional)") },
                singleLine = true
            )
            OutlinedTextField(
                value = browserUsernameInput,
                onValueChange = { viewModel.browserUsernameInput.value = it },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                label = { Text("Username / email") },
                singleLine = true
            )
            OutlinedTextField(
                value = browserPasswordInput,
                onValueChange = { viewModel.browserPasswordInput.value = it },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                label = { Text("Password / token") },
                singleLine = true,
                visualTransformation = if (showBrowserPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showBrowserPassword = !showBrowserPassword }) {
                        Icon(
                            imageVector = if (showBrowserPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (showBrowserPassword) "Sembunyikan" else "Tampilkan"
                        )
                    }
                }
            )
            FilledTonalButton(
                onClick = { viewModel.addBrowserSite() },
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Tambah / Perbarui Akun")
            }
        }

        // 2g. MCP Connector
        val mcpSummary = if (mcpServers.isEmpty()) {
            "Belum ada server MCP"
        } else {
            "${mcpServers.count { it.enabled }}/${mcpServers.size} server aktif"
        }
        CollapsibleSectionCard(
            title = "MCP Connector",
            summary = mcpSummary,
            icon = Icons.Default.Extension,
            accentColor = AgentSilentIndigo,
            expanded = expandMcp,
            onToggle = { expandMcp = !expandMcp }
        ) {
            Text(
                text = "Hubungkan server MCP untuk menambah tool eksternal. Header opsional: satu 'Key: Value' per baris.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            mcpServers.forEach { server ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = server.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            text = server.url + " · " + (mcpStatuses[server.id] ?: "belum diperiksa"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Switch(
                        checked = server.enabled,
                        onCheckedChange = { viewModel.setMcpServerEnabled(server.id, it) }
                    )
                    IconButton(onClick = { viewModel.removeMcpServer(server.id) }) {
                        Text("×", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            OutlinedTextField(
                value = mcpNameInput,
                onValueChange = { viewModel.mcpNameInput.value = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_mcp_name"),
                shape = RoundedCornerShape(12.dp),
                label = { Text("Nama server (contoh: github)") },
                singleLine = true
            )
            OutlinedTextField(
                value = mcpUrlInput,
                onValueChange = { viewModel.mcpUrlInput.value = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_mcp_url"),
                shape = RoundedCornerShape(12.dp),
                label = { Text("URL MCP (https://…/mcp)") },
                singleLine = true
            )
            OutlinedTextField(
                value = mcpHeadersInput,
                onValueChange = { viewModel.mcpHeadersInput.value = it },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                label = { Text("Header (opsional)") },
                placeholder = { Text("Authorization: Bearer …") },
                minLines = 2,
                maxLines = 4
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { viewModel.addMcpServer() },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Tambah Server")
                }
                OutlinedButton(
                    onClick = { viewModel.refreshMcpTools() },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Muat Ulang")
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchModifier: Modifier = Modifier
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = switchModifier,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = AgentEmerald
            )
        )
    }
}

@Composable
private fun ContactRuleRow(
    number: String,
    label: String?,
    hint: String,
    onRemove: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = number,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = hint + (label?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onRemove) {
            Text("×", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
        }
    }
}
