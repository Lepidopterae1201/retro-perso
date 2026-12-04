package code.name.monkey.retromusic.fragments.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHistoryTest {
    @Test
    fun newestFirstWithoutDuplicates() {
        assertEquals(listOf("Abc", "de"), SearchHistory.add(listOf("de", "abc"), " Abc "))
        assertEquals(listOf("de"), SearchHistory.add(listOf("de"), "a"))
        val full = (1..10).map { "q$it" }
        assertEquals(10, SearchHistory.add(full, "new").size)
    }

    @Test
    fun survivesEncoding() {
        val history = listOf("a b", "c, d")
        assertEquals(history, SearchHistory.decode(SearchHistory.encode(history)))
        assertEquals(emptyList<String>(), SearchHistory.decode(""))
    }
}
