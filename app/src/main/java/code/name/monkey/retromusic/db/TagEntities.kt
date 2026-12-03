package code.name.monkey.retromusic.db

import androidx.annotation.Keep
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Keep
@Entity(indices = [Index(value = ["key"], unique = true)])
data class TagEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    /** Name without case or accents, to avoid duplicates. */
    val key: String
)

@Keep
@Entity(primaryKeys = ["tagId", "songId"])
data class SongTagEntity(
    val tagId: Long,
    val songId: Long,
    val path: String,
    val duration: Long
)

@Keep
@Entity
data class CommentEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val songId: Long,
    val path: String,
    val duration: Long,
    val text: String,
    val createdAt: Long,
    val updatedAt: Long
)
