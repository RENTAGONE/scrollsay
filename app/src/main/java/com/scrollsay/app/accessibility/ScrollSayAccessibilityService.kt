package com.scrollsay.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import com.scrollsay.app.core.CustomAction
import com.scrollsay.app.core.LogKind
import com.scrollsay.app.core.ScrollSayState
import com.scrollsay.app.core.VoiceMode
import com.scrollsay.app.overlay.OverlayController
import com.scrollsay.app.voice.VoiceCommand
import com.scrollsay.app.voice.VoiceCommandService
import com.scrollsay.app.voice.VoiceFeedback
import java.util.ArrayDeque
import kotlin.math.abs

/**
 * Reads the foreground app's accessibility tree, performs gestures, runs
 * auto-skip, and owns the share and comment flows. It never acts outside the
 * profiles in [AppProfiles] (plus the flows the user starts by voice).
 */
class ScrollSayAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile
        var instance: ScrollSayAccessibilityService? = null
            private set

        private const val MANUAL_GRACE_MS = 650L
        private const val MAX_YOUTUBE_AD_RETRIES = 8
        private const val AD_REPORT_CONFIRM_MS = 3_600L
        private const val AD_MENU_WAIT_MS = 2_600L
        private const val SWIPE_MS = 220L
        private const val SWIPE_STEP_MS = 205L
    }

    private val handler = Handler(Looper.getMainLooper())
    private val adSkipGuard = AdSkipGuard()
    private lateinit var shareFlow: ShareFlow

    private var autoSkipScheduled = false
    private var lastManualActionAt = 0L
    private var youtubeAdRetries = 0
    private var imePackages: Set<String> = emptySet()
    private var cleanedUp = false

    private var adMenuSignature: String? = null
    private var adMenuOpenedAt = 0L
    private var adReportPendingUntil = 0L
    private var adReportSignature: String? = null
    private val adBlockTimes = ArrayDeque<Long>()

    private var screenW = 1080
    private var screenH = 2400

    val screenWidth: Int get() = screenW
    val screenHeight: Int get() = screenH
    val density: Float get() = resources.displayMetrics.density

    private val autoSkipRunnable = Runnable { evaluateAutoSkip() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        ScrollSayState.init(applicationContext)
        OverlayController.init(applicationContext)
        VoiceFeedback.init(applicationContext)

        cleanedUp = false
        refreshScreenMetrics()
        refreshImePackages()
        shareFlow = ShareFlow(this)
        instance = this
        ScrollSayState.accessibilityConnected.value = true

        handler.postDelayed({
            val pkg = rootInActiveWindow?.packageName?.toString()
            if (pkg != null) handleForegroundPackage(pkg)
        }, 200L)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshScreenMetrics()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (AppProfiles.isSystemChrome(pkg) || pkg in imePackages) return

        if (pkg == packageName) {
            // ScrollSay's own dashboard sends the microphone to standby, but events
            // from its non-touchable overlays must not disturb the app underneath.
            val ownActivityIsActive = runCatching { windows }.getOrNull().orEmpty().any { window ->
                window.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                    window.isActive &&
                    window.root?.packageName?.toString() == packageName
            }
            if (ownActivityIsActive) handleForegroundPackage(pkg)
            return
        }

        handleForegroundPackage(pkg)

        if (shareFlow.isActive) return
        if (!ScrollSayState.inSupportedApp.value) return
        if (!ScrollSayState.settings.value.autoSkipAds) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            -> scheduleAutoSkip(360L)
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        if (cleanedUp) return
        cleanedUp = true
        handler.removeCallbacksAndMessages(null)
        autoSkipScheduled = false
        if (::shareFlow.isInitialized) shareFlow.abort()
        OverlayController.hideAll()
        ScrollSayState.hudNote.value = null
        ScrollSayState.shareFlowActive.value = false
        ScrollSayState.voiceMode.value = VoiceMode.IDLE
        ScrollSayState.inSupportedApp.value = false
        ScrollSayState.foregroundPackage.value = null
        ScrollSayState.accessibilityConnected.value = false
        if (instance === this) instance = null
        VoiceFeedback.shutdown()
    }

    // ----------------------------------------------------------- foreground

    private fun handleForegroundPackage(pkg: String) {
        val previous = ScrollSayState.foregroundPackage.value
        val profile = AppProfiles.forPackage(pkg)
        val changed = previous != pkg
        ScrollSayState.foregroundPackage.value = pkg
        ScrollSayState.inSupportedApp.value = profile != null
        if (profile != null) {
            ScrollSayState.lastSupportedPackage.value = pkg
            if (changed) {
                adSkipGuard.reset()
                youtubeAdRetries = 0
                adMenuSignature = null
                adReportPendingUntil = 0L
                adReportSignature = null
            }
        }
        if (changed) {
            cancelAutoSkip()
            if (profile != null && (::shareFlow.isInitialized && !shareFlow.isActive)) {
                scheduleAutoSkip(700L)
            }
        }
    }

    private fun refreshImePackages() {
        imePackages = runCatching {
            val set = HashSet<String>()
            val default = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            default?.substringBefore('/')?.takeIf { it.isNotBlank() }?.let { set.add(it) }
            getSystemService(InputMethodManager::class.java)
                ?.enabledInputMethodList
                ?.forEach { set.add(it.packageName) }
            set
        }.getOrDefault(emptySet())
    }

    private fun refreshScreenMetrics() {
        val dm = resources.displayMetrics
        screenW = dm.widthPixels
        screenH = dm.heightPixels
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val bounds = getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds
                if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                    screenW = bounds.width()
                    screenH = bounds.height()
                }
            }
        }
    }

    // ----------------------------------------------------------- window tree

    /** The active window first, then other app windows from top to bottom. */
    fun candidateRoots(): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>(4)
        val seen = HashSet<Int>()

        fun add(root: AccessibilityNodeInfo?) {
            if (root == null) return
            val pkg = root.packageName?.toString() ?: return
            if (pkg == packageName || AppProfiles.isSystemChrome(pkg)) return
            if (seen.add(root.windowId)) out.add(root)
        }

        add(rootInActiveWindow)
        val allWindows = runCatching { windows }.getOrNull().orEmpty()
        allWindows.sortedByDescending { it.layer }.forEach { window ->
            if (window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) return@forEach
            add(runCatching { window.root }.getOrNull())
        }
        return out
    }

    fun findRootForPackage(pkg: String?): AccessibilityNodeInfo? {
        if (pkg == null) return null
        val active = rootInActiveWindow
        if (active?.packageName?.toString() == pkg) return active
        val allWindows = runCatching { windows }.getOrNull().orEmpty()
        for (window in allWindows.sortedByDescending { it.layer }) {
            if (window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue
            val root = runCatching { window.root }.getOrNull() ?: continue
            if (root.packageName?.toString() == pkg) return root
        }
        return null
    }

    /** All labeled nodes from every window that belongs to the app. */
    private fun appEntries(pkg: String?): List<LabeledNode> {
        if (pkg == null) return emptyList()
        val out = ArrayList<LabeledNode>()
        val seen = HashSet<String>()
        for (root in candidateRoots()) {
            if (root.packageName?.toString() != pkg) continue
            for (entry in UiNodes.collectLabeled(root, screenW, screenH)) {
                val key = "${entry.normalized}|${entry.bounds.centerX() / 6}|${entry.bounds.centerY() / 6}"
                if (seen.add(key)) out.add(entry)
            }
        }
        return out
    }

    // -------------------------------------------------------------- gestures

    fun tap(x: Float, y: Float): Boolean {
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + 1.5f, y)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 42L))
            .build()
        return runCatching { dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }

    /** Finger moves up: the next reel, or further down a list. */
    private fun swipeUp(durationMs: Long = SWIPE_MS, fromY: Float = 0.73f, toY: Float = 0.28f): Boolean {
        return swipe(0.5f, fromY, toY, durationMs)
    }

    /** Finger moves down: the previous reel. */
    private fun swipeDown(durationMs: Long = SWIPE_MS): Boolean {
        return swipe(0.5f, 0.30f, 0.74f, durationMs)
    }

    private fun swipe(xFraction: Float, fromY: Float, toY: Float, durationMs: Long): Boolean {
        val path = Path().apply {
            moveTo(screenW * xFraction, screenH * fromY)
            lineTo(screenW * xFraction, screenH * toY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs))
            .build()
        return runCatching { dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }

    private fun doubleTapCenter(): Boolean {
        val x = screenW * 0.5f
        val y = screenH * 0.45f
        val first = Path().apply {
            moveTo(x, y)
            lineTo(x + 1.5f, y)
        }
        val second = Path().apply {
            moveTo(x, y)
            lineTo(x + 1.5f, y)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(first, 0L, 42L))
            .addStroke(GestureDescription.StrokeDescription(second, 105L, 42L))
            .build()
        return runCatching { dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }

    fun clickNode(node: AccessibilityNodeInfo): Boolean {
        val target = UiNodes.clickableAncestor(node) ?: node
        if (runCatching { target.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)) {
            return true
        }
        val bounds = Rect()
        target.getBoundsInScreen(bounds)
        if (bounds.width() > 0 && bounds.height() > 0) {
            return tap(bounds.exactCenterX(), bounds.exactCenterY())
        }
        return false
    }

    // --------------------------------------------------------- voice actions

    /** Runs a feed command from the voice service. Safe to call on the main thread only. */
    fun executeVoiceCommand(command: VoiceCommand) {
        if (!ScrollSayState.inSupportedApp.value) {
            fail("Open Instagram, YouTube or TikTok first.")
            return
        }
        val pkg = ScrollSayState.foregroundPackage.value
        val profile = AppProfiles.forPackage(pkg)
        if (profile == null) {
            fail("Open Instagram, YouTube or TikTok first.")
            return
        }
        val root = findRootForPackage(pkg)
        if (root == null) {
            fail("I can't see the screen right now.")
            return
        }

        cancelAutoSkip()
        lastManualActionAt = SystemClock.uptimeMillis()

        when (command) {
            is VoiceCommand.ScrollNext -> scrollReels(previous = false, times = command.times)
            is VoiceCommand.ScrollPrevious -> scrollReels(previous = true, times = command.times)
            VoiceCommand.OpenComments -> openComments(root, profile)
            VoiceCommand.WriteComment -> writeComment(profile)
            VoiceCommand.Reply -> replyToComment(profile)
            VoiceCommand.OpenReplies -> openReplies(profile)
            is VoiceCommand.ScrollComments -> scrollComments(command.up, command.times)
            VoiceCommand.Like -> likeCurrent(root, profile)
            VoiceCommand.Unlike -> unlikeCurrent(root, profile)
            VoiceCommand.Save -> saveCurrent(root, profile)
            VoiceCommand.Unsave -> unsaveCurrent(root, profile)
            VoiceCommand.Repost -> repostCurrent(root, profile)
            VoiceCommand.UndoRepost -> undoRepostCurrent(root, profile)
            VoiceCommand.Share -> openShare(root, profile)
            VoiceCommand.Cancel -> Unit
            is VoiceCommand.Custom -> runCustomCommand(command)
        }
    }

    private fun runCustomCommand(wrapped: VoiceCommand.Custom) {
        val custom = wrapped.command
        if (custom.action == CustomAction.TAP_TEXT) {
            tapLabel(custom.target, custom.phrase)
            return
        }
        val synthetic = when (custom.action) {
            CustomAction.NEXT -> VoiceCommand.ScrollNext(custom.repeat)
            CustomAction.PREVIOUS -> VoiceCommand.ScrollPrevious(custom.repeat)
            CustomAction.LIKE -> VoiceCommand.Like
            CustomAction.UNLIKE -> VoiceCommand.Unlike
            CustomAction.SAVE -> VoiceCommand.Save
            CustomAction.UNSAVE -> VoiceCommand.Unsave
            CustomAction.REPOST -> VoiceCommand.Repost
            CustomAction.UNDO_REPOST -> VoiceCommand.UndoRepost
            CustomAction.COMMENTS -> VoiceCommand.OpenComments
            CustomAction.REPLY -> VoiceCommand.Reply
            CustomAction.OPEN_REPLIES -> VoiceCommand.OpenReplies
            CustomAction.SHARE -> VoiceCommand.Share
            CustomAction.SCROLL_COMMENTS_UP -> VoiceCommand.ScrollComments(up = true, times = custom.repeat)
            CustomAction.SCROLL_COMMENTS_DOWN -> VoiceCommand.ScrollComments(up = false, times = custom.repeat)
            CustomAction.TAP_TEXT -> return
        }
        ScrollSayState.addLog(LogKind.CUSTOM, "“${custom.phrase}” ran ${custom.action.label}")
        executeSynthetic(synthetic)
    }

    private fun executeSynthetic(command: VoiceCommand) {
        val pkg = ScrollSayState.foregroundPackage.value
        val profile = AppProfiles.forPackage(pkg) ?: return
        val root = findRootForPackage(pkg) ?: return
        when (command) {
            is VoiceCommand.ScrollNext -> scrollReels(previous = false, times = command.times)
            is VoiceCommand.ScrollPrevious -> scrollReels(previous = true, times = command.times)
            VoiceCommand.OpenComments -> openComments(root, profile)
            VoiceCommand.WriteComment -> writeComment(profile)
            VoiceCommand.Reply -> replyToComment(profile)
            VoiceCommand.OpenReplies -> openReplies(profile)
            is VoiceCommand.ScrollComments -> scrollComments(command.up, command.times)
            VoiceCommand.Like -> likeCurrent(root, profile)
            VoiceCommand.Unlike -> unlikeCurrent(root, profile)
            VoiceCommand.Save -> saveCurrent(root, profile)
            VoiceCommand.Unsave -> unsaveCurrent(root, profile)
            VoiceCommand.Repost -> repostCurrent(root, profile)
            VoiceCommand.UndoRepost -> undoRepostCurrent(root, profile)
            VoiceCommand.Share -> openShare(root, profile)
            VoiceCommand.Cancel -> Unit
            is VoiceCommand.Custom -> runCustomCommand(command)
        }
    }

    private fun scrollReels(previous: Boolean, times: Int) {
        val count = times.coerceIn(1, 10)
        val root = findRootForPackage(ScrollSayState.foregroundPackage.value)
        val hasPanel = root != null && UiNodes.findEditable(root, screenW, screenH) != null
        val begin = {
            repeatSwipe(up = !previous, times = count, fromY = 0.73f, toY = 0.28f)
            val label = when {
                count > 1 && previous -> "PREVIOUS x$count"
                count > 1 -> "NEXT x$count"
                previous -> "PREVIOUS REEL"
                else -> "NEXT REEL"
            }
            val detail = when {
                count > 1 && previous -> "Moved back $count reels."
                count > 1 -> "Moved ahead $count reels."
                previous -> "Went back one reel."
                else -> "Swiped to the next one."
            }
            ScrollSayState.note(label, detail)
            ScrollSayState.addLog(LogKind.SCROLL, if (previous) "Previous reel${if (count > 1) " x$count" else ""}" else "Next reel${if (count > 1) " x$count" else ""}")
            scheduleAutoSkip(700L + count * SWIPE_STEP_MS)
        }
        if (hasPanel) {
            // A comment sheet or keyboard is open. Close it, then move on.
            performGlobalAction(GLOBAL_ACTION_BACK)
            handler.postDelayed({
                if (!ScrollSayState.inSupportedApp.value || shareFlow.isActive) return@postDelayed
                lastManualActionAt = SystemClock.uptimeMillis()
                begin()
            }, 300L)
        } else {
            begin()
        }
    }

    private fun repeatSwipe(up: Boolean, times: Int, fromY: Float, toY: Float) {
        val count = times.coerceIn(1, 10)
        for (i in 0 until count) {
            handler.postDelayed({
                if (!ScrollSayState.inSupportedApp.value || shareFlow.isActive) return@postDelayed
                if (up) swipeUp(fromY = fromY, toY = toY) else swipe(0.5f, fromY = toY, toY = fromY, durationMs = SWIPE_MS)
            }, i * SWIPE_STEP_MS)
        }
    }

    private fun scrollComments(up: Boolean, times: Int) {
        val root = findRootForPackage(ScrollSayState.foregroundPackage.value)
        if (root == null || UiNodes.findEditable(root, screenW, screenH) == null) {
            fail("Open the comments first, then say scroll comments.")
            return
        }
        val count = times.coerceIn(1, 10)
        repeatSwipe(up = up, times = count, fromY = 0.80f, toY = 0.34f)
        ScrollSayState.note(
            if (up) "COMMENTS UP" else "COMMENTS DOWN",
            if (count > 1) "Moved $count pages." else if (up) "Further down the comments." else "Back up the comments.",
        )
        ScrollSayState.addLog(LogKind.COMMENTS, if (up) "Scrolled comments up" else "Scrolled comments down")
        scheduleAutoSkip(900L + count * SWIPE_STEP_MS)
    }

    private fun openComments(root: AccessibilityNodeInfo, profile: AppProfile) {
        if (UiNodes.findEditable(root, screenW, screenH) != null) {
            // Comments are already open. Saying "comments" again starts a comment.
            // This also covers "comment" being heard as "comments" the first time.
            writeComment(profile)
            return
        }
        if (!clickCommentsButton(profile)) return
        scheduleAutoSkip(900L)
    }

    private fun clickCommentsButton(profile: AppProfile): Boolean {
        val pkg = ScrollSayState.foregroundPackage.value
        val entries = appEntries(pkg)
        val match = UiNodes.findBest(
            entries = entries,
            rules = profile.commentRules,
            screenW = screenW,
            screenH = screenH,
            preferRightRail = true,
        )
        val target = match?.clickTarget
        if (target == null) {
            fail("I couldn't find the comments button.")
            return false
        }
        if (!clickNode(target)) {
            fail("I couldn't open comments.")
            return false
        }
        ScrollSayState.note("COMMENTS", "Opening the comments.")
        ScrollSayState.addLog(LogKind.COMMENTS, "Opened comments")
        return true
    }

    /** Clicks comments when needed, then waits for the comment field to appear. */
    private fun runInComments(attempt: Int, profile: AppProfile, whenOpen: () -> Unit) {
        if (!ScrollSayState.inSupportedApp.value) {
            fail("Open Instagram, YouTube or TikTok first.")
            return
        }
        val root = findRootForPackage(ScrollSayState.foregroundPackage.value)
        val field = root?.let { UiNodes.findEditable(it, screenW, screenH) }
        if (field != null) {
            whenOpen()
            return
        }
        if (attempt == 0) {
            if (!clickCommentsButton(profile)) return
            handler.postDelayed({
                if (!shareFlow.isActive) runInComments(1, profile, whenOpen)
            }, 360L)
            return
        }
        if (attempt >= 10) {
            fail("I couldn't open the comments.")
            return
        }
        handler.postDelayed({
            if (!shareFlow.isActive) runInComments(attempt + 1, profile, whenOpen)
        }, 280L)
    }

    private fun writeComment(profile: AppProfile) {
        if (shareFlow.isActive) return
        runInComments(0, profile) {
            ScrollSayState.addLog(LogKind.COMMENT, "Comment box opened")
            shareFlow.beginComposer(ShareFlow.ComposeKind.COMMENT, "comment")
        }
    }

    private fun findReplyTarget(profile: AppProfile): LabeledNode? {
        val entries = appEntries(ScrollSayState.foregroundPackage.value)
        val region = Rect(0, (screenH * 0.22f).toInt(), screenW, (screenH * 0.97f).toInt())
        return UiNodes.findBest(
            entries = entries,
            rules = profile.replyRules,
            screenW = screenW,
            screenH = screenH,
            region = region,
            requireClickable = true,
        )
    }

    private fun replyToComment(profile: AppProfile) {
        if (shareFlow.isActive) return
        runInComments(0, profile) {
            val target = findReplyTarget(profile)?.clickTarget
            if (target == null) {
                fail("I couldn't find a Reply button. Open a comment thread first.")
                return@runInComments
            }
            if (!clickNode(target)) {
                fail("I couldn't open the reply box.")
                return@runInComments
            }
            ScrollSayState.addLog(LogKind.REPLY, "Reply box opened")
            shareFlow.beginComposer(ShareFlow.ComposeKind.REPLY, "reply")
        }
    }

    private fun openReplies(profile: AppProfile) {
        runInComments(0, profile) {
            val entries = appEntries(ScrollSayState.foregroundPackage.value)
            val target = UiNodes.findBest(
                entries = entries,
                rules = profile.repliesRules,
                screenW = screenW,
                screenH = screenH,
                region = Rect(0, (screenH * 0.18f).toInt(), screenW, screenH),
                requireClickable = true,
                preferRightRail = false,
            )?.clickTarget
            if (target == null) {
                fail("No reply thread is visible. Scroll the comments and try again.")
                return@runInComments
            }
            clickNode(target)
            ScrollSayState.note("REPLIES", "Opening the reply thread.")
            ScrollSayState.addLog(LogKind.COMMENTS, "Opened replies")
            scheduleAutoSkip(900L)
        }
    }

    private fun textBoxOpen(): Boolean {
        val root = findRootForPackage(ScrollSayState.foregroundPackage.value) ?: return false
        return UiNodes.findEditable(root, screenW, screenH) != null
    }

    private fun likeCurrent(root: AccessibilityNodeInfo, profile: AppProfile) {
        if (textBoxOpen()) {
            fail("Close the text box first, then try again.")
            return
        }
        val entries = appEntries(ScrollSayState.foregroundPackage.value)
        val liked = UiNodes.findBest(
            entries = entries,
            rules = profile.likedRules,
            screenW = screenW,
            screenH = screenH,
            preferRightRail = true,
        )
        if (liked?.clickTarget != null) {
            ScrollSayState.note("ALREADY LIKED", "This one is already liked.")
            ScrollSayState.addLog(LogKind.LIKE, "Already liked")
            scheduleAutoSkip(800L)
            return
        }

        val like = UiNodes.findBest(
            entries = entries,
            rules = profile.likeRules,
            screenW = screenW,
            screenH = screenH,
            preferRightRail = true,
        )
        val target = like?.clickTarget
        if (target != null) {
            clickNode(target)
            ScrollSayState.note("LIKED", "Liked this reel.")
            ScrollSayState.addLog(LogKind.LIKE, "Liked a reel")
            scheduleAutoSkip(800L)
            return
        }

        if (profile.allowDoubleTapLikeFallback) {
            doubleTapCenter()
            ScrollSayState.note("LIKED", "Double tap sent.")
            ScrollSayState.addLog(LogKind.LIKE, "Liked with a double tap")
            scheduleAutoSkip(800L)
        } else {
            fail("I couldn't find the like button.")
        }
    }

    private fun unlikeCurrent(root: AccessibilityNodeInfo, profile: AppProfile) {
        if (textBoxOpen()) {
            fail("Close the text box first, then try again.")
            return
        }
        val entries = appEntries(ScrollSayState.foregroundPackage.value)
        val liked = UiNodes.findBest(
            entries = entries,
            rules = profile.likedRules,
            screenW = screenW,
            screenH = screenH,
            preferRightRail = true,
        )
        val target = liked?.clickTarget
        if (target == null) {
            val like = UiNodes.findBest(
                entries = entries,
                rules = profile.likeRules,
                screenW = screenW,
                screenH = screenH,
                preferRightRail = true,
            )
            if (like?.clickTarget != null) {
                ScrollSayState.note("NOT LIKED", "This one is not liked yet.")
                ScrollSayState.addLog(LogKind.UNLIKE, "Not liked")
            } else {
                fail("I couldn't find the unlike button.")
            }
            scheduleAutoSkip(800L)
            return
        }
        clickNode(target)
        ScrollSayState.note("UNLIKED", "Removed the like.")
        ScrollSayState.addLog(LogKind.UNLIKE, "Removed a like")
        scheduleAutoSkip(800L)
    }

    private fun saveCurrent(root: AccessibilityNodeInfo, profile: AppProfile) {
        if (textBoxOpen()) {
            fail("Close the text box first, then try again.")
            return
        }
        if (profile.saveRules.isEmpty()) {
            fail("Saving is not available in this app.")
            return
        }
        val entries = appEntries(ScrollSayState.foregroundPackage.value)
        val saved = UiNodes.findBest(
            entries = entries,
            rules = profile.savedRules,
            screenW = screenW,
            screenH = screenH,
            preferRightRail = true,
        )
        if (saved?.clickTarget != null) {
            ScrollSayState.note("ALREADY SAVED", "This one is already saved.")
            ScrollSayState.addLog(LogKind.SAVE, "Already saved")
            scheduleAutoSkip(800L)
            return
        }
        val target = UiNodes.findBest(
            entries = entries,
            rules = profile.saveRules,
            screenW = screenW,
            screenH = screenH,
            preferRightRail = true,
        )?.clickTarget
        if (target == null) {
            fail("I couldn't find the save button.")
            return
        }
        clickNode(target)
        ScrollSayState.note("SAVED", "Saved this reel.")
        ScrollSayState.addLog(LogKind.SAVE, "Saved a reel")
        scheduleAutoSkip(900L)
    }

    private fun unsaveCurrent(root: AccessibilityNodeInfo, profile: AppProfile) {
        if (textBoxOpen()) {
            fail("Close the text box first, then try again.")
            return
        }
        val entries = appEntries(ScrollSayState.foregroundPackage.value)
        val saved = UiNodes.findBest(
            entries = entries,
            rules = profile.savedRules,
            screenW = screenW,
            screenH = screenH,
            preferRightRail = true,
        )
        val target = saved?.clickTarget
        if (target == null) {
            ScrollSayState.note("NOT SAVED", "This one is not saved.")
            ScrollSayState.addLog(LogKind.SAVE, "Not saved")
            scheduleAutoSkip(800L)
            return
        }
        clickNode(target)
        ScrollSayState.note("UNSAVED", "Removed from saved.")
        ScrollSayState.addLog(LogKind.SAVE, "Removed from saved")
        scheduleAutoSkip(800L)
    }

    private fun repostCurrent(root: AccessibilityNodeInfo, profile: AppProfile) {
        if (textBoxOpen()) {
            fail("Close the text box first, then try again.")
            return
        }
        if (profile.repostRules.isEmpty()) {
            fail("Repost is not available in this app.")
            return
        }
        val entries = appEntries(ScrollSayState.foregroundPackage.value)
        val reposted = UiNodes.findBest(
            entries = entries,
            rules = profile.repostedRules,
            screenW = screenW,
            screenH = screenH,
            preferRightRail = true,
        )
        if (reposted?.clickTarget != null) {
            ScrollSayState.note("ALREADY REPOSTED", "This one is already reposted.")
            ScrollSayState.addLog(LogKind.REPOST, "Already reposted")
            scheduleAutoSkip(800L)
            return
        }
        val target = UiNodes.findBest(
            entries = entries,
            rules = profile.repostRules,
            screenW = screenW,
            screenH = screenH,
            preferRightRail = true,
        )?.clickTarget
        if (target == null) {
            fail("I couldn't find the repost button.")
            return
        }
        clickNode(target)
        ScrollSayState.note("REPOSTED", "Reposted this reel.")
        ScrollSayState.addLog(LogKind.REPOST, "Reposted a reel")
        scheduleAutoSkip(900L)
    }

    private fun undoRepostCurrent(root: AccessibilityNodeInfo, profile: AppProfile) {
        if (textBoxOpen()) {
            fail("Close the text box first, then try again.")
            return
        }
        if (profile.repostRules.isEmpty()) {
            fail("Repost is not available in this app.")
            return
        }
        val entries = appEntries(ScrollSayState.foregroundPackage.value)
        val reposted = UiNodes.findBest(
            entries = entries,
            rules = profile.repostedRules,
            screenW = screenW,
            screenH = screenH,
            preferRightRail = true,
        )
        val target = reposted?.clickTarget
        if (target == null) {
            ScrollSayState.note("NOT REPOSTED", "This one is not reposted.")
            ScrollSayState.addLog(LogKind.REPOST, "Not reposted")
            scheduleAutoSkip(800L)
            return
        }
        clickNode(target)
        ScrollSayState.note("REPOST REMOVED", "Removed your repost.")
        ScrollSayState.addLog(LogKind.REPOST, "Removed a repost")
        scheduleAutoSkip(800L)
    }

    private fun tapLabel(targetText: String, phrase: String) {
        if (textBoxOpen()) {
            fail("Close the text box first, then try again.")
            return
        }
        val entries = appEntries(ScrollSayState.foregroundPackage.value)
        val rules = listOf(
            LabelRule(targetText, MatchMode.EXACT),
            LabelRule(targetText, MatchMode.PREFIX),
            LabelRule(targetText, MatchMode.CONTAINS),
        )
        val target = UiNodes.findBest(
            entries = entries,
            rules = rules,
            screenW = screenW,
            screenH = screenH,
        )?.clickTarget
        if (target == null) {
            fail("I couldn't find a button named “$targetText”.")
            return
        }
        clickNode(target)
        ScrollSayState.note("TAPPED", "“$phrase” tapped $targetText.")
        ScrollSayState.addLog(LogKind.CUSTOM, "“$phrase” tapped $targetText")
        scheduleAutoSkip(900L)
    }

    private fun openShare(root: AccessibilityNodeInfo, profile: AppProfile) {
        if (!OverlayController.isAllowed(this)) {
            fail("Allow display over other apps to use numbered sharing.")
            return
        }
        if (textBoxOpen()) {
            fail("Close the text box first, then try again.")
            return
        }
        val entries = appEntries(ScrollSayState.foregroundPackage.value)
        val match = UiNodes.findBest(
            entries = entries,
            rules = profile.shareRules,
            screenW = screenW,
            screenH = screenH,
            preferRightRail = true,
        )
        val target = match?.clickTarget
        if (target == null) {
            fail("I couldn't find the share button.")
            return
        }
        if (!clickNode(target)) {
            fail("I couldn't open the share sheet.")
            return
        }
        ScrollSayState.addLog(LogKind.SHARE, "Share sheet opened")
        shareFlow.begin()
    }

    private fun fail(message: String) {
        ScrollSayState.note("OOPS", message)
        ScrollSayState.addLog(LogKind.ERROR, message)
        VoiceFeedback.speak(message)
        if (ScrollSayState.inSupportedApp.value && !shareFlow.isActive) {
            scheduleAutoSkip(1_100L)
        }
    }

    /** Called by the voice service for every result while a flow is active. */
    fun onShareSpeech(raw: String, isFinal: Boolean) {
        if (::shareFlow.isInitialized) shareFlow.onSpeech(raw, isFinal)
    }

    fun onShareFlowEnded() {
        if (ScrollSayState.inSupportedApp.value && ScrollSayState.settings.value.autoSkipAds) {
            scheduleAutoSkip(700L)
        }
    }

    /** Called when voice control is stopped from the notification during a flow. */
    fun abortShareFlow() {
        if (::shareFlow.isInitialized && shareFlow.isActive) {
            shareFlow.abort()
            ScrollSayState.addLog(LogKind.SHARE, "Flow cancelled")
        }
    }

    // ------------------------------------------------------------- auto-skip

    private fun cancelAutoSkip() {
        autoSkipScheduled = false
        handler.removeCallbacks(autoSkipRunnable)
    }

    private fun scheduleAutoSkip(delayMs: Long) {
        if (autoSkipScheduled) return
        if (!ScrollSayState.settings.value.autoSkipAds) return
        if (!ScrollSayState.inSupportedApp.value) return
        if (::shareFlow.isInitialized && shareFlow.isActive) return
        autoSkipScheduled = true
        handler.postDelayed(autoSkipRunnable, delayMs.coerceAtLeast(0L))
    }

    private fun evaluateAutoSkip() {
        autoSkipScheduled = false
        if (!ScrollSayState.settings.value.autoSkipAds) return
        if (!ScrollSayState.inSupportedApp.value) return
        if (::shareFlow.isInitialized && shareFlow.isActive) return

        val now = SystemClock.uptimeMillis()
        val sinceManual = now - lastManualActionAt
        if (lastManualActionAt > 0L && sinceManual < MANUAL_GRACE_MS) {
            scheduleAutoSkip(MANUAL_GRACE_MS - sinceManual)
            return
        }

        val pkg = ScrollSayState.foregroundPackage.value ?: return
        val profile = AppProfiles.forPackage(pkg) ?: return
        val root = findRootForPackage(pkg) ?: return

        // Never swipe or tap while a text field is open (comments, search, a composer).
        if (UiNodes.findEditable(root, screenW, screenH) != null) {
            youtubeAdRetries = 0
            adMenuSignature = null
            adReportPendingUntil = 0L
            return
        }

        val entries = appEntries(pkg)
        val fullScreen = Rect(0, 0, screenW, screenH)

        // A report confirmation dialog can appear after "Report ad" is chosen.
        if (adReportPendingUntil > now) {
            val confirm = UiNodes.findBest(
                entries = entries,
                rules = listOf(
                    LabelRule("report", MatchMode.EXACT),
                    LabelRule("submit", MatchMode.EXACT),
                    LabelRule("report ad", MatchMode.PREFIX),
                    LabelRule("submit report", MatchMode.PREFIX),
                    LabelRule("done", MatchMode.EXACT),
                ),
                screenW = screenW,
                screenH = screenH,
                region = Rect(0, (screenH * 0.38f).toInt(), screenW, screenH),
                requireClickable = true,
            )
            val signature = adReportSignature ?: "report"
            if (confirm?.clickTarget != null && adSkipGuard.tryAcquire("confirm|$signature", now)) {
                clickNode(confirm!!.clickTarget!!)
                lastManualActionAt = now
                adReportPendingUntil = 0L
                adReportSignature = null
                adMenuSignature = null
                logAdSkip(profile, "Reported an ad")
                scheduleAutoSkip(1_500L)
                return
            }
            if (confirm == null) {
                // Still waiting for the dialog, or the first tap already reported it.
                scheduleAutoSkip(500L)
                return
            }
        } else {
            adReportPendingUntil = 0L
        }

        val adRegion = Rect(0, 0, screenW, (screenH * 0.70f).toInt())
        val ad = UiNodes.findBest(
            entries = entries,
            rules = profile.adRules,
            screenW = screenW,
            screenH = screenH,
            region = adRegion,
            requireClickable = false,
        )
        if (ad == null) {
            youtubeAdRetries = 0
            adMenuSignature = null
            return
        }

        val signature = ad.normalized + "|" + UiNodes.contentSignature(entries, screenH)

        // 1. A ready Skip button (usually YouTube).
        val skip = UiNodes.findBest(
            entries = entries,
            rules = profile.skipAdRules,
            screenW = screenW,
            screenH = screenH,
            region = fullScreen,
        )
        val skipTarget = skip?.clickTarget
        if (skipTarget != null) {
            if (adSkipGuard.tryAcquire("skip|$signature", now)) {
                clickNode(skipTarget)
                lastManualActionAt = now
                adMenuSignature = null
                logAdSkip(profile, "Skipped an ad")
                scheduleAutoSkip(1_100L)
            }
            return
        }

        // 2. A visible Not interested / Hide ad action (often already open).
        val hide = UiNodes.findBest(
            entries = entries,
            rules = profile.hideAdRules,
            screenW = screenW,
            screenH = screenH,
            region = fullScreen,
        )
        val hideTarget = hide?.clickTarget
        if (hideTarget != null) {
            if (adSkipGuard.tryAcquire("hide|$signature", now)) {
                clickNode(hideTarget)
                lastManualActionAt = now
                adMenuSignature = null
                logAdSkip(profile, "Hid an ad")
                scheduleAutoSkip(1_300L)
            }
            return
        }

        // 3. If the ad's menu was opened, choose Report when no Hide is offered.
        if (profile.id != "youtube" && ScrollSayState.settings.value.aggressiveAdBlock) {
            val menuOpen = adMenuSignature == signature && now - adMenuOpenedAt < AD_MENU_WAIT_MS
            if (menuOpen) {
                val report = UiNodes.findBest(
                    entries = entries,
                    rules = profile.reportAdRules,
                    screenW = screenW,
                    screenH = screenH,
                    region = fullScreen,
                )
                val reportTarget = report?.clickTarget
                if (reportTarget != null) {
                    if (adSkipGuard.tryAcquire("report|$signature", now)) {
                        clickNode(reportTarget)
                        lastManualActionAt = now
                        adMenuSignature = null
                        adReportSignature = signature
                        adReportPendingUntil = now + AD_REPORT_CONFIRM_MS
                        ScrollSayState.addLog(LogKind.AD, "Opened an ad report")
                        scheduleAutoSkip(420L)
                    }
                    return
                }
            }
        }

        // 4. On a short-video feed, move past the ad with a swipe.
        if (isShortFeed(profile, entries)) {
            youtubeAdRetries = 0
            adMenuSignature = null
            if (adSkipGuard.tryAcquire(signature, now)) {
                val delay = if (profile.id == "instagram") SWIPE_MS.toLong() + 40L else SWIPE_MS.toLong() + 80L
                swipeUp(durationMs = delay)
                lastManualActionAt = now
                logAdSkip(profile, "Skipped past an ad")
                scheduleAutoSkip(1_500L)
            }
            return
        }

        // A long YouTube ad waits for its Skip button instead of scrolling the page.
        if (profile.id == "youtube") {
            youtubeAdRetries++
            if (youtubeAdRetries <= MAX_YOUTUBE_AD_RETRIES) scheduleAutoSkip(1_400L)
            return
        }

        // 5. A home-page or feed ad is not full screen. Use its menu to hide or report it.
        if (ScrollSayState.settings.value.aggressiveAdBlock) {
            if (adMenuSignature == signature && now - adMenuOpenedAt < AD_MENU_WAIT_MS) {
                // The menu is still opening or did not show a usable action.
                scheduleAutoSkip(380L)
                return
            }
            val more = findMoreButton(entries, profile, ad, now)
            if (more != null && adSkipGuard.tryAcquire("menu|$signature", now)) {
                clickNode(more)
                lastManualActionAt = now
                adMenuSignature = signature
                adMenuOpenedAt = now
                ScrollSayState.addLog(LogKind.AD, "Opened the ad menu")
                scheduleAutoSkip(420L)
                return
            }
        }

        // Last resort: scroll the feed past the ad.
        youtubeAdRetries = 0
        if (adSkipGuard.tryAcquire(signature, now)) {
            swipeUp(durationMs = SWIPE_MS + 30L)
            lastManualActionAt = now
            adMenuSignature = null
            logAdSkip(profile, "Skipped past a feed ad")
            scheduleAutoSkip(1_500L)
        }
    }

    private fun findMoreButton(
        entries: List<LabeledNode>,
        profile: AppProfile,
        ad: LabeledNode,
        now: Long,
    ): AccessibilityNodeInfo? {
        val pad = 520f * density
        val cardTop = (ad.bounds.top - pad).coerceAtLeast(0f)
        val cardBottom = (ad.bounds.bottom + pad).coerceAtMost(screenH.toFloat())
        var best: LabeledNode? = null
        var bestScore = Int.MIN_VALUE
        for (entry in entries) {
            val target = entry.clickTarget ?: continue
            if (!target.isEnabled || !target.isVisibleToUser) continue
            if (entry.bounds.exactCenterY() < cardTop || entry.bounds.exactCenterY() > cardBottom) continue
            val ruleScore = UiNodes.ruleScore(entry.normalized, profile.moreRules) ?: continue
            val dx = abs(entry.bounds.exactCenterX() - ad.bounds.exactCenterX())
            val dy = abs(entry.bounds.exactCenterY() - ad.bounds.exactCenterY())
            var score = ruleScore - (dy / 14f).toInt() - (dx / 40f).toInt()
            if (entry.bounds.exactCenterX() > screenW * 0.72f) score += 12
            if (score > bestScore) {
                bestScore = score
                best = entry
            }
        }
        return best?.clickTarget
    }

    private fun isShortFeed(profile: AppProfile, entries: List<LabeledNode>): Boolean {
        return when (profile.id) {
            "tiktok" -> true
            "youtube" -> UiNodes.looksLikeYouTubeShorts(entries, screenH)
            "instagram" -> {
                // Bias toward treating Instagram as Reels. Opening an ad menu on a Reel
                // would be wrong, while a swipe on the home feed still moves past an ad.
                var rightRail = 0
                var bottomActionRow = 0
                for (entry in entries) {
                    val hit = UiNodes.ruleScore(entry.normalized, profile.likeRules) != null ||
                        UiNodes.ruleScore(entry.normalized, profile.likedRules) != null ||
                        UiNodes.ruleScore(entry.normalized, profile.commentRules) != null ||
                        UiNodes.ruleScore(entry.normalized, profile.shareRules) != null ||
                        UiNodes.ruleScore(entry.normalized, profile.saveRules) != null
                    if (!hit) continue
                    val cx = entry.bounds.exactCenterX()
                    val cy = entry.bounds.exactCenterY()
                    if (cx > screenW * 0.72f && cy in (screenH * 0.2f)..(screenH * 0.92f)) rightRail++
                    if (cx in (screenW * 0.04f)..(screenW * 0.55f) && cy > screenH * 0.55f) bottomActionRow++
                }
                if (rightRail >= 2) true else !(rightRail == 0 && bottomActionRow >= 2)
            }

            else -> false
        }
    }

    private fun logAdSkip(profile: AppProfile, message: String) {
        val now = SystemClock.uptimeMillis()
        while (adBlockTimes.isNotEmpty() && now - adBlockTimes.peekFirst() > 120_000L) {
            adBlockTimes.pollFirst()
        }
        adBlockTimes.addLast(now)
        val count = adBlockTimes.size
        val suffix = if (count >= 3) " ($count ads in 2 min)" else ""
        ScrollSayState.addLog(LogKind.AD, "$message$suffix")
        ScrollSayState.note(
            "AD BLOCKED",
            "${profile.displayName} - $message$suffix".replaceFirstChar { it.lowercase() },
        )
    }
}
