package com.scrollsay.app.voice

import java.util.Locale

/** A command that works while the user is watching a supported feed. */
sealed interface VoiceCommand {
    data object Scroll : VoiceCommand
    data object OpenComments : VoiceCommand
    data object Like : VoiceCommand
    data object Share : VoiceCommand
    data object Cancel : VoiceCommand
}

/** What the interpreter wants the share flow to do with a piece of speech. */
sealed interface MessageDecision {
    data class Draft(val text: String) : MessageDecision
    data class Send(val text: String) : MessageDecision
    data object Cancel : MessageDecision
    data object Ignore : MessageDecision
}

/**
 * Pure text rules for voice commands. No Android types live here, so every
 * rule can be covered by fast JVM unit tests.
 */
object CommandParser {
    private val SCROLL_PHRASES = setOf(
        "s", "ess", "scroll", "scroll down", "scroll up", "scroll next",
        "next", "next reel", "next video", "next one", "skip", "skip it",
        "swipe up", "move", "move on", "go next", "go to next", "go to next reel",
    )

    private val COMMENT_PHRASES = setOf(
        "see comments", "see comment", "see the comments", "comments", "comment",
        "open comments", "open comment", "open the comments", "show comments",
        "show comment", "show the comments", "view comments", "check comments",
        "read comments", "comments section", "c comments", "c comment",
    )

    private val LIKE_PHRASES = setOf(
        "like", "like it", "like this", "like this reel", "like this video",
        "like the reel", "like the video", "like that", "double tap",
        "heart it", "give it a like", "hit like", "hit the like button",
    )

    private val SHARE_PHRASES = setOf(
        "share", "share it", "share this", "share this reel", "share this video",
        "share the reel", "share the video", "share reel", "share video",
        "share post",
    )

    private val CANCEL_PHRASES = setOf(
        "cancel", "cancel it", "cancel share", "cancel sharing", "never mind",
        "nevermind", "stop sharing", "abort", "close share", "close it",
    )

    private val SEND_COMMANDS = setOf(
        "send", "send it", "send now", "send message", "send the message",
        "go send", "send it now", "send this", "fire", "yes send",
    )

    /** Longest suffix first. The value is how many words the suffix uses. */
    private val TRAILING_SEND = listOf(
        "send it now" to 3,
        "send message" to 2,
        "send now" to 2,
        "send" to 1,
    )

    private val NUMBER_WORDS = mapOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
        "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10,
        "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14,
        "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18,
        "nineteen" to 19, "twenty" to 20,
    )

    private val ORDINAL_WORDS = mapOf(
        "first" to 1, "second" to 2, "third" to 3, "fourth" to 4, "fifth" to 5,
        "sixth" to 6, "seventh" to 7, "eighth" to 8, "ninth" to 9, "tenth" to 10,
        "eleventh" to 11, "twelfth" to 12, "thirteenth" to 13, "fourteenth" to 14,
        "fifteenth" to 15, "sixteenth" to 16, "seventeenth" to 17,
        "eighteenth" to 18, "nineteenth" to 19, "twentieth" to 20,
    )

    private val TARGET_PREFIXES = listOf(
        "i would like to pick ", "i want to pick ", "i pick ", "i choose ",
        "go with ", "pick ", "choose ", "select ", "share to ", "send to ",
        "number ", "option ", "person ", "contact ", "please ",
    ).sortedByDescending { it.length }

    private val TARGET_SUFFIXES = listOf(" person", " contact", " option", " choice")
    private val DIGITS = Regex("^(\\d{1,2})(st|nd|rd|th)?$")
    private val WHITESPACE = Regex("\\s+")
    private val NON_COMMAND_CHARS = Regex("[^a-z0-9 ]")

    fun normalize(text: String): String {
        return text.lowercase(Locale.US)
            .replace(NON_COMMAND_CHARS, " ")
            .replace(WHITESPACE, " ")
            .trim()
    }

    /** Returns a feed command, or null when the speech is not a command. */
    fun parseIdle(text: String): VoiceCommand? {
        return when (normalize(text)) {
            in SCROLL_PHRASES -> VoiceCommand.Scroll
            in COMMENT_PHRASES -> VoiceCommand.OpenComments
            in LIKE_PHRASES -> VoiceCommand.Like
            in SHARE_PHRASES -> VoiceCommand.Share
            in CANCEL_PHRASES -> VoiceCommand.Cancel
            else -> null
        }
    }

    fun isCancelCommand(text: String): Boolean = normalize(text) in CANCEL_PHRASES

    /**
     * Reads a 1-based target number from phrases such as "3", "third",
     * "number three", "pick the third one" or "third person".
     */
    fun parseTarget(text: String, maxIndex: Int): Int? {
        if (maxIndex < 1) return null
        var s = normalize(text)
        if (s.isEmpty()) return null

        var changed = true
        while (changed) {
            changed = false
            for (prefix in TARGET_PREFIXES) {
                if (s.startsWith(prefix)) {
                    s = s.removePrefix(prefix).trim()
                    changed = true
                    break
                }
            }
        }
        if (s.startsWith("the ")) s = s.removePrefix("the ").trim()
        for (suffix in TARGET_SUFFIXES) {
            if (s.endsWith(suffix)) {
                s = s.removeSuffix(suffix).trim()
                break
            }
        }
        if (s.endsWith(" one")) {
            val head = s.removeSuffix(" one")
            if (head in ORDINAL_WORDS) s = head
        }
        if (s.startsWith("number ")) s = s.removePrefix("number ").trim()

        val value = DIGITS.matchEntire(s)?.groupValues?.get(1)?.toIntOrNull()
            ?: NUMBER_WORDS[s]
            ?: ORDINAL_WORDS[s]
            ?: return null
        return value.takeIf { it in 1..maxIndex }
    }

    fun maxTargets(): Int = 9
}

