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
    val saveRules: List<LabelRule>,
    val savedRules: List<LabelRule>,
    val repostRules: List<LabelRule>,
    val repostedRules: List<LabelRule>,
    val commentRules: List<LabelRule>,
    val replyRules: List<LabelRule>,
    val repliesRules: List<LabelRule>,
    val shareRules: List<LabelRule>,
    val adRules: List<LabelRule>,
    val skipAdRules: List<LabelRule>,
    val hideAdRules: List<LabelRule>,
    val moreRules: List<LabelRule>,
    val reportAdRules: List<LabelRule>,
    /** Bottom-tab or toolbar rules for "reels", "chat", "home" and "search". */
    val reelsRules: List<LabelRule>,
    val chatRules: List<LabelRule>,
    val homeRules: List<LabelRule>,
    val searchRules: List<LabelRule>,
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
        LabelRule("not interested in this", MatchMode.PREFIX),
        LabelRule("hide ad", MatchMode.EXACT),
        LabelRule("hide this ad", MatchMode.PREFIX),
        LabelRule("hide post", MatchMode.PREFIX),
        LabelRule("see fewer", MatchMode.PREFIX),
        LabelRule("see less", MatchMode.PREFIX),
        LabelRule("hide", MatchMode.EXACT),
    )

    private val MORE_RULES = listOf(
        LabelRule("more options", MatchMode.EXACT),
        LabelRule("more options", MatchMode.PREFIX),
        LabelRule("more option", MatchMode.PREFIX),
        LabelRule("options", MatchMode.EXACT),
        LabelRule("more", MatchMode.EXACT),
        LabelRule("menu", MatchMode.EXACT),
    )

    private val REPORT_AD_RULES = listOf(
        LabelRule("report ad", MatchMode.EXACT),
        LabelRule("report ad", MatchMode.PREFIX),
        LabelRule("report this ad", MatchMode.PREFIX),
        LabelRule("report advertisement", MatchMode.PREFIX),
        LabelRule("report", MatchMode.EXACT),
    )

    private val SAVE_RULES = listOf(
        LabelRule("save", MatchMode.EXACT),
        LabelRule("save this reel", MatchMode.PREFIX),
        LabelRule("save this video", MatchMode.PREFIX),
        LabelRule("save this post", MatchMode.PREFIX),
        LabelRule("save reel", MatchMode.PREFIX),
        LabelRule("save video", MatchMode.PREFIX),
        LabelRule("add to saved", MatchMode.PREFIX),
        LabelRule("bookmark", MatchMode.EXACT),
    )

    private val SAVED_RULES = listOf(
        LabelRule("saved", MatchMode.EXACT),
        LabelRule("unsave", MatchMode.EXACT),
        LabelRule("saved for later", MatchMode.PREFIX),
        LabelRule("saved to collection", MatchMode.PREFIX),
        LabelRule("saved to your collection", MatchMode.PREFIX),
        LabelRule("saved this reel", MatchMode.PREFIX),
        LabelRule("saved video", MatchMode.PREFIX),
        LabelRule("added to saved", MatchMode.PREFIX),
        LabelRule("remove from saved", MatchMode.PREFIX),
        LabelRule("remove from saved videos", MatchMode.PREFIX),
        LabelRule("remove from saved reels", MatchMode.PREFIX),
        LabelRule("remove from saved posts", MatchMode.PREFIX),
        LabelRule("remove from your saved", MatchMode.PREFIX),
        LabelRule("remove bookmark", MatchMode.PREFIX),
    )

    private val REPOST_RULES = listOf(
        LabelRule("repost", MatchMode.EXACT),
        LabelRule("repost this", MatchMode.PREFIX),
        LabelRule("repost this reel", MatchMode.PREFIX),
        LabelRule("repost this video", MatchMode.PREFIX),
        LabelRule("repost reel", MatchMode.PREFIX),
        LabelRule("repost video", MatchMode.PREFIX),
    )

    private val REPOSTED_RULES = listOf(
        LabelRule("undo repost", MatchMode.PREFIX),
        LabelRule("undo the repost", MatchMode.PREFIX),
        LabelRule("remove repost", MatchMode.PREFIX),
        LabelRule("remove the repost", MatchMode.PREFIX),
        LabelRule("unrepost", MatchMode.EXACT),
        LabelRule("reposted", MatchMode.EXACT),
        LabelRule("reposted this", MatchMode.PREFIX),
        LabelRule("reposted video", MatchMode.PREFIX),
        LabelRule("remove your repost", MatchMode.PREFIX),
        LabelRule("undo your repost", MatchMode.PREFIX),
    )

    private val REPLY_RULES = listOf(
        LabelRule("reply", MatchMode.EXACT),
        LabelRule("reply to comment", MatchMode.PREFIX),
        LabelRule("reply to this comment", MatchMode.PREFIX),
        LabelRule("reply to this", MatchMode.PREFIX),
        LabelRule("reply as", MatchMode.PREFIX),
    )

    private val REPLIES_RULES = listOf(
        LabelRule("view replies", MatchMode.PREFIX),
        LabelRule("view all replies", MatchMode.PREFIX),
        LabelRule("see replies", MatchMode.PREFIX),
        LabelRule("show replies", MatchMode.PREFIX),
        LabelRule("open replies", MatchMode.PREFIX),
        LabelRule("more replies", MatchMode.PREFIX),
        LabelRule("replies", MatchMode.EXACT),
        LabelRule("replies", MatchMode.CONTAINS),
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
        saveRules = SAVE_RULES,
        savedRules = SAVED_RULES,
        repostRules = REPOST_RULES,
        repostedRules = REPOSTED_RULES,
        commentRules = listOf(
            LabelRule("comment", MatchMode.EXACT),
            LabelRule("comments", MatchMode.EXACT),
            LabelRule("view comments", MatchMode.PREFIX),
            LabelRule("see comments", MatchMode.PREFIX),
            LabelRule("comment", MatchMode.PREFIX),
        ),
        replyRules = REPLY_RULES,
        repliesRules = REPLIES_RULES,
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
            LabelRule("advertisement", MatchMode.PREFIX),
        ),
        skipAdRules = SKIP_AD_RULES,
        hideAdRules = HIDE_AD_RULES,
        moreRules = MORE_RULES,
        reportAdRules = REPORT_AD_RULES,
        reelsRules = listOf(
            LabelRule("reels", MatchMode.EXACT),
            LabelRule("reels tab", MatchMode.PREFIX),
            LabelRule("reels", MatchMode.PREFIX),
        ),
        chatRules = listOf(
            LabelRule("messages", MatchMode.EXACT),
            LabelRule("messages", MatchMode.PREFIX),
            LabelRule("direct", MatchMode.EXACT),
            LabelRule("directs", MatchMode.EXACT),
            LabelRule("inbox", MatchMode.EXACT),
            LabelRule("chat", MatchMode.EXACT),
            LabelRule("chats", MatchMode.EXACT),
        ),
        homeRules = listOf(
            LabelRule("home", MatchMode.EXACT),
            LabelRule("home tab", MatchMode.PREFIX),
        ),
        searchRules = listOf(
            LabelRule("search", MatchMode.EXACT),
            LabelRule("search and explore", MatchMode.PREFIX),
            LabelRule("search tab", MatchMode.PREFIX),
            LabelRule("explore", MatchMode.EXACT),
        ),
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
        saveRules = listOf(
            LabelRule("save", MatchMode.EXACT),
            LabelRule("save to playlist", MatchMode.PREFIX),
            LabelRule("save to watch later", MatchMode.PREFIX),
            LabelRule("save video", MatchMode.PREFIX),
            LabelRule("add to playlist", MatchMode.PREFIX),
        ),
        savedRules = listOf(
            LabelRule("saved", MatchMode.EXACT),
            LabelRule("remove from watch later", MatchMode.PREFIX),
            LabelRule("remove from playlist", MatchMode.PREFIX),
            LabelRule("unsave", MatchMode.EXACT),
        ),
        repostRules = emptyList(),
        repostedRules = emptyList(),
        commentRules = listOf(
            LabelRule("comments", MatchMode.EXACT),
            LabelRule("view comments", MatchMode.PREFIX),
            LabelRule("open comments", MatchMode.PREFIX),
            LabelRule("comments", MatchMode.PREFIX),
            LabelRule("comment", MatchMode.EXACT),
        ),
        replyRules = REPLY_RULES,
        repliesRules = REPLIES_RULES,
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
            LabelRule("promoted", MatchMode.PREFIX),
            LabelRule("advertisement", MatchMode.EXACT),
            LabelRule("advertisement", MatchMode.PREFIX),
            LabelRule("paid promotion", MatchMode.PREFIX),
        ),
        skipAdRules = SKIP_AD_RULES,
        hideAdRules = HIDE_AD_RULES,
        moreRules = MORE_RULES,
        reportAdRules = REPORT_AD_RULES,
        reelsRules = listOf(
            LabelRule("shorts", MatchMode.EXACT),
            LabelRule("shorts", MatchMode.PREFIX),
            LabelRule("shorts tab", MatchMode.PREFIX),
        ),
        chatRules = emptyList(),
        homeRules = listOf(
            LabelRule("home", MatchMode.EXACT),
            LabelRule("home tab", MatchMode.PREFIX),
        ),
        searchRules = listOf(
            LabelRule("search", MatchMode.EXACT),
            LabelRule("search tab", MatchMode.PREFIX),
            LabelRule("explore", MatchMode.EXACT),
        ),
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
        saveRules = listOf(
            LabelRule("save", MatchMode.EXACT),
            LabelRule("save video", MatchMode.PREFIX),
            LabelRule("add to favorites", MatchMode.PREFIX),
            LabelRule("add to favourites", MatchMode.PREFIX),
            LabelRule("bookmark", MatchMode.EXACT),
            LabelRule("favorite", MatchMode.EXACT),
            LabelRule("favourite", MatchMode.EXACT),
        ),
        savedRules = listOf(
            LabelRule("saved", MatchMode.EXACT),
            LabelRule("unsave", MatchMode.EXACT),
            LabelRule("remove from favorites", MatchMode.PREFIX),
            LabelRule("remove from favourites", MatchMode.PREFIX),
            LabelRule("remove from favorites list", MatchMode.PREFIX),
            LabelRule("favorited", MatchMode.EXACT),
            LabelRule("favourited", MatchMode.EXACT),
        ),
        repostRules = REPOST_RULES,
        repostedRules = REPOSTED_RULES,
        commentRules = listOf(
            LabelRule("comments", MatchMode.EXACT),
            LabelRule("comment", MatchMode.EXACT),
            LabelRule("read comments", MatchMode.PREFIX),
            LabelRule("read or add comments", MatchMode.PREFIX),
            LabelRule("view comments", MatchMode.PREFIX),
            LabelRule("comments", MatchMode.PREFIX),
        ),
        replyRules = REPLY_RULES,
        repliesRules = REPLIES_RULES,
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
        moreRules = MORE_RULES,
        reportAdRules = REPORT_AD_RULES,
        reelsRules = listOf(
            LabelRule("home", MatchMode.EXACT),
            LabelRule("for you", MatchMode.EXACT),
            LabelRule("home tab", MatchMode.PREFIX),
        ),
        chatRules = listOf(
            LabelRule("inbox", MatchMode.EXACT),
            LabelRule("inbox", MatchMode.PREFIX),
            LabelRule("messages", MatchMode.EXACT),
            LabelRule("messages", MatchMode.PREFIX),
            LabelRule("chat", MatchMode.EXACT),
            LabelRule("chats", MatchMode.EXACT),
        ),
        homeRules = listOf(
            LabelRule("home", MatchMode.EXACT),
            LabelRule("home tab", MatchMode.PREFIX),
        ),
        searchRules = listOf(
            LabelRule("search", MatchMode.EXACT),
            LabelRule("search", MatchMode.PREFIX),
            LabelRule("discover", MatchMode.EXACT),
        ),
        allowDoubleTapLikeFallback = true,
    )

    val all: List<AppProfile> = listOf(instagram, youtube, tiktok)

    fun forPackage(pkg: String?): AppProfile? = all.firstOrNull { pkg != null && pkg in it.packages }

    fun nameForPackage(pkg: String?): String = forPackage(pkg)?.displayName ?: "your feed"

    fun isSystemChrome(pkg: String?): Boolean = pkg == "com.android.systemui"

    /** Packages used by Android share sheets on common phones. */
    fun isSystemShareSheet(pkg: String?): Boolean {
        if (pkg == null) return false
        val lower = pkg.lowercase()
        return lower == "android" ||
            lower.contains("intentresolver") ||
            lower.contains("resolver") ||
            lower.contains("chooser") ||
            lower.contains("sharesheet")
    }
}
