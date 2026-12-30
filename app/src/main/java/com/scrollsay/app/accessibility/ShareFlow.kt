package com.scrollsay.app.accessibility

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Rect
import android.os.Build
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

/**
 * Speech flows that end in a message box:
 *   SHARE:   "share" -> numbered people/apps -> "third" -> note -> "send"
 *   COMMENT: "comment" -> comment box -> note -> "send" or "post"
 *   REPLY:   "reply" -> reply box -> note -> "send" or "reply"
 *
 * It lives on the accessibility service because that is the only component
 * allowed to read other apps' screens and type into their text boxes.
 */
class ShareFlow(private val service: ScrollSayAccessibilityService) {
    enum class ComposeKind(val label: String) {
        SHARE("share"),
        COMMENT("comment"),
        REPLY("reply"),
    }

    private enum class Phase { IDLE, SCANNING, PICKING, WAITING_COMPOSER, COLLECTING, AWAITING_SEND }

    private val handler = Handler(Looper.getMainLooper())
    private val interpreter = MessageInterpreter()

    private var phase = Phase.IDLE
    private var kind = ComposeKind.SHARE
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
    private var pendingPartialAction: MessageDecision? = null
    private var pendingPartialAt = 0L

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

            // COMMENT and REPLY already clicked the control that opens a composer.
            // Find a text field anywhere that is not the old share sheet.
            if (kind != ComposeKind.SHARE) {
                val editable = findComposerNode()
                if (editable != null) {
                    enterMessageMode(editable)
                    return
                }
                waitForComposer()
                if (composerAttempts >= MAX_COMPOSER_CHECKS) {
                    finishWith(
                        summary = "Couldn't find the ${kind.label} text box. Finish in the app.",
                        kind = LogKind.ERROR,
                        speakText = "I couldn't find the ${kind.label} box. Finish in the app.",
                    )
                }
                return
            }

