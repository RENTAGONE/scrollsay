package com.scrollsay.app.accessibility

import com.scrollsay.app.voice.CommandParser

enum class MatchMode { EXACT, PREFIX, CONTAINS }

/** One on-screen label rule. Labels are compared after normalization. */
data class LabelRule(val text: String, val mode: MatchMode = MatchMode.EXACT) {
    private val normalized = CommandParser.normalize(text)

    fun matches(normalizedLabel: String): Boolean = when (mode) {
        MatchMode.EXACT -> normalizedLabel == normalized
        MatchMode.PREFIX -> normalizedLabel == normalized || normalizedLabel.startsWith("$normalized ")
        MatchMode.CONTAINS -> normalizedLabel.contains(normalized)
    }

    val baseScore: Int
        get() = when (mode) {
            MatchMode.EXACT -> 100
            MatchMode.PREFIX -> 80
            MatchMode.CONTAINS -> 55
        }
}

data class AppProfile(
    val id: String,
    val displayName: String,
    val packages: Set<String>,
    val likeRules: List<LabelRule>,
    val likedRules: List<LabelRule>,
    val commentRules: List<LabelRule>,
    val shareRules: List<LabelRule>,
    val adRules: List<LabelRule>,
    val skipAdRules: List<LabelRule>,
    val hideAdRules: List<LabelRule>,
    /** Instagram and TikTok like a reel when the middle of the video is tapped twice. */
    val allowDoubleTapLikeFallback: Boolean,
)

/**
 * App-specific button names. These are accessibility labels, not private APIs:
 * apps can rename them at any time, so rules use a few generous matches and
 * ranking instead of one hard-coded id.
 */
object AppProfiles {
    private val SKIP_AD_RULES = listOf(
        LabelRule("skip ad", MatchMode.PREFIX),
        LabelRule("skip ads", MatchMode.PREFIX),
        LabelRule("skip advertisement", MatchMode.PREFIX),
        LabelRule("skip", MatchMode.EXACT),
        LabelRule("skip ad", MatchMode.EXACT),
    )

    private val HIDE_AD_RULES = listOf(
        LabelRule("not interested", MatchMode.EXACT),
        LabelRule("not interested in this ad", MatchMode.PREFIX),
        LabelRule("hide ad", MatchMode.EXACT),
        LabelRule("hide this ad", MatchMode.PREFIX),
    )

    val instagram = AppProfile(
        id = "instagram",
        displayName = "Instagram",
        packages = setOf("com.instagram.android"),
        likeRules = listOf(
            LabelRule("like", MatchMode.EXACT),
            LabelRule("like this reel", MatchMode.PREFIX),
            LabelRule("like this post", MatchMode.PREFIX),
        ),
        likedRules = listOf(
            LabelRule("unlike", MatchMode.EXACT),
            LabelRule("unlike this reel", MatchMode.PREFIX),
            LabelRule("liked", MatchMode.EXACT),
            LabelRule("liked this reel", MatchMode.PREFIX),
        ),
        commentRules = listOf(
            LabelRule("comment", MatchMode.EXACT),
            LabelRule("comments", MatchMode.EXACT),
            LabelRule("view comments", MatchMode.PREFIX),
            LabelRule("see comments", MatchMode.PREFIX),
            LabelRule("comment", MatchMode.PREFIX),
        ),
        shareRules = listOf(
            LabelRule("share", MatchMode.EXACT),
            LabelRule("share this reel", MatchMode.PREFIX),
            LabelRule("share reel", MatchMode.PREFIX),
            LabelRule("share post", MatchMode.PREFIX),
        ),
        adRules = listOf(
            LabelRule("sponsored", MatchMode.EXACT),
            LabelRule("sponsored", MatchMode.PREFIX),
            LabelRule("ad", MatchMode.EXACT),
            LabelRule("ad", MatchMode.PREFIX),
            LabelRule("promoted", MatchMode.EXACT),
            LabelRule("promoted", MatchMode.PREFIX),
            LabelRule("paid partnership", MatchMode.PREFIX),
            LabelRule("advertisement", MatchMode.EXACT),
        ),
        skipAdRules = SKIP_AD_RULES,
        hideAdRules = HIDE_AD_RULES,
        allowDoubleTapLikeFallback = true,
    )

