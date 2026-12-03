package code.name.monkey.retromusic.tags

import code.name.monkey.retromusic.tags.TagLogic.SongRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TagLogicTest {
    private fun resolve(stored: SongRef, vararg songs: SongRef) =
        TagLogic.resolve(stored, songs.associateBy { it.path }, songs.associateBy { it.id })

    @Test
    fun normalizeIgnoresCaseAndAccents() {
        assertEquals("creme brulee", TagLogic.normalize("  Crème Brûlée "))
    }

    @Test
    fun samePathWinsWhenIdChanges() {
        val now = SongRef(2, "/a.mp3", 10)
        assertEquals(now, resolve(SongRef(1, "/a.mp3", 10), now, SongRef(1, "/b.mp3", 10)))
    }

    @Test
    fun movedFileIsFoundById() {
        val now = SongRef(1, "/new/a.mp3", 10)
        assertEquals(now, resolve(SongRef(1, "/a.mp3", 10), now))
    }

    @Test
    fun reusedIdWithOtherDurationIsIgnored() {
        assertNull(resolve(SongRef(1, "/a.mp3", 10), SongRef(1, "/other.mp3", 99)))
    }
}
