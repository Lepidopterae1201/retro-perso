package code.name.monkey.retromusic.jam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JamChatTest {

    @Test
    fun keepsMessagesAndSlowsDownFloods() {
        var time = 1000L
        val chat = JamChat { time }
        assertTrue(chat.say("a", "  salut\n toi "))
        assertFalse(chat.say("a", "trop vite"))
        assertFalse(chat.say("b", "   "))
        time += 1000
        assertTrue(chat.say("a", "🔥"))
        assertEquals(listOf("salut toi", "🔥"), chat.since(0).map { it.text })
        assertEquals(listOf(true), chat.since(1).map { it.reaction })
    }

    @Test
    fun onlyEmojisAreReactions() {
        listOf("❤️", "👏👏", "👨‍👩‍👧", "🎉 🎉").forEach { assertTrue(it, JamChat.isEmojiOnly(it)) }
        listOf("ok 👍", "123", "!!", "é").forEach { assertFalse(it, JamChat.isEmojiOnly(it)) }
    }

    @Test
    fun readsRangeHeaders() {
        assertEquals(0L..9L, JamAudio.range("bytes=0-", 10))
        assertEquals(2L..4L, JamAudio.range("bytes=2-4", 10))
        assertEquals(7L..9L, JamAudio.range("bytes=-3", 10))
        assertNull(JamAudio.range("bytes=10-", 10))
        assertNull(JamAudio.range("lines=1-2", 10))
    }
}
