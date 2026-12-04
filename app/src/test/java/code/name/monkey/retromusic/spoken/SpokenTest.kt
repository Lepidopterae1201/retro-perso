package code.name.monkey.retromusic.spoken

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenTest {

    private fun bytes(write: DataOutputStream.() -> Unit) =
        ByteArrayOutputStream().also { DataOutputStream(it).write() }.toByteArray()

    private fun box(type: String, vararg content: ByteArray) = bytes {
        writeInt(8 + content.sumOf { it.size })
        writeBytes(type)
        content.forEach { write(it) }
    }

    private fun ints(vararg values: Int) = bytes { values.forEach { writeInt(it) } }

    private fun chapters(content: ByteArray): List<Chapter> {
        val file = File.createTempFile("chapters", ".bin")
        return try {
            file.writeBytes(content)
            Chapters.read(file)
        } finally {
            file.delete()
        }
    }

    private fun id3Frame(id: String, body: ByteArray) = bytes {
        writeBytes(id)
        writeInt(body.size)
        writeShort(0)
        write(body)
    }

    private fun chap(start: Int, title: String) = id3Frame("CHAP", bytes {
        writeBytes("c")
        writeByte(0)
        write(ints(start, 0, -1, -1))
        write(id3Frame("TIT2", byteArrayOf(3) + title.toByteArray()))
    })

    @Test
    fun readsId3Chapters() {
        val frames = chap(60_000, "Été") + chap(0, "Début")
        val tag = bytes {
            writeBytes("ID3")
            writeByte(3)
            writeByte(0)
            writeByte(0)
            for (shift in 21 downTo 0 step 7) writeByte(frames.size shr shift and 0x7f)
            write(frames)
        }
        assertEquals(listOf(Chapter(0, "Début"), Chapter(60_000, "Été")), chapters(tag))
    }

    @Test
    fun readsNeroChapters() {
        val list = bytes {
            writeInt(0x01000000)
            writeInt(0)
            writeByte(1)
            writeLong(15_000_000)
            writeByte(3)
            writeBytes("Un!")
        }
        val file = box("ftyp", ints(0)) + box("moov", box("udta", box("chpl", list)))
        assertEquals(listOf(Chapter(1500, "Un!")), chapters(file))
    }

    @Test
    fun readsQuickTimeChapters() {
        fun sample(title: String) = bytes {
            writeShort(title.length)
            writeBytes(title)
        }
        val start = box("ftyp", ints(0))
        val samples = box("mdat", sample("One"), sample("Two"))
        val offset = start.size + 8
        val table = box(
            "stbl",
            box("stts", ints(0, 1, 2, 30_000)),
            box("stsz", ints(0, 5, 2)),
            box("stco", ints(0, 1, offset)),
            box("stsc", ints(0, 1, 1, 2, 1))
        )
        val sound = box("trak", box("tkhd", ints(0, 0, 0, 1)), box("tref", box("chap", ints(2))))
        val text = box(
            "trak", box("tkhd", ints(0, 0, 0, 2)),
            box("mdia", box("mdhd", ints(0, 0, 0, 1000)), box("minf", table))
        )
        val file = start + samples + box("moov", sound, text)
        assertEquals(listOf(Chapter(0, "One"), Chapter(30_000, "Two")), chapters(file))
    }

    @Test
    fun otherFilesHaveNoChapters() {
        assertTrue(chapters(ByteArray(64) { 1 }).isEmpty())
        assertTrue(chapters(ByteArray(3)).isEmpty())
    }

    @Test
    fun recognisesMarkedAndReservedFolders() {
        val marked = setOf("/sd/Livres")
        assertTrue(SpokenRules.isSpoken("/sd/Livres/a/b.mp3", marked))
        assertTrue(SpokenRules.isSpoken("/sd/Podcasts/b.mp3", emptySet()))
        assertTrue(!SpokenRules.isSpoken("/sd/Livres2/b.mp3", marked))
    }

    @Test
    fun oneFileCanBeClassedAgainstItsFolder() {
        assertTrue(SpokenRules.isSpoken("/sd/a.mp3", emptySet(), setOf("/sd/a.mp3")))
        assertTrue(!SpokenRules.isSpoken("/sd/Podcasts/a.mp3", emptySet(), excluded = setOf("/sd/Podcasts/a.mp3")))
    }

    @Test
    fun keepsOnlyPositionsWorthResuming() {
        assertEquals(60_000L, SpokenRules.toKeep(60_000, 100_000))
        assertNull(SpokenRules.toKeep(2_000, 100_000))
        assertNull(SpokenRules.toKeep(99_000, 100_000))
    }

    @Test
    fun shufflingLeavesSpokenOutUnlessThereIsNothingElse() {
        assertEquals(listOf(1, 3), SpokenRules.forShuffle(listOf(1, 2, 3)) { it == 2 })
        assertEquals(listOf(2), SpokenRules.forShuffle(listOf(2)) { true })
    }
}
