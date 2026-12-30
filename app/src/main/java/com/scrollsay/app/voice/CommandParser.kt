package com.scrollsay.app.voice

import com.scrollsay.app.core.CustomCommand
import java.util.Locale

/** A command that works while the user is watching a supported feed. */
sealed interface VoiceCommand {
    data class ScrollNext(val times: Int = 1) : VoiceCommand
    data class ScrollPrevious(val times: Int = 1) : VoiceCommand
    data object OpenComments : VoiceCommand
    data object WriteComment : VoiceCommand
    data object Reply : VoiceCommand
    data class ReplyTo(val index: Int) : VoiceCommand
    data object OpenReplies : VoiceCommand
    data class ScrollComments(val up: Boolean = true, val times: Int = 1) : VoiceCommand
    data object Like : VoiceCommand
    data object Unlike : VoiceCommand
    data object Save : VoiceCommand
    data object Unsave : VoiceCommand
    data object Repost : VoiceCommand
    data object UndoRepost : VoiceCommand
    data object Share : VoiceCommand
    data object Cancel : VoiceCommand
    data object OpenReels : VoiceCommand
    data object OpenChats : VoiceCommand
    data object OpenHome : VoiceCommand
    data object OpenSearch : VoiceCommand
    data object TogglePlayback : VoiceCommand
    data object SpeedOn : VoiceCommand
    data object SpeedOff : VoiceCommand
    data object VolumeUp : VoiceCommand
    data object VolumeDown : VoiceCommand
    data object BrightnessUp : VoiceCommand
    data object BrightnessDown : VoiceCommand
    data object Sleep : VoiceCommand
    data object Wake : VoiceCommand
    data object Restart : VoiceCommand
    data class Custom(val command: CustomCommand) : VoiceCommand
}

/** What "start" or "restart" should do while ScrollSay is off. */
enum class WakeKind { WAKE, RESTART }

/** What the interpreter wants the share flow to do with a piece of speech. */
sealed interface MessageDecision {
    data class Draft(val text: String) : MessageDecision
    data class Send(val text: String) : MessageDecision
    data object Cancel : MessageDecision
    data object Ignore : MessageDecision
}

/**
 * Pure text rules for voice commands and the grammar phrases sent to the
 * on-phone recognizer. No Android types live here, so every rule can be
 * covered by fast JVM unit tests.
 */
object CommandParser {
    // Direction rule: "up" and "scroll up" go back; "down" and "scroll down" go on.
    private val NEXT_BASE = setOf(
        "s", "ess", "scroll", "scrolls", "scroll next", "scroll down",
        "next", "next reel", "next video", "next one", "next post", "next up",
        "skip", "skip it", "swipe down", "down", "go down", "down one",
        "move", "move on", "go next", "go to next", "go to next reel", "advance",
    )

    private val PREVIOUS_BASE = setOf(
        "previous", "prev", "previous reel", "previous video", "go back",
        "back", "back a reel", "back one", "last reel", "last", "scroll up",
        "swipe up", "scroll back", "scroll previous", "go back a reel",
        "go up", "up", "up one",
    )

    private val COMMENT_OPEN_PHRASES = setOf(
        "see comments", "see comment", "see the comments", "comments",
        "open comments", "open comment", "open the comments", "show comments",
        "show comment", "show the comments", "view comments", "check comments",
        "read comments", "comments section", "c comments", "c comment",
    )

    private val WRITE_COMMENT_PHRASES = setOf(
        "comment", "write comment", "write a comment", "add comment",
        "add a comment", "leave a comment", "make a comment", "comment on this",
        "comment this", "type comment", "type a comment", "new comment",
    )

    private val REPLY_PHRASES = setOf(
        "reply", "reply to comment", "reply to this", "reply to it",
        "reply to this comment", "answer comment", "answer this comment",
        "leave reply", "write reply", "add reply", "write a reply", "add a reply",
    )

    private val OPEN_REPLIES_PHRASES = setOf(
        "open replies", "open reply", "see replies", "see reply", "view replies",
        "view reply", "show replies", "show reply", "view all replies",
        "check replies", "replies", "more replies", "read replies",
    )