/**
 * Builds a note from partial and final speech results. Saying "send" on its own
 * sends at once. A final phrase such as "love this, send" sends too, with the
 * words before "send" kept as the note.
 */
class MessageInterpreter(private val maxLength: Int = 500) {
    private companion object {
        val SEND_COMMANDS = setOf(
            "send", "send it", "send now", "send message", "send the message",
            "go send", "send it now", "send this", "fire", "yes send",
        )

        /** Longest suffix first. The value is how many words the suffix uses. */
        val TRAILING_SEND = listOf(
            "send it now" to 3,
            "send message" to 2,
            "send now" to 2,
            "send" to 1,
        )

        val WHITESPACE = Regex("\\s+")
    }

    private val finalized = StringBuilder()

    var draft: String = ""
        private set

    fun reset() {
        finalized.clear()
        draft = ""
    }

    fun onSpeech(raw: String, isFinal: Boolean): MessageDecision {
        val clean = cleanSpoken(raw)
        val norm = CommandParser.normalize(raw)
        if (norm.isEmpty()) return MessageDecision.Ignore

        if (CommandParser.isCancelCommand(raw)) return MessageDecision.Cancel
        if (norm in SEND_COMMANDS) return MessageDecision.Send(draft)

        val rawTokenCount = if (clean.isEmpty()) 0 else clean.split(' ').size

        if (isFinal) {
            for ((suffix, suffixWords) in TRAILING_SEND) {
                if (norm.endsWith(" $suffix") && rawTokenCount > suffixWords) {
                    val prefix = clean.split(' ').dropLast(suffixWords).joinToString(" ").trim()
                    appendFinal(prefix)
                    return MessageDecision.Send(draft)
                }
            }
            appendFinal(clean)
            return MessageDecision.Draft(draft)
        }

        draft = combine(finalized.toString(), clean).take(maxLength).trimEnd()
        return MessageDecision.Draft(draft)
    }

    private fun appendFinal(segment: String) {
        if (segment.isBlank()) {
            draft = finalized.toString()
            return
        }
        val next = combine(finalized.toString(), segment).take(maxLength).trimEnd()
        finalized.clear()
        finalized.append(next)
        draft = next
    }

    private fun combine(left: String, right: String): String {
        return when {
            left.isBlank() -> right
            right.isBlank() -> left
            else -> "$left $right"
        }
    }

    private fun cleanSpoken(raw: String): String = raw.trim().replace(WHITESPACE, " ")
}
