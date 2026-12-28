package com.scrollsay.app.accessibility

import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.scrollsay.app.core.LogKind
import com.scrollsay.app.core.ScrollSayState
import com.scrollsay.app.core.VoiceMode
import com.scrollsay.app.overlay.OverlayController
import com.scrollsay.app.overlay.ShareBadge
import com.scrollsay.app.voice.CommandParser
import com.scrollsay.app.voice.MessageDecision
import com.scrollsay.app.voice.MessageInterpreter
import com.scrollsay.app.voice.VoiceCommandService
import com.scrollsay.app.voice.VoiceFeedback
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The numbered share flow:
 *   "share" -> badges on people/apps -> "third" -> type note by voice -> "send".
 *
 * It lives on the accessibility service because that is the only component
 * allowed to read the share sheet and type into another app's message box.
 */
class ShareFlow(private val service: ScrollSayAccessibilityService) {
    private enum class Phase { IDLE, SCANNING, PICKING, WAITING_COMPOSER, COLLECTING, AWAITING_SEND }

    private val handler = Handler(Looper.getMainLooper())
    private val interpreter = MessageInterpreter()

    private var phase = Phase.IDLE
    private var targets: List<ShareTarget> = emptyList()
    private var round = 1
    private var scanAttempts = 0
    private var composerAttempts = 0
    private var emptyPickChecks = 0
    private var selecting = false
    private var targetLabel = ""
    private var editNode: AccessibilityNodeInfo? = null
    private var draftMessage = ""
    private var deadlineAt = 0L
    private var totalMs = 1L

    val isActive: Boolean get() = phase != Phase.IDLE

    private val scanRunnable = object : Runnable {
        override fun run() {
            if (phase != Phase.SCANNING) return
            val found = scanTargets()
            if (found.isNotEmpty()) {
                onTargetsFound(found)
                return
            }
            scanAttempts++
            if (scanAttempts < MAX_SCANS) {
                handler.postDelayed(this, SCAN_INTERVAL_MS)
            } else {
                onScanTimeout()
            }
        }
    }

    private val pickMonitorRunnable = object : Runnable {
        override fun run() {
            if (phase != Phase.PICKING) return
            if (targets.isEmpty()) return
            val found = scanTargets()
            if (found.isEmpty()) {
                emptyPickChecks++
                if (emptyPickChecks >= 2) {
                    // The user closed the sheet with the back button or by tapping outside.
                    endSession(closeSheet = false, resetRecognition = true)
                    return
                }
            } else {
                emptyPickChecks = 0
            }
            handler.postDelayed(this, PICK_MONITOR_MS)
        }
    }

    private val composerRunnable = object : Runnable {
        override fun run() {
            if (phase != Phase.WAITING_COMPOSER) return

            // Look for a share/picker sheet FIRST. A search field in the old share
            // sheet must never be mistaken for the message box in the next screen.
            val found = scanTargets()
            if (found.isNotEmpty()) {
                if (!sameSheetAs(found, targets)) {
                    // Some targets open another picker first (for example, a chat list).
                    if (round >= MAX_PICK_ROUNDS) {
                        finishWith(
                            summary = "Couldn't open $targetLabel. Finish in the app.",
                            kind = LogKind.ERROR,
                            speakText = "I couldn't open that choice.",
                        )
                        return
                    }
                    round++
                    selecting = false
                    onTargetsFound(found)
                    return
                }
                // The same sheet is still visible. It is probably mid-transition; wait.
            } else {
                val editRoot = service.candidateRoots().firstOrNull {
                    UiNodes.findEditable(it, service.screenWidth, service.screenHeight) != null
                }
                if (editRoot != null) {
                    enterMessageMode()
                    return
                }
            }

            composerAttempts++
            if (composerAttempts < MAX_COMPOSER_CHECKS) {
                handler.postDelayed(this, COMPOSER_INTERVAL_MS)
                return
            }

            if (found.isNotEmpty()) {
                // The tap did not open anything. Stop instead of looping on the same row.
                finishWith(
                    summary = "Couldn't open $targetLabel. Finish in the app.",
                    kind = LogKind.ERROR,
                    speakText = "I couldn't open $targetLabel.",
                )
            } else {
                // No message box: some targets send at once, others open a screen we cannot type in.
                finishWith(
                    summary = "Handed off to $targetLabel. No message box opened.",
                    kind = LogKind.SHARE,
                    speakText = null,
                )
            }
        }
    }

