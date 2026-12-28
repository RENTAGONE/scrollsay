package com.scrollsay.app.core

enum class VoiceMode {
    IDLE,
    SHARE_PICK,
    SHARE_MESSAGE,
}

enum class LogKind {
    SCROLL,
    COMMENTS,
    LIKE,
    SHARE,
    AD,
    MESSAGE,
    ERROR,
    SYSTEM,
}

data class LogEntry(
    val id: Long,
    val at: Long,
    val kind: LogKind,
    val message: String,
)

data class ScrollSaySettings(
    val autoSkipAds: Boolean = true,
    val voiceFeedback: Boolean = true,
    /** Time to speak the note before the session asks for "send". */
    val messageWindowSeconds: Int = 20,
)

data class HudNote(
    val id: Long,
    val title: String,
    val detail: String,
)
