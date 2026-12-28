package com.scrollsay.app.voice

import com.scrollsay.app.core.CustomAction
import com.scrollsay.app.core.CustomCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandParserTest {
    @Test
    fun letterSAndScrollBothMeanNextReel() {
        assertEquals(VoiceCommand.ScrollNext(), CommandParser.parseIdle("S"))
        assertEquals(VoiceCommand.ScrollNext(), CommandParser.parseIdle("S."))
        assertEquals(VoiceCommand.ScrollNext(), CommandParser.parseIdle("scroll"))
        assertEquals(VoiceCommand.ScrollNext(), CommandParser.parseIdle("scrolls"))
        assertEquals(VoiceCommand.ScrollNext(), CommandParser.parseIdle("  Scroll up! "))
        assertEquals(VoiceCommand.ScrollNext(), CommandParser.parseIdle("next reel"))
    }

    @Test
    fun scrollDownAndPreviousGoBack() {
        assertEquals(VoiceCommand.ScrollPrevious(), CommandParser.parseIdle("previous"))
        assertEquals(VoiceCommand.ScrollPrevious(), CommandParser.parseIdle("prev"))
        assertEquals(VoiceCommand.ScrollPrevious(), CommandParser.parseIdle("scroll down"))
        assertEquals(VoiceCommand.ScrollPrevious(), CommandParser.parseIdle("go back a reel"))
    }

    @Test
    fun multiScrollPhrasesWork() {
        assertEquals(VoiceCommand.ScrollNext(3), CommandParser.parseIdle("next 3"))
        assertEquals(VoiceCommand.ScrollNext(3), CommandParser.parseIdle("scroll three times"))
        assertEquals(VoiceCommand.ScrollNext(4), CommandParser.parseIdle("scroll 4"))
        assertEquals(VoiceCommand.ScrollNext(5), CommandParser.parseIdle("s x5"))
        assertEquals(VoiceCommand.ScrollPrevious(2), CommandParser.parseIdle("previous two times"))
        assertEquals(VoiceCommand.ScrollNext(), CommandParser.parseIdle("next one"))
        assertNull(CommandParser.parseIdle("scroll 99"))
    }

    @Test
    fun commentsLikeAndSharePhrases() {
        assertEquals(VoiceCommand.OpenComments, CommandParser.parseIdle("see comments"))
        assertEquals(VoiceCommand.OpenComments, CommandParser.parseIdle("See the comments."))
        assertEquals(VoiceCommand.OpenComments, CommandParser.parseIdle("C comments"))
        assertEquals(VoiceCommand.WriteComment, CommandParser.parseIdle("comment"))
        assertEquals(VoiceCommand.WriteComment, CommandParser.parseIdle("add a comment"))
        assertEquals(VoiceCommand.Like, CommandParser.parseIdle("like"))
        assertEquals(VoiceCommand.Like, CommandParser.parseIdle("like this reel"))
        assertEquals(VoiceCommand.Like, CommandParser.parseIdle("double tap"))
        assertEquals(VoiceCommand.Unlike, CommandParser.parseIdle("unlike"))
        assertEquals(VoiceCommand.Unlike, CommandParser.parseIdle("remove my like"))
        assertEquals(VoiceCommand.Share, CommandParser.parseIdle("share"))
        assertEquals(VoiceCommand.Share, CommandParser.parseIdle("share this video"))
    }

    @Test
    fun saveRepostReplyAndCommentScrollPhrases() {
        assertEquals(VoiceCommand.Save, CommandParser.parseIdle("save"))
        assertEquals(VoiceCommand.Save, CommandParser.parseIdle("bookmark this"))
        assertEquals(VoiceCommand.Unsave, CommandParser.parseIdle("unsave"))
        assertEquals(VoiceCommand.Unsave, CommandParser.parseIdle("remove from saved"))
        assertEquals(VoiceCommand.Unsave, CommandParser.parseIdle("on save"))
        assertEquals(VoiceCommand.Unsave, CommandParser.parseIdle("on bookmark"))
        assertEquals(VoiceCommand.Repost, CommandParser.parseIdle("repost"))
        assertEquals(VoiceCommand.UndoRepost, CommandParser.parseIdle("undo repost"))
        assertEquals(VoiceCommand.UndoRepost, CommandParser.parseIdle("unrepost"))
        assertEquals(VoiceCommand.UndoRepost, CommandParser.parseIdle("on repost"))
        assertEquals(VoiceCommand.Reply, CommandParser.parseIdle("reply"))
        assertEquals(VoiceCommand.Reply, CommandParser.parseIdle("reply to this comment"))
        assertEquals(VoiceCommand.OpenReplies, CommandParser.parseIdle("view replies"))
        assertEquals(VoiceCommand.OpenReplies, CommandParser.parseIdle("open replies"))
        assertEquals(VoiceCommand.ScrollComments(up = true), CommandParser.parseIdle("scroll comments"))
        assertEquals(VoiceCommand.ScrollComments(up = true), CommandParser.parseIdle("comments up"))
        assertEquals(VoiceCommand.ScrollComments(up = false), CommandParser.parseIdle("comments down"))
        assertEquals(VoiceCommand.ScrollComments(up = true, times = 3), CommandParser.parseIdle("comments up 3"))
    }

    @Test
    fun customPhrasesMapToTheirAction() {
        val custom = CustomCommand(
            id = 1L,
            phrase = "send it to sam",
            action = CustomAction.TAP_TEXT,
            target = "Inbox",
        )
        val result = CommandParser.parseIdle("send it to Sam", listOf(custom))
        assertTrue(result is VoiceCommand.Custom)
        assertEquals(custom, (result as VoiceCommand.Custom).command)
        assertEquals(VoiceCommand.Like, CommandParser.parseIdle("like", listOf(custom)))
    }

    @Test
    fun politeWordsAreIgnored() {
        assertEquals(VoiceCommand.ScrollNext(), CommandParser.parseIdle("please scroll"))
        assertEquals(VoiceCommand.Like, CommandParser.parseIdle("like please"))
        assertEquals(VoiceCommand.Share, CommandParser.parseIdle("could you share"))
    }

    @Test
    fun cancelPhrasesAreRecognized() {
        assertEquals(VoiceCommand.Cancel, CommandParser.parseIdle("cancel"))
        assertEquals(VoiceCommand.Cancel, CommandParser.parseIdle("never mind"))
        assertTrue(CommandParser.isCancelCommand("Cancel it"))
        assertFalse(CommandParser.isCancelCommand("like"))
    }

    @Test
    fun normalSpeechIsNotACommand() {
        assertNull(CommandParser.parseIdle("this is a nice video"))
        assertNull(CommandParser.parseIdle("scroll a little"))
        assertNull(CommandParser.parseIdle("send"))
        assertNull(CommandParser.parseIdle(""))
        assertNull(CommandParser.parseIdle("   "))
        assertNull(CommandParser.parseIdle("scroll 0"))
    }

    @Test
    fun targetNumbersWorkAsDigitsWordsAndOrdinals() {
        assertEquals(3, CommandParser.parseTarget("3", 9))
        assertEquals(3, CommandParser.parseTarget("third", 9))
        assertEquals(3, CommandParser.parseTarget("Third.", 9))
        assertEquals(3, CommandParser.parseTarget("3rd", 9))
        assertEquals(3, CommandParser.parseTarget("number three", 9))
        assertEquals(3, CommandParser.parseTarget("pick the third one", 9))
        assertEquals(3, CommandParser.parseTarget("share to third", 9))
        assertEquals(2, CommandParser.parseTarget("the second person", 9))
        assertEquals(1, CommandParser.parseTarget("first choice", 9))
        assertEquals(9, CommandParser.parseTarget("nine", 9))
        assertEquals(20, CommandParser.parseTarget("twentieth", 20))
    }

    @Test
    fun targetNumbersOutsideTheListAreRejected() {
        assertNull(CommandParser.parseTarget("4", 3))
        assertNull(CommandParser.parseTarget("fourth", 3))
        assertNull(CommandParser.parseTarget("zero", 9))
        assertNull(CommandParser.parseTarget("third", 0))
        assertNull(CommandParser.parseTarget("send it", 9))
        assertNull(CommandParser.parseTarget("someone", 9))
        assertNull(CommandParser.parseTarget("", 9))
    }

    @Test
    fun grammarIncludesCustomPhrasesAndRepeatVariants() {
        val custom = listOf(CustomCommand(1L, "boom", CustomAction.LIKE))
        val phrases = CommandParser.idleGrammarPhrases(custom)
        assertTrue("s" in phrases)
        assertTrue("scroll" in phrases)
        assertTrue("scroll three times" in phrases)
        assertTrue("boom" in phrases)
        assertTrue("view replies" in phrases)
        assertTrue("comment" in phrases)
        assertTrue("on save" in phrases)
        assertTrue("please scroll" in phrases)
        val json = CommandParser.grammarJson(phrases)
        assertTrue(json.startsWith("["))
        assertTrue(json.contains("\"scroll three times\""))
        assertTrue(json.contains("\"[unk]\""))
    }

    @Test
    fun pickGrammarHasEveryNumberWordAndOrdinal() {
        val phrases = CommandParser.pickGrammarPhrases(9)
        assertTrue("one" in phrases)
        assertTrue("nine" in phrases)
        assertTrue("third" in phrases)
        assertTrue("number three" in phrases)
        assertTrue("cancel" in phrases)
    }

    @Test
    fun normalizationStripsPunctuationAndCase() {
        assertEquals("see comments", CommandParser.normalize("  See, COMMENTS!! "))
        assertEquals("s", CommandParser.normalize("S."))
        assertEquals("3rd", CommandParser.normalize("3rd."))
    }
}
