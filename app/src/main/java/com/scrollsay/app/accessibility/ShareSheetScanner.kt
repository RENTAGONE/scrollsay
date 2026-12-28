package com.scrollsay.app.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.scrollsay.app.voice.CommandParser
import kotlin.math.abs
import kotlin.math.roundToInt

/** A numbered choice drawn on top of a share sheet. */
data class ShareTarget(
    val index: Int,
    val label: String,
    val bounds: Rect,
)

/**
 * Finds tappable people and app rows in Android share sheets and in-app
 * "send to" sheets. It favours a stable top-to-bottom, left-to-right order so
 * "third" always means the same row while the badges are on screen.
 */
object ShareSheetScanner {
    private val EXCLUDED_LABELS = setOf(
        "copy", "copy link", "copy url", "copy text", "copy image", "copy caption",
        "share", "share post", "share reel", "share video", "cancel", "close", "back",
        "more", "more options", "search", "voice search", "people", "apps", "recent",
        "recently used", "suggested", "contacts", "favorites", "all", "edit", "delete",
        "remove", "print", "nearby", "nearby share", "quick share", "bluetooth",
        "direct share", "create group", "new group", "add to story", "add to close friends",
        "add to favorites", "like", "unlike", "comment", "comments", "follow", "following",
        "send", "send to", "share to", "share with", "share via", "menu",
        "add note", "add a note", "send separately", "send as message",
        "message", "messages", "direct", "people", "search", "suggested",
    )

    // Exact header labels such as "Send to" are excluded in EXCLUDED_LABELS.
    // Labels like "Send to Sarah" are kept, because some sheets use them for real rows.
    private val EXCLUDED_PREFIXES = listOf(
        "copy ", "add to story", "add to close friends",
        "create group", "new group", "search ", "loading",
    )

    private val STRONG_CONTEXT = listOf(
        LabelRule("send to", MatchMode.PREFIX),
        LabelRule("share to", MatchMode.PREFIX),
        LabelRule("share with", MatchMode.PREFIX),
        LabelRule("share via", MatchMode.PREFIX),
        LabelRule("copy link", MatchMode.PREFIX),
        LabelRule("create group", MatchMode.PREFIX),
        LabelRule("new group", MatchMode.PREFIX),
        LabelRule("add to story", MatchMode.PREFIX),
        LabelRule("direct share", MatchMode.PREFIX),
        LabelRule("send", MatchMode.EXACT),
        LabelRule("send separately", MatchMode.PREFIX),
        LabelRule("send as message", MatchMode.PREFIX),
        LabelRule("add note", MatchMode.PREFIX),
        LabelRule("share", MatchMode.EXACT),
        LabelRule("search", MatchMode.EXACT),
        LabelRule("search", MatchMode.PREFIX),
        LabelRule("close friends", MatchMode.PREFIX),
        LabelRule("best friends", MatchMode.PREFIX),
        LabelRule("followers", MatchMode.PREFIX),
        LabelRule("direct", MatchMode.EXACT),
        LabelRule("people", MatchMode.EXACT),
        LabelRule("suggested", MatchMode.EXACT),
        LabelRule("story", MatchMode.EXACT),
        LabelRule("your story", MatchMode.EXACT),
    )

    private val HEADER_ONLY_WORDS = setOf(
        "send", "share", "search", "people", "suggested", "story", "your story",
        "direct", "close friends", "best friends", "followers",
    )

    fun scan(
        root: AccessibilityNodeInfo?,
        screenW: Int,
        screenH: Int,
        density: Float,
    ): List<ShareTarget> {
        if (root == null) return emptyList()
        val pkg = root.packageName?.toString()
        val trustedSheet = AppProfiles.isSystemShareSheet(pkg)
        if (!trustedSheet && !hasShareContext(root, screenW, screenH)) return emptyList()

        val rows = ArrayList<Row>()
        val screen = Rect(0, 0, screenW, screenH)
        var visited = 0
        var budgetHit = false

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (budgetHit) return
            visited++
            if (visited > 1_800 || depth > 36) {
                budgetHit = true
                return
            }
            if (node.isVisibleToUser && node.isClickable && node.isEnabled) {
                val b = Rect()
                node.getBoundsInScreen(b)
                val w = b.width().toFloat()
                val h = b.height().toFloat()
                val onScreen = b.width() > 0 && b.height() > 0 && Rect.intersects(b, screen)
                val plausible = w >= 56f * density && w <= screenW * 1.01f &&
                    h >= 44f * density && h <= 214f * density &&
                    b.exactCenterY() > screenH * 0.055f &&
                    b.exactCenterY() < screenH * 0.94f &&
                    b.exactCenterX() > 0f && b.exactCenterX() < screenW
                if (onScreen && plausible) {
                    val label = extractLabel(node)
                    if (label != null && acceptLabel(label)) {
                        rows.add(Row(label, b))
                    }
                }
            }
            val count = node.childCount
            for (i in 0 until count) {
                val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
                visit(child, depth + 1)
                if (budgetHit) return
            }
        }

