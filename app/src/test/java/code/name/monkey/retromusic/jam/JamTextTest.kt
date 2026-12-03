package code.name.monkey.retromusic.jam

import org.junit.Assert.assertEquals
import org.junit.Test

class JamTextTest {

    private fun misread(text: String) = String(text.toByteArray(), charset("windows-1252"))

    @Test
    fun repairsMisreadAccentsAndLeavesGoodTextAlone() {
        val line = "Dans l’ombre du soir… un grognement résonne"
        assertEquals(line, JamText.repair(misread(line)))
        assertEquals("$line\nÉté", JamText.repair(misread(line) + "\nÉté"))
        for (fine in listOf(line, "Âme câline", "NÃO", "Motörhead – «Bête»", "日本語")) {
            assertEquals(fine, JamText.repair(fine))
        }
    }
}
