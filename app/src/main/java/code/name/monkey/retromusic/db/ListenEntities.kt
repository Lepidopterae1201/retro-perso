package code.name.monkey.retromusic.db

import androidx.annotation.Keep
import androidx.room.Entity
import androidx.room.PrimaryKey

@Keep
@Entity
data class MarkerEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val songId: Long,
    val path: String,
    val duration: Long,
    val position: Long,
    val label: String
)

/** One significant playback. Title and artist are kept so statistics survive file removal. */
@Keep
@Entity
data class ListenEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val songId: Long,
    val path: String,
    val duration: Long,
    val title: String,
    val artist: String,
    val playedAt: Long
)
