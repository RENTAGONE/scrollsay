package com.scrollsay.app.accessibility

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import com.scrollsay.app.voice.CommandParser

/** A labeled accessibility node plus the clickable node that owns it. */
data class LabeledNode(
    val node: AccessibilityNodeInfo,
    val label: String,
    val normalized: String,
    val clickTarget: AccessibilityNodeInfo?,
    val bounds: Rect,
    /** True when the node (or a close parent) reports selected or checked. */
    val isOn: Boolean = false,
)

/** Screen-reading helpers shared by direct commands, auto-skip and sharing. */
object UiNodes {
    private const val MAX_NODES = 1_800
    private const val MAX_DEPTH = 40

    fun labelOf(node: AccessibilityNodeInfo): String {
        val description = node.contentDescription?.toString()?.trim().orEmpty()
        if (description.isNotEmpty()) return description
        val text = node.text?.toString()?.trim().orEmpty()
        if (text.isNotEmpty()) return text
        val hint = node.hintText?.toString()?.trim().orEmpty()
        return hint
    }

    fun isEditableNode(node: AccessibilityNodeInfo): Boolean {
        return node.isEditable || node.className?.toString() == "android.widget.EditText"
    }

    fun clickableAncestor(node: AccessibilityNodeInfo, maxUp: Int = 4): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth <= maxUp) {
            if (current.isClickable) return current
            current = runCatching { current.parent }.getOrNull()
            depth++
        }
        return null
    }

    fun collectLabeled(
        root: AccessibilityNodeInfo?,
        screenW: Int,
        screenH: Int,
        limit: Int = MAX_NODES,
    ): List<LabeledNode> {
        if (root == null) return emptyList()
        val out = ArrayList<LabeledNode>(96)
        val screen = Rect(0, 0, screenW, screenH)
        var visited = 0
        var budgetHit = false

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (budgetHit) return
            visited++
            if (visited > limit || depth > MAX_DEPTH) {
                budgetHit = true
                return
            }
            val label = labelOf(node)
            if (label.isNotEmpty() && label.length <= 120) {
                val target = clickableAncestor(node)
                val bounds = Rect()
                (target ?: node).getBoundsInScreen(bounds)
                val hasArea = bounds.width() > 0 && bounds.height() > 0
                if (hasArea && Rect.intersects(bounds, screen)) {
                    val visible = target?.isVisibleToUser ?: node.isVisibleToUser
                    if (visible) {
                        out.add(
                            LabeledNode(
                                node = node,
                                label = label.replace(Regex("\\s+"), " ").trim(),
                                normalized = CommandParser.normalize(label),
                                clickTarget = target,
                                bounds = bounds,
                                isOn = stateOn(node, target),
                            )
                        )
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
        return out
    }

    /**
     * Picks the best matching visible, enabled control. Exact labels rank above
     * prefix and word matches. The right-side bonus helps choose the action rail
     * on Reels, Shorts and TikTok instead of a same-named control elsewhere.
     */
    fun findBest(
        entries: List<LabeledNode>,
        rules: List<LabelRule>,
        screenW: Int,
        screenH: Int,
        preferRightRail: Boolean = false,
        region: Rect? = null,
        requireClickable: Boolean = true,
        requireOn: Boolean? = null,
    ): LabeledNode? {
        var best: LabeledNode? = null
        var bestScore = Int.MIN_VALUE
        for (entry in entries) {
            if (entry.normalized.isEmpty()) continue
            if (requireOn != null && entry.isOn != requireOn) continue
            val target = entry.clickTarget
            if (requireClickable) {
                if (target == null || !target.isEnabled) continue
                if (!target.isVisibleToUser) continue
            } else if (!entry.node.isVisibleToUser) {
                continue
            }
            if (entry.bounds.width() <= 0 || entry.bounds.height() <= 0) continue
            if (region != null && !Rect.intersects(entry.bounds, region)) continue
            val ruleScore = ruleScore(entry.normalized, rules) ?: continue
            var score = ruleScore
            if (target?.isClickable == true) score += 5
            if (preferRightRail) {
                val cx = entry.bounds.exactCenterX() / screenW
                val cy = entry.bounds.exactCenterY() / screenH
                if (cx > 0.74f && cy in 0.18f..0.9f) score += 14
            }
            if (entry.bounds.height() < 14 || entry.bounds.width() < 14) score -= 20
            if (score > bestScore) {
                bestScore = score
                best = entry
            }
        }
        return best
    }

    /** Reads selected, checked or similar on/off state from a control or its parent. */
    private fun stateOn(node: AccessibilityNodeInfo, target: AccessibilityNodeInfo?): Boolean {
        fun check(n: AccessibilityNodeInfo?): Boolean {
            if (n == null) return false
            if (runCatching { n.isSelected }.getOrDefault(false)) return true
            if (runCatching { n.isChecked }.getOrDefault(false)) return true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val desc = runCatching { n.stateDescription?.toString() }
                    .getOrNull()?.lowercase().orEmpty()
                if (desc.isNotEmpty() && !desc.contains("not ") && !desc.contains("unchecked") &&
                    (desc.contains("selected") || desc.contains("checked") || desc == "on")
                ) return true
            }
            return false
        }
        if (check(target) || check(node)) return true
        var parent = runCatching { (target ?: node).parent }.getOrNull()
        var depth = 0
        while (parent != null && depth < 2) {
            if (check(parent)) return true
            parent = runCatching { parent?.parent }.getOrNull()
            depth++
        }
        return false
    }

    /** Public so screen flows can pick the nearest matching control. */
    fun ruleScore(normalizedLabel: String, rules: List<LabelRule>): Int? {
        var best: Int? = null
        rules.forEachIndexed { index, rule ->
            if (rule.matches(normalizedLabel)) {
                val value = rule.baseScore - index * 2
                if (best == null || value > best!!) best = value
            }
        }
        return best
    }

    /** Returns the first visible editable field, preferring one that already has focus. */
    fun findEditable(
        root: AccessibilityNodeInfo?,
        screenW: Int,
        screenH: Int,
    ): AccessibilityNodeInfo? {
        if (root == null) return null
        val screen = Rect(0, 0, screenW, screenH)
        var best: AccessibilityNodeInfo? = null
        var bestScore = Int.MIN_VALUE
        var visited = 0
        var budgetHit = false

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (budgetHit) return
            visited++
            if (visited > MAX_NODES || depth > MAX_DEPTH) {
                budgetHit = true
                return
            }
            if (isEditableNode(node) && node.isVisibleToUser && node.isEnabled) {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                if (bounds.width() > 0 && bounds.height() > 0 && Rect.intersects(bounds, screen)) {
                    var score = 10
                    if (node.isFocused) score += 50
                    if (bounds.exactCenterY() > screenH * 0.45f) score += 8
                    if (bounds.width() > screenW * 0.35f) score += 5
                    if (score > bestScore) {
                        bestScore = score
                        best = node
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
        return best
    }

    fun hasEditable(root: AccessibilityNodeInfo?, screenW: Int, screenH: Int): Boolean {
        return findEditable(root, screenW, screenH) != null
    }

    /**
     * A short fingerprint of what is on screen. It separates one ad from the
     * next so the skip guard does not block a second ad with the same label.
     */
    fun contentSignature(entries: List<LabeledNode>, screenH: Int): String {
        val ignored = setOf(
            "like", "unlike", "comment", "comments", "share", "save", "more",
            "more options", "sponsored", "ad", "promoted", "follow", "following",
            "send", "menu", "remix", "dislike", "skip", "skip ad", "advertisement",
        )
        val parts = entries.asSequence()
            .filter { it.bounds.top < screenH * 0.64f }
            .filter { it.normalized.length in 2..70 }
            .filter { it.normalized !in ignored }
            .filter { entry -> entry.normalized.any { it.isLetter() } }
            .sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
            .map { it.normalized }
            .distinct()
            .take(7)
            .toList()
        return parts.joinToString("|").take(220)
    }

    /**
     * YouTube shows both long videos and Shorts. Only Shorts should scroll past
     * an ad; a long video waits for its Skip button instead.
     */
    fun looksLikeYouTubeShorts(entries: List<LabeledNode>, screenH: Int): Boolean {
        val hasRemix = entries.any {
            it.normalized == "remix" || it.normalized.startsWith("remix ") ||
                it.normalized.startsWith("remix this")
        }
        val hasTopShortsTitle = entries.any {
            (it.normalized == "shorts" || it.normalized == "short") &&
                it.bounds.exactCenterY() < screenH * 0.28f
        }
        return hasRemix || hasTopShortsTitle
    }
}
