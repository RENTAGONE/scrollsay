package com.scrollsay.app.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.scrollsay.app.MainActivity
import com.scrollsay.app.R
import com.scrollsay.app.accessibility.AppProfiles
import com.scrollsay.app.accessibility.ScrollSayAccessibilityService
import com.scrollsay.app.core.HudNote
import com.scrollsay.app.core.LogKind
import com.scrollsay.app.core.ScrollSayState
import com.scrollsay.app.core.VoiceControl
import com.scrollsay.app.core.VoiceMode
import com.scrollsay.app.overlay.HudModel
import com.scrollsay.app.overlay.OverlayController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service with a microphone type. It listens only while a supported
 * app is in front (or while a share flow is active), pauses for its own spoken
 * prompts, and restarts after silence or a recognition error.
 */
class VoiceCommandService : Service(), RecognitionListener {
    companion object {
        @Volatile
        private var instance: VoiceCommandService? = null

        /** Stops the current recognition session and waits before starting a new one. */
        fun holdRecognition(ms: Long) {
            instance?.hold(ms)
        }

        private const val CHANNEL_ID = "scrollsay_voice_control"
        private const val NOTIFICATION_ID = 4107
        private const val NOTE_DURATION_MS = 2_400L
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var recognizer: SpeechRecognizer? = null
    private var recognizing = false
    private var screenOn = true
    private var destroyed = false
    private var holdUntil = 0L
    private var currentNoteId = -1L
    private var noteClearJob: Job? = null
    private var receiverRegistered = false

    private val reconcileRunnable = Runnable { reconcileRecognition() }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> screenOn = true
                Intent.ACTION_SCREEN_OFF -> screenOn = false
                else -> return
            }
            refreshUi()
            reconcileRecognition()
        }
    }

    // ------------------------------------------------------------- lifecycle

    override fun onCreate() {
        super.onCreate()
        ScrollSayState.init(applicationContext)
        OverlayController.init(applicationContext)
        VoiceFeedback.init(applicationContext)

        instance = this
        screenOn = runCatching {
            getSystemService(PowerManager::class.java)?.isInteractive ?: true
        }.getOrDefault(true)

        createNotificationChannel()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        receiverRegistered = runCatching {
            ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            true
        }.getOrDefault(false)

        startCollectors()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (destroyed) return START_NOT_STICKY
        when (intent?.action) {
            VoiceControl.ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            VoiceControl.ACTION_PAUSE -> {
                ScrollSayState.paused.value = true
                refreshUi()
                reconcileRecognition()
                return START_NOT_STICKY
            }

            VoiceControl.ACTION_RESUME -> {
                ScrollSayState.paused.value = false
                refreshUi()
                reconcileRecognition()
                return START_NOT_STICKY
            }

            else -> {
                // Make the service foreground first; Android 12+ requires this quickly after startForegroundService.
                startForeground(NOTIFICATION_ID, buildNotification())
                ScrollSayState.voiceRunning.value = true
                ScrollSayState.paused.value = false
                refreshUi()
                reconcileRecognition()
                return START_NOT_STICKY
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        destroyed = true
        instance = null
        scope.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        stopRecognitionInternal()
        runCatching { recognizer?.destroy() }
        recognizer = null
        if (receiverRegistered) runCatching { unregisterReceiver(screenReceiver) }
        receiverRegistered = false
        runCatching { ScrollSayAccessibilityService.instance?.abortShareFlow() }
        VoiceFeedback.stop()
        OverlayController.hideHud()
        ScrollSayState.hudNote.value = null
        ScrollSayState.voiceRunning.value = false
        ScrollSayState.paused.value = false
        ScrollSayState.ttsSpeaking.value = false
        ScrollSayState.heard.value = ""
        super.onDestroy()
    }

    // ------------------------------------------------------------- collectors

    private fun startCollectors() {
        scope.launch { ScrollSayState.voiceRunning.collect { refreshUi(); reconcileRecognition() } }
        scope.launch { ScrollSayState.paused.collect { refreshUi(); reconcileRecognition() } }
        scope.launch { ScrollSayState.inSupportedApp.collect { refreshUi(); reconcileRecognition() } }
        scope.launch { ScrollSayState.foregroundPackage.collect { refreshUi() } }
        scope.launch { ScrollSayState.lastSupportedPackage.collect { refreshUi() } }
        scope.launch { ScrollSayState.shareFlowActive.collect { refreshUi(); reconcileRecognition() } }
        scope.launch { ScrollSayState.voiceMode.collect { refreshUi(); reconcileRecognition() } }
        scope.launch { ScrollSayState.ttsSpeaking.collect { refreshUi(); reconcileRecognition() } }
        scope.launch { ScrollSayState.settings.collect { refreshUi() } }
        scope.launch { ScrollSayState.hudNote.collect { onHudNoteChanged(it) } }
    }

    private fun onHudNoteChanged(note: HudNote?) {
        if (note == null) {
            noteClearJob?.cancel()
            currentNoteId = -1L
            refreshUi()
            return
        }
        if (note.id == currentNoteId) return
        currentNoteId = note.id
        noteClearJob?.cancel()
        noteClearJob = scope.launch {
            kotlinx.coroutines.delay(NOTE_DURATION_MS)
            if (ScrollSayState.hudNote.value?.id == note.id) {
                ScrollSayState.hudNote.value = null
            }
        }
        refreshUi()
    }

    // ----------------------------------------------------------- speech engine

    private fun canListenNow(): Boolean {
        return ScrollSayState.voiceRunning.value &&
            !ScrollSayState.paused.value &&
            screenOn &&
            !ScrollSayState.ttsSpeaking.value &&
            (ScrollSayState.inSupportedApp.value || ScrollSayState.shareFlowActive.value)
    }

    private fun hold(ms: Long) {
        if (destroyed) return
        val now = SystemClock.uptimeMillis()
        holdUntil = maxOf(holdUntil, now + ms.coerceAtLeast(0L))
        stopRecognitionInternal()
        mainHandler.removeCallbacks(reconcileRunnable)
        mainHandler.postDelayed(reconcileRunnable, ms.coerceAtLeast(0L))
        refreshUi()
    }

    private fun reconcileRecognition() {
        if (destroyed) return
        if (!canListenNow()) {
            mainHandler.removeCallbacks(reconcileRunnable)
            stopRecognitionInternal()
            return
        }
        val now = SystemClock.uptimeMillis()
        if (now < holdUntil) {
            stopRecognitionInternal()
            mainHandler.removeCallbacks(reconcileRunnable)
            mainHandler.postDelayed(reconcileRunnable, holdUntil - now)
            return
        }
        if (recognizing) return
        startRecognitionInternal()
    }

    private fun startRecognitionInternal() {
        if (recognizing || destroyed || !canListenNow()) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            failRecognition(
                title = "SPEECH UNAVAILABLE",
                message = "This phone has no speech recognition service. Install one, then resume.",
                pause = true,
            )
            return
        }
        try {
            if (recognizer == null) recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(this)
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "en-US")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 4)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            }
            recognizing = true
            recognizer?.startListening(intent)
        } catch (t: Throwable) {
            recognizing = false
            failRecognition(
                title = "MIC UNAVAILABLE",
                message = "Android speech recognition did not start. Tap Resume to retry.",
                pause = true,
            )
        }
    }

    private fun stopRecognitionInternal() {
        if (!recognizing) return
        recognizing = false
        runCatching { recognizer?.cancel() }
    }

    private fun failRecognition(title: String, message: String, pause: Boolean) {
        if (pause) ScrollSayState.paused.value = true
        ScrollSayState.note(title, message)
        ScrollSayState.addLog(LogKind.ERROR, message)
        refreshUi()
    }

    private fun backoff(error: Int) {
        if (destroyed) return
        val delay = when (error) {
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
            -> 160L
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 700L
            else -> 450L
        }
        mainHandler.removeCallbacks(reconcileRunnable)
        mainHandler.postDelayed(reconcileRunnable, delay)
    }

    // ------------------------------------------------------- RecognitionListener

    override fun onReadyForSpeech(params: Bundle?) = Unit
    override fun onBeginningOfSpeech() = Unit
    override fun onRmsChanged(rmsdB: Float) = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEndOfSpeech() = Unit
    override fun onEvent(eventType: Int, params: Bundle?) = Unit

    override fun onError(error: Int) {
        recognizing = false
        if (destroyed) return
        when (error) {
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                failRecognition(
                    title = "MIC PERMISSION",
                    message = "Microphone permission is missing. Allow it in ScrollSay, then tap Resume.",
                    pause = true,
                )
            }

            SpeechRecognizer.ERROR_CLIENT -> backoff(error)
            else -> backoff(error)
        }
    }

    override fun onPartialResults(partialResults: Bundle?) {
        if (destroyed) return
        handleSpeechResults(partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION), isFinal = false)
    }

    override fun onResults(results: Bundle?) {
        recognizing = false
        if (destroyed) return
        handleSpeechResults(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION), isFinal = true)
        if (!destroyed) {
            mainHandler.removeCallbacks(reconcileRunnable)
            mainHandler.postDelayed(reconcileRunnable, 160L)
        }
    }

    // ------------------------------------------------------------- routing

    private fun handleSpeechResults(results: ArrayList<String>?, isFinal: Boolean) {
        if (results.isNullOrEmpty()) return
        val cleaned = results.filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return

        when (ScrollSayState.voiceMode.value) {
            VoiceMode.IDLE -> {
                if (!canListenNow()) return
                val match = cleaned.firstNotNullOfOrNull { raw ->
                    CommandParser.parseIdle(raw)?.let { command -> raw to command }
                } ?: return
                runIdleCommand(match.first, match.second)
            }

            VoiceMode.SHARE_PICK -> {
                val preferred = cleaned.firstOrNull { raw ->
                    CommandParser.isCancelCommand(raw) ||
                        CommandParser.parseTarget(raw, CommandParser.maxTargets()) != null
                } ?: cleaned.first()
                deliverShareSpeech(preferred, isFinal)
            }

            VoiceMode.SHARE_MESSAGE -> deliverShareSpeech(cleaned.first(), isFinal)
        }
    }

    private fun runIdleCommand(raw: String, command: VoiceCommand) {
        ScrollSayState.heard.value = raw
        hold(650L)

        val accessibility = ScrollSayAccessibilityService.instance
        if (accessibility == null) {
            ScrollSayState.note("ACCESSIBILITY OFF", "Turn ScrollSay accessibility access back on.")
            ScrollSayState.addLog(LogKind.ERROR, "Accessibility service is off")
            refreshUi()
            return
        }
        accessibility.executeVoiceCommand(command)
        refreshUi()
    }

    private fun deliverShareSpeech(raw: String, isFinal: Boolean) {
        if (isFinal) ScrollSayState.heard.value = raw
        val accessibility = ScrollSayAccessibilityService.instance
        if (accessibility == null) {
            ScrollSayState.note("ACCESSIBILITY OFF", "Turn ScrollSay accessibility access back on.")
            ScrollSayState.addLog(LogKind.ERROR, "Accessibility service is off")
            refreshUi()
            return
        }
        accessibility.onShareSpeech(raw, isFinal)
    }

    // ---------------------------------------------------------------- UI bits

    private fun refreshUi() {
        if (destroyed) return
        updateNotification()
        updateHud()
    }

    private fun updateHud() {
        val running = ScrollSayState.voiceRunning.value
        val paused = ScrollSayState.paused.value
        val shareActive = ScrollSayState.shareFlowActive.value
        val note = ScrollSayState.hudNote.value

        if (!running || paused || shareActive) {
            OverlayController.hideHud()
            return
        }
        val canListen = canListenNow()
        if (note != null) {
            OverlayController.showHud(HudModel(note.title, note.detail, live = canListen))
            return
        }
        if (!canListen) {
            OverlayController.hideHud()
            return
        }
        val profile = AppProfiles.forPackage(ScrollSayState.foregroundPackage.value)
        val detail = if (profile != null) {
            "In ${profile.displayName} · say S or share"
        } else {
            "Say S · comments · like · share"
        }
        OverlayController.showHud(HudModel("LISTENING", detail, live = true))
    }

    private fun updateNotification() {
        runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification()) }
    }

    private fun buildNotification(): Notification {
        val mode = ScrollSayState.voiceMode.value
        val paused = ScrollSayState.paused.value
        val inSupported = ScrollSayState.inSupportedApp.value
        val shareActive = ScrollSayState.shareFlowActive.value
        val foregroundProfile = AppProfiles.forPackage(ScrollSayState.foregroundPackage.value)

        val title: String
        val text: String
        when {
            paused -> {
                title = "Paused"
                text = "Tap Resume to keep using your voice."
            }

            shareActive && mode == VoiceMode.SHARE_MESSAGE -> {
                title = "Say your message"
                text = "Then say “send”. Say “cancel” to stop."
            }

            shareActive -> {
                title = "Sharing"
                text = "Say a number, or say “cancel”."
            }

            inSupported && foregroundProfile != null -> {
                title = "Listening in ${foregroundProfile.displayName}"
                text = "Say “S”, “see comments”, “like” or “share”."
            }

            else -> {
                title = "Standing by"
                text = "Open Instagram, YouTube or TikTok. ScrollSay listens only there."
            }
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val toggleAction = if (paused) VoiceControl.ACTION_RESUME else VoiceControl.ACTION_PAUSE
        val toggleLabel = if (paused) "Resume" else "Pause"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_scrollsay)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(R.drawable.ic_stat_scrollsay, toggleLabel, servicePendingIntent(toggleAction, 2))
            .addAction(R.drawable.ic_stat_scrollsay, "Stop", servicePendingIntent(VoiceControl.ACTION_STOP, 3))
            .build()
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, VoiceCommandService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager?.createNotificationChannel(channel)
    }
}
