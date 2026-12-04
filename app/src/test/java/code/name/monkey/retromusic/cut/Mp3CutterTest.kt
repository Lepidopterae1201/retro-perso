package code.name.monkey.retromusic.cut

import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Mp3CutterTest {
    // MPEG 1 layer III, 128 kbit/s, 44100 Hz, stereo: 417 bytes and 26.1 ms a frame.
    private fun frame(mark: Int) = ByteArray(417).also {
        it[0] = 0xff.toByte(); it[1] = 0xfb.toByte(); it[2] = 0x90.toByte()
        it[100] = mark.toByte()
    }

    private val id3 = "ID3".toByteArray() + byteArrayOf(3, 0, 0, 0, 0, 0, 5) + ByteArray(5) { 7 }
    private val song = (0 until 100).fold(id3) { all, i -> all + frame(i) }

    private fun marks(result: ByteArray): List<Int> {
        val audio = result.copyOfRange(id3.size + 417, result.size)
        return (audio.indices step 417).map { audio[it + 100].toInt() }
    }

    @Test
    fun keepsOnlyTheSelectionAndTheTag() {
        val result = Mp3Cutter.cut(song, CutPlan(261, 522, false, 2612))
        assertArrayEquals(id3, result.copyOf(id3.size))
        assertEquals((10 until 20).toList(), marks(result))
    }

    @Test
    fun removesTheSelection() {
        val result = Mp3Cutter.cut(song, CutPlan(261, 2360, true, 2612))
        assertEquals((0 until 10) + (91 until 100), marks(result))
    }

    @Test
    fun writesTheNewLengthAndReplacesTheOldHeader() {
        val once = Mp3Cutter.cut(song, CutPlan(0, 1306, false, 2612))
        val twice = Mp3Cutter.cut(once, CutPlan(0, 261, false, 1306))
        assertEquals("Xing", String(twice, id3.size + 36, 4))
        assertEquals(10, twice[id3.size + 47].toInt())
        assertEquals((0 until 10).toList(), marks(twice))
    }

    @Test(expected = IOException::class)
    fun refusesOtherFiles() {
        Mp3Cutter.cut(ByteArray(5000), CutPlan(0, 10, false, 100))
    }

    @Test
    fun movesMoments() {
        assertEquals(5L, CutPlan(10, 20, true, 100).original(5))
        assertEquals(20L, CutPlan(10, 20, true, 100).original(10))
        assertEquals(15L, CutPlan(10, 20, false, 100).original(5))
        val removed = CutPlan(10, 20, true, 100)
        assertEquals(5L, removed.move(5))
        assertNull(removed.move(15))
        assertEquals(20L, removed.move(30))
        assertEquals(90L, removed.length)
        assertEquals(5L, CutPlan(10, 20, false, 100).move(15))
    }
}
