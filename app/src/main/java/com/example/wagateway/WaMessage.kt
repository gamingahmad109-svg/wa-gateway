package com.example.wagateway

import java.util.UUID

data class WaMessage(
    val id: String = UUID.randomUUID().toString(),
    val sender: String,
    val text: String,
    val timestamp: Long,
    val isOutgoing: Boolean = false,
    val replyToId: String = "",
    val replyToSender: String = "",
    val replyToPreview: String = ""
)

data class WaContactItem(
    val jid: String,
    val name: String = "",
    val phone: String = "",
    val businessName: String = "",
    val avatarPath: String = ""
)