    val youtube = AppProfile(
        id = "youtube",
        displayName = "YouTube",
        packages = setOf("com.google.android.youtube"),
        likeRules = listOf(
            LabelRule("like this video", MatchMode.PREFIX),
            LabelRule("like", MatchMode.EXACT),
            LabelRule("i like this video", MatchMode.PREFIX),
        ),
        likedRules = listOf(
            LabelRule("unlike", MatchMode.EXACT),
            LabelRule("unlike this video", MatchMode.PREFIX),
            LabelRule("remove like", MatchMode.PREFIX),
            LabelRule("liked", MatchMode.EXACT),
            LabelRule("liked this video", MatchMode.PREFIX),
        ),
        commentRules = listOf(
            LabelRule("comments", MatchMode.EXACT),
            LabelRule("view comments", MatchMode.PREFIX),
            LabelRule("open comments", MatchMode.PREFIX),
            LabelRule("comments", MatchMode.PREFIX),
            LabelRule("comment", MatchMode.EXACT),
        ),
        shareRules = listOf(
            LabelRule("share", MatchMode.EXACT),
            LabelRule("share this video", MatchMode.PREFIX),
            LabelRule("share video", MatchMode.PREFIX),
        ),
        adRules = listOf(
            LabelRule("ad", MatchMode.EXACT),
            LabelRule("ads", MatchMode.EXACT),
            LabelRule("sponsored", MatchMode.EXACT),
            LabelRule("sponsored", MatchMode.PREFIX),
            LabelRule("promoted", MatchMode.EXACT),
            LabelRule("advertisement", MatchMode.EXACT),
            LabelRule("advertisement", MatchMode.PREFIX),
            LabelRule("paid promotion", MatchMode.PREFIX),
        ),
        skipAdRules = SKIP_AD_RULES,
        hideAdRules = HIDE_AD_RULES,
        allowDoubleTapLikeFallback = false,
    )

    val tiktok = AppProfile(
        id = "tiktok",
        displayName = "TikTok",
        packages = setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        likeRules = listOf(
            LabelRule("like", MatchMode.EXACT),
            LabelRule("like video", MatchMode.PREFIX),
            LabelRule("like this video", MatchMode.PREFIX),
            LabelRule("like button", MatchMode.PREFIX),
        ),
        likedRules = listOf(
            LabelRule("unlike", MatchMode.EXACT),
            LabelRule("unlike video", MatchMode.PREFIX),
            LabelRule("unlike this video", MatchMode.PREFIX),
            LabelRule("liked", MatchMode.EXACT),
        ),
        commentRules = listOf(
            LabelRule("comments", MatchMode.EXACT),
            LabelRule("comment", MatchMode.EXACT),
            LabelRule("read comments", MatchMode.PREFIX),
            LabelRule("read or add comments", MatchMode.PREFIX),
            LabelRule("view comments", MatchMode.PREFIX),
            LabelRule("comments", MatchMode.PREFIX),
        ),
        shareRules = listOf(
            LabelRule("share", MatchMode.EXACT),
            LabelRule("share video", MatchMode.PREFIX),
            LabelRule("share this video", MatchMode.PREFIX),
        ),
        adRules = listOf(
            LabelRule("sponsored", MatchMode.EXACT),
            LabelRule("sponsored", MatchMode.PREFIX),
            LabelRule("ad", MatchMode.EXACT),
            LabelRule("ad", MatchMode.PREFIX),
            LabelRule("promoted", MatchMode.EXACT),
            LabelRule("promoted", MatchMode.PREFIX),
            LabelRule("advertisement", MatchMode.EXACT),
            LabelRule("paid partnership", MatchMode.PREFIX),
        ),
        skipAdRules = SKIP_AD_RULES,
        hideAdRules = HIDE_AD_RULES,
        allowDoubleTapLikeFallback = true,
    )

    val all: List<AppProfile> = listOf(instagram, youtube, tiktok)

    fun forPackage(pkg: String?): AppProfile? = all.firstOrNull { pkg != null && pkg in it.packages }

    fun nameForPackage(pkg: String?): String = forPackage(pkg)?.displayName ?: "your feed"

    fun isSystemChrome(pkg: String?): Boolean = pkg == "com.android.systemui"

    /** Packages used by the Android share sheet on common phones. */
    fun isSystemShareSheet(pkg: String?): Boolean {
        if (pkg == null) return false
        return pkg == "android" ||
            pkg == "com.android.intentresolver" ||
            pkg == "com.google.android.intentresolver" ||
            pkg.contains("intentresolver")
    }
}
