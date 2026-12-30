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
 * app is in front (or while a share/comment flow is active).
 *
 * The primary engine is the on-phone Vosk recognizer. It reads the microphone
 * directly, without audio focus, so reel sound keeps playing. If the bundled
 * model cannot load, Android's SpeechRecognizer is used as a fallback.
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
        private const val IDLE_FAST_PARTIAL_MS = 110L
        private const val IDLE_SCROLL_PARTIAL_MS = 200L
        private const val ANDROID_COMMAND_HOLD_MS = 170L
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // On-phone engine.
    private var offline: OfflineSpeechEngine? = null
    private var offlineReady = false
    private var usingOffline = false

    // Android SpeechRecognizer fallback.
    private var recognizer: SpeechRecognizer? = null
    private var recognizing = false

    private var screenOn = true
    private var destroyed = false
    @Volatile
    private var holdUntil = 0L
    /** "Off" state: the mic only listens for start, wake up or restart. */
    private var asleep = false
    private var currentNoteId = -1L
    private var noteClearJob: Job? = null
    private var receiverRegistered = false

    // A partial command waits a short moment, so "scroll" waits to see if
    // "scroll down" or "scroll three times" is still coming.
    private var pendingIdleRaw: String? = null
    private var pendingIdleCommand: VoiceCommand? = null
    private var pendingIdleNorm: String? = null
    private var lastIdleNorm = ""
    private var lastIdleAt = 0L
    private var ignoreIdleUntil = 0L

    private val reconcileRunnable = Runnable { reconcileRecognition() }

    private val idleCommitRunnable = Runnable { commitPendingIdle() }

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

        startOfflineEngine()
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
        clearPendingIdle()
        scope.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        stopRecognitionInternal()
        runCatching { recognizer?.destroy() }
        recognizer = null
        offline?.shutdown()
        offline = null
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
        scope.launch { ScrollSayState.voiceMode.collect { clearPendingIdle(); refreshUi(); reconcileRecognition() } }
        scope.launch { ScrollSayState.ttsSpeaking.collect { refreshUi(); reconcileRecognition() } }
        scope.launch { ScrollSayState.settings.collect { refreshUi() } }
        scope.launch { ScrollSayState.customCommands.collect { reconcileRecognition() } }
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

    // ----------------------------------------------------------- speech engines

    private fun startOfflineEngine() {
        ScrollSayState.speechEngine.value = "loading"
        val engine = OfflineSpeechEngine(
            applicationContext,
            object : OfflineSpeechEngine.Callback {
                override fun onReady() {
                    if (destroyed) return
                    offlineReady = true
                    usingOffline = true
                    ScrollSayState.speechEngine.value = "on-phone"
                    mainHandler.removeCallbacks(reconcileRunnable)
                    stopRecognitionInternal()
                    runCatching { recognizer?.destroy() }
                    recognizer = null
                    reconcileRecognition()
                }

                override fun onPartial(text: String, generation: Long) {
                    if (destroyed || !usingOffline) return
                    if (offline?.isCurrent(generation) != true) return
                    handleSpeechResults(arrayListOf(text), isFinal = false)
                }

                override fun onFinal(text: String, generation: Long) {
                    if (destroyed || !usingOffline) return
                    if (offline?.isCurrent(generation) != true) return
                    handleSpeechResults(arrayListOf(text), isFinal = true)
                }

                override fun onError(message: String) {
                    if (destroyed) return
                    useSystemEngine(message)
                }
            },
        )
        offline = engine
        engine.start()
    }

    /** Called when the bundled engine cannot start or stops. */
    private fun useSystemEngine(reason: String) {
        usingOffline = false
        offlineReady = false
        ScrollSayState.speechEngine.value = "system"
        ScrollSayState.addLog(LogKind.ERROR, "On-phone speech unavailable. Using system speech.")
        offline?.shutdown()
        offline = null
        clearPendingIdle()
        reconcileRecognition()
    }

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
        clearPendingIdle()
        stopRecognitionInternal()
        offline?.setActive(false)
        mainHandler.removeCallbacks(reconcileRunnable)
        mainHandler.postDelayed(reconcileRunnable, ms.coerceAtLeast(0L))
        refreshUi()
    }

    private fun configureOffline(engine: OfflineSpeechEngine) {
        if (asleep) {
            engine.setMode(
                OfflineSpeechEngine.Mode.COMMANDS,
                CommandParser.grammarJson(CommandParser.wakeGrammarPhrases()),
            )
            return
        }
        val mode = ScrollSayState.voiceMode.value
        when (mode) {
            VoiceMode.IDLE -> engine.setMode(
                OfflineSpeechEngine.Mode.COMMANDS,
                CommandParser.grammarJson(
                    CommandParser.idleGrammarPhrases(ScrollSayState.customCommands.value)
                ),
            )

            VoiceMode.SHARE_PICK -> engine.setMode(
                OfflineSpeechEngine.Mode.PICK,
                CommandParser.grammarJson(CommandParser.pickGrammarPhrases()),
            )

            VoiceMode.SHARE_MESSAGE -> engine.setMode(OfflineSpeechEngine.Mode.DICTATION)
        }
    }

    private fun reconcileRecognition() {
        if (destroyed) return
        if (!canListenNow()) {
            mainHandler.removeCallbacks(reconcileRunnable)
            stopRecognitionInternal()
            offline?.setActive(false)
            return
        }
        val now = SystemClock.uptimeMillis()
        if (now < holdUntil) {
            stopRecognitionInternal()
            offline?.setActive(false)
            mainHandler.removeCallbacks(reconcileRunnable)
            mainHandler.postDelayed(reconcileRunnable, holdUntil - now)
            return
        }

        if (usingOffline) {
            val engine = offline
            if (engine == null) {
                useSystemEngine("On-phone engine is not available.")
                return
            }
            stopRecognitionInternal()
            configureOffline(engine)
            engine.setActive(true)
            return
        }

        if (recognizing) return
        startRecognitionInternal()
    }

    private fun startRecognitionInternal() {
        if (recognizing || destroyed || usingOffline || !canListenNow()) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            failRecognition(
                title = "SPEECH UNAVAILABLE",
                message = "This phone has no speech service. Install one, then resume.",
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
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 450L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 350L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 250L)
            }
            recognizing = true
            recognizer?.startListening(intent)
        } catch (t: Throwable) {
            recognizing = false
            failRecognition(
                title = "MIC UNAVAILABLE",
                message = "Speech recognition did not start. Tap Resume to retry.",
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
        if (destroyed || usingOffline) return
        val delay = when (error) {
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
            -> 110L

            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 600L
            else -> 380L
        }
        mainHandler.removeCallbacks(reconcileRunnable)
        mainHandler.postDelayed(reconcileRunnable, delay)
    }

    // ------------------------------------------------------- RecognitionListener (fallback)

    override fun onReadyForSpeech(params: Bundle?) = Unit
    override fun onBeginningOfSpeech() = Unit
    override fun onRmsChanged(rmsdB: Float) = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEndOfSpeech() = Unit
    override fun onEvent(eventType: Int, params: Bundle?) = Unit

    override fun onError(error: Int) {
        recognizing = false
        if (destroyed || usingOffline) return
        when (error) {
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                failRecognition(
                    title = "MIC PERMISSION",
                    message = "Microphone permission is missing. Allow it in ScrollSay, then tap Resume.",
                    pause = true,
                )
            }

            else -> backoff(error)
        }
    }

    override fun onPartialResults(partialResults: Bundle?) {
        if (destroyed || usingOffline) return
        handleSpeechResults(
            partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION),
            isFinal = false,
        )
    }

    override fun onResults(results: Bundle?) {
        recognizing = false
        if (destroyed || usingOffline) return
        handleSpeechResults(
            results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION),
            isFinal = true,
        )
        if (!destroyed && !usingOffline) {
            mainHandler.removeCallbacks(reconcileRunnable)
            mainHandler.postDelayed(reconcileRunnable, 110L)
        }
    }

    // ------------------------------------------------------------- routing

    private fun handleSpeechResults(results: ArrayList<String>?, isFinal: Boolean) {
        if (destroyed || results.isNullOrEmpty()) return
        if (SystemClock.uptimeMillis() < holdUntil || ScrollSayState.ttsSpeaking.value) return
        if (!canListenNow()) return

        val cleaned = results.filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return

        when (ScrollSayState.voiceMode.value) {
            VoiceMode.IDLE -> handleIdleSpeech(cleaned, isFinal)
            VoiceMode.SHARE_PICK -> {
                if (!isFinal) {
                    // The picker can react on the first clear number or "cancel".
                    val preferred = cleaned.firstOrNull { raw ->
                        CommandParser.isCancelCommand(raw) ||
                            CommandParser.parseTarget(raw, CommandParser.maxTargets()) != null
                    }
                    if (preferred != null) {
                        ScrollSayState.heard.value = preferred
                        deliverShareSpeech(preferred, isFinal = false)
                    }
                } else {
                    val preferred = cleaned.firstOrNull { raw ->
                        CommandParser.isCancelCommand(raw) ||
                            CommandParser.parseTarget(raw, CommandParser.maxTargets()) != null
                    } ?: cleaned.first()
                    deliverShareSpeech(preferred, isFinal = true)
                }
            }

            VoiceMode.SHARE_MESSAGE -> deliverShareSpeech(cleaned.first(), isFinal)
        }
    }

    private fun handleIdleSpeech(cleaned: List<String>, isFinal: Boolean) {
        if (asleep) {
            handleWakeSpeech(cleaned)
            return
        }
        val custom = ScrollSayState.customCommands.value
        val match = cleaned.firstNotNullOfOrNull { raw ->
            CommandParser.parseIdle(raw, custom)?.let { command -> raw to command }
        }

        if (match == null) {
            // A partial that was a command can change into something else before it ends.
            clearPendingIdle()
            return
        }

        val raw = match.first
        val command = match.second
        val norm = CommandParser.normalize(raw)

        if (isFinal) {
            clearPendingIdle()
            val now = SystemClock.uptimeMillis()
            if (now < ignoreIdleUntil) return
            if (norm == lastIdleNorm && now - lastIdleAt < 100L) return
            runIdleCommand(raw, command)
            return
        }

        if (pendingIdleRaw == null || pendingIdleNorm != norm || pendingIdleCommand != command) {
            pendingIdleRaw = raw
            pendingIdleCommand = command
            pendingIdleNorm = norm
            mainHandler.removeCallbacks(idleCommitRunnable)
            mainHandler.postDelayed(idleCommitRunnable, partialDebounceFor(command))
        }
    }

    /** Scroll commands can grow a number ("scroll" -> "scroll three"), so they wait a little longer. */
    private fun partialDebounceFor(command: VoiceCommand): Long {
        return when (command) {
            is VoiceCommand.ScrollNext,
            is VoiceCommand.ScrollPrevious,
            is VoiceCommand.ScrollComments,
            -> IDLE_SCROLL_PARTIAL_MS

            else -> IDLE_FAST_PARTIAL_MS
        }
    }

    private fun handleWakeSpeech(cleaned: List<String>) {
        val hit = cleaned.firstNotNullOfOrNull { raw ->
            CommandParser.parseWake(raw)?.let { kind -> raw to kind }
        } ?: return
        if (SystemClock.uptimeMillis() < ignoreIdleUntil) return
        ScrollSayState.heard.value = hit.first
        wakeUp(restart = hit.second == WakeKind.RESTART, raw = hit.first)
    }

    private fun commitPendingIdle() {
        val raw = pendingIdleRaw
        val command = pendingIdleCommand
        clearPendingIdle()
        if (raw == null || command == null) return
        if (destroyed) return
        if (ScrollSayState.voiceMode.value != VoiceMode.IDLE) return
        if (!canListenNow() || SystemClock.uptimeMillis() < holdUntil) return
        val now = SystemClock.uptimeMillis()
        if (now < ignoreIdleUntil) return
        val norm = CommandParser.normalize(raw)
        if (norm == lastIdleNorm && now - lastIdleAt < 100L) return
        runIdleCommand(raw, command)
    }

    private fun clearPendingIdle() {
        pendingIdleRaw = null
        pendingIdleCommand = null
        pendingIdleNorm = null
        mainHandler.removeCallbacks(idleCommitRunnable)
    }

    private fun runIdleCommand(raw: String, command: VoiceCommand) {
        ScrollSayState.heard.value = raw
        lastIdleNorm = CommandParser.normalize(raw)
        lastIdleAt = SystemClock.uptimeMillis()
        // Ignore a leftover partial or the same utterance's final for a moment,
        // so one spoken command never fires twice.
        ignoreIdleUntil = lastIdleAt + 220L
        clearPendingIdle()

        // Drop this utterance's pending final. The command runs once, and the
        // microphone stays open for the next command.
        if (usingOffline) {
            offline?.resetUtterance()
        } else {
            hold(ANDROID_COMMAND_HOLD_MS)
        }

        when (command) {
            VoiceCommand.Sleep -> {
                goToSleep()
                return
            }

            VoiceCommand.Wake -> {
                wakeUp(restart = false, raw = raw)
                return
            }

            VoiceCommand.Restart -> {
                wakeUp(restart = true, raw = raw)
                return
            }

            else -> Unit
        }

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

    private fun goToSleep() {
        asleep = true
        clearPendingIdle()
        lastIdleAt = SystemClock.uptimeMillis()
        ignoreIdleUntil = lastIdleAt + 450L
        offline?.let { configureOffline(it) }
        offline?.resetUtterance()
        ScrollSayState.note("OFF", "Say START to listen again.")
        ScrollSayState.addLog(LogKind.SYSTEM, "Voice off. Say start to wake.")
        refreshUi()
    }

    private fun wakeUp(restart: Boolean, raw: String) {
        val wasAsleep = asleep
        asleep = false
        clearPendingIdle()
        lastIdleAt = SystemClock.uptimeMillis()
        ignoreIdleUntil = lastIdleAt + 350L
        offline?.let { configureOffline(it) }
        if (restart) offline?.restart() else offline?.resetUtterance()
        ScrollSayState.heard.value = raw
        ScrollSayState.note("ON", if (restart) "Restarted. Listening again." else "Listening again.")
        ScrollSayState.addLog(LogKind.SYSTEM, if (restart) "Voice restarted" else "Voice on")
        if (wasAsleep || restart) refreshUi()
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
            OverlayController.showHud(HudModel(note.title, note.detail, live = canListen && !asleep))
            return
        }
        if (asleep) {
            OverlayController.showHud(HudModel("OFF", "Say START to listen again", live = false))
            return
        }
        if (!canListen) {
            OverlayController.hideHud()
            return
        }
        val profile = AppProfiles.forPackage(ScrollSayState.foregroundPackage.value)
        val detail = if (profile != null) {
            "In ${profile.displayName} - S next, up back, like, comments"
        } else {
            "Say S, up, like, comments, share"
        }
        OverlayController.showHud(HudModel("S = NEXT", detail, live = true))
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

            asleep -> {
                title = "Off - say start"
                text = "Say start, wake up or restart to listen again."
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
                text = "Say S or scroll. Like, save, comments and share also work."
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
