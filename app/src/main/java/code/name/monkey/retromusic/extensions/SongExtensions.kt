package code.name.monkey.retromusic.extensions

import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.session.MediaSessionCompat.QueueItem
import android.net.Uri
import code.name.monkey.retromusic.jam.isJamGuestSong
import code.name.monkey.retromusic.model.Song
import java.io.File
import code.name.monkey.retromusic.util.MusicUtil

// Songs sent by Jam guests are plain files, unknown to the media library.
val Song.uri
    get() = if (isJamGuestSong) Uri.fromFile(File(data)) else MusicUtil.getSongFileUri(songId = id)

val Song.albumArtUri get() = MusicUtil.getMediaStoreAlbumCoverUri(albumId)

fun ArrayList<Song>.toMediaSessionQueue(): List<QueueItem> {
    return map { song ->
        val mediaDescription = MediaDescriptionCompat.Builder()
            .setMediaId(song.id.toString())
            .setTitle(song.title)
            .setSubtitle(song.artistName)
            .setIconUri(song.albumArtUri)
            .build()
        QueueItem(mediaDescription, song.hashCode().toLong())
    }
}
