package code.name.monkey.retromusic.jam

/** [reaction] messages are made of emojis only: they also float across the screens. */
data class JamMessage(val number: Long, val name: String, val text: String, val reaction: Boolean)

class JamChat(private val now: () -> Long = System::currentTimeMillis) {

    private val messages = ArrayDeque<JamMessage>()
    private val lastBy = HashMap<String, Long>()
    private var count = 0L

    /** Returns false for an empty message or one sent too soon after the previous one. */
    @Synchronized
    fun say(name: String, text: String): Boolean {
        val clean = text.replace(Regex("[\\p{Cntrl}\\s]+"), " ").trim().take(MAX_LENGTH)
        if (clean.isEmpty()) return false
        val time = now()
        if (time - (lastBy[name] ?: (time - PAUSE)) < PAUSE) return false
        lastBy[name] = time
        messages.addLast(JamMessage(++count, name, clean, isEmojiOnly(clean)))
        if (messages.size > KEPT) messages.removeFirst()
        return true
    }

    /** Messages that came after the one numbered [number]. */
    @Synchronized
    fun since(number: Long): List<JamMessage> = messages.filter { it.number > number }

    companion object {
        const val MAX_LENGTH = 300
        private const val KEPT = 200
        private const val PAUSE = 400L
        private const val MAX_EMOJI_CHARS = 16

        fun isEmojiOnly(text: String): Boolean =
            text.length <= MAX_EMOJI_CHARS && text.any { it.code >= 0x2190 } &&
                text.codePoints().allMatch {
                    // Symbols and pictographs, plus the invisible parts of composed emojis.
                    it == ' '.code || it == 0x200D || it == 0xFE0F || it in 0x2190..0x2BFF ||
                        it in 0x1F000..0x1FAFF || it in 0xE0020..0xE007F
                }
    }
}
