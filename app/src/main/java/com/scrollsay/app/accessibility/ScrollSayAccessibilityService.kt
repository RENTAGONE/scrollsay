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
import com.scrollsay.app.core.LogKind
import com.scrollsay.app.core.ScrollSayState
import com.scrollsay.app.core.VoiceMode
import com.scrollsay.app.overlay.OverlayController
import com.scrollsay.app.voice.VoiceCommand
import com.scrollsay.app.voice.VoiceCommandService
import com.scrollsay.app.voice.VoiceFeedback

/**
 * Reads the foreground app's accessibility tree, performs gestures, runs
 * auto-skip, and owns the share flow. It never acts outside the profiles in
 * [AppProfiles] (plus the share flow that the user starts by voice).
 */
class ScrollSayAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile
        var instance: ScrollSayAccessibilityService? = null
            private set

        private const val MANUAL_GRACE_MS = 800L
        private const val MAX_YOUTUBE_AD_RETRIES = 8
    }

    private val handler = Handler(Looper.getMainLooper())
    private val adSkipGuard = AdSkipGuard()
    private lateinit var shareFlow: ShareFlow

    private var autoSkipScheduled = false
    private var lastManualActionAt = 0L
    private var youtubeAdRetries = 0
    private var imePackages: Set<String> = emptySet()
    private var cleanedUp = false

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
        }, 250L)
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
            -> scheduleAutoSkip(450L)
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
            }
        }
        if (changed) {
            cancelAutoSkip()
            if (profile != null && (::shareFlow.isInitialized && !shareFlow.isActive)) {
                scheduleAutoSkip(800L)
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

    // -------------------------------------------------------------- gestures

    fun tap(x: Float, y: Float): Boolean {
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + 1.5f, y)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 45L))
            .build()
        return runCatching { dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }

    fun swipeUp(): Boolean {
        val path = Path().apply {
            moveTo(screenW * 0.5f, screenH * 0.74f)
            lineTo(screenW * 0.5f, screenH * 0.27f)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 280L))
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
            .addStroke(GestureDescription.StrokeDescription(first, 0L, 45L))
            .addStroke(GestureDescription.StrokeDescription(second, 115L, 45L))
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
            VoiceCommand.Scroll -> scrollNext(root)
            VoiceCommand.OpenComments -> openComments(root, profile)
            VoiceCommand.Like -> likeCurrent(root, profile)
            VoiceCommand.Share -> openShare(root, profile)
            VoiceCommand.Cancel -> Unit
        }
    }

    private fun scrollNext(root: AccessibilityNodeInfo) {
        val hasKeyboardField = UiNodes.findEditable(root, screenW, screenH) != null
        if (hasKeyboardField) {
            // A comment sheet or keyboard is open. Close it, then move to the next reel.
            performGlobalAction(GLOBAL_ACTION_BACK)
            handler.postDelayed({
                if (!ScrollSayState.inSupportedApp.value || shareFlow.isActive) return@postDelayed
                lastManualActionAt = SystemClock.uptimeMillis()
                swipeUp()
                ScrollSayState.note("NEXT REEL", "Closed the panel and moved on.")
                ScrollSayState.addLog(LogKind.SCROLL, "Closed comments · next reel")
                scheduleAutoSkip(850L)
            }, 380L)
        } else {
            swipeUp()
            ScrollSayState.note("NEXT REEL", "Swiped to the next one.")
            ScrollSayState.addLog(LogKind.SCROLL, "Next reel")
            scheduleAutoSkip(850L)
        }
    }

    private fun openComments(root: AccessibilityNodeInfo, profile: AppProfile) {
        if (UiNodes.findEditable(root, screenW, screenH) != null) {
            fail("Close the text box first, then try again.")
            return
        }
        val entries = UiNodes.collectLabeled(root, screenW, screenH)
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
            return
        }
        clickNode(target)
        ScrollSayState.note("COMMENTS", "Opening the comments.")
        ScrollSayState.addLog(LogKind.COMMENTS, "Opened comments")
        scheduleAutoSkip(900L)
    }

    private fun likeCurrent(root: AccessibilityNodeInfo, profile: AppProfile) {
        // Do not like a comment or a DM by mistake while a text field is open.
        if (UiNodes.findEditable(root, screenW, screenH) != null) {
            fail("Close the text box first, then try again.")
            return
        }
        val entries = UiNodes.collectLabeled(root, screenW, screenH)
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
            VoiceFeedback.speak("Already liked.")
            scheduleAutoSkip(900L)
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
            scheduleAutoSkip(900L)
            return
        }

        if (profile.allowDoubleTapLikeFallback) {
            doubleTapCenter()
            ScrollSayState.note("LIKED", "Double tap sent.")
            ScrollSayState.addLog(LogKind.LIKE, "Liked with a double tap")
            scheduleAutoSkip(900L)
        } else {
            fail("I couldn't find the like button.")
        }
    }

    private fun openShare(root: AccessibilityNodeInfo, profile: AppProfile) {
        if (!OverlayController.isAllowed(this)) {
            fail("Allow display over other apps to use numbered sharing.")
            return
        }
        if (UiNodes.findEditable(root, screenW, screenH) != null) {
            fail("Close the text box first, then try again.")
            return
        }
        val entries = UiNodes.collectLabeled(root, screenW, screenH)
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
            scheduleAutoSkip(1_200L)
        }
    }

    /** Called by the voice service for every result while a share flow is active. */
    fun onShareSpeech(raw: String, isFinal: Boolean) {
        if (::shareFlow.isInitialized) shareFlow.onSpeech(raw, isFinal)
    }

    fun onShareFlowEnded() {
        if (ScrollSayState.inSupportedApp.value && ScrollSayState.settings.value.autoSkipAds) {
            scheduleAutoSkip(800L)
        }
    }

    /** Called when voice control is stopped from the notification during a share. */
    fun abortShareFlow() {
        if (::shareFlow.isInitialized && shareFlow.isActive) {
            shareFlow.abort()
            ScrollSayState.addLog(LogKind.SHARE, "Share cancelled")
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
            return
        }

        val entries = UiNodes.collectLabeled(root, screenW, screenH)
        val adRegion = Rect(0, 0, screenW, (screenH * 0.66f).toInt())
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
            return
        }

        val signature = ad.normalized + "|" + UiNodes.contentSignature(entries, screenH)
        val fullScreen = Rect(0, 0, screenW, screenH)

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
                logAdSkip(profile, "Skipped an ad")
                scheduleAutoSkip(1_200L)
            }
            return
        }

        // 2. A visible Not interested / Hide ad action.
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
                logAdSkip(profile, "Hid an ad")
                scheduleAutoSkip(1_500L)
            }
            return
        }

        // 3. Otherwise, on a short-video feed, move to the next item.
        val canScrollPast = profile.id != "youtube" ||
            UiNodes.looksLikeYouTubeShorts(entries, screenH)
        if (!canScrollPast) {
            // A long YouTube ad: wait for its Skip button instead of scrolling the page.
            youtubeAdRetries++
            if (youtubeAdRetries <= MAX_YOUTUBE_AD_RETRIES) scheduleAutoSkip(1_600L)
            return
        }
        youtubeAdRetries = 0

        if (adSkipGuard.tryAcquire(signature, now)) {
            swipeUp()
            lastManualActionAt = now
            logAdSkip(profile, "Skipped past an ad")
            scheduleAutoSkip(1_700L)
        }
    }

    private fun logAdSkip(profile: AppProfile, message: String) {
        ScrollSayState.addLog(LogKind.AD, message)
        ScrollSayState.note("AD SKIPPED", "${profile.displayName} · moving on.")
    }
}