        visit(root, 0)

        val bucket = (16f * density).roundToInt().coerceAtLeast(1)
        val sorted = rows.sortedWith(
            compareBy<Row>({ it.bounds.top / bucket }, { it.bounds.left }, { it.bounds.top })
        )
        val picked = ArrayList<Row>()
        for (row in sorted) {
            if (picked.size >= CommandParser.maxTargets()) break
            val duplicate = picked.any { other ->
                val dx = abs(other.bounds.exactCenterX() - row.bounds.exactCenterX())
                val dy = abs(other.bounds.exactCenterY() - row.bounds.exactCenterY())
                (dx < 8f * density && dy < 8f * density) ||
                    (other.normalized == row.normalized && Rect.intersects(other.bounds, row.bounds))
            }
            if (!duplicate) picked.add(row)
        }

        return picked.mapIndexed { i, row -> ShareTarget(i + 1, row.label, row.bounds) }
    }

    /** True when the top of this window has a share-sheet heading or control. */
    fun hasShareContext(root: AccessibilityNodeInfo, screenW: Int, screenH: Int): Boolean {
        var found = false
        var visited = 0
        var budgetHit = false
        val limitY = screenH * 0.46f
        val headerY = screenH * 0.24f

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (found || budgetHit) return
            visited++
            if (visited > 900 || depth > 24) {
                budgetHit = true
                return
            }
            val raw = sequenceOf(node.text, node.contentDescription, node.hintText)
                .mapNotNull { it?.toString()?.trim() }
                .firstOrNull { it.isNotEmpty() }
            if (raw != null) {
                val b = Rect()
                node.getBoundsInScreen(b)
                if (b.width() > 0 && b.height() > 0 && b.top < limitY && b.left < screenW) {
                    val normalized = CommandParser.normalize(raw)
                    val yLimit = if (normalized in HEADER_ONLY_WORDS) headerY else limitY
                    if (b.top < yLimit && STRONG_CONTEXT.any { it.matches(normalized) }) {
                        found = true
                        return
                    }
                }
            }
            val count = node.childCount
            for (i in 0 until count) {
                val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
                visit(child, depth + 1)
                if (found || budgetHit) return
            }
        }

        visit(root, 0)
        return found
    }

    private fun extractLabel(node: AccessibilityNodeInfo): String? {
        val texts = ArrayList<String>(3)
        var visited = 0

        fun collect(n: AccessibilityNodeInfo, depth: Int) {
            if (depth > 4 || texts.size >= 3 || visited > 20) return
            visited++
            val text = n.text?.toString()?.trim().orEmpty()
            if (text.isNotEmpty() && text.length <= 70) texts.add(text)
            val count = n.childCount
            for (i in 0 until count) {
                val child = runCatching { n.getChild(i) }.getOrNull() ?: continue
                collect(child, depth + 1)
            }
        }

        collect(node, 0)
        val distinctTexts = texts.distinctBy { CommandParser.normalize(it) }.take(2)
        val description = node.contentDescription?.toString()?.trim().orEmpty()
        var raw = when {
            distinctTexts.isNotEmpty() -> distinctTexts.joinToString(" · ")
            description.isNotEmpty() -> description
            else -> ""
        }
        if (raw.isBlank()) {
            // Some rows are clickable icons with the label on the parent row.
            val parent = runCatching { node.parent }.getOrNull()
            if (parent != null) {
                val parentTexts = ArrayList<String>(3)
                fun collectParent(n: AccessibilityNodeInfo, depth: Int) {
                    if (depth > 2 || parentTexts.size >= 3) return
                    val text = n.text?.toString()?.trim().orEmpty()
                    if (text.isNotEmpty() && text.length <= 70) parentTexts.add(text)
                    for (i in 0 until n.childCount) {
                        val child = runCatching { n.getChild(i) }.getOrNull() ?: continue
                        collectParent(child, depth + 1)
                    }
                }
                collectParent(parent, 0)
                raw = parentTexts.distinctBy { CommandParser.normalize(it) }.take(2).joinToString(" · ")
            }
        }
        if (raw.isBlank()) return null
        return raw.replace(Regex("\\s+"), " ").trim().take(72).takeIf { it.isNotBlank() }
    }

    private fun acceptLabel(label: String): Boolean {
        val normalized = CommandParser.normalize(label)
        if (normalized.isEmpty() || normalized.length > 64) return false
        if (normalized in EXCLUDED_LABELS) return false
        if (EXCLUDED_PREFIXES.any { normalized.startsWith(it) }) return false
        if (normalized.all { it.isDigit() || it == ' ' }) return false
        // Badge numbers such as "3" or time stamps are not people.
        if (normalized.length <= 2 && normalized.all { it.isDigit() }) return false
        return true
    }

    private data class Row(
        val label: String,
        val bounds: Rect,
        val normalized: String = CommandParser.normalize(label),
    )
}