    private val messageTicker = object : Runnable {
        override fun run() {
            tickMessage()
        }
    }

    // ---------------------------------------------------------------- begin

    /** Call after the app's share button was tapped. */
    fun begin() {
        if (isActive) return
        handler.removeCallbacksAndMessages(null)
        phase = Phase.SCANNING
        targets = emptyList()
        round = 1
        scanAttempts = 0
        composerAttempts = 0
        emptyPickChecks = 0
        selecting = false
        targetLabel = ""
        editNode = null
        draftMessage = ""
        interpreter.reset()

        ScrollSayState.shareFlowActive.value = true
        ScrollSayState.voiceMode.value = VoiceMode.SHARE_PICK
        OverlayController.showSharePrompt(
            title = "SHARING",
            hint = "Looking for people and apps…",
            error = false,
            clearHeard = true,
        )
        OverlayController.showShareBadges(emptyList())
        handler.postDelayed(scanRunnable, 450L)
    }

    // --------------------------------------------------------------- speech

    /** Every speech result that arrives while a share flow is active comes here. */
    fun onSpeech(raw: String, isFinal: Boolean) {
        when (phase) {
            Phase.PICKING -> handlePick(raw, isFinal)
            Phase.SCANNING, Phase.WAITING_COMPOSER -> {
                if (CommandParser.isCancelCommand(raw)) {
                    OverlayController.updateShareHeard(raw)
                    cancelActive(announce = "Cancelled.")
                }
            }
            Phase.COLLECTING, Phase.AWAITING_SEND -> handleMessage(raw, isFinal)
            Phase.IDLE -> Unit
        }
    }

    private fun handlePick(raw: String, isFinal: Boolean) {
        if (phase != Phase.PICKING) return
        val normalized = CommandParser.normalize(raw)
        if (normalized.isEmpty()) return

        if (CommandParser.isCancelCommand(raw)) {
            OverlayController.updateShareHeard(raw)
            cancelActive(announce = "Cancelled.")
            return
        }

        if (targets.isEmpty()) {
            OverlayController.updateShareHeard(raw)
            if (isFinal) {
                OverlayController.showSharePrompt(
                    title = "NO TARGETS YET",
                    hint = "Say “cancel” to close the share sheet.",
                    error = true,
                    clearHeard = false,
                )
            }
            return
        }

        val index = CommandParser.parseTarget(raw, targets.size)
        if (index != null) {
            OverlayController.updateShareHeard(raw)
            selectTarget(index)
            return
        }

        if (!isFinal) {
            // Keep the live word in the card, but do not scold the user mid-sentence.
            OverlayController.updateShareHeard(raw)
            return
        }

        OverlayController.updateShareHeard(raw)
        OverlayController.showSharePrompt(
            title = "PICK A NUMBER",
            hint = "I heard “${cleanForPrompt(raw)}”. Say 1 to ${targets.size}, or “cancel”.",
            error = true,
            clearHeard = false,
        )
    }

    // ------------------------------------------------------------- scanning

    private fun scanTargets(): List<ShareTarget> {
        for (root in service.candidateRoots()) {
            val scanned = ShareSheetScanner.scan(
                root = root,
                screenW = service.screenWidth,
                screenH = service.screenHeight,
                density = service.density,
            )
            if (scanned.isNotEmpty()) return scanned
        }
        return emptyList()
    }

    private fun onTargetsFound(found: List<ShareTarget>) {
        targets = found
        phase = Phase.PICKING
        selecting = false
        emptyPickChecks = 0
        ScrollSayState.voiceMode.value = VoiceMode.SHARE_PICK
        OverlayController.showSharePrompt(
            title = if (round == 1) "WHO'S IT GOING TO?" else "PICK A CHAT",
            hint = "Say a number from 1 to ${found.size}, or say “cancel”.",
            error = false,
            clearHeard = true,
        )
        OverlayController.showShareBadges(buildBadges(found))
        handler.removeCallbacks(pickMonitorRunnable)
        handler.postDelayed(pickMonitorRunnable, PICK_MONITOR_MS)
        VoiceFeedback.speak(
            "${found.size} choice${if (found.size == 1) "" else "s"}. Say a number."
        )
    }

