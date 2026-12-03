package code.name.monkey.retromusic.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface TagDao {
    @Query("SELECT * FROM TagEntity ORDER BY `key`")
    suspend fun tags(): List<TagEntity>

    @Query("SELECT * FROM TagEntity WHERE `key` = :key")
    suspend fun tagByKey(key: String): TagEntity?

    @Insert
    suspend fun insertTag(tag: TagEntity): Long

    @Update
    suspend fun updateTag(tag: TagEntity)

    @Query("DELETE FROM TagEntity WHERE id = :tagId")
    suspend fun deleteTag(tagId: Long)

    @Query("SELECT * FROM SongTagEntity")
    suspend fun songTags(): List<SongTagEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSongTags(links: List<SongTagEntity>)

    @Delete
    suspend fun deleteSongTags(links: List<SongTagEntity>)

    @Query("DELETE FROM SongTagEntity WHERE tagId = :tagId")
    suspend fun deleteLinksOfTag(tagId: Long)

    @Query("SELECT * FROM CommentEntity ORDER BY createdAt DESC")
    suspend fun comments(): List<CommentEntity>

    @Insert
    suspend fun insertComment(comment: CommentEntity)

    @Update
    suspend fun updateComments(comments: List<CommentEntity>)

    @Delete
    suspend fun deleteComment(comment: CommentEntity)

    @Query("SELECT * FROM MarkerEntity ORDER BY position")
    suspend fun markers(): List<MarkerEntity>

    @Insert
    suspend fun insertMarker(marker: MarkerEntity)

    @Update
    suspend fun updateMarkers(markers: List<MarkerEntity>)

    @Delete
    suspend fun deleteMarker(marker: MarkerEntity)

    @Query("SELECT * FROM ListenEntity ORDER BY playedAt DESC")
    suspend fun listens(): List<ListenEntity>

    @Insert
    suspend fun insertListen(listen: ListenEntity)

    @Update
    suspend fun updateListens(listens: List<ListenEntity>)

    @Query("DELETE FROM ListenEntity")
    suspend fun clearListens()
}