    private val COMMENT_SCROLL_UP_PHRASES = setOf(
        "scroll comments", "scroll comments up", "comments up", "next comments",
        "next comment", "comments next", "more comments", "comment up",
    )

    private val COMMENT_SCROLL_DOWN_PHRASES = setOf(
        "scroll comments down", "comments down", "previous comments",
        "previous comment", "comments back", "comments previous", "comment down",
    )

    private val LIKE_PHRASES = setOf(
        "like", "like it", "like this", "like this reel", "like this video",
        "like the reel", "like the video", "like that", "double tap",
        "heart it", "give it a like", "hit like", "hit the like button",
    )

    private val UNLIKE_PHRASES = setOf(
        "unlike", "unlike it", "unlike this", "unlike this reel",
        "unlike this video", "unlike the reel", "unlike that", "remove like",
        "remove the like", "remove my like", "take back like",
        "take back the like", "undo like",
    )

    private val SAVE_PHRASES = setOf(
        "save", "save it", "save this", "save this reel", "save this video",
        "save reel", "save video", "save post", "bookmark", "bookmark this",
        "bookmark it", "add to saved",
    )

    private val UNSAVE_PHRASES = setOf(
        "unsave", "unsave it", "unsave this", "unsave this reel",
        "unsave this video", "remove from saved", "remove from saved videos",
        "unbookmark", "unbookmark this", "remove bookmark", "remove the bookmark",
        // The small model hears these when the user says "unsave" or "unbookmark".
        "on save", "un save", "on bookmark", "un bookmark",
    )

    private val REPOST_PHRASES = setOf(
        "repost", "repost it", "repost this", "repost this reel",
        "repost this video", "repost reel", "repost video",
    )

    private val UNDO_REPOST_PHRASES = setOf(
        "undo repost", "undo the repost", "remove repost", "remove the repost",
        "unrepost", "un repost", "on repost", "cancel repost", "take back repost",
        "remove my repost", "undo my repost",
    )

    private val SHARE_PHRASES = setOf(
        "share", "share it", "share this", "share this reel", "share this video",
        "share the reel", "share the video", "share reel", "share video",
        "share post", "send to",
    )

    private val CANCEL_PHRASES = setOf(
        "cancel", "cancel it", "cancel share", "cancel sharing", "never mind",
        "nevermind", "stop sharing", "abort", "close share", "close it",
        "stop", "stop it", "stop now", "stop typing", "cancel typing",
        "cancel comment", "cancel message", "cancel reply", "cancel this",
    )

    private val NAV_REELS_PHRASES = setOf(
        "reels", "open reels", "go to reels", "reels tab", "open reels tab",
        "shorts", "open shorts", "go to shorts", "shorts tab", "open shorts tab",
    )

    private val NAV_CHATS_PHRASES = setOf(
        "chat", "chats", "open chat", "open chats", "go to chat", "go to chats",
        "messages", "open messages", "go to messages", "my messages",
        "inbox", "open inbox", "go to inbox", "dms", "open dms", "direct",
        "open direct", "my chats", "open my chats",
    )

    private val NAV_HOME_PHRASES = setOf(
        "home", "go home", "open home", "home feed", "open home feed",
        "go to home", "feed", "open feed",
    )

    private val NAV_SEARCH_PHRASES = setOf(
        "search", "open search", "go to search", "search tab", "open search tab",
        "explore", "open explore", "explore tab",
    )

    private val PLAYBACK_PHRASES = setOf(
        "pause", "play", "pause video", "pause reel", "play video", "play reel",
        "pause it", "play it", "resume video", "resume reel", "resume playing",
        "play pause", "pause playback", "resume playback",
    )

    private val SPEED_ON_PHRASES = setOf(
        "speed", "two x", "2x", "two x speed", "2x speed", "two times speed",
        "double speed", "faster", "speed up", "super speed",
    )

    private val SPEED_OFF_PHRASES = setOf(
        "normal speed", "regular speed", "no speed", "stop speed", "no two x",
        "no 2x", "one x", "1x", "stop two x", "stop 2x", "normal playback",
        "normal",
    )