    private fun onScanTimeout() {
        phase = Phase.PICKING
        targets = emptyList()
        selecting = false
        ScrollSayState.voiceMode.value = VoiceMode.SHARE_PICK
        OverlayController.showSharePrompt(
            title = "NO SHARE TARGETS",
            hint = "I couldn't find the share sheet. Say “cancel” to close it.",
            error = true,
            clearHeard = true,
        )
        OverlayController.showShareBadges(emptyList())
        VoiceFeedback.speak("I couldn't find any share targets. Say cancel to close.")
    }

    private fun buildBadges(found: List<ShareTarget>): List<ShareBadge> {
        val d = service.density
        val minX = 26f * d
        val maxX = service.screenWidth - 26f * d
        val minY = 26f * d
        val maxY = service.screenHeight - 26f * d
        return found.map { target ->
            val x = (target.bounds.right - 8f * d).coerceIn(minX, maxX)
            val y = (target.bounds.top + 14f * d).coerceIn(minY, maxY)
            ShareBadge(target.index, x, y)
        }
    }

    private fun selectTarget(index: Int) {
        if (selecting) return
        val target = targets.getOrNull(index - 1) ?: return
        selecting = true
        handler.removeCallbacks(scanRunnable)
        handler.removeCallbacks(pickMonitorRunnable)

        targetLabel = target.label.substringBefore(" · ").trim().ifBlank { target.label }
        phase = Phase.WAITING_COMPOSER
        composerAttempts = 0

        OverlayController.showSharePrompt(
            title = "OPENING ${targetLabel.uppercase()}",
            hint = "Getting the chat ready…",
            clearHeard = true,
        )
        OverlayController.showShareBadges(emptyList())
        service.tap(target.bounds.exactCenterX(), target.bounds.exactCenterY())
        VoiceCommandService.holdRecognition(450L)
        handler.postDelayed(composerRunnable, COMPOSER_FIRST_DELAY_MS)
    }

    /** True when a scan returns the same rows, in the same places, as the picker we just used. */
    private fun sameSheetAs(found: List<ShareTarget>, previous: List<ShareTarget>): Boolean {
        if (previous.isEmpty() || found.size != previous.size) return false
        val tolerance = 18f * service.density
        return found.zip(previous).all { (now, before) ->
            now.label == before.label &&
                abs(now.bounds.left - before.bounds.left) <= tolerance &&
                abs(now.bounds.top - before.bounds.top) <= tolerance &&
                abs(now.bounds.width() - before.bounds.width()) <= tolerance
        }
    }

    // -------------------------------------------------------------- message

