package com.scrollsay.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandParserTest {
    @Test
    fun letterSAndScrollBothMeanNextReel() {
        assertEquals(VoiceCommand.Scroll, CommandParser.parseIdle("S"))
        assertEquals(VoiceCommand.Scroll, CommandParser.parseIdle("S."))
        assertEquals(VoiceCommand.Scroll, CommandParser.parseIdle("scroll"))
        assertEquals(VoiceCommand.Scroll, CommandParser.parseIdle("  Scroll down! "))
        assertEquals(VoiceCommand.Scroll, CommandParser.parseIdle("next reel"))
    }

    @Test
    fun commentsLikeAndSharePhrases() {
        assertEquals(VoiceCommand.OpenComments, CommandParser.parseIdle("see comments"))
        assertEquals(VoiceCommand.OpenComments, CommandParser.parseIdle("See the comments."))
        assertEquals(VoiceCommand.OpenComments, CommandParser.parseIdle("C comments"))
        assertEquals(VoiceCommand.Like, CommandParser.parseIdle("like"))
        assertEquals(VoiceCommand.Like, CommandParser.parseIdle("like this reel"))
        assertEquals(VoiceCommand.Like, CommandParser.parseIdle("double tap"))
        assertEquals(VoiceCommand.Share, CommandParser.parseIdle("share"))
        assertEquals(VoiceCommand.Share, CommandParser.parseIdle("share this video"))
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
    fun normalizationStripsPunctuationAndCase() {
        assertEquals("see comments", CommandParser.normalize("  See, COMMENTS!! "))
        assertEquals("s", CommandParser.normalize("S."))
        assertEquals("3rd", CommandParser.normalize("3rd."))
    }
}
