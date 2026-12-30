package com.scrollsay.app.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.StorageService
import java.util.concurrent.atomic.AtomicLong

/**
 * Continuous on-phone speech recognition with Vosk.
 *
 * It reads the microphone directly and never asks for audio focus, so the reel
 * that is playing keeps its sound. In command modes it uses a small grammar,
 * which makes short words reliable and fast. In message modes it recognizes
 * open speech for notes and comments.
 */
class OfflineSpeechEngine(
    context: Context,
    private val callback: Callback,
) {
    interface Callback {
        fun onReady()
        fun onPartial(text: String, generation: Long)
        fun onFinal(text: String, generation: Long)
        fun onError(message: String)
    }

    enum class Mode { COMMANDS, PICK, DICTATION }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val generation = AtomicLong(0)

    @Volatile
    private var active = false

    @Volatile
    private var ready = false

    @Volatile
    private var destroyed = false

    @Volatile
    private var requestedMode = Mode.COMMANDS

    @Volatile
    private var requestedGrammar = ""

    @Volatile
    private var modeVersion = 0L

    @Volatile
    private var resetRequested = false

    @Volatile
    private var model: Model? = null

    private var thread: Thread? = null
    private var started = false

    /** Loads the bundled model once, then waits for [setActive]. */
    @Synchronized
    fun start() {
        if (started || destroyed) return
        started = true
        thread = Thread({ loop() }, "scrollsay-vosk").apply {
            isDaemon = true
            start()
        }
        Thread({
            try {
                val path = prepareBlocking(appContext)
                val loaded = Model(path)
                if (destroyed) {
                    runCatching { loaded.close() }
                } else {
                    model = loaded
                    ready = true
                    mainHandler.post { if (!destroyed) callback.onReady() }
                }
            } catch (t: Throwable) {
                if (!destroyed) {
                    mainHandler.post {
                        callback.onError(t.message ?: "Could not open the speech model.")
                    }
                }
            }
        }, "scrollsay-model-load").apply {
            isDaemon = true
            start()
        }
    }

    /** True while the microphone should be open. */
    fun setActive(next: Boolean) {
        if (destroyed || active == next) return
        generation.incrementAndGet()
        resetRequested = true
        active = next
    }

    fun setMode(mode: Mode, grammar: String = "") {
        if (destroyed) return
        if (mode == requestedMode && grammar == requestedGrammar) return
        requestedMode = mode
        requestedGrammar = grammar
        modeVersion++
        generation.incrementAndGet()
        resetRequested = true
    }

    /** Drops the current utterance so its final result cannot fire twice. */
    fun resetUtterance() {
        generation.incrementAndGet()
        resetRequested = true
    }

    /** Rebuilds the recognizer for the current mode and drops pending speech. */
    fun restart() {
        if (destroyed) return
        generation.incrementAndGet()
        modeVersion++
        resetRequested = true
    }

    fun isCurrent(callbackGeneration: Long): Boolean {
        return !destroyed && callbackGeneration == generation.get()
    }

    fun shutdown() {
        destroyed = true
        active = false
        generation.incrementAndGet()
        thread?.interrupt()
        thread = null
    }

    @SuppressLint("MissingPermission")
    private fun loop() {
        var recognizer: Recognizer? = null
        var recorder: AudioRecord? = null
        var builtVersion = -1L
        var lastPartial = ""
        var recorderFailures = 0
        val buffer = ShortArray(BUFFER_SAMPLES)

        try {
            while (!destroyed) {
                val loaded = model
                if (!ready || loaded == null || !active) {
                    builtVersion = releaseRecognizer(recognizer)
                    recognizer = null
                    recorder = releaseRecorder(recorder)
                    lastPartial = ""
                    sleepQuietly(25L)
                    continue
                }

                if (recognizer == null || builtVersion != modeVersion) {
                    releaseRecognizer(recognizer)
                    recognizer = createRecognizer(loaded, requestedMode, requestedGrammar)
                    builtVersion = modeVersion
                    lastPartial = ""
                }

                if (recorder == null) {
                    recorder = createRecorder()
                    if (recorder == null) {
                        recorderFailures++
                        if (recorderFailures > 20) {
                            throw IllegalStateException("Microphone is not available for on-phone speech.")
                        }
                        sleepQuietly(200L)
                        continue
                    }
                    recorderFailures = 0
                    recorder.startRecording()
                }

                if (resetRequested) {
                    resetRequested = false
                    recognizer.reset()
                    lastPartial = ""
                }

                val readGen = generation.get()
                val count = recorder.read(buffer, 0, buffer.size)
                if (count < 0) {
                    recorder = releaseRecorder(recorder)
                    sleepQuietly(80L)
                    continue
                }
                if (count == 0) continue
                if (readGen != generation.get()) continue

                val accepted = recognizer.acceptWaveForm(buffer, count)
                if (accepted) {
                    lastPartial = ""
                    val text = field(recognizer.result, "text")
                    if (text.isNotBlank()) {
                        mainHandler.post {
                            if (isCurrent(readGen)) callback.onFinal(text, readGen)
                        }
                    }
                } else {
                    val text = field(recognizer.partialResult, "partial")
                    if (text.isNotBlank() && text != lastPartial) {
                        lastPartial = text
                        mainHandler.post {
                            if (isCurrent(readGen)) callback.onPartial(text, readGen)
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            if (!destroyed) {
                mainHandler.post {
                    if (!destroyed) callback.onError(t.message ?: "The on-phone speech engine stopped.")
                }
            }
        } finally {
            releaseRecognizer(recognizer)
            releaseRecorder(recorder)
            runCatching { model?.close() }
            model = null
        }
    }

    private fun createRecognizer(model: Model, mode: Mode, grammar: String): Recognizer {
        val recognizer = if (mode != Mode.DICTATION && grammar.isNotBlank()) {
            Recognizer(model, SAMPLE_RATE.toFloat(), grammar)
        } else {
            Recognizer(model, SAMPLE_RATE.toFloat())
        }
        // End quickly after a pause, but allow long dictation.
        runCatching { recognizer.setEndpointerDelays(3.0f, 0.25f, 12.0f) }
        return recognizer
    }

    private fun releaseRecognizer(recognizer: Recognizer?): Long {
        if (recognizer != null) runCatching { recognizer.close() }
        return -1L
    }

    @SuppressLint("MissingPermission")
    private fun createRecorder(): AudioRecord? {
        return runCatching {
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(BUFFER_SAMPLES * 2 * 4)
            val record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuffer,
            )
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { record.release() }
                null
            } else {
                record
            }
        }.getOrNull()
    }

    private fun releaseRecorder(recorder: AudioRecord?): AudioRecord? {
        if (recorder != null) {
            runCatching { if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop() }
            runCatching { recorder.release() }
        }
        return null
    }

    private fun field(json: String, name: String): String {
        return runCatching { JSONObject(json).optString(name, "").trim() }.getOrDefault("")
    }

    private fun sleepQuietly(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
            // shutdown() interrupts the loop; the destroyed flag ends it.
        }
    }

    companion object {
        private const val MODEL_ASSET_DIR = "model-en-us"
        private const val TARGET_DIR = "scrollsay_model"
        private const val SAMPLE_RATE = 16_000
        private const val BUFFER_SAMPLES = 1_024

        /** Copies the bundled model into app storage in the background, before voice starts. */
        fun prepareAsync(context: Context) {
            val appContext = context.applicationContext
            Thread({
                runCatching { prepareBlocking(appContext) }
            }, "scrollsay-model-prepare").apply {
                isDaemon = true
                start()
            }
        }

        /** One copy at a time, shared by the home-screen preload and the voice service. */
        @Synchronized
        private fun prepareBlocking(context: Context): String {
            preparedPath?.let { return it }
            val path = StorageService.sync(context.applicationContext, MODEL_ASSET_DIR, TARGET_DIR)
            preparedPath = path
            return path
        }

        @Volatile
        private var preparedPath: String? = null
    }
}