    private val VOLUME_UP_PHRASES = setOf(
        "volume up", "louder", "turn it up", "turn up volume", "sound up",
        "increase volume", "volume higher", "higher volume",
    )

    private val VOLUME_DOWN_PHRASES = setOf(
        "volume down", "quieter", "turn it down", "turn down volume", "sound down",
        "decrease volume", "lower volume", "volume lower",
    )

    private val BRIGHTNESS_UP_PHRASES = setOf(
        "brightness up", "brighter", "turn brightness up", "screen brighter",
        "increase brightness", "higher brightness", "screen up",
    )

    private val BRIGHTNESS_DOWN_PHRASES = setOf(
        "brightness down", "dimmer", "turn brightness down", "screen dimmer",
        "decrease brightness", "lower brightness", "darker", "screen down",
    )

    private val SLEEP_PHRASES = setOf(
        "off", "sleep", "stop listening", "listening off", "voice off",
        "turn off listening", "turn off voice", "mute listening", "sleep mode",
    )

    private val WAKE_PHRASES = setOf(
        "start", "start listening", "wake up", "wake", "listening on",
        "voice on", "turn on listening", "turn on voice", "resume listening",
    )

    private val RESTART_PHRASES = setOf(
        "restart", "restart listening", "restart scrollsay", "reset listening",
        "reset voice", "reset",
    )

    private val EXACT_ACTIONS: Map<String, VoiceCommand> = buildMap {
        NEXT_BASE.forEach { put(it, VoiceCommand.ScrollNext()) }
        PREVIOUS_BASE.forEach { put(it, VoiceCommand.ScrollPrevious()) }
        COMMENT_OPEN_PHRASES.forEach { put(it, VoiceCommand.OpenComments) }
        WRITE_COMMENT_PHRASES.forEach { put(it, VoiceCommand.WriteComment) }
        REPLY_PHRASES.forEach { put(it, VoiceCommand.Reply) }
        OPEN_REPLIES_PHRASES.forEach { put(it, VoiceCommand.OpenReplies) }
        COMMENT_SCROLL_UP_PHRASES.forEach { put(it, VoiceCommand.ScrollComments(up = true)) }
        COMMENT_SCROLL_DOWN_PHRASES.forEach { put(it, VoiceCommand.ScrollComments(up = false)) }
        LIKE_PHRASES.forEach { put(it, VoiceCommand.Like) }
        UNLIKE_PHRASES.forEach { put(it, VoiceCommand.Unlike) }
        SAVE_PHRASES.forEach { put(it, VoiceCommand.Save) }
        UNSAVE_PHRASES.forEach { put(it, VoiceCommand.Unsave) }
        REPOST_PHRASES.forEach { put(it, VoiceCommand.Repost) }
        UNDO_REPOST_PHRASES.forEach { put(it, VoiceCommand.UndoRepost) }
        SHARE_PHRASES.forEach { put(it, VoiceCommand.Share) }
        CANCEL_PHRASES.forEach { put(it, VoiceCommand.Cancel) }
        NAV_REELS_PHRASES.forEach { put(it, VoiceCommand.OpenReels) }
        NAV_CHATS_PHRASES.forEach { put(it, VoiceCommand.OpenChats) }
        NAV_HOME_PHRASES.forEach { put(it, VoiceCommand.OpenHome) }
        NAV_SEARCH_PHRASES.forEach { put(it, VoiceCommand.OpenSearch) }
        PLAYBACK_PHRASES.forEach { put(it, VoiceCommand.TogglePlayback) }
        SPEED_ON_PHRASES.forEach { put(it, VoiceCommand.SpeedOn) }
        SPEED_OFF_PHRASES.forEach { put(it, VoiceCommand.SpeedOff) }
        VOLUME_UP_PHRASES.forEach { put(it, VoiceCommand.VolumeUp) }
        VOLUME_DOWN_PHRASES.forEach { put(it, VoiceCommand.VolumeDown) }
        BRIGHTNESS_UP_PHRASES.forEach { put(it, VoiceCommand.BrightnessUp) }
        BRIGHTNESS_DOWN_PHRASES.forEach { put(it, VoiceCommand.BrightnessDown) }
        SLEEP_PHRASES.forEach { put(it, VoiceCommand.Sleep) }
        WAKE_PHRASES.forEach { put(it, VoiceCommand.Wake) }
        RESTART_PHRASES.forEach { put(it, VoiceCommand.Restart) }
    }

