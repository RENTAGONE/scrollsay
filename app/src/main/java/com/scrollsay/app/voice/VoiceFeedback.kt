package com.scrollsay.app.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.scrollsay.app.core.ScrollSayState
import java.util.Locale

/**
 * One small text-to-speech helper. While it talks, [ScrollSayState.ttsSpeaking]
 * is true, so the microphone never hears ScrollSay's own prompts.
 */
object VoiceFeedback {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null
    private var currentId: String? = null
    private var counter = 0L
    private var appContext: Context? = null

    fun init(context: Context) {
        if (tts != null) return
        appContext = context.applicationContext
        ScrollSayState.init(context)
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        if (utteranceId == currentId) ScrollSayState.ttsSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) = finish(utteranceId)

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) = finish(utteranceId)

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        if (utteranceId == null || utteranceId == currentId) {
                            currentId = null
                            ScrollSayState.ttsSpeaking.value = false
                        }
                    }
                })
                val wanted = Locale.US
                val language = tts?.setLanguage(wanted)
                if (language == TextToSpeech.LANG_MISSING_DATA || language == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.setLanguage(Locale.getDefault())
                }
                val parked = pending
                pending = null
                if (!parked.isNullOrBlank()) speakNow(parked)
            } else {
                ready = false
                pending = null
                ScrollSayState.ttsSpeaking.value = false
            }
        }
    }

    fun speak(text: String) {
        if (text.isBlank()) return
        if (!ScrollSayState.settings.value.voiceFeedback) return
        if (tts == null) init(appContext ?: return)
        if (!ready) {
            pending = text
            return
        }
        speakNow(text)
    }

    /** Stops current speech without releasing the engine. */
    fun stop() {
        pending = null
        currentId = null
        runCatching { tts?.stop() }
        ScrollSayState.ttsSpeaking.value = false
    }

    /** Releases the engine, for example when the accessibility service turns off. */
    fun shutdown() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        ready = false
    }

    private fun speakNow(text: String) {
        val id = "scrollsay-${++counter}"
        currentId = id
        // Stop the recognizer before audio starts, then flag speech so it stays off until onDone.
        VoiceCommandService.holdRecognition(300L)
        ScrollSayState.ttsSpeaking.value = true
        val result = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        if (result == TextToSpeech.ERROR) {
            if (currentId == id) {
                currentId = null
                ScrollSayState.ttsSpeaking.value = false
            }
        }
    }

    private fun finish(utteranceId: String?) {
        if (utteranceId == currentId) {
            currentId = null
            ScrollSayState.ttsSpeaking.value = false
        }
    }
}