    private fun enterMessageMode() {
        val root = service.candidateRoots().firstOrNull {
            UiNodes.findEditable(it, service.screenWidth, service.screenHeight) != null
        }
        val node = root?.let { UiNodes.findEditable(it, service.screenWidth, service.screenHeight) }
        if (node == null) {
            // Try again from the composer poller.
            handler.postDelayed(composerRunnable, COMPOSER_INTERVAL_MS)
            return
        }

        editNode = node
        selecting = false
        interpreter.reset()
        draftMessage = ""
        handler.removeCallbacks(composerRunnable)

        phase = Phase.COLLECTING
        totalMs = ScrollSayState.settings.value.messageWindowSeconds * 1_000L
        deadlineAt = SystemClock.uptimeMillis() + totalMs

        ScrollSayState.voiceMode.value = VoiceMode.SHARE_MESSAGE
        runCatching { node.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
        service.clickNode(node)

        OverlayController.showSharePrompt(
            title = "SAY YOUR MESSAGE",
            hint = "For $targetLabel. Then say “send” or “cancel”.",
            progress = 1f,
            countdown = "${totalMs / 1000}s",
            clearHeard = true,
        )
        OverlayController.showShareBadges(emptyList())
        VoiceCommandService.holdRecognition(350L)
        handler.postDelayed(messageTicker, 80L)
        VoiceFeedback.speak("Message for $targetLabel. Speak, then say send.")
    }

    private fun handleMessage(raw: String, isFinal: Boolean) {
        if (phase != Phase.COLLECTING && phase != Phase.AWAITING_SEND) return
        when (val decision = interpreter.onSpeech(raw, isFinal)) {
            MessageDecision.Ignore -> Unit

            MessageDecision.Cancel -> {
                OverlayController.updateShareHeard(raw)
                cancelActive(announce = "Cancelled. Finish in the app.")
            }

            is MessageDecision.Draft -> {
                if (decision.text.isBlank()) return
                OverlayController.updateShareHeard(raw)
                if (phase == Phase.AWAITING_SEND) {
                    // The user kept talking after the first window. Give the note a fresh window.
                    phase = Phase.COLLECTING
                    totalMs = ScrollSayState.settings.value.messageWindowSeconds * 1_000L
                    deadlineAt = SystemClock.uptimeMillis() + totalMs
                    OverlayController.showSharePrompt(
                        title = "SAY YOUR MESSAGE",
                        hint = "For $targetLabel. Then say “send” or “cancel”.",
                        progress = 1f,
                        countdown = "${totalMs / 1000}s",
                        clearHeard = false,
                    )
                }
                if (setDraftText(decision.text)) {
                    if (isFinal) draftMessage = decision.text
                } else if (isFinal) {
                    onDraftFailure()
                }
            }

            is MessageDecision.Send -> {
                if (decision.text.isNotBlank()) draftMessage = decision.text
                OverlayController.updateShareHeard(raw)
                if (draftMessage.isNotBlank() && !setDraftText(draftMessage)) {
                    onDraftFailure()
                    return
                }
                sendNow()
            }
        }
    }

    private fun tickMessage() {
        if (phase != Phase.COLLECTING && phase != Phase.AWAITING_SEND) return
        val now = SystemClock.uptimeMillis()
        val remaining = (deadlineAt - now).coerceAtLeast(0L)
        val progress = (remaining.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
        val seconds = ((remaining + 999L) / 1000L).toInt()
        OverlayController.updateShareProgress(progress, "${seconds}s")
        if (remaining <= 0L) {
            onMessageDeadline()
        } else {
            handler.postDelayed(messageTicker, 100L)
        }
    }

    private fun onMessageDeadline() {
        if (phase == Phase.COLLECTING) {
            if (draftMessage.isBlank()) draftMessage = interpreter.draft.trim()
            val hasNote = draftMessage.isNotBlank()
            phase = Phase.AWAITING_SEND
            totalMs = SEND_GRACE_MS
            deadlineAt = SystemClock.uptimeMillis() + totalMs
            val hint = if (hasNote) {
                "Time is up. Say “send” to send your note, or “cancel”."
            } else {
                "No note yet. Say “send” to send it without a note, or “cancel”."
            }
            OverlayController.showSharePrompt(
                title = "TIME'S UP",
                hint = hint,
                progress = 1f,
                countdown = "${totalMs / 1000}s",
                clearHeard = false,
            )
            VoiceFeedback.speak("Time is up. Say send, or cancel.")
            handler.postDelayed(messageTicker, 80L)
        } else if (phase == Phase.AWAITING_SEND) {
            finishWith(
                summary = "Note time ended. Finish in the app.",
                kind = LogKind.MESSAGE,
                speakText = "Time is up. Finish in the app.",
            )
        }
    }

    private fun setDraftText(text: String): Boolean {
        val editableRoot = service.candidateRoots().firstOrNull {
            UiNodes.findEditable(it, service.screenWidth, service.screenHeight) != null
        }
        val node = editableRoot?.let {
            UiNodes.findEditable(it, service.screenWidth, service.screenHeight)
        } ?: editNode?.takeIf { runCatching { it.refresh() }.getOrDefault(false) && it.isEditable }
            ?: return false

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        var ok = runCatching {
            node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }.getOrDefault(false)
        if (!ok) {
            runCatching { node.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
            ok = runCatching {
                node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }.getOrDefault(false)
        }
        if (ok) editNode = node
        return ok
    }

    private fun onDraftFailure() {
        finishWith(
            summary = "This app did not accept voice typing. Finish in the app.",
            kind = LogKind.ERROR,
            speakText = "This app did not accept voice typing. Finish in the app.",
        )
    }

    private fun sendNow() {
        val sendButton = findSendButton()
        if (sendButton == null) {
            finishWith(
                summary = "Couldn't find the Send button for $targetLabel. Tap it in the app.",
                kind = LogKind.ERROR,
                speakText = "I couldn't find the Send button. Tap it to finish.",
            )
            return
        }
        val hadNote = draftMessage.isNotBlank() || interpreter.draft.isNotBlank()
        service.clickNode(sendButton)

        val label = targetLabel
        val summary = if (hadNote) "Shared with $label · note added" else "Shared with $label"
        ScrollSayState.addLog(LogKind.SHARE, summary)
        ScrollSayState.note("SENT", summary)
        draftMessage = ""
        endSession(closeSheet = false, resetRecognition = true)
        VoiceFeedback.speak("Sent.")
    }

    private fun findSendButton(): AccessibilityNodeInfo? {
        val rules = listOf(
            LabelRule("send", MatchMode.EXACT),
            LabelRule("send message", MatchMode.EXACT),
            LabelRule("send now", MatchMode.EXACT),
        )
        val region = Rect(0, (service.screenHeight * 0.05f).toInt(), service.screenWidth, service.screenHeight)
        for (root in service.candidateRoots()) {
            val entries = UiNodes.collectLabeled(root, service.screenWidth, service.screenHeight)
            val match = UiNodes.findBest(
                entries = entries,
                rules = rules,
                screenW = service.screenWidth,
                screenH = service.screenHeight,
                region = region,
            )
            val target = match?.clickTarget
            if (target != null) return target
        }
        return null
    }

    // ---------------------------------------------------------------- finish

    private fun cancelActive(announce: String?) {
        val wasTyping = phase == Phase.COLLECTING || phase == Phase.AWAITING_SEND
        val closedShareSheet = !wasTyping
        ScrollSayState.addLog(LogKind.SHARE, "Share cancelled")
        ScrollSayState.note(
            "SHARE CANCELLED",
            if (wasTyping) "The app is still open. Finish it by hand." else "Share sheet closed.",
        )
        endSession(closeSheet = closedShareSheet, resetRecognition = true)
        if (announce != null) VoiceFeedback.speak(announce)
    }

    private fun finishWith(summary: String, kind: LogKind, speakText: String?) {
        ScrollSayState.addLog(kind, summary)
        ScrollSayState.note("SHARE", summary)
        endSession(closeSheet = false, resetRecognition = true)
        if (speakText != null) VoiceFeedback.speak(speakText)
    }

    private fun endSession(closeSheet: Boolean, resetRecognition: Boolean) {
        val wasActive = isActive
        phase = Phase.IDLE
        selecting = false
        handler.removeCallbacksAndMessages(null)
        OverlayController.hideShare()

        targets = emptyList()
        targetLabel = ""
        editNode = null
        draftMessage = ""
        interpreter.reset()
        round = 1

        ScrollSayState.shareFlowActive.value = false
        ScrollSayState.voiceMode.value = VoiceMode.IDLE

        if (closeSheet) {
            service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        }
        if (resetRecognition) VoiceCommandService.holdRecognition(450L)
        if (wasActive) service.onShareFlowEnded()
    }

    /** Called when the accessibility service is switched off or destroyed. */
    fun abort() {
        if (!isActive) return
        phase = Phase.IDLE
        selecting = false
        handler.removeCallbacksAndMessages(null)
        OverlayController.hideShare()
        targets = emptyList()
        targetLabel = ""
        editNode = null
        draftMessage = ""
        interpreter.reset()
        ScrollSayState.shareFlowActive.value = false
        ScrollSayState.voiceMode.value = VoiceMode.IDLE
    }

    private fun cleanForPrompt(raw: String): String {
        return raw.trim().replace(Regex("\\s+"), " ").take(34)
    }

    private companion object {
        const val MAX_SCANS = 14
        const val SCAN_INTERVAL_MS = 350L
        const val PICK_MONITOR_MS = 850L
        const val MAX_PICK_ROUNDS = 3
        const val MAX_COMPOSER_CHECKS = 12
        const val COMPOSER_FIRST_DELAY_MS = 650L
        const val COMPOSER_INTERVAL_MS = 350L
        const val SEND_GRACE_MS = 12_000L
    }
}
