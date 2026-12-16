package com.example.agent.storage

import com.example.agent.model.AgentMessage
import com.example.agent.model.AgentSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

interface AgentSessionRepository {
    suspend fun getOrCreateSession(conversationId: String, agentId: String = "default-agent"): AgentSession
    suspend fun getMessages(sessionId: String, limit: Int = 20): List<AgentMessage>
    suspend fun saveMessage(message: AgentMessage)
    suspend fun clearSession(sessionId: String)
    suspend fun deleteSession(sessionId: String)
    suspend fun getAllSessions(): List<AgentSession>
    fun getAllSessionsFlow(): Flow<List<AgentSession>>
    fun getMessagesFlow(sessionId: String): Flow<List<AgentMessage>>

    /**
     * Compact support: removes every message of [sessionId] with timestamp <= [upTo]
     * (messages the CompactManager already folded into a summary).
     */
    suspend fun deleteMessagesUpTo(sessionId: String, upTo: Long)

    suspend fun setSessionPinned(sessionId: String, pinned: Boolean) {}

    suspend fun deleteSessions(sessionIds: List<String>) {
        sessionIds.forEach { deleteSession(it) }
    }
}

class InMemoryAgentSessionRepository : AgentSessionRepository {
    private val sessionsByConversation = ConcurrentHashMap<String, AgentSession>()
    private val messagesBySession = ConcurrentHashMap<String, MutableList<AgentMessage>>()
    private val _sessionsFlow = MutableStateFlow<List<AgentSession>>(emptyList())

    private fun updateFlow() {
        _sessionsFlow.value = sessionsByConversation.values
            .sortedWith(
                compareByDescending<AgentSession> { it.isPinned }
                    .thenByDescending { it.pinnedAt }
                    .thenByDescending { it.updatedAt }
            )
    }

    override suspend fun getOrCreateSession(conversationId: String, agentId: String): AgentSession {
        val session = sessionsByConversation.computeIfAbsent(conversationId) {
            AgentSession(
                agentId = agentId,
                conversationId = conversationId
            )
        }
        updateFlow()
        return session
    }

    override suspend fun getMessages(sessionId: String, limit: Int): List<AgentMessage> {
        val list = messagesBySession[sessionId] ?: return emptyList()
        synchronized(list) {
            return list.sortedBy { it.timestamp }.takeLast(limit)
        }
    }

    override suspend fun saveMessage(message: AgentMessage) {
        val list = messagesBySession.computeIfAbsent(message.sessionId) {
            mutableListOf()
        }
        val newSize = synchronized(list) {
            list.add(message)
            if (list.size > 100) {
                list.removeAt(0)
            }
            list.size
        }
        // Update session stats (keep preview/updatedAt intact for internal SYSTEM summary inserts)
        sessionsByConversation.values.find { it.sessionId == message.sessionId }?.let { session ->
            val updated = if (message.role == com.example.agent.model.AgentRole.SYSTEM) {
                session.copy(messageCount = newSize)
            } else {
                val preview = if (message.content.length > 60) message.content.take(57) + "..." else message.content
                session.copy(
                    updatedAt = System.currentTimeMillis(),
                    lastMessagePreview = preview,
                    messageCount = newSize
                )
            }
            sessionsByConversation[session.conversationId] = updated
        }
        updateFlow()
    }

    override suspend fun clearSession(sessionId: String) {
        messagesBySession.remove(sessionId)
        sessionsByConversation.values.find { it.sessionId == sessionId }?.let { session ->
            sessionsByConversation[session.conversationId] = session.copy(
                lastMessagePreview = null,
                messageCount = 0,
                updatedAt = System.currentTimeMillis()
            )
        }
        updateFlow()
    }

    override suspend fun deleteSession(sessionId: String) {
        messagesBySession.remove(sessionId)
        val conversationToRemove = sessionsByConversation.values.find { it.sessionId == sessionId }?.conversationId
        if (conversationToRemove != null) {
            sessionsByConversation.remove(conversationToRemove)
        }
        updateFlow()
    }

    override suspend fun getAllSessions(): List<AgentSession> {
        return sessionsByConversation.values.sortedWith(
            compareByDescending<AgentSession> { it.isPinned }
                .thenByDescending { it.pinnedAt }
                .thenByDescending { it.updatedAt }
        )
    }

    override suspend fun setSessionPinned(sessionId: String, pinned: Boolean) {
        val target = sessionsByConversation.values.find { it.sessionId == sessionId } ?: return
        sessionsByConversation[target.conversationId] = target.copy(
            isPinned = pinned,
            pinnedAt = if (pinned) System.currentTimeMillis() else 0L
        )
        updateFlow()
    }

    override fun getAllSessionsFlow(): Flow<List<AgentSession>> {
        return _sessionsFlow.asStateFlow()
    }

    override fun getMessagesFlow(sessionId: String): Flow<List<AgentMessage>> {
        val list = messagesBySession[sessionId] ?: emptyList()
        return MutableStateFlow(list.toList())
    }

    override suspend fun deleteMessagesUpTo(sessionId: String, upTo: Long) {
        val list = messagesBySession[sessionId] ?: return
        val remaining = synchronized(list) {
            list.removeAll { it.timestamp <= upTo }
            list.size
        }
        sessionsByConversation.values.find { it.sessionId == sessionId }?.let { session ->
            sessionsByConversation[session.conversationId] = session.copy(messageCount = remaining)
        }
        updateFlow()
    }
}