    /** Phrases that make sense as "do this N times". */
    private val REPEAT_BASES = listOf(
        "s", "ess", "scroll", "scrolls", "next", "down", "scroll down",
        "up", "back", "previous", "prev", "scroll up",
        "scroll comments", "comments up", "comments down",
    )

    /**
     * A small set of primary phrases for the fast command recognizer. Every
     * phrase here must parse to a command (a unit test checks this). The rest
     * of the aliases in this file still work with the system recognizer.
     */
    private val CORE_GRAMMAR_PHRASES = listOf(
        "s", "ess", "scroll", "scrolls", "next", "next reel", "next video",
        "previous", "prev", "previous reel", "back", "go back",
        "up", "scroll up", "down", "scroll down",
        "like", "unlike", "save", "unsave", "on save", "repost", "unrepost",
        "undo repost", "on repost",
        "comments", "comment", "reply", "open replies", "replies", "view replies",
        "reply to one", "reply to two", "reply to three", "reply to four",
        "reply to five", "reply to six", "reply to seven", "reply to eight",
        "reply to nine",
        "scroll comments", "comments up", "comments down",
        "share", "cancel",
        "reels", "open reels", "shorts", "open shorts",
        "chat", "chats", "open chats", "messages", "open messages", "inbox",
        "home", "go home", "search", "open search",
        "pause", "play",
        "two x", "speed", "normal speed",
        "volume up", "volume down", "louder", "quieter",
        "brightness up", "brightness down",
        "off", "sleep", "stop listening", "start", "start listening",
        "wake up", "restart",
        "please scroll", "please like", "please comments", "please share",
    )

