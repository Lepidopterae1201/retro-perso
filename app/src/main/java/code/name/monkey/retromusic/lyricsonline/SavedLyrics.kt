package code.name.monkey.retromusic.lyricsonline

import code.name.monkey.retromusic.App
import code.name.monkey.retromusic.model.Song
import java.io.File

/** Lyrics chosen online, kept in the app: the music files are not modified. */
object SavedLyrics {

    private val directory get() = File(App.getContext().filesDir, "lyrics")

    private fun file(song: Song, extension: String): File {
        val name = "${song.title} - ${song.artistName}"
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").take(80)
        return File(directory, "$name.$extension")
    }

    fun synced(song: Song): File? = file(song, "lrc").takeIf { it.isFile }

    fun plain(song: Song): String? = file(song, "txt").takeIf { it.isFile }?.readText()

    fun isSaved(file: File) = file.parentFile == directory

    fun save(song: Song, result: LyricsResult) {
        remove(song)
        directory.mkdirs()
        val synced = result.synced
        if (synced != null) {
            file(song, "lrc").writeText(synced)
        } else {
            file(song, "txt").writeText(result.plain.orEmpty())
        }
    }

    fun remove(song: Song) {
        file(song, "lrc").delete()
        file(song, "txt").delete()
    }
}
