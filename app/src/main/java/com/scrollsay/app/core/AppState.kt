package com.scrollsay.app.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/**
 * In-process state shared by the activity, the accessibility service and the
 * voice service. Settings, custom phrases and the small activity log survive
 * process restarts.
 */
object ScrollSayState {
    const val MAX_LOG_ENTRIES = 18
    private const val PREFS_VERSION = 2

    val voiceRunning = MutableStateFlow(false)
    val paused = MutableStateFlow(false)

    /** The app that is actually in front right now, after ignoring keyboards and system chrome. */
    val foregroundPackage = MutableStateFlow<String?>(null)
    val inSupportedApp = MutableStateFlow(false)
    val lastSupportedPackage = MutableStateFlow<String?>(null)

    val accessibilityConnected = MutableStateFlow(false)
    val shareFlowActive = MutableStateFlow(false)
    val voiceMode = MutableStateFlow(VoiceMode.IDLE)
    val ttsSpeaking = MutableStateFlow(false)
    val heard = MutableStateFlow("")

    /** "loading", "on-phone" or "system". Shown on the home screen. */
    val speechEngine = MutableStateFlow("loading")

    val settings = MutableStateFlow(ScrollSaySettings())
    val customCommands = MutableStateFlow<List<CustomCommand>>(emptyList())
    val logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val hudNote = MutableStateFlow<HudNote?>(null)

    private val noteIds = AtomicLong(0)
    private val logIds = AtomicLong(0)

    @Volatile
    private var initialized = false
    private lateinit var prefs: SharedPreferences

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        val app = context.applicationContext
        prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val oldVersion = prefs.getInt(KEY_PREFS_VERSION, 1)
        val window = prefs.getInt(KEY_MESSAGE_WINDOW, 20).coerceIn(10, 40)
        settings.value = ScrollSaySettings(
            autoSkipAds = prefs.getBoolean(KEY_AUTO_SKIP, true),
            aggressiveAdBlock = prefs.getBoolean(KEY_AGGRESSIVE_AD, true),
            voiceFeedback = if (oldVersion < 2) false else prefs.getBoolean(KEY_VOICE_FEEDBACK, false),
            messageWindowSeconds = window,
        )
        if (oldVersion < 2) {
            prefs.edit()
                .putInt(KEY_PREFS_VERSION, PREFS_VERSION)
                .putBoolean(KEY_VOICE_FEEDBACK, false)
                .putBoolean(KEY_AGGRESSIVE_AD, true)
                .apply()
        }
        customCommands.value = readCustomCommands()
        logs.value = readLogs()
        logIds.set(logs.value.maxOfOrNull { it.id } ?: 0L)
        initialized = true
    }

    fun updateSettings(change: (ScrollSaySettings) -> ScrollSaySettings) {
        val next = change(settings.value).let {
            it.copy(messageWindowSeconds = it.messageWindowSeconds.coerceIn(10, 40))
        }
        settings.value = next
        if (initialized) {
            prefs.edit()
                .putBoolean(KEY_AUTO_SKIP, next.autoSkipAds)
                .putBoolean(KEY_AGGRESSIVE_AD, next.aggressiveAdBlock)
                .putBoolean(KEY_VOICE_FEEDBACK, next.voiceFeedback)
                .putInt(KEY_MESSAGE_WINDOW, next.messageWindowSeconds)
                .apply()
        }
    }

    /** Adds a custom phrase. A duplicate phrase is replaced. */
    fun saveCustomCommand(phrase: String, action: CustomAction, repeat: Int = 1, target: String = ""): CustomCommand? {
        val cleanPhrase = phrase.trim().lowercase().replace(Regex("\\s+"), " ")
        if (cleanPhrase.isBlank()) return null
        val cleanTarget = target.trim().replace(Regex("\\s+"), " ").take(60)
        if (action == CustomAction.TAP_TEXT && cleanTarget.isBlank()) return null
        val existing = customCommands.value.firstOrNull { it.phrase == cleanPhrase }
        val command = CustomCommand(
            id = existing?.id ?: ((customCommands.value.maxOfOrNull { it.id } ?: 0L) + 1L),
            phrase = cleanPhrase,
            action = action,
            repeat = repeat.coerceIn(1, 10),
            target = if (action == CustomAction.TAP_TEXT) cleanTarget else "",
        )
        val next = customCommands.value.filterNot { it.phrase == cleanPhrase } + command
        setCustomCommands(next)
        return command
    }

    fun removeCustomCommand(id: Long) {
        setCustomCommands(customCommands.value.filterNot { it.id == id })
    }

    private fun setCustomCommands(next: List<CustomCommand>) {
        customCommands.value = next.sortedBy { it.id }
        persistCustomCommands(next)
    }

    fun addLog(kind: LogKind, message: String) {
        val entry = LogEntry(
            id = logIds.incrementAndGet(),
            at = System.currentTimeMillis(),
            kind = kind,
            message = message,
        )
        val next = (listOf(entry) + logs.value).take(MAX_LOG_ENTRIES)
        logs.value = next
        persistLogs(next)
    }

    fun clearLogs() {
        logs.value = emptyList()
        if (initialized) prefs.edit().remove(KEY_LOGS).apply()
    }

    fun note(title: String, detail: String) {
        hudNote.value = HudNote(noteIds.incrementAndGet(), title, detail)
    }

    private fun persistCustomCommands(entries: List<CustomCommand>) {
        if (!initialized) return
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("phrase", entry.phrase)
                    .put("action", entry.action.name)
                    .put("repeat", entry.repeat)
                    .put("target", entry.target)
            )
        }
        prefs.edit().putString(KEY_CUSTOM_COMMANDS, array.toString()).apply()
    }

    private fun readCustomCommands(): List<CustomCommand> {
        val raw = prefs.getString(KEY_CUSTOM_COMMANDS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val action = runCatching { CustomAction.valueOf(item.optString("action")) }
                        .getOrNull() ?: continue
                    val phrase = item.optString("phrase").trim()
                    if (phrase.isNotBlank()) {
                        add(
                            CustomCommand(
                                id = item.optLong("id"),
                                phrase = phrase,
                                action = action,
                                repeat = item.optInt("repeat", 1).coerceIn(1, 10),
                                target = item.optString("target"),
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistLogs(entries: List<LogEntry>) {
        if (!initialized) return
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("at", entry.at)
                    .put("kind", entry.kind.name)
                    .put("message", entry.message)
            )
        }
        prefs.edit().putString(KEY_LOGS, array.toString()).apply()
    }

    private fun readLogs(): List<LogEntry> {
        val raw = prefs.getString(KEY_LOGS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val kind = runCatching { LogKind.valueOf(item.optString("kind")) }
                        .getOrDefault(LogKind.SYSTEM)
                    add(
                        LogEntry(
                            id = item.optLong("id"),
                            at = item.optLong("at"),
                            kind = kind,
                            message = item.optString("message"),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private const val PREFS_NAME = "scrollsay_prefs"
    private const val KEY_PREFS_VERSION = "prefs_version"
    private const val KEY_AUTO_SKIP = "auto_skip_ads"
    private const val KEY_AGGRESSIVE_AD = "aggressive_ad_block"
    private const val KEY_VOICE_FEEDBACK = "voice_feedback"
    private const val KEY_MESSAGE_WINDOW = "message_window_seconds"
    private const val KEY_LOGS = "recent_logs"
    private const val KEY_CUSTOM_COMMANDS = "custom_commands"
}