    private val SEND_COMMANDS = setOf(
        "send", "send it", "send now", "send message", "send the message",
        "go send", "send it now", "send this", "fire", "yes send",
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
    private val TIMES_SUFFIX = Regex("^(.+?)\\s+(?:(\\d{1,2})|([a-z]+))\\s+times$")
    private val X_SUFFIX = Regex("^(.+?)\\s+x\\s*(\\d{1,2})$")
    private val BARE_COUNT_SUFFIX = Regex("^(.+?)\\s+(?:(\\d{1,2})|([a-z]+))$")
    private val LEADING_POLITE = Regex("^(please|can you|could you|would you|just)\\s+")
    private val TRAILING_POLITE = Regex("\\s+(please|for me)$")
    private val REPLY_TO = Regex("^(?:reply|answer|respond)\\s+(?:to\\s+)?(?:the\\s+)?(?:comment\\s+)?(.+?)(?:\\s+comment)?$")

    fun normalize(text: String): String {
        return text.lowercase(Locale.US)
            .replace("’", " ")
            .replace("'", " ")
            .replace(NON_COMMAND_CHARS, " ")
            .replace(WHITESPACE, " ")
            .trim()
    }

    /** Returns a feed command, or null when the speech is not a command. */
    fun parseIdle(
        text: String,
        customCommands: List<CustomCommand> = emptyList(),
    ): VoiceCommand? {
        val norm = normalize(text)
        if (norm.isEmpty()) return null

        customCommands.firstOrNull { normalize(it.phrase) == norm }?.let {
            return VoiceCommand.Custom(it)
        }

        parseBuiltIn(norm)?.let { return it }

        // Try again without a polite word or two, for example "please scroll".
        var polite = norm
        polite = polite.replace(LEADING_POLITE, "")
        polite = polite.replace(TRAILING_POLITE, "")
        if (polite != norm && polite.isNotEmpty()) {
            customCommands.firstOrNull { normalize(it.phrase) == polite }?.let {
                return VoiceCommand.Custom(it)
            }
            parseBuiltIn(polite)?.let { return it }
        }
        return null
    }

    private fun parseBuiltIn(norm: String): VoiceCommand? {
        EXACT_ACTIONS[norm]?.let { return it }

        parseReplyTarget(norm)?.let { return it }

        val (base, count) = splitRepeat(norm) ?: return null
        if (count !in 1..10) return null
        val action = EXACT_ACTIONS[base] ?: return null
        return when (action) {
            is VoiceCommand.ScrollNext -> VoiceCommand.ScrollNext(count)
            is VoiceCommand.ScrollPrevious -> VoiceCommand.ScrollPrevious(count)
            is VoiceCommand.ScrollComments -> action.copy(times = count)
            else -> null
        }
    }

    /** Reads "reply to two", "reply to the second comment" or "reply 3". */
    private fun parseReplyTarget(norm: String): VoiceCommand? {
        val match = REPLY_TO.matchEntire(norm) ?: return null
        val token = match.groupValues[1].trim()
            .removePrefix("number ")
            .removeSuffix(" one")
            .trim()
        val value = DIGITS.matchEntire(token)?.groupValues?.get(1)?.toIntOrNull()
            ?: NUMBER_WORDS[token]
            ?: ORDINAL_WORDS[token]
            ?: return null
        return if (value in 1..9) VoiceCommand.ReplyTo(value) else null
    }

    /** Splits "scroll three times" or "next 3" into ("scroll", 3). */
    private fun splitRepeat(norm: String): Pair<String, Int>? {
        TIMES_SUFFIX.matchEntire(norm)?.let { match ->
            val base = match.groupValues[1].trim()
            val count = numberValue(match.groupValues[2], match.groupValues[3])
            if (base in EXACT_ACTIONS && count != null) return base to count
        }
        X_SUFFIX.matchEntire(norm)?.let { match ->
            val base = match.groupValues[1].trim()
            val count = match.groupValues[2].toIntOrNull()
            if (base in EXACT_ACTIONS && count != null) return base to count
        }
        BARE_COUNT_SUFFIX.matchEntire(norm)?.let { match ->
            val base = match.groupValues[1].trim()
            if (base !in REPEAT_BASES) return@let
            val count = numberValue(match.groupValues[2], match.groupValues[3])
            if (count != null) return base to count
        }
        return null
    }

    private fun numberValue(digits: String, word: String): Int? {
        return digits.toIntOrNull() ?: NUMBER_WORDS[word.lowercase(Locale.US)]
    }

    fun isCancelCommand(text: String): Boolean {
        val norm = normalize(text)
        return norm in CANCEL_PHRASES
    }

    /** While ScrollSay is "off", only these words wake it up again. */
    fun parseWake(text: String): WakeKind? {
        val norm = normalize(text)
        if (norm.isEmpty()) return null
        return when (norm) {
            in RESTART_PHRASES -> WakeKind.RESTART
            in WAKE_PHRASES -> WakeKind.WAKE
            else -> null
        }
    }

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

    /**
     * Phrases for the fast command recognizer. Keeping the vocabulary small
     * makes short words such as "S" and "scroll" come through quickly and
     * lowers the load on low-end phones.
     */
    fun idleGrammarPhrases(customCommands: List<CustomCommand> = emptyList()): List<String> {
        val phrases = LinkedHashSet<String>()
        phrases.addAll(CORE_GRAMMAR_PHRASES)
        val repeatNumbers = listOf("two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")
        for (base in REPEAT_BASES) {
            phrases.add("$base two times")
            for (number in repeatNumbers) {
                phrases.add("$base $number times")
                phrases.add("$base $number")
            }
        }
        customCommands.forEach { phrases.add(normalize(it.phrase)) }
        return phrases.filter { it.isNotBlank() }
    }

    /** Tiny grammar for the "off" state: only wake words are understood. */
    fun wakeGrammarPhrases(): List<String> {
        return (WAKE_PHRASES + RESTART_PHRASES).toList().sorted()
    }

    /** Phrases for the numbered share picker. */
    fun pickGrammarPhrases(maxTargets: Int = 9): List<String> {
        val phrases = LinkedHashSet<String>()
        val numbers = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine")
        val ordinals = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth")
        for (i in 0 until maxTargets.coerceAtMost(9)) {
            val digit = (i + 1).toString()
            phrases.add(digit)
            phrases.add(numbers[i])
            phrases.add(ordinals[i])
            phrases.add("number $digit")
            phrases.add("number ${numbers[i]}")
            phrases.add("pick $digit")
            phrases.add("pick ${numbers[i]}")
            phrases.add("pick the ${ordinals[i]} one")
            phrases.add("the ${ordinals[i]} one")
            phrases.add("${numbers[i]} person")
            phrases.add("${ordinals[i]} person")
        }
        phrases.addAll(SEND_COMMANDS)
        phrases.addAll(CANCEL_PHRASES)
        phrases.add("stop")
        return phrases.toList()
    }

    /** Builds the JSON array Vosk expects. Phrases are plain words. */
    fun grammarJson(phrases: List<String>): String {
        val all = LinkedHashSet<String>()
        phrases.map { normalize(it) }.filter { it.isNotBlank() }.forEach { all.add(it) }
        all.add("[unk]")
        return all.joinToString(prefix = "[", postfix = "]") { phrase ->
            "\"" + phrase.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        }
    }
}

/**
 * Turns spoken emoji names into real emoji in notes, comments and replies.
 * Longer names are replaced first so "question mark" wins over shorter words.
 */
object EmojiText {
    private val replacements: List<Pair<String, String>> = listOf(
        "question mark" to "❓",
        "exclamation mark" to "❗",
        "exclamation point" to "❗",
        "thumbs up" to "👍",
        "thumbs down" to "👎",
        "rolling eyes" to "🙄",
        "eye roll" to "🙄",
        "heart eyes" to "😍",
        "crying face" to "😢",
        "sad face" to "😢",
        "laughing face" to "😂",
        "laugh out loud" to "😂",
        "double exclamation" to "‼️",
        "ok hand" to "👌",
        "praying hands" to "🙏",
        "crying" to "😭",
        "sob" to "😭",
        "sobbing" to "😭",
        "cry" to "😭",
        "sad" to "😢",
        "lol" to "😂",
        "laughing" to "😂",
        "laugh" to "😂",
        "heart" to "❤️",
        "fire" to "🔥",
        "skull" to "💀",
        "clap" to "👏",
        "pray" to "🙏",
        "wink" to "😉",
        "smile" to "😊",
        "smiley" to "😊",
        "cool" to "😎",
        "angry" to "😡",
        "thinking" to "🤔",
        "party" to "🎉",
        "poop" to "💩",
        "100" to "💯",
    )

