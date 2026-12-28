package com.scrollsay.app.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/**
 * In-process state shared by the activity, the accessibility service and the
 * voice service. Settings and the small activity log survive process restarts.
 */
object ScrollSayState {
    const val MAX_LOG_ENTRIES = 12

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

    val settings = MutableStateFlow(ScrollSaySettings())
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

        val window = prefs.getInt(KEY_MESSAGE_WINDOW, 20).coerceIn(10, 40)
        settings.value = ScrollSaySettings(
            autoSkipAds = prefs.getBoolean(KEY_AUTO_SKIP, true),
            voiceFeedback = prefs.getBoolean(KEY_VOICE_FEEDBACK, true),
            messageWindowSeconds = window,
        )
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
                .putBoolean(KEY_VOICE_FEEDBACK, next.voiceFeedback)
                .putInt(KEY_MESSAGE_WINDOW, next.messageWindowSeconds)
                .apply()
        }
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
    private const val KEY_AUTO_SKIP = "auto_skip_ads"
    private const val KEY_VOICE_FEEDBACK = "voice_feedback"
    private const val KEY_MESSAGE_WINDOW = "message_window_seconds"
    private const val KEY_LOGS = "recent_logs"
}
