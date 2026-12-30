package com.scrollsay.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageInterpreterTest {
    @Test
    fun partialAndFinalResultsBuildOneNote() {
        val interpreter = MessageInterpreter()

        assertEquals(MessageDecision.Draft("love this"), interpreter.onSpeech("love this", isFinal = false))
        assertEquals(MessageDecision.Draft("love this"), interpreter.onSpeech("love this", isFinal = true))
        assertEquals(MessageDecision.Draft("love this so much"), interpreter.onSpeech("so much", isFinal = false))
        assertEquals(MessageDecision.Draft("love this so much"), interpreter.onSpeech("so much", isFinal = true))
        assertEquals("love this so much", interpreter.draft)
    }

    @Test
    fun cumulativePartialAfterFinalDoesNotRepeatWords() {
        val interpreter = MessageInterpreter()
        interpreter.onSpeech("love this", isFinal = true)

        // Some recognizers keep sending the whole sentence in the next partial.
        assertEquals(
            MessageDecision.Draft("love this so much"),
            interpreter.onSpeech("love this so much", isFinal = false),
        )
        assertEquals(
            MessageDecision.Draft("love this so much"),
            interpreter.onSpeech("love this so much", isFinal = true),
        )
        assertEquals("love this so much", interpreter.draft)
    }

    @Test
    fun duplicateFinalResultIsIgnored() {
        val interpreter = MessageInterpreter()
        interpreter.onSpeech("watch this", isFinal = true)
        interpreter.onSpeech("watch this", isFinal = true)
        assertEquals("watch this", interpreter.draft)
    }

    @Test
    fun plainSendSendsTheNoteSoFar() {
        val interpreter = MessageInterpreter()
        interpreter.onSpeech("send this to Sam", isFinal = false)
        interpreter.onSpeech("send this to Sam", isFinal = true)

        assertEquals(MessageDecision.Send("send this to Sam"), interpreter.onSpeech("send", isFinal = false))
        assertEquals(MessageDecision.Send("send this to Sam"), interpreter.onSpeech("send it", isFinal = true))
    }

    @Test
    fun sendAtTheEndOfOnePhraseIsSplitOff() {
        val interpreter = MessageInterpreter()
        assertEquals(MessageDecision.Send("love this"), interpreter.onSpeech("love this send", isFinal = true))

        val second = MessageInterpreter()
        assertEquals(MessageDecision.Send("Watch this,"), second.onSpeech("Watch this, send now!", isFinal = true))

        val third = MessageInterpreter()
        assertEquals(MessageDecision.Send("hey look"), third.onSpeech("hey look send message", isFinal = true))
    }

    @Test
    fun commentAndReplyCanUsePostOrReplyAsSend() {
        val comment = MessageInterpreter()
        comment.onSpeech("this is nice", isFinal = true)
        assertEquals(
            MessageDecision.Send("this is nice"),
            comment.onSpeech("post", isFinal = false, extraSendCommands = setOf("post")),
        )
        assertEquals(
            MessageDecision.Send("this is nice"),
            comment.onSpeech("this is nice post", isFinal = true, extraSendCommands = setOf("post")),
        )

        val reply = MessageInterpreter()
        reply.onSpeech("thank you", isFinal = true)
        assertEquals(
            MessageDecision.Send("thank you"),
            reply.onSpeech("reply", isFinal = true, extraSendCommands = setOf("reply")),
        )

        // Without the extra word, "post" is ordinary note text.
        val share = MessageInterpreter()
        assertEquals(MessageDecision.Draft("post"), share.onSpeech("post", isFinal = true))
    }

    @Test
    fun sendInsideASentenceStaysPartOfTheNote() {
        val interpreter = MessageInterpreter()
        assertEquals(
            MessageDecision.Draft("I will send it tomorrow"),
            interpreter.onSpeech("I will send it tomorrow", isFinal = true),
        )
        assertEquals(
            MessageDecision.Draft("I will send it tomorrow see you then"),
            interpreter.onSpeech("see you then", isFinal = true),
        )
        assertEquals("I will send it tomorrow see you then", interpreter.draft)
    }

    @Test
    fun cancelWordsStopTheFlow() {
        val interpreter = MessageInterpreter()
        assertEquals(MessageDecision.Cancel, interpreter.onSpeech("cancel", isFinal = false))
        assertEquals(MessageDecision.Cancel, interpreter.onSpeech("never mind", isFinal = true))
        assertEquals(MessageDecision.Cancel, interpreter.onSpeech("stop sharing", isFinal = true))
        assertEquals(MessageDecision.Cancel, interpreter.onSpeech("can't so", isFinal = true))
    }

    @Test
    fun spokenEmojiNamesBecomeEmoji() {
        val interpreter = MessageInterpreter()
        assertEquals(
            MessageDecision.Draft("this is 😭 ❓"),
            interpreter.onSpeech("this is cry question mark", isFinal = true),
        )
        assertEquals("this is 😭 ❓", interpreter.draft)
        assertEquals(
            MessageDecision.Draft("so ❤️"),
            MessageInterpreter().onSpeech("so heart", isFinal = true),
        )
        assertEquals(
            MessageDecision.Draft("that is 🔥"),
            MessageInterpreter().onSpeech("that is fire", isFinal = true),
        )
    }

    @Test
    fun trailingCancelWordsStopTheFlow() {
        assertEquals(MessageDecision.Cancel, MessageInterpreter().onSpeech("never mind cancel", isFinal = true))
        assertEquals(MessageDecision.Cancel, MessageInterpreter().onSpeech("hello stop", isFinal = true))
        assertEquals(MessageDecision.Cancel, MessageInterpreter().onSpeech("cancel typing", isFinal = false))
    }

    @Test
    fun blankSpeechIsIgnored() {
        val interpreter = MessageInterpreter()
        assertEquals(MessageDecision.Ignore, interpreter.onSpeech("", isFinal = false))
        assertEquals(MessageDecision.Ignore, interpreter.onSpeech("   ", isFinal = true))
        assertEquals("", interpreter.draft)
    }

    @Test
    fun resetClearsTheDraftForTheNextPerson() {
        val interpreter = MessageInterpreter()
        interpreter.onSpeech("first note", isFinal = true)
        interpreter.reset()

        assertEquals("", interpreter.draft)
        assertEquals(MessageDecision.Draft("second note"), interpreter.onSpeech("second note", isFinal = true))
    }

    @Test
    fun veryLongNotesAreCapped() {
        val interpreter = MessageInterpreter(maxLength = 20)
        val result = interpreter.onSpeech("this note is much longer than twenty characters", isFinal = true)
        assertTrue(result is MessageDecision.Draft)
        assertTrue((result as MessageDecision.Draft).text.length <= 20)
    }
}