    private val patterns: List<Pair<Regex, String>> = replacements
        .sortedByDescending { it.first.length }
        .map { (word, emoji) ->
            Regex("(?i)(?<![a-z0-9])" + Regex.escape(word) + "(?![a-z0-9])") to emoji
        }

    fun replace(text: String): String {
        var out = text
        for ((pattern, emoji) in patterns) {
            out = pattern.replace(out, emoji)
        }
        return out
    }
}

/**
 * Builds a note from partial and final speech results. Recognizers disagree:
 * some send a growing sentence as a partial, others send only the new words.
 * This class handles both and never repeats words that are already committed.
 */
class MessageInterpreter(private val maxLength: Int = 500) {
    private companion object {
        val CANCEL_ALIASES = setOf(
            "can t so", "can t sell", "cancelled", "canceled", "cancel that",
            "nevermind", "never mind", "can so", "kancel",
        )
        val TRAILING_CANCEL = listOf(
            "cancel it", "cancel comment", "cancel message", "cancel reply",
            "cancel typing", "never mind", "nevermind", "cancel", "stop it", "stop",
        )
        val SEND_COMMANDS = setOf(
            "send", "send it", "send now", "send message", "send the message",
            "go send", "send it now", "send this", "fire", "yes send",
        )
        val TRAILING_SEND = listOf(
            "send it now" to 3,
            "send message" to 2,
            "send now" to 2,
            "send" to 1,
        )
        val WHITESPACE = Regex("\\s+")
    }

