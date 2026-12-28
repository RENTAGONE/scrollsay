package com.scrollsay.app.core

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.scrollsay.app.voice.VoiceCommandService

/** Small entry point used by the activity and notification actions. */
object VoiceControl {
    const val ACTION_START = "com.scrollsay.app.action.START"
    const val ACTION_STOP = "com.scrollsay.app.action.STOP"
    const val ACTION_PAUSE = "com.scrollsay.app.action.PAUSE"
    const val ACTION_RESUME = "com.scrollsay.app.action.RESUME"

    fun start(context: Context) {
        val intent = Intent(context, VoiceCommandService::class.java).setAction(ACTION_START)
        ContextCompat.startForegroundService(context, intent)
    }

    fun stop(context: Context) {
        context.stopService(Intent(context, VoiceCommandService::class.java))
    }

    fun pause(context: Context) = send(context, ACTION_PAUSE)

    fun resume(context: Context) = send(context, ACTION_RESUME)

    private fun send(context: Context, action: String) {
        val intent = Intent(context, VoiceCommandService::class.java).setAction(action)
        runCatching { context.startService(intent) }
    }
}
