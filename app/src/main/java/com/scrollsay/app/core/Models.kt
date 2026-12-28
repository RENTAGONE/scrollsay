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
    UNLIKE,
    SAVE,
    REPOST,
    COMMENT,
    REPLY,
    SHARE,
    AD,
    MESSAGE,
    CUSTOM,
    ERROR,
    SYSTEM,
}

data class LogEntry(
    val id: Long,
    val at: Long,
    val kind: LogKind,
    val message: String,
)

/** Actions that a user can attach to their own spoken phrase. */
enum class CustomAction(val label: String) {
    NEXT("Next reel"),
    PREVIOUS("Previous reel"),
    LIKE("Like"),
    UNLIKE("Unlike"),
    SAVE("Save"),
    UNSAVE("Unsave"),
    REPOST("Repost"),
    UNDO_REPOST("Undo repost"),
    COMMENTS("Open comments"),
    REPLY("Reply to comment"),
    OPEN_REPLIES("Open replies"),
    SHARE("Share"),
    SCROLL_COMMENTS_UP("Comments up"),
    SCROLL_COMMENTS_DOWN("Comments down"),
    TAP_TEXT("Tap a button by name"),
}

data class CustomCommand(
    val id: Long,
    val phrase: String,
    val action: CustomAction,
    val repeat: Int = 1,
    val target: String = "",
)

data class ScrollSaySettings(
    val autoSkipAds: Boolean = true,
    /** Also open an ad's menu to hide or report feed and home-page ads. */
    val aggressiveAdBlock: Boolean = true,
    val voiceFeedback: Boolean = false,
    /** Time to speak the note before the session asks for "send". */
    val messageWindowSeconds: Int = 20,
)

data class HudNote(
    val id: Long,
    val title: String,
    val detail: String,
)
