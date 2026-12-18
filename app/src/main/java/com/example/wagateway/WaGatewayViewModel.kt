package com.example.wagateway

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.WebView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.example.agent.bridge.WhatsAppAgentBridge
import com.example.agent.browser.BrowserAutomationManager
import com.example.agent.browser.SiteCredential
import com.example.agent.loop.AgentLoop
import com.example.agent.skills.Skill
import com.example.agent.terminal.TerminalState
import com.example.agent.loop.AgentState
import com.example.agent.loop.isBusy
import com.example.agent.model.AgentMessage
import com.example.agent.model.AgentSession
import com.example.agent.model.Tool
import com.example.agent.provider.ProviderKeyPool
import com.example.agent.storage.ContactAccessRepository
import com.example.agent.storage.entity.AgentTaskEntity
import com.example.agent.storage.entity.McpServerEntity
import com.example.agent.storage.entity.ApprovalRequestEntity
import com.example.agent.storage.entity.ContactRuleEntity
import com.example.agent.storage.entity.MemoryItemEntity
import com.example.agent.storage.entity.ScheduledTaskEntity
import com.example.agent.storage.entity.SilentMessageEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class WaGatewayViewModel(application: Application) : AndroidViewModel(application) {

    private val gatewayManager = WaGatewayManager.getInstance(application)
    private val agentBridge = WhatsAppAgentBridge.getInstance(application)

    val connectionStatus: StateFlow<String> = gatewayManager.connectionStatus
    val qrCode: StateFlow<String?> = gatewayManager.qrCode
    val pairingCode: StateFlow<String?> = gatewayManager.pairingCode
    val isLoggedIn: StateFlow<Boolean> = gatewayManager.isLoggedIn
    val isConnected: StateFlow<Boolean> = gatewayManager.isConnected
    val messages: StateFlow<List<WaMessage>> = gatewayManager.messages
    val logs: StateFlow<List<String>> = gatewayManager.logs

    val pairingPhone = MutableStateFlow("")
    val pairingMode = MutableStateFlow(PairingMode.QR)

    private val _isRequestingCode = MutableStateFlow(false)
    val isRequestingCode: StateFlow<Boolean> = _isRequestingCode.asStateFlow()

    val targetPhone = MutableStateFlow("")
    val messageText = MutableStateFlow("")

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private val _sendFeedback = MutableStateFlow<String?>(null)
    val sendFeedback: StateFlow<String?> = _sendFeedback.asStateFlow()

    val isServiceRunning: StateFlow<Boolean> = WaGatewayService.isRunning

    private val _compactingSessionId = MutableStateFlow<String?>(null)
    val compactingSessionId: StateFlow<String?> = _compactingSessionId.asStateFlow()

    // Agent Core States
    val isAgentAutoReply: StateFlow<Boolean> = agentBridge.isAutoReplyEnabled
    val isSilentModeEnabled: StateFlow<Boolean> = agentBridge.isSilentModeEnabled
    val agentState: StateFlow<AgentState> = agentBridge.agentLoop.state
    val agentLastError: StateFlow<String?> = agentBridge.agentLoop.lastError
    val agentLogs: StateFlow<List<String>> = agentBridge.agentLoop.activityLogs

    // ==================================================================================
    // Silent / Spy Read Mode Inbox states
    // ==================================================================================
    val chatViewMode = MutableStateFlow(ChatViewMode.AGENT)
    val silentFilter = MutableStateFlow(SilentInboxFilter.ALL)
    val silentSearchQuery = MutableStateFlow("")
    val selectedSilentChatJid = MutableStateFlow<String?>(null)
    val silentReplyInput = MutableStateFlow("")

    private val _isSendingSilentReply = MutableStateFlow(false)
    val isSendingSilentReply: StateFlow<Boolean> = _isSendingSilentReply.asStateFlow()

    private val _downloadingSilentMediaIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadingSilentMediaIds: StateFlow<Set<String>> = _downloadingSilentMediaIds.asStateFlow()

    private val _silentStatusMessage = MutableStateFlow<String?>(null)
    val silentStatusMessage: StateFlow<String?> = _silentStatusMessage.asStateFlow()

    val silentDownloadConfig: StateFlow<SilentMediaDownloadConfig> = agentBridge.silentMediaStore.config

    private val _syncedContacts = MutableStateFlow<List<WaContactItem>>(emptyList())
    val syncedContacts: StateFlow<List<WaContactItem>> = _syncedContacts.asStateFlow()

    private val _isRefreshingContacts = MutableStateFlow(false)
    val isRefreshingContacts: StateFlow<Boolean> = _isRefreshingContacts.asStateFlow()

    private val _replyingToMessage = MutableStateFlow<SilentMessageEntity?>(null)
    val replyingToMessage: StateFlow<SilentMessageEntity?> = _replyingToMessage.asStateFlow()

    val callBusyAutoReplyEnabled: StateFlow<Boolean> = agentBridge.callBusyAutoReplyEnabled
    val callBusyAutoReplyText = MutableStateFlow(agentBridge.callBusyAutoReplyText.value)

    /** Incremented when a notification or home screen widget requests opening Silent Inbox directly. */
    private val _silentOpenRequestCount = MutableStateFlow(0)
    val silentOpenRequestCount: StateFlow<Int> = _silentOpenRequestCount.asStateFlow()

    val silentConversations: StateFlow<List<SilentConversationSummary>> =
        agentBridge.silentInboxRepository.conversationsFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val silentTotalUnread: StateFlow<Int> =
        agentBridge.silentInboxRepository.totalLocalUnreadFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0
        )

    val selectedSilentMessages: StateFlow<List<SilentMessageEntity>> = selectedSilentChatJid
        .flatMapLatest { jid ->
            if (jid.isNullOrBlank()) {
                flowOf(emptyList())
            } else {
                agentBridge.silentInboxRepository.messagesForChatFlow(jid)
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    /** Last model calls with latency + tokens (Developer panel). */
    val modelMetrics: StateFlow<List<AgentLoop.ModelCallMetric>> = agentBridge.modelMetrics

    private val _probeResult = MutableStateFlow<String?>(null)
    val probeResult: StateFlow<String?> = _probeResult.asStateFlow()
    private val _isProbing = MutableStateFlow(false)
    val isProbing: StateFlow<Boolean> = _isProbing.asStateFlow()

    /** Markdown skills in the workspace (files under the skills folder). */
    val skills: StateFlow<List<Skill>> = agentBridge.skills

    /** Periodic self-reflection settings (executed by the scheduler). */
    val autoReflectEnabled: StateFlow<Boolean> = agentBridge.autoReflectEnabled
    val autoReflectIntervalHours: StateFlow<Int> = agentBridge.autoReflectIntervalHours

    /** MCP servers + their discovery status. */
    val mcpServers: StateFlow<List<McpServerEntity>> = agentBridge.mcpManager.servers
    val mcpStatuses: StateFlow<Map<String, String>> = agentBridge.mcpManager.statuses
    val mcpNameInput = MutableStateFlow("")
    val mcpUrlInput = MutableStateFlow("")
    val mcpHeadersInput = MutableStateFlow("")

    /** Probes the configured model and reports availability + latency. */
    fun probeModel() {
        if (_isProbing.value) return
        viewModelScope.launch {
            _isProbing.value = true
            _probeResult.value = "Menghubungi model…"
            try {
                val probe = agentBridge.probeCurrentModel()
                _probeResult.value = if (probe.available) {
                    "✅ ${agentBridge.providerConfig.value.modelId} siap — ${probe.latencyMs} ms"
                } else {
                    "❌ ${probe.error ?: "model tidak merespons"} (${probe.latencyMs} ms)"
                }
            } catch (e: Exception) {
                _probeResult.value = "❌ Probe gagal: ${e.message}"
            } finally {
                _isProbing.value = false
            }
        }
    }

    fun refreshSkills() = agentBridge.refreshSkills()

    fun setAutoReflectEnabled(enabled: Boolean) = agentBridge.setAutoReflectEnabled(enabled)

    fun setAutoReflectIntervalHours(hours: Int) = agentBridge.setAutoReflectIntervalHours(hours)

    fun runAutoReflectionNow() {
        agentBridge.runAutoReflectionNow()
        _sendFeedback.value = "Refleksi otomatis dijalankan; hasilnya dikirim ke chat terakhir."
    }

    fun addMcpServer() {
        val name = mcpNameInput.value
        val url = mcpUrlInput.value
        val headers = mcpHeadersInput.value
        viewModelScope.launch {
            _sendFeedback.value = "Menghubungi MCP server…"
            val message = agentBridge.addMcpServer(name, url, headers)
            _sendFeedback.value = message
            if (!message.contains("Gagal") && !message.contains("wajib") && !message.contains("harus")) {
                mcpNameInput.value = ""
                mcpUrlInput.value = ""
                mcpHeadersInput.value = ""
            }
        }
    }

    fun removeMcpServer(id: String) {
        viewModelScope.launch {
            agentBridge.removeMcpServer(id)
            _sendFeedback.value = "MCP server dihapus."
        }
    }

    fun setMcpServerEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch { agentBridge.setMcpServerEnabled(id, enabled) }
    }

    fun refreshMcpTools() {
        viewModelScope.launch { _sendFeedback.value = agentBridge.refreshMcpTools() }
    }
    val agentCurrentActivity: StateFlow<String?> = agentBridge.agentLoop.currentActivity

    /** Phase 6: tools registered on the Agent Loop, shown on the Developer screen. */
    val agentTools: List<Tool> = agentBridge.toolRegistry.all()

    /** Phase 7: sandbox root that the file tools can never leave. */
    val agentWorkspacePath: String = agentBridge.workspace.rootPath
    val agentSystemPrompt = MutableStateFlow(agentBridge.systemPrompt.value)
    val agentBaseUrl = MutableStateFlow(agentBridge.providerConfig.value.baseUrl)
    val agentApiKey = MutableStateFlow(agentBridge.providerConfig.value.apiKey)
    /** Optional keys pool: one extra API key per line, rotated on rate limit/quota. */
    val agentApiKeyPool = MutableStateFlow(agentBridge.apiKeyPoolText)
    val agentModelId = MutableStateFlow(agentBridge.providerConfig.value.modelId)
    val useEchoFallback: StateFlow<Boolean> = agentBridge.useEchoFallback

    // ==================================================================================
    // Priority 1 — contact access control (whitelist / blacklist)
    // ==================================================================================
    val whitelistMode: StateFlow<Boolean> = agentBridge.whitelistMode

    val whitelistContacts: StateFlow<List<ContactRuleEntity>> = agentBridge.contactAccess.whitelistFlow()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val blacklistContacts: StateFlow<List<ContactRuleEntity>> = agentBridge.contactAccess.blacklistFlow()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val contactNumberInput = MutableStateFlow("")
    val contactLabelInput = MutableStateFlow("")

    fun setWhitelistMode(enabled: Boolean) = agentBridge.setWhitelistMode(enabled)

    fun addWhitelistContact() = addContactRule(ContactRuleEntity.MODE_ALLOW)

    fun addBlacklistContact() = addContactRule(ContactRuleEntity.MODE_BLOCK)

    private fun addContactRule(mode: String) {
        val number = ContactAccessRepository.normalizePhone(contactNumberInput.value)
        if (number.length < 6) {
            _sendFeedback.value = "Nomor tidak valid. Gunakan format internasional, contoh 628123456789."
            return
        }
        val label = contactLabelInput.value.trim().ifBlank { null }
        if (mode == ContactRuleEntity.MODE_ALLOW) {
            agentBridge.allowContact(number, label)
            _sendFeedback.value = "$number ditambahkan ke whitelist."
        } else {
            agentBridge.blockContact(number, label)
            _sendFeedback.value = "$number diblokir dari agent."
        }
        contactNumberInput.value = ""
        contactLabelInput.value = ""
    }

    fun removeContactRule(contactId: String) {
        agentBridge.removeContactRule(contactId)
        _sendFeedback.value = "$contactId dihapus dari daftar."
    }

    // ==================================================================================
    // Priority 2 — long-term memory (episodic / knowledge / learning)
    // ==================================================================================
    val longTermMemoryEnabled: StateFlow<Boolean> = agentBridge.longTermMemoryEnabled
    val autoCompactEnabled: StateFlow<Boolean> = agentBridge.autoCompactEnabled
    val maxContextMessages: StateFlow<Int> = agentBridge.maxContextMessages

    val episodicMemories: StateFlow<List<MemoryItemEntity>> = agentBridge.memoryRepository
        .getByTypeFlow(MemoryItemEntity.TYPE_EPISODIC)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val knowledgeMemories: StateFlow<List<MemoryItemEntity>> = agentBridge.memoryRepository
        .getByTypeFlow(MemoryItemEntity.TYPE_KNOWLEDGE)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val learnings: StateFlow<List<MemoryItemEntity>> = agentBridge.memoryRepository
        .getByTypeFlow(MemoryItemEntity.TYPE_LEARNING)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val newMemoryInput = MutableStateFlow("")

    fun setLongTermMemoryEnabled(enabled: Boolean) = agentBridge.setLongTermMemoryEnabled(enabled)

    fun setAutoCompactEnabled(enabled: Boolean) = agentBridge.setAutoCompactEnabled(enabled)

    fun setMaxContextMessages(count: Int) = agentBridge.setMaxContextMessages(count)

    fun saveMemory() {
        val content = newMemoryInput.value.trim()
        if (content.isEmpty()) {
            _sendFeedback.value = "Isi memori masih kosong."
            return
        }
        agentBridge.rememberManually(content)
        newMemoryInput.value = ""
        _sendFeedback.value = "Memori tersimpan."
    }

    fun deleteMemory(id: String) = agentBridge.deleteMemory(id)

    fun promoteLearning(id: String) = agentBridge.promoteLearning(id)

    fun rejectLearning(id: String) = agentBridge.rejectLearning(id)

    // ==================================================================================
    // Priority 3 — approvals for destructive tools
    // ==================================================================================
    val approvalEnabled: StateFlow<Boolean> = agentBridge.approvalEnabled

    val pendingApprovals: StateFlow<List<ApprovalRequestEntity>> = agentBridge.pendingApprovals
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setApprovalEnabled(enabled: Boolean) = agentBridge.setApprovalEnabled(enabled)

    fun approveRequest(id: String) {
        viewModelScope.launch {
            _sendFeedback.value = agentBridge.resolveApproval(id, approved = true)
        }
    }

    fun rejectRequest(id: String) {
        viewModelScope.launch {
            _sendFeedback.value = agentBridge.resolveApproval(id, approved = false)
        }
    }

    // ==================================================================================
    // Priorities 4 & 6 — scheduled tasks and background subagents
    // ==================================================================================
    val subAgentTasks: StateFlow<List<AgentTaskEntity>> = agentBridge.subAgentTasksFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val scheduledTasks: StateFlow<List<ScheduledTaskEntity>> = agentBridge.scheduledTasksFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun runScheduledTaskNow(id: String) = agentBridge.runScheduledTaskNow(id)

    fun setScheduledTaskEnabled(id: String, enabled: Boolean) =
        agentBridge.setScheduledTaskEnabled(id, enabled)

    fun deleteScheduledTask(id: String) = agentBridge.deleteScheduledTask(id)

    // ==================================================================================
    // Priority 5 — vision subagent configuration
    // ==================================================================================
    val visionBaseUrl = MutableStateFlow(agentBridge.visionConfig.value.baseUrl)
    val visionApiKey = MutableStateFlow(agentBridge.visionConfig.value.apiKey)
    val visionModelId = MutableStateFlow(agentBridge.visionConfig.value.modelId)
    val visionGeminiNative = MutableStateFlow(agentBridge.visionConfig.value.isGeminiNative)

    fun saveVisionSettings() {
        agentBridge.setVisionConfig(
            baseUrl = visionBaseUrl.value,
            apiKey = visionApiKey.value,
            modelId = visionModelId.value,
            geminiNative = visionGeminiNative.value
        )
        _sendFeedback.value = "Konfigurasi vision tersimpan."
    }

    // Phase 2: Session & Persistence
    val sessions: StateFlow<List<AgentSession>> = agentBridge.sessionRepository.getAllSessionsFlow()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val selectedSessionId = MutableStateFlow<String?>(null)

    val selectedSessionMessages: StateFlow<List<AgentMessage>> = selectedSessionId
        .flatMapLatest { id ->
            if (id == null) {
                flowOf(emptyList())
            } else {
                agentBridge.sessionRepository.getMessagesFlow(id)
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val chatInputText = MutableStateFlow("")

    val testPromptText = MutableStateFlow("Halo Agent, apa fungsi kamu?")
    private val _testResponseText = MutableStateFlow<String?>(null)
    val testResponseText: StateFlow<String?> = _testResponseText.asStateFlow()
    private val _isTestingAgent = MutableStateFlow(false)
    val isTestingAgent: StateFlow<Boolean> = _isTestingAgent.asStateFlow()

    init {
        // Sync configuration fields when loaded from Room storage
        viewModelScope.launch {
            agentBridge.providerConfig.collect { config ->
                agentBaseUrl.value = config.baseUrl
                agentApiKey.value = config.apiKey
                agentApiKeyPool.value = ProviderKeyPool.format(config.apiKeys)
                agentModelId.value = config.modelId
            }
        }
        viewModelScope.launch {
            agentBridge.systemPrompt.collect { prompt ->
                agentSystemPrompt.value = prompt
            }
        }
        viewModelScope.launch {
            agentBridge.visionConfig.collect { vision ->
                visionBaseUrl.value = vision.baseUrl
                visionApiKey.value = vision.apiKey
                visionModelId.value = vision.modelId
                visionGeminiNative.value = vision.isGeminiNative
            }
        }
        viewModelScope.launch {
            agentBridge.callBusyAutoReplyText.collect { text ->
                callBusyAutoReplyText.value = text
            }
        }
    }

    fun connect() {
        gatewayManager.connect()
    }

    fun disconnect() {
        gatewayManager.disconnect()
    }

    fun logout() {
        gatewayManager.logout()
    }

    /** Unlinks the stored session so the device can be paired again from scratch. */
    fun resetSession() {
        gatewayManager.resetSession()
    }

    fun sendTextMessage() {
        val target = targetPhone.value.trim()
        val text = messageText.value.trim()

        if (target.isBlank()) {
            _sendFeedback.value = "Please enter target phone number"
            return
        }
        if (text.isBlank()) {
            _sendFeedback.value = "Please enter message text"
            return
        }

        viewModelScope.launch {
            _isSending.value = true
            _sendFeedback.value = null
            val result = gatewayManager.sendText(target, text)
            _isSending.value = false
            if (result.isSuccess) {
                _sendFeedback.value = "Message sent successfully!"
                messageText.value = ""
            } else {
                _sendFeedback.value = "Send error: ${result.exceptionOrNull()?.message}"
            }
        }
    }

    fun requestPairingCode() {
        val phone = pairingPhone.value.trim()
        if (phone.isBlank()) {
            _sendFeedback.value = "Masukkan nomor WhatsApp dengan kode negara (contoh: 62812...)"
            return
        }

        viewModelScope.launch {
            _isRequestingCode.value = true
            _sendFeedback.value = null
            val result = gatewayManager.requestPairingCode(phone)
            _isRequestingCode.value = false
            if (result.isSuccess) {
                _sendFeedback.value = "Kode pairing berhasil didapatkan! Masukkan kode ini di WhatsApp HP Anda."
            } else {
                _sendFeedback.value = "Gagal meminta kode pairing: ${result.exceptionOrNull()?.message}"
            }
        }
    }

    fun setPairingMode(mode: PairingMode) {
        pairingMode.value = mode
    }

    fun toggleService() {
        val shouldStart = !isServiceRunning.value
        if (shouldStart) {
            WaGatewayService.start(getApplication())
        } else {
            WaGatewayService.stop(getApplication())
        }
    }

    fun clearFeedback() {
        _sendFeedback.value = null
    }

    fun toggleAgentAutoReply() {
        agentBridge.setAutoReplyEnabled(!isAgentAutoReply.value)
    }

    fun setAgentAutoReply(enabled: Boolean) {
        agentBridge.setAutoReplyEnabled(enabled)
    }

    fun setSilentModeEnabled(enabled: Boolean) {
        val disabledAutoReply = agentBridge.setSilentModeEnabled(enabled)
        _silentStatusMessage.value = when {
            enabled && disabledAutoReply ->
                "Silent Mode aktif (Auto-Reply AI otomatis dimatikan). Membaca pesan tidak mengirim centang biru."
            enabled ->
                "Silent Mode aktif. Membaca pesan tidak akan mengirim centang biru."
            else ->
                "Silent Mode dimatikan. Pesan baru akan kembali mengirim centang biru normal."
        }
    }

    fun toggleSilentMode() {
        setSilentModeEnabled(!isSilentModeEnabled.value)
    }

    fun setChatViewMode(mode: ChatViewMode) {
        chatViewMode.value = mode
    }

    fun openSilentInbox() {
        chatViewMode.value = ChatViewMode.SILENT_INBOX
    }

    /** Deep-link entry point called when tapping a Silent Mode notification or Home Screen Widget item. */
    fun openSilentFromExternal(chatJid: String?) {
        chatViewMode.value = ChatViewMode.SILENT_INBOX
        if (!chatJid.isNullOrBlank()) {
            openSilentChat(chatJid)
        }
        _silentOpenRequestCount.value = _silentOpenRequestCount.value + 1
    }

    fun openSilentChat(chatJid: String) {
        if (selectedSilentChatJid.value != chatJid) {
            _replyingToMessage.value = null
        }
        selectedSilentChatJid.value = chatJid
        _silentStatusMessage.value = null
        SilentNotificationHelper.cancelChatNotification(getApplication(), chatJid)
        viewModelScope.launch {
            agentBridge.silentInboxRepository.markChatReadLocally(chatJid)
            agentBridge.silentInboxRepository.ensureChatAvatar(chatJid, forceRefresh = false)
            SilentInboxWidgetProvider.requestUpdate(getApplication())
        }
    }

    fun closeSilentChat() {
        selectedSilentChatJid.value = null
        silentReplyInput.value = ""
        _replyingToMessage.value = null
        _silentStatusMessage.value = null
    }

    fun setReplyingTo(message: SilentMessageEntity) {
        _replyingToMessage.value = message
    }

    fun clearReplyingTo() {
        _replyingToMessage.value = null
    }

    fun refreshContacts() {
        if (_isRefreshingContacts.value) return
        viewModelScope.launch {
            _isRefreshingContacts.value = true
            try {
                _syncedContacts.value = agentBridge.silentInboxRepository.getSyncedContacts()
            } finally {
                _isRefreshingContacts.value = false
            }
        }
    }

    fun setCallBusyAutoReplyEnabled(enabled: Boolean) {
        agentBridge.setCallBusyAutoReplyEnabled(enabled)
    }

    fun saveCallBusyAutoReplyText() {
        agentBridge.setCallBusyAutoReplyText(callBusyAutoReplyText.value)
        _sendFeedback.value = "Pesan auto-balas panggilan sibuk tersimpan."
    }

    fun hasDownloadableSilentMedia(messageId: String): Boolean =
        agentBridge.silentInboxRepository.hasDownloadablePayload(messageId)

    fun setCustomDownloadFolderUri(uri: Uri) {
        agentBridge.silentMediaStore.setCustomTreeUri(uri).fold(
            onSuccess = { cfg ->
                _sendFeedback.value = "Folder unduhan diatur ke: ${cfg.describeTarget()}"
                _silentStatusMessage.value = "Folder unduhan diatur ke: ${cfg.describeTarget()}"
            },
            onFailure = { err ->
                val msg = "Gagal mengatur folder unduhan: ${err.message}"
                _sendFeedback.value = msg
                _silentStatusMessage.value = msg
            }
        )
    }

    fun setDownloadLocationMode(mode: DownloadLocationMode) {
        val cfg = agentBridge.silentMediaStore.setLocationMode(mode)
        val msg = "Lokasi unduhan diubah ke: ${cfg.describeTarget()}"
        _sendFeedback.value = msg
        _silentStatusMessage.value = msg
    }

    fun resetDownloadFolder() {
        val cfg = agentBridge.silentMediaStore.resetToDefaultLocation()
        val msg = "Lokasi unduhan dikembalikan ke default: ${cfg.describeTarget()}"
        _sendFeedback.value = msg
        _silentStatusMessage.value = msg
    }

    fun setAutoDownloadSmallMedia(enabled: Boolean) {
        agentBridge.silentMediaStore.setAutoDownloadSmallMedia(enabled)
        _sendFeedback.value = if (enabled) {
            "Auto-unduh foto & audio kecil diaktifkan (tanpa centang biru)."
        } else {
            "Auto-unduh otomatis dimatikan."
        }
    }

    fun downloadSilentMedia(message: SilentMessageEntity) {
        if (_downloadingSilentMediaIds.value.contains(message.id)) return
        viewModelScope.launch {
            _downloadingSilentMediaIds.value = _downloadingSilentMediaIds.value + message.id
            val result = agentBridge.silentInboxRepository.downloadMediaLocally(message)
            _downloadingSilentMediaIds.value = _downloadingSilentMediaIds.value - message.id
            result.fold(
                onSuccess = { savedPath ->
                    val name = savedPath.substringAfterLast('/').takeIf { !savedPath.startsWith("content://") }
                    val location = agentBridge.silentInboxRepository.describeDownloadLocation()
                    _silentStatusMessage.value = if (name != null) {
                        "Media diunduh ($name) di $location tanpa centang biru."
                    } else {
                        "Media berhasil diunduh ke $location tanpa centang biru."
                    }
                },
                onFailure = { err ->
                    _silentStatusMessage.value = err.message ?: "Gagal mengunduh media secara lokal."
                }
            )
        }
    }

    fun exportSilentMediaToDownloads(message: SilentMessageEntity) {
        if (_downloadingSilentMediaIds.value.contains(message.id)) return
        viewModelScope.launch {
            _downloadingSilentMediaIds.value = _downloadingSilentMediaIds.value + message.id
            val result = agentBridge.silentInboxRepository.exportMediaToDownloads(message)
            _downloadingSilentMediaIds.value = _downloadingSilentMediaIds.value - message.id
            result.fold(
                onSuccess = {
                    _silentStatusMessage.value = "Media berhasil disimpan permanen ke folder Downloads tanpa centang biru."
                },
                onFailure = { err ->
                    _silentStatusMessage.value = err.message ?: "Gagal menyimpan media permanen."
                }
            )
        }
    }

    fun sendSilentReaction(message: SilentMessageEntity, emoji: String) {
        viewModelScope.launch {
            val result = agentBridge.silentInboxRepository.sendReactionAndRestoreReadReceipts(message, emoji)
            result.fold(
                onSuccess = {
                    SilentNotificationHelper.cancelChatNotification(getApplication(), message.chatJid)
                    SilentInboxWidgetProvider.requestUpdate(getApplication())
                },
                onFailure = { err ->
                    _silentStatusMessage.value = err.message ?: "Gagal mengirim reaksi emoji."
                }
            )
        }
    }

    fun startNewSilentChat(phoneOrJid: String, initialMessage: String = "") {
        viewModelScope.launch {
            val result = agentBridge.silentInboxRepository.startNewChat(phoneOrJid)
            result.fold(
                onSuccess = { meta ->
                    chatViewMode.value = ChatViewMode.SILENT_INBOX
                    openSilentChat(meta.chatJid)
                    SilentInboxWidgetProvider.requestUpdate(getApplication())
                    val trimmedMsg = initialMessage.trim()
                    if (trimmedMsg.isNotEmpty()) {
                        silentReplyInput.value = trimmedMsg
                        sendSilentReply()
                    }
                },
                onFailure = { err ->
                    _silentStatusMessage.value = err.message ?: "Gagal memulai chat baru."
                }
            )
        }
    }

    fun sendSilentMediaFromUri(
        uri: Uri,
        mediaType: String,
        caption: String = "",
        voiceNote: Boolean = false
    ) {
        val chatJid = selectedSilentChatJid.value ?: return
        if (_isSendingSilentReply.value) return

        viewModelScope.launch {
            _isSendingSilentReply.value = true
            _silentStatusMessage.value = null
            try {
                val app = getApplication<Application>()
                val loaded = withContext(Dispatchers.IO) {
                    val resolver = app.contentResolver
                    val mime = resolver.getType(uri).orEmpty()
                    var displayName = ""
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) displayName = cursor.getString(idx).orEmpty()
                        }
                    }
                    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Tidak dapat membaca file yang dipilih.")
                    Triple(bytes, mime, displayName)
                }
                val (bytes, mime, displayName) = loaded
                val maxSendBytes = 32 * 1024 * 1024
                if (bytes.size > maxSendBytes) {
                    _silentStatusMessage.value = "Ukuran file terlalu besar (${bytes.size / (1024 * 1024)} MB). Maksimal 32 MB."
                    _isSendingSilentReply.value = false
                    return@launch
                }

                val sendRes = agentBridge.silentInboxRepository.sendMediaAndRestoreReadReceipts(
                    chatJid = chatJid,
                    mediaType = mediaType,
                    bytes = bytes,
                    mimeType = mime,
                    fileName = displayName,
                    caption = caption,
                    voiceNote = voiceNote
                )
                sendRes.fold(
                    onSuccess = {
                        silentReplyInput.value = ""
                        SilentNotificationHelper.cancelChatNotification(app, chatJid)
                        SilentInboxWidgetProvider.requestUpdate(app)
                        _silentStatusMessage.value = "Media terkirim ke WhatsApp."
                    },
                    onFailure = { err ->
                        _silentStatusMessage.value = err.message ?: "Gagal mengirim media ke WhatsApp."
                    }
                )
            } catch (e: Exception) {
                _silentStatusMessage.value = e.message ?: "Gagal membaca file media."
            } finally {
                _isSendingSilentReply.value = false
            }
        }
    }

    fun sendSilentReply() {
        val chatJid = selectedSilentChatJid.value ?: return
        val text = silentReplyInput.value.trim()
        if (text.isEmpty() || _isSendingSilentReply.value) return
        val replyTarget = _replyingToMessage.value

        viewModelScope.launch {
            _isSendingSilentReply.value = true
            _silentStatusMessage.value = null
            val result = agentBridge.silentInboxRepository.replyAndRestoreReadReceipts(
                chatJid = chatJid,
                replyText = text,
                replyTo = replyTarget
            )
            _isSendingSilentReply.value = false
            result.fold(
                onSuccess = {
                    silentReplyInput.value = ""
                    _replyingToMessage.value = null
                    SilentNotificationHelper.cancelChatNotification(getApplication(), chatJid)
                    SilentInboxWidgetProvider.requestUpdate(getApplication())
                    _silentStatusMessage.value = "Pesan terkirim — status dibaca chat ini normal (centang biru)."
                },
                onFailure = { err ->
                    _silentStatusMessage.value = err.message ?: "Gagal mengirim balasan ke WhatsApp."
                }
            )
        }
    }

    fun toggleSilentPin(chatJid: String, currentlyPinned: Boolean) {
        viewModelScope.launch {
            agentBridge.silentInboxRepository.setChatPinned(chatJid, !currentlyPinned)
            SilentInboxWidgetProvider.requestUpdate(getApplication())
        }
    }

    fun pinSilentChats(chatJids: Set<String>, pinned: Boolean) {
        if (chatJids.isEmpty()) return
        viewModelScope.launch {
            agentBridge.silentInboxRepository.setChatsPinned(chatJids, pinned)
            SilentInboxWidgetProvider.requestUpdate(getApplication())
            _silentStatusMessage.value = if (pinned) {
                "${chatJids.size} chat disematkan di atas."
            } else {
                "Sematkan dilepas dari ${chatJids.size} chat."
            }
        }
    }

    fun markSilentChatsReadLocally(chatJids: Set<String>) {
        if (chatJids.isEmpty()) return
        viewModelScope.launch {
            agentBridge.silentInboxRepository.markChatsReadLocally(chatJids.toList())
            chatJids.forEach { SilentNotificationHelper.cancelChatNotification(getApplication(), it) }
            SilentInboxWidgetProvider.requestUpdate(getApplication())
            _silentStatusMessage.value = "${chatJids.size} chat ditandai dibaca lokal (tanpa centang biru)."
        }
    }

    fun deleteSilentChats(chatJids: Set<String>) {
        if (chatJids.isEmpty()) return
        viewModelScope.launch {
            agentBridge.silentInboxRepository.deleteChats(chatJids.toList())
            chatJids.forEach { SilentNotificationHelper.cancelChatNotification(getApplication(), it) }
            SilentInboxWidgetProvider.requestUpdate(getApplication())
            if (selectedSilentChatJid.value in chatJids) {
                selectedSilentChatJid.value = null
                silentReplyInput.value = ""
                _replyingToMessage.value = null
            }
            _silentStatusMessage.value = "${chatJids.size} riwayat chat lokal dihapus."
        }
    }

    fun deleteSilentChat(chatJid: String) {
        viewModelScope.launch {
            agentBridge.silentInboxRepository.deleteChat(chatJid)
            SilentNotificationHelper.cancelChatNotification(getApplication(), chatJid)
            SilentInboxWidgetProvider.requestUpdate(getApplication())
            if (selectedSilentChatJid.value == chatJid) {
                selectedSilentChatJid.value = null
                silentReplyInput.value = ""
                _replyingToMessage.value = null
            }
            _silentStatusMessage.value = "Riwayat lokal percakapan dihapus."
        }
    }

    fun clearAllSilentInbox() {
        viewModelScope.launch {
            agentBridge.silentInboxRepository.clearAll()
            SilentNotificationHelper.cancelAllSilentNotifications(getApplication())
            SilentInboxWidgetProvider.requestUpdate(getApplication())
            selectedSilentChatJid.value = null
            silentReplyInput.value = ""
            _replyingToMessage.value = null
            _silentStatusMessage.value = "Seluruh riwayat lokal Silent Inbox dibersihkan."
        }
    }

    fun clearSilentStatusMessage() {
        _silentStatusMessage.value = null
    }

    fun setUseEchoFallback(useEcho: Boolean) {
        agentBridge.setUseEchoFallback(useEcho)
    }

    fun saveAgentSettings() {
        agentBridge.updateConfig(
            baseUrl = agentBaseUrl.value,
            apiKey = agentApiKey.value,
            modelId = agentModelId.value,
            prompt = agentSystemPrompt.value,
            apiKeyPool = agentApiKeyPool.value
        )
        val poolSize = agentBridge.apiKeyPoolSize
        _sendFeedback.value = if (poolSize > 1) {
            "Pengaturan Agent disimpan. Keys pool aktif: $poolSize kunci akan dirotasi."
        } else {
            "Pengaturan Agent berhasil disimpan ke Room Database!"
        }
    }

    fun selectSession(sessionId: String?) {
        selectedSessionId.value = sessionId
    }

    fun clearSessionHistory(sessionId: String) {
        viewModelScope.launch {
            agentBridge.sessionRepository.clearSession(sessionId)
            _sendFeedback.value = "Riwayat percakapan sesi berhasil dibersihkan!"
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            agentBridge.sessionRepository.deleteSession(sessionId)
            if (selectedSessionId.value == sessionId) {
                selectedSessionId.value = null
            }
            _sendFeedback.value = "Sesi percakapan berhasil dihapus!"
        }
    }

    fun toggleAgentSessionPinned(sessionId: String, currentlyPinned: Boolean) {
        viewModelScope.launch {
            agentBridge.sessionRepository.setSessionPinned(sessionId, !currentlyPinned)
        }
    }

    fun pinAgentSessions(sessionIds: Set<String>, pinned: Boolean) {
        if (sessionIds.isEmpty()) return
        viewModelScope.launch {
            sessionIds.forEach { agentBridge.sessionRepository.setSessionPinned(it, pinned) }
            _sendFeedback.value = if (pinned) {
                "${sessionIds.size} sesi AI disematkan."
            } else {
                "Sematkan dilepas dari ${sessionIds.size} sesi AI."
            }
        }
    }

    fun deleteAgentSessions(sessionIds: Set<String>) {
        if (sessionIds.isEmpty()) return
        viewModelScope.launch {
            agentBridge.sessionRepository.deleteSessions(sessionIds.toList())
            if (selectedSessionId.value in sessionIds) {
                selectedSessionId.value = null
            }
            _sendFeedback.value = "${sessionIds.size} sesi AI dihapus."
        }
    }

    fun compactSession(sessionId: String) {
        if (_compactingSessionId.value != null) return
        viewModelScope.launch {
            _compactingSessionId.value = sessionId
            try {
                val res = agentBridge.compactSessionNow(sessionId)
                _sendFeedback.value = if (res.compacted) {
                    "Berhasil meringkas ${res.summarizedTurns} pesan ke Memori Episodik."
                } else {
                    "Riwayat sesi masih terlalu singkat untuk diringkas (minimal 3 pesan)."
                }
            } catch (e: Exception) {
                _sendFeedback.value = "Gagal meringkas sesi: ${e.message}"
            } finally {
                _compactingSessionId.value = null
            }
        }
    }

    fun sendDirectChatMessage(textToSend: String? = null) {
        if (_isTestingAgent.value || agentState.value.isBusy) return
        val text = (textToSend ?: chatInputText.value).trim()
        if (text.isEmpty()) return
        chatInputText.value = ""

        viewModelScope.launch {
            _isTestingAgent.value = true
            val currentSession = sessions.value.find { it.sessionId == selectedSessionId.value }
            val convId = currentSession?.conversationId ?: "personal-agent"
            val result = agentBridge.directChat(convId, text)
            _isTestingAgent.value = false

            if (selectedSessionId.value == null) {
                val session = agentBridge.sessionRepository.getOrCreateSession(convId)
                selectedSessionId.value = session.sessionId
            }

            if (result.isFailure) {
                _sendFeedback.value = "Agent mengalami kendala saat memproses pesan: ${result.exceptionOrNull()?.message}"
            }
        }
    }

    fun startNewConversation(convId: String = "chat-" + System.currentTimeMillis().toString().takeLast(6)) {
        viewModelScope.launch {
            val session = agentBridge.sessionRepository.getOrCreateSession(convId)
            selectedSessionId.value = session.sessionId
        }
    }

    fun testAgentLoop() {
        if (_isTestingAgent.value || agentState.value.isBusy) return
        val prompt = testPromptText.value.trim()
        if (prompt.isEmpty()) return

        viewModelScope.launch {
            _isTestingAgent.value = true
            _testResponseText.value = null
            saveAgentSettings()
            val result = agentBridge.testChat(prompt)
            _isTestingAgent.value = false
            if (result.isSuccess) {
                _testResponseText.value = result.getOrThrow()
            } else {
                _testResponseText.value = "Agent mengalami error: ${result.exceptionOrNull()?.message}"
            }
        }
    }

    // ==================================================================================
    // Built-in terminal (agent: curl/wget/bash/python; user: interactive shell)
    // ==================================================================================
    val terminalEnabled: StateFlow<Boolean> = agentBridge.terminalEnabled
    val terminalState: StateFlow<TerminalState> = agentBridge.terminalState
    val terminalCapabilities: StateFlow<Map<String, String>> = agentBridge.terminalCapabilities
    val terminalInput = MutableStateFlow("")

    fun setTerminalEnabled(enabled: Boolean) = agentBridge.setTerminalEnabled(enabled)

    fun sendTerminalCommand() {
        val command = terminalInput.value.trim()
        if (command.isEmpty()) return
        terminalInput.value = ""
        viewModelScope.launch { agentBridge.runInTerminal(command) }
    }

    fun clearTerminal() = agentBridge.clearTerminal()

    fun stopTerminal() = agentBridge.stopTerminal()

    fun refreshTerminalCapabilities() {
        viewModelScope.launch { agentBridge.refreshTerminalCapabilities(force = true) }
    }

    // ==================================================================================
    // Browser automation (with the captcha / 2FA handoff)
    // ==================================================================================
    val browserEnabled: StateFlow<Boolean> = agentBridge.browserEnabled
    val browserSites: StateFlow<List<SiteCredential>> = agentBridge.browserSites
    val browserPendingUserAction: StateFlow<BrowserAutomationManager.UserActionRequest?> =
        agentBridge.browserPendingUserAction

    val browserSiteInput = MutableStateFlow("")
    val browserLoginUrlInput = MutableStateFlow("")
    val browserUsernameInput = MutableStateFlow("")
    val browserPasswordInput = MutableStateFlow("")
    val browserUserAgentInput = MutableStateFlow(agentBridge.browserUserAgentValue())

    fun setBrowserEnabled(enabled: Boolean) = agentBridge.setBrowserEnabled(enabled)

    fun saveBrowserUserAgent() {
        agentBridge.setBrowserUserAgent(browserUserAgentInput.value)
        _sendFeedback.value = "User-Agent browser disimpan."
    }

    fun addBrowserSite() {
        val site = browserSiteInput.value.trim()
        if (site.isEmpty()) {
            _sendFeedback.value = "Nama situs wajib diisi (contoh: instagram)."
            return
        }
        agentBridge.addBrowserSite(
            site = site,
            loginUrl = browserLoginUrlInput.value,
            username = browserUsernameInput.value,
            password = browserPasswordInput.value
        )
        browserSiteInput.value = ""
        browserLoginUrlInput.value = ""
        browserUsernameInput.value = ""
        browserPasswordInput.value = ""
        _sendFeedback.value = "Akun $site disimpan (password terenkripsi)."
    }

    fun removeBrowserSite(site: String) = agentBridge.removeBrowserSite(site)

    /** The Browser screen attaches the live WebView; this keeps the engine's context in sync. */
    fun bindBrowserHostContext(context: Context?) {
        agentBridge.browserHostContext = context ?: getApplication()
    }

    fun browserView(): WebView? = agentBridge.browserView()

    fun completeBrowserUserAction() = agentBridge.browserAutomation.completeUserAction()

    fun abandonBrowserUserAction() = agentBridge.browserAutomation.abandonUserAction()

    fun clearBrowserSession() {
        viewModelScope.launch { agentBridge.browserAutomation.clearSession() }
        _sendFeedback.value = "Sesi browser dibersihkan."
    }
}

enum class PairingMode {
    QR,
    CODE
}

enum class ChatViewMode {
    AGENT,
    SILENT_INBOX
}