    private val committed = StringBuilder()
    private var lastFinalNorm = ""

    /** Words that belong to the current, unfinished utterance. */
    private var partialText = ""

    var draft: String = ""
        private set

    fun reset(seed: String = "") {
        committed.clear()
        committed.append(seed.trim())
        partialText = ""
        lastFinalNorm = ""
        draft = committed.toString()
    }

    fun onSpeech(
        raw: String,
        isFinal: Boolean,
        extraSendCommands: Set<String> = emptySet(),
    ): MessageDecision {
        val clean = EmojiText.replace(cleanSpoken(raw))
        val norm = CommandParser.normalize(raw)
        if (norm.isEmpty()) return MessageDecision.Ignore

        if (CommandParser.isCancelCommand(raw) || norm in CANCEL_ALIASES) return MessageDecision.Cancel
        if (isTrailingCancel(norm)) return MessageDecision.Cancel

        val committedText = committed.toString().trim()
        if (norm in SEND_COMMANDS || norm in extraSendCommands) {
            partialText = ""
            draft = committedText
            return MessageDecision.Send(committedText)
        }

        val rawTokens = clean.split(' ').filter { it.isNotBlank() }

        val trailingSends = buildList {
            addAll(TRAILING_SEND)
            extraSendCommands.forEach { cmd ->
                add(cmd to (cmd.count { it == ' ' } + 1))
            }
        }.sortedByDescending { it.first.length }

        if (isFinal) {
            // A recognizer can deliver the same final twice. Ignore the duplicate.
            if (norm == lastFinalNorm && clean.isNotBlank()) {
                return MessageDecision.Draft(draft)
            }
            for ((suffix, suffixWords) in trailingSends) {
                if (endsWithPhrase(norm, suffix) && rawTokens.size > suffixWords) {
                    val prefix = rawTokens.dropLast(suffixWords).joinToString(" ").trim()
                    val next = merge(committedText, prefix).take(maxLength).trimEnd()
                    committed.clear()
                    committed.append(next)
                    partialText = ""
                    draft = next
                    lastFinalNorm = norm
                    return MessageDecision.Send(next)
                }
            }
            val next = merge(committedText, clean).take(maxLength).trimEnd()
            committed.clear()
            committed.append(next)
            partialText = ""
            draft = next
            lastFinalNorm = norm
            return MessageDecision.Draft(next)
        }

        partialText = clean
        // A new partial means a new utterance started. A later identical final is real text.
        lastFinalNorm = ""
        val next = merge(committedText, clean).take(maxLength).trimEnd()
        draft = next
        return MessageDecision.Draft(next)
    }

    private fun isTrailingCancel(norm: String): Boolean {
        return TRAILING_CANCEL.any { suffix ->
            norm.length > suffix.length && norm.endsWith(" $suffix")
        }
    }

    private fun endsWithPhrase(norm: String, phrase: String): Boolean {
        return norm == phrase || norm.endsWith(" $phrase")
    }

    /**
     * Joins two pieces of speech. If the right side is a fuller version of
     * what we already have, it replaces it. If it starts with the tail of the
     * left side, only the new tail is added.
     */
    private fun merge(left: String, right: String): String {
        val l = left.trim()
        val r = right.trim()
        if (l.isEmpty()) return r
        if (r.isEmpty()) return l
        val lNorm = CommandParser.normalize(l)
        val rNorm = CommandParser.normalize(r)
        if (lNorm == rNorm) return l
        if (rNorm.startsWith(lNorm)) return r

        val lWords = l.split(WHITESPACE)
        val rWords = r.split(WHITESPACE)
        val maxOverlap = minOf(lWords.size, rWords.size - 1)
        for (k in maxOverlap downTo 1) {
            val tail = CommandParser.normalize(lWords.takeLast(k).joinToString(" "))
            val head = CommandParser.normalize(rWords.take(k).joinToString(" "))
            if (tail.isNotEmpty() && tail == head) {
                return combine(l, rWords.drop(k).joinToString(" "))
            }
        }
        return combine(l, r)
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
