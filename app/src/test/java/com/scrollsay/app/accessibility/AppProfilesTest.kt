package com.scrollsay.app.accessibility

import com.scrollsay.app.voice.CommandParser
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppProfilesTest {
    @Test
    fun knownAppsAreDetectedByPackage() {
        assertNotNull(AppProfiles.forPackage("com.instagram.android"))
        assertNotNull(AppProfiles.forPackage("com.google.android.youtube"))
        assertNotNull(AppProfiles.forPackage("com.zhiliaoapp.musically"))
        assertNotNull(AppProfiles.forPackage("com.ss.android.ugc.trill"))
        assertNull(AppProfiles.forPackage("com.android.chrome"))
        assertNull(AppProfiles.forPackage("com.scrollsay.app"))
        assertNull(AppProfiles.forPackage(null))
    }

    @Test
    fun systemShareSheetsAreRecognized() {
        assertTrue(AppProfiles.isSystemShareSheet("android"))
        assertTrue(AppProfiles.isSystemShareSheet("com.android.intentresolver"))
        assertTrue(AppProfiles.isSystemShareSheet("com.google.android.intentresolver"))
        assertFalse(AppProfiles.isSystemShareSheet("com.instagram.android"))
        assertFalse(AppProfiles.isSystemShareSheet(null))
    }

    @Test
    fun exactRulesOnlyMatchTheWholeLabel() {
        val rule = LabelRule("ad")
        assertTrue(rule.matches(CommandParser.normalize("Ad")))
        assertTrue(rule.matches(CommandParser.normalize("AD.")))
        assertFalse(rule.matches(CommandParser.normalize("Add a comment")))
        assertFalse(rule.matches(CommandParser.normalize("Sponsored")))
    }

    @Test
    fun prefixRulesRespectWordBoundaries() {
        val rule = LabelRule("sponsored", MatchMode.PREFIX)
        assertTrue(rule.matches(CommandParser.normalize("Sponsored")))
        assertTrue(rule.matches(CommandParser.normalize("Sponsored by Acme")))
        assertFalse(rule.matches(CommandParser.normalize("Unsponsored")))
    }

    @Test
    fun adRulesDoNotTreatEverySentenceWithAdAsAnAd() {
        val instagram = AppProfiles.instagram
        assertTrue(instagram.adRules.any { it.matches(CommandParser.normalize("Sponsored")) })
        assertTrue(instagram.adRules.any { it.matches(CommandParser.normalize("Ad")) })
        assertTrue(instagram.adRules.any { it.matches(CommandParser.normalize("Paid partnership with Acme")) })
        assertFalse(instagram.adRules.any { it.matches(CommandParser.normalize("Add a comment")) })
        assertFalse(instagram.adRules.any { it.matches(CommandParser.normalize("This ad is funny")) })
        assertFalse(instagram.adRules.any { it.matches(CommandParser.normalize("I had a great day")) })
    }

    @Test
    fun likeRulesFindTheActionNotTheAlreadyLikedState() {
        val instagram = AppProfiles.instagram
        assertTrue(instagram.likeRules.any { it.matches(CommandParser.normalize("Like")) })
        assertFalse(instagram.likeRules.any { it.matches(CommandParser.normalize("Unlike")) })
        assertTrue(instagram.likedRules.any { it.matches(CommandParser.normalize("Unlike")) })
        assertTrue(instagram.likedRules.any { it.matches(CommandParser.normalize("Liked")) })
    }

    @Test
    fun youtubeOnlyUsesTheButtonNotADoubleTapFallback() {
        assertFalse(AppProfiles.youtube.allowDoubleTapLikeFallback)
        assertTrue(AppProfiles.instagram.allowDoubleTapLikeFallback)
        assertTrue(AppProfiles.tiktok.allowDoubleTapLikeFallback)
        assertTrue(
            AppProfiles.youtube.likeRules.any {
                it.matches(CommandParser.normalize("Like this video along with 1K other people"))
            }
        )
    }
}
