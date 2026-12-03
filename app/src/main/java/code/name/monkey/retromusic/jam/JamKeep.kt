package code.name.monkey.retromusic.jam

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import code.name.monkey.retromusic.model.Song
import java.io.File

/** Copies songs sent by guests to Music/Jam, where they stay after the Jam. */
@RequiresApi(Build.VERSION_CODES.Q)
fun keepJamSongs(context: Context, songs: List<Song>): Int = songs.count { song ->
    val resolver = context.contentResolver
    val source = File(song.data)
    val extension = source.extension.lowercase()
    val name = "${song.title} - ${song.artistName}"
        .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").take(120)
    val values = ContentValues().apply {
        put(MediaStore.Audio.Media.DISPLAY_NAME, "$name.$extension")
        put(
            MediaStore.Audio.Media.MIME_TYPE,
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "audio/mpeg"
        )
        put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/Jam")
        put(MediaStore.Audio.Media.IS_PENDING, 1)
    }
    val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val target = runCatching { resolver.insert(collection, values) }.getOrNull()
        ?: return@count false
    runCatching {
        resolver.openOutputStream(target)!!.use { output ->
            source.inputStream().use { it.copyTo(output) }
        }
        val done = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
        resolver.update(target, done, null, null)
    }.onFailure { resolver.delete(target, null, null) }.isSuccess
}
