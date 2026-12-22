package com.nexoracloud.app.data.tdlib

data class AuthState(
    val linked: Boolean = false,
    val step: String = "LoggedOut",
    val displayName: String = "",
    val username: String = "",
    val phone: String = "",
    val qrLink: String = "",
    val passwordHint: String = "",
    val error: String = "",
    val selfChatId: Long = 0L,
) {
    val ready: Boolean get() = step == "Ready"

    fun accountSummary(): String {
        val parts = listOf(displayName.trim(), phone.trim()).filter { it.isNotEmpty() }.distinct()
        return if (parts.isNotEmpty()) parts.joinToString(" / ") else "Telegram"
    }
}

data class CloudChat(
    val chatId: Long,
    val realChatId: Long,
    val title: String,
    val type: String,
    val memberCount: Int,
    val forumTopics: List<String>,
    val canPost: Boolean = true,
)

data class CloudFile(
    val messageId: Long,
    val fileId: Int,
    val chatId: Long,
    val name: String,
    val mime: String,
    val sizeBytes: Long,
    val dateMs: Long,
    val folder: String,
    val sha256: String,
    val width: Int,
    val height: Int,
    val durationSec: Int,
    val localPath: String,
    val thumbFileId: Int = 0,
    val thumbLocalPath: String = "",
    val labels: List<String> = emptyList(),
    val lat: Double? = null,
    val lng: Double? = null,
    val caption: String = "",
)

data class UploadResult(val messageId: Long, val fileId: Int, val sha256: String, val sizeBytes: Long)

data class DownloadResult(val localPath: String, val downloadsUri: String, val sizeBytes: Long)

data class ProxyConfig(
    val type: String = "none", // none | socks5 | mtproto
    val host: String = "",
    val port: Int = 1080,
    val user: String = "",
    val pass: String = "",
    val secret: String = "",
)