            // SHARE: look for a share/picker sheet first. A search field in the
            // old sheet must never be mistaken for the message box.
            val found = scanTargets()
            if (found.isNotEmpty()) {
                if (!sameSheetAs(found, targets)) {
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
                // Same sheet still visible; it is probably still animating.
            } else {
                val editable = findComposerNode()
                if (editable != null) {
                    enterMessageMode(editable)
                    return
                }
            }

            waitForComposer()
            if (composerAttempts >= MAX_COMPOSER_CHECKS) {
                if (found.isNotEmpty()) {
                    finishWith(
                        summary = "Couldn't open $targetLabel. Finish in the app.",
                        kind = LogKind.ERROR,
                        speakText = "I couldn't open $targetLabel.",
                    )
                } else if (findSendButton(kind) != null) {
                    // Some targets open a confirmation screen without a text box.
                    sendNow()
                } else {
                    finishWith(
                        summary = "Handed off to $targetLabel. No message box opened.",
                        kind = LogKind.SHARE,
                        speakText = null,
                    )
                }
            }
        }
    }

    private val messageTicker = object : Runnable { override fun run() = tickMessage() }

    private val partialActionRunnable = object : Runnable {
        override fun run() {
            val action = pendingPartialAction ?: return
            pendingPartialAction = null
            if (phase != Phase.COLLECTING && phase != Phase.AWAITING_SEND) return
            applyMessageDecision(action, isFinal = false, raw = "")
        }
    }

    // ---------------------------------------------------------------- begin

    /** Call after the app's share button was tapped. */
    fun begin() {
        if (isActive) return
        resetSession()
        kind = ComposeKind.SHARE
        phase = Phase.SCANNING

        ScrollSayState.shareFlowActive.value = true
        ScrollSayState.voiceMode.value = VoiceMode.SHARE_PICK
        OverlayController.showSharePrompt(
            title = "SHARING",
            hint = "Looking for people and apps...",
            error = false,
            clearHeard = true,
        )
        OverlayController.showShareBadges(emptyList())
        handler.postDelayed(scanRunnable, 240L)
    }

    /** Call after the comment field or reply control was tapped. */
    fun beginComposer(composeKind: ComposeKind, label: String) {
        if (isActive) return
        resetSession()
        kind = composeKind
        targetLabel = label
        phase = Phase.WAITING_COMPOSER
        composerAttempts = 0

        ScrollSayState.shareFlowActive.value = true
        ScrollSayState.voiceMode.value = VoiceMode.SHARE_MESSAGE
        OverlayController.showSharePrompt(
            title = if (composeKind == ComposeKind.REPLY) "REPLY" else "WRITE A COMMENT",
            hint = "Opening the text box...",
            error = false,
            clearHeard = true,
        )
        OverlayController.showShareBadges(emptyList())
        handler.postDelayed(composerRunnable, COMPOSER_FIRST_DELAY_MS)
    }

    private fun resetSession() {
        handler.removeCallbacksAndMessages(null)
        targets = emptyList()
        round = 1
        scanAttempts = 0
        composerAttempts = 0
        emptyPickChecks = 0
        selecting = false
        targetLabel = ""
        editNode = null
        draftMessage = ""
        pendingPartialAction = null
        interpreter.reset()
    }

    // --------------------------------------------------------------- speech

    /** Every speech result that arrives while a flow is active comes here. */
    fun onSpeech(raw: String, isFinal: Boolean) {
        when (phase) {
            Phase.PICKING -> handlePick(raw, isFinal)
            Phase.SCANNING, Phase.WAITING_COMPOSER -> {
                when {
                    CommandParser.isCancelCommand(raw) -> {
                        OverlayController.updateShareHeard(raw)
                        cancelActive(announce = "Cancelled.")
                    }

                    kind == ComposeKind.SHARE && CommandParser.normalize(raw) in SEND_WORDS -> {
                        // "send" before the composer appears: use a Send button if one is visible.
                        if (!isFinal) return
                        OverlayController.updateShareHeard(raw)
                        cancelPendingPartialAction()
                        val targetLabelAt = targetLabel
                        if (targetLabelAt.isNotBlank() && findSendButton(ComposeKind.SHARE) != null) {
                            sendNow()
                        }
                    }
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
            hint = "Say 1 to ${found.size} (for example “third”), or “cancel”.",
            error = false,
            clearHeard = true,
        )
        OverlayController.showShareBadges(buildBadges(found))
        handler.removeCallbacks(pickMonitorRunnable)
        handler.postDelayed(pickMonitorRunnable, PICK_MONITOR_MS)
        VoiceFeedback.speak("${found.size} choices. Say a number.")
    }

    private fun onScanTimeout() {
        phase = Phase.PICKING
        targets = emptyList()
        selecting = false
        ScrollSayState.voiceMode.value = VoiceMode.SHARE_PICK
        OverlayController.showSharePrompt(
            title = "NO SHARE TARGETS",
            hint = "I couldn't read the share sheet. Say “cancel” to close it.",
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
            hint = "Getting the chat ready...",
            clearHeard = true,
        )
        OverlayController.showShareBadges(emptyList())
        service.tap(target.bounds.exactCenterX(), target.bounds.exactCenterY())
        VoiceCommandService.holdRecognition(80L)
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

    private fun waitForComposer() {
        composerAttempts++
        if (composerAttempts < MAX_COMPOSER_CHECKS) {
            handler.postDelayed(composerRunnable, COMPOSER_INTERVAL_MS)
        }
    }

    private fun findComposerNode(): AccessibilityNodeInfo? {
        // Prefer a focused field, or a field in the lower half.
        var fallback: AccessibilityNodeInfo? = null
        for (root in service.candidateRoots()) {
            if (kind == ComposeKind.SHARE) {
                val pkg = root.packageName?.toString()
                // A search field in the share sheet is not the message box.
                if (AppProfiles.isSystemShareSheet(pkg)) continue
            }
            val node = UiNodes.findEditable(root, service.screenWidth, service.screenHeight) ?: continue
            if (kind == ComposeKind.SHARE) {
                // Chat message boxes sit near the bottom. Share-sheet search boxes sit at the top.
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                if (bounds.height() > 0 && bounds.exactCenterY() < service.screenHeight * 0.35f) continue
            }
            if (node.isFocused) return node
            if (fallback == null) fallback = node
        }
        return fallback
    }

    // -------------------------------------------------------------- message

    private fun enterMessageMode(node: AccessibilityNodeInfo) {
        editNode = node
        selecting = false
        interpreter.reset()
        draftMessage = ""
        pendingPartialAction = null
        handler.removeCallbacks(composerRunnable)
        handler.removeCallbacks(messageTicker)

        phase = Phase.COLLECTING
        totalMs = ScrollSayState.settings.value.messageWindowSeconds * 1_000L
        deadlineAt = SystemClock.uptimeMillis() + totalMs

        ScrollSayState.voiceMode.value = VoiceMode.SHARE_MESSAGE
        runCatching { node.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
        service.clickNode(node)

        val title = when (kind) {
            ComposeKind.SHARE -> "SAY YOUR MESSAGE"
            ComposeKind.COMMENT -> "SAY YOUR COMMENT"
            ComposeKind.REPLY -> "SAY YOUR REPLY"
        }
        val destination = when (kind) {
            ComposeKind.SHARE -> "For $targetLabel."
            ComposeKind.COMMENT -> "Then say “post” or “send”."
            ComposeKind.REPLY -> "Then say “reply” or “send”."
        }
        OverlayController.showSharePrompt(
            title = title,
            hint = "$destination Say “cancel” to stop.",
            progress = 1f,
            countdown = "${totalMs / 1000}s",
            clearHeard = true,
        )
        OverlayController.showShareBadges(emptyList())
        handler.postDelayed(messageTicker, 80L)
        VoiceFeedback.speak("Message ready. Speak, then say send.")
    }

    private fun handleMessage(raw: String, isFinal: Boolean) {
        if (phase != Phase.COLLECTING && phase != Phase.AWAITING_SEND) return
        val decision = interpreter.onSpeech(raw, isFinal, sendExtras())
        if (decision is MessageDecision.Ignore) return

        // "send"/"post"/"reply" and "cancel" wait 150 ms on a partial result.
        // This stops a partial "send" inside "sending" from firing too early.
        if (!isFinal && (decision is MessageDecision.Send || decision is MessageDecision.Cancel)) {
            pendingPartialAction = decision
            pendingPartialAt = SystemClock.uptimeMillis()
            handler.removeCallbacks(partialActionRunnable)
            handler.postDelayed(partialActionRunnable, PARTIAL_ACTION_DEBOUNCE_MS)
            return
        }
        cancelPendingPartialAction()
        applyMessageDecision(decision, isFinal, raw)
    }

    private fun sendExtras(): Set<String> = when (kind) {
        ComposeKind.SHARE -> emptySet()
        ComposeKind.COMMENT -> setOf(
            "post", "post it", "post now", "post comment", "send comment",
            "submit", "publish", "done", "share comment",
        )
        ComposeKind.REPLY -> setOf(
            "reply", "reply now", "reply it", "send reply", "submit", "publish", "done", "send it",
        )
    }

    private fun cancelPendingPartialAction() {
        pendingPartialAction = null
        pendingPartialAt = 0L
        handler.removeCallbacks(partialActionRunnable)
    }

    private fun applyMessageDecision(decision: MessageDecision, isFinal: Boolean, raw: String) {
        if (phase != Phase.COLLECTING && phase != Phase.AWAITING_SEND) return
        when (decision) {
            MessageDecision.Ignore -> Unit

            MessageDecision.Cancel -> {
                if (raw.isNotBlank()) OverlayController.updateShareHeard(raw)
                cancelActive(announce = "Cancelled. Finish in the app.")
            }

            is MessageDecision.Draft -> {
                if (decision.text.isBlank()) return
                if (raw.isNotBlank()) OverlayController.updateShareHeard(raw)
                if (phase == Phase.AWAITING_SEND) {
                    // The user kept talking after the first window. Give the note a fresh window.
                    phase = Phase.COLLECTING
                    totalMs = ScrollSayState.settings.value.messageWindowSeconds * 1_000L
                    deadlineAt = SystemClock.uptimeMillis() + totalMs
                    OverlayController.showSharePrompt(
                        title = when (kind) {
                            ComposeKind.SHARE -> "SAY YOUR MESSAGE"
                            ComposeKind.COMMENT -> "SAY YOUR COMMENT"
                            ComposeKind.REPLY -> "SAY YOUR REPLY"
                        },
                        hint = "Keep speaking, then say “send” or “cancel”.",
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
                if (raw.isNotBlank()) OverlayController.updateShareHeard(raw)
                if (draftMessage.isNotBlank() && !setDraftText(draftMessage)) {
                    // A Send button may still work without a visible editable node.
                    if (findSendButton(kind) == null) {
                        onDraftFailure()
                        return
                    }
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
                "Time is up. Say “send” to send it, or “cancel”."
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
        val node = findComposerNode()
            ?: editNode?.takeIf { runCatching { it.refresh() }.getOrDefault(false) && it.isEditable }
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
        if (!ok) {
            // Some custom composers accept paste but not set-text.
            ok = runCatching {
                val clipboard = service.getSystemService(ClipboardManager::class.java)
                clipboard?.setPrimaryClip(ClipData.newPlainText("ScrollSay note", text))
                service.clickNode(node)
                node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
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
        val hadNote = draftMessage.isNotBlank() || interpreter.draft.isNotBlank()
        val entry = findSendEntry(kind)
        if (entry == null) {
            if (tryImeEnter()) {
                finishSent(hadNote)
                return
            }
            finishWith(
                summary = "Couldn't find the Send button. Tap it in the app.",
                kind = LogKind.ERROR,
                speakText = "I couldn't find the Send button. Tap it to finish.",
            )
            return
        }
        // Tap the visible button itself first. It is more reliable than clicking a parent row.
        val clicked = runCatching {
            service.tap(entry.bounds.exactCenterX(), entry.bounds.exactCenterY())
        }.getOrDefault(false) || entry.clickTarget?.let { service.clickNode(it) } == true
        if (!clicked) {
            if (tryImeEnter()) {
                finishSent(hadNote)
                return
            }
            finishWith(
                summary = "Couldn't tap the Send button. Tap it in the app.",
                kind = LogKind.ERROR,
                speakText = "I couldn't tap Send. Tap it to finish.",
            )
            return
        }
        finishSent(hadNote)
    }

    /** Uses the keyboard's own send action when no Send/Post button can be found. */
    private fun tryImeEnter(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val node = editNode ?: return false
        if (!runCatching { node.refresh() }.getOrDefault(false) || !node.isEditable) return false
        return runCatching {
            node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }.getOrDefault(false)
    }

    private fun finishSent(hadNote: Boolean) {
        val label = if (kind == ComposeKind.SHARE) " with $targetLabel" else ""
        val summary = when (kind) {
            ComposeKind.SHARE -> if (hadNote) "Shared$label - note added" else "Shared$label"
            ComposeKind.COMMENT -> if (hadNote) "Comment posted" else "Comment posted without text"
            ComposeKind.REPLY -> if (hadNote) "Reply sent" else "Reply sent without text"
        }
        val logKind = when (kind) {
            ComposeKind.SHARE -> LogKind.SHARE
            ComposeKind.COMMENT -> LogKind.COMMENT
            ComposeKind.REPLY -> LogKind.REPLY
        }
        ScrollSayState.addLog(logKind, summary)
        ScrollSayState.note(if (kind == ComposeKind.SHARE) "SENT" else "POSTED", summary)
        draftMessage = ""
        endSession(closeSheet = false, resetRecognition = true)
        VoiceFeedback.speak("Sent.")
    }

    private fun findSendButton(composeKind: ComposeKind): AccessibilityNodeInfo? = findSendEntry(composeKind)?.clickTarget

    private fun findSendEntry(composeKind: ComposeKind): LabeledNode? {
        val rules = when (composeKind) {
            ComposeKind.SHARE -> listOf(
                LabelRule("send", MatchMode.EXACT),
                LabelRule("send message", MatchMode.EXACT),
                LabelRule("send now", MatchMode.EXACT),
            )

            ComposeKind.COMMENT -> listOf(
                LabelRule("post", MatchMode.EXACT),
                LabelRule("post comment", MatchMode.PREFIX),
                LabelRule("send", MatchMode.EXACT),
                LabelRule("submit", MatchMode.EXACT),
                LabelRule("publish", MatchMode.EXACT),
                LabelRule("done", MatchMode.EXACT),
            )

            ComposeKind.REPLY -> listOf(
                LabelRule("reply", MatchMode.EXACT),
                LabelRule("post", MatchMode.EXACT),
                LabelRule("send", MatchMode.EXACT),
                LabelRule("reply to comment", MatchMode.PREFIX),
                LabelRule("submit", MatchMode.EXACT),
                LabelRule("publish", MatchMode.EXACT),
                LabelRule("done", MatchMode.EXACT),
            )
        }
        val editBounds = Rect()
        editNode?.let { runCatching { it.getBoundsInScreen(editBounds) } }
        var best: LabeledNode? = null
        var bestScore = Int.MIN_VALUE

        for (root in service.candidateRoots()) {
            val entries = UiNodes.collectLabeled(root, service.screenWidth, service.screenHeight)
            for (entry in entries) {
                val target = entry.clickTarget ?: continue
                if (!target.isEnabled || !target.isVisibleToUser) continue
                if (entry.bounds.exactCenterY() < service.screenHeight * 0.05f) continue
                val ruleScore = UiNodes.ruleScore(entry.normalized, rules) ?: continue
                var score = ruleScore
                if (entry.bounds.exactCenterX() > service.screenWidth * 0.55f) score += 14
                if (composeKind != ComposeKind.SHARE && editBounds.height() > 0) {
                    val dy = abs(entry.bounds.exactCenterY() - editBounds.exactCenterY())
                    if (dy < 260f * service.density) score += 30
                }
                // A submit button usually sits above the keyboard, not behind it.
                if (entry.bounds.exactCenterY() < service.screenHeight * 0.72f) score += 6
                if (score > bestScore) {
                    bestScore = score
                    best = entry
                }
            }
        }
        return best
    }

    // ---------------------------------------------------------------- finish

    private fun cancelActive(announce: String?) {
        val wasTyping = phase == Phase.COLLECTING || phase == Phase.AWAITING_SEND
        val closedShareSheet = !wasTyping && kind == ComposeKind.SHARE
        ScrollSayState.addLog(
            when (kind) {
                ComposeKind.SHARE -> LogKind.SHARE
                ComposeKind.COMMENT -> LogKind.COMMENT
                ComposeKind.REPLY -> LogKind.REPLY
            },
            "Cancelled",
        )
        ScrollSayState.note(
            "CANCELLED",
            if (wasTyping) "The app is still open. Finish it by hand." else "Closed.",
        )
        endSession(closeSheet = closedShareSheet, resetRecognition = true)
        if (announce != null) VoiceFeedback.speak(announce)
    }

    private fun finishWith(summary: String, kind: LogKind, speakText: String?) {
        ScrollSayState.addLog(kind, summary)
        ScrollSayState.note("FLOW", summary)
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
        pendingPartialAction = null
        interpreter.reset()
        round = 1
        kind = ComposeKind.SHARE

        ScrollSayState.shareFlowActive.value = false
        ScrollSayState.voiceMode.value = VoiceMode.IDLE

        if (closeSheet) {
            service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        }
        if (resetRecognition) VoiceCommandService.holdRecognition(180L)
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
        pendingPartialAction = null
        interpreter.reset()
        kind = ComposeKind.SHARE
        ScrollSayState.shareFlowActive.value = false
        ScrollSayState.voiceMode.value = VoiceMode.IDLE
    }

    private fun cleanForPrompt(raw: String): String {
        return raw.trim().replace(Regex("\\s+"), " ").take(34)
    }

    private companion object {
        const val MAX_SCANS = 16
        const val SCAN_INTERVAL_MS = 200L
        const val PICK_MONITOR_MS = 650L
        const val MAX_PICK_ROUNDS = 3
        const val MAX_COMPOSER_CHECKS = 22
        const val COMPOSER_FIRST_DELAY_MS = 300L
        const val COMPOSER_INTERVAL_MS = 160L
        const val SEND_GRACE_MS = 12_000L
        const val PARTIAL_ACTION_DEBOUNCE_MS = 70L
        val SEND_WORDS = setOf(
            "send", "send it", "send now", "send message", "send the message",
            "send it now", "send this", "go send", "fire", "yes send",
        )
    }
}
