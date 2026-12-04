package code.name.monkey.retromusic.tags

import androidx.annotation.Keep
import code.name.monkey.retromusic.cut.CutPlan
import code.name.monkey.retromusic.db.CommentEntity
import code.name.monkey.retromusic.db.ListenEntity
import code.name.monkey.retromusic.db.MarkerEntity
import code.name.monkey.retromusic.db.SongTagEntity
import code.name.monkey.retromusic.db.TagDao
import code.name.monkey.retromusic.db.TagEntity
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.repository.GenreRepository
import com.google.gson.Gson
import code.name.monkey.retromusic.repository.SongRepository
import code.name.monkey.retromusic.tags.TagLogic.SongRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class TagRepository(
    private val dao: TagDao,
    private val songRepository: SongRepository,
    private val genreRepository: GenreRepository
) {
    private val mutex = Mutex()

    /** Runs [block] off the main thread, after re-attaching data to moved or renumbered songs. */
    private suspend fun <T> synced(block: suspend (songs: List<Song>) -> T): T =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val songs = songRepository.allAudio()
                relink(songs)
                block(songs)
            }
        }

    private suspend fun relink(songs: List<Song>) {
        val refs = songs.map { SongRef(it.id, it.data, it.duration) }
        val byPath = refs.associateBy { it.path }
        val byId = refs.associateBy { it.id }

        val staleLinks = mutableListOf<SongTagEntity>()
        val newLinks = mutableListOf<SongTagEntity>()
        for (link in dao.songTags()) {
            val old = SongRef(link.songId, link.path, link.duration)
            val now = TagLogic.resolve(old, byPath, byId) ?: continue
            if (now != old) {
                staleLinks += link
                newLinks += link.copy(songId = now.id, path = now.path, duration = now.duration)
            }
        }
        dao.deleteSongTags(staleLinks)
        dao.insertSongTags(newLinks)

        dao.updateComments(dao.comments().mapNotNull { comment ->
            val old = SongRef(comment.songId, comment.path, comment.duration)
            val now = TagLogic.resolve(old, byPath, byId)
            if (now == null || now == old) null
            else comment.copy(songId = now.id, path = now.path, duration = now.duration)
        })

        dao.updateMarkers(dao.markers().mapNotNull { marker ->
            val old = SongRef(marker.songId, marker.path, marker.duration)
            val now = TagLogic.resolve(old, byPath, byId)
            if (now == null || now == old) null
            else marker.copy(songId = now.id, path = now.path, duration = now.duration)
        })

        dao.updateListens(dao.listens().mapNotNull { listen ->
            val old = SongRef(listen.songId, listen.path, listen.duration)
            val now = TagLogic.resolve(old, byPath, byId)
            if (now == null || now == old) null
            else listen.copy(songId = now.id, path = now.path, duration = now.duration)
        })
    }

    suspend fun allTags(): List<TagEntity> = synced { dao.tags() }

    suspend fun tagsOf(song: Song): List<TagEntity> = synced {
        val ids = dao.songTags().filter { it.songId == song.id }.map { it.tagId }.toSet()
        dao.tags().filter { it.id in ids }
    }

    /** Adds the tag to every song, reusing an existing tag that only differs by case or accents. */
    suspend fun addTag(name: String, songs: List<Song>) = synced {
        val key = TagLogic.normalize(name)
        if (key.isNotEmpty()) {
            val tagId = dao.tagByKey(key)?.id
                ?: dao.insertTag(TagEntity(name = name.trim(), key = key))
            dao.insertSongTags(songs.map { SongTagEntity(tagId, it.id, it.data, it.duration) })
        }
    }

    suspend fun removeTag(tag: TagEntity, song: Song) = synced {
        dao.deleteSongTags(dao.songTags().filter { it.tagId == tag.id && it.songId == song.id })
    }

    /** Tags carried by at least one of the songs. */
    suspend fun tagsOfAny(songs: List<Song>): List<TagEntity> = synced {
        val songIds = songs.map { it.id }.toSet()
        val tagIds = dao.songTags().filter { it.songId in songIds }.map { it.tagId }.toSet()
        dao.tags().filter { it.id in tagIds }
    }

    suspend fun removeTag(tag: TagEntity, songs: List<Song>) = synced {
        val songIds = songs.map { it.id }.toSet()
        dao.deleteSongTags(dao.songTags().filter { it.tagId == tag.id && it.songId in songIds })
    }

    /** False when another tag already has this name. */
    suspend fun renameTag(tag: TagEntity, name: String): Boolean = synced {
        val key = TagLogic.normalize(name)
        val other = dao.tagByKey(key)
        if (key.isEmpty() || (other != null && other.id != tag.id)) {
            false
        } else {
            dao.updateTag(tag.copy(name = name.trim(), key = key))
            true
        }
    }

    suspend fun deleteTag(tag: TagEntity) = synced {
        dao.deleteLinksOfTag(tag.id)
        dao.deleteTag(tag.id)
    }

    /** Songs carrying all the given tags. */
    suspend fun songsWithAll(tagIds: Set<Long>): List<Song> = synced { songs ->
        if (tagIds.isEmpty()) return@synced emptyList()
        val tagsBySong = dao.songTags().groupBy({ it.songId }, { it.tagId })
        songs.filter { tagsBySong[it.id]?.containsAll(tagIds) == true }
    }

    suspend fun commentsOf(song: Song): List<CommentEntity> = synced {
        dao.comments().filter { it.songId == song.id }
    }

    suspend fun addComment(song: Song, text: String) = addComment(listOf(song), text)

    suspend fun addComment(songs: List<Song>, text: String) = synced {
        val now = System.currentTimeMillis()
        songs.forEach { song ->
            dao.insertComment(
                CommentEntity(
                    songId = song.id, path = song.data, duration = song.duration,
                    text = text, createdAt = now, updatedAt = now
                )
            )
        }
    }

    suspend fun editComment(comment: CommentEntity, text: String) = synced {
        dao.updateComments(listOf(comment.copy(text = text, updatedAt = System.currentTimeMillis())))
    }

    suspend fun deleteComment(comment: CommentEntity) = synced { dao.deleteComment(comment) }

    /** Songs having a tag or a comment that contains the query. */
    suspend fun search(query: String): List<Song> = synced { songs ->
        val wanted = TagLogic.normalize(query)
        if (wanted.isEmpty()) return@synced emptyList()
        val tagIds = dao.tags().filter { wanted in it.key }.map { it.id }.toSet()
        val ids = dao.songTags().filter { it.tagId in tagIds }.map { it.songId }.toMutableSet()
        dao.comments().filter { wanted in TagLogic.normalize(it.text) }.forEach { ids += it.songId }
        songs.filter { it.id in ids }
    }

    suspend fun markersOf(song: Song): List<MarkerEntity> = synced {
        dao.markers().filter { it.songId == song.id }
    }

    suspend fun addMarker(song: Song, position: Long, label: String) = synced {
        dao.insertMarker(
            MarkerEntity(
                songId = song.id, path = song.data, duration = song.duration,
                position = position, label = label
            )
        )
    }

    /** After a song was cut in place: markers follow their moment, those cut away are removed. */
    suspend fun moveMarkers(song: Song, plan: CutPlan) = withContext(Dispatchers.IO) {
        mutex.withLock {
            for (marker in dao.markers().filter { it.path == song.data }) {
                val position = plan.move(marker.position)
                if (position == null) dao.deleteMarker(marker)
                else dao.updateMarkers(listOf(marker.copy(position = position)))
            }
        }
    }

    suspend fun updateMarker(marker: MarkerEntity) = synced {
        dao.updateMarkers(listOf(marker))
    }

    suspend fun deleteMarker(marker: MarkerEntity) = synced { dao.deleteMarker(marker) }

    suspend fun recordListen(song: Song) = withContext(Dispatchers.IO) {
        dao.insertListen(
            ListenEntity(
                songId = song.id, path = song.data, duration = song.duration,
                title = song.title, artist = song.artistName,
                playedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun listens(): List<ListenEntity> = synced { dao.listens() }

    suspend fun clearListens() = synced { dao.clearListens() }

    /** Genre name of every song, for the statistics. */
    suspend fun genresBySong(): Map<Long, String> = withContext(Dispatchers.IO) {
        genreRepository.genres()
            .flatMap { genre -> genreRepository.songs(genre.id).map { it.id to genre.name } }
            .toMap()
    }

    suspend fun exportJson(): String = synced {
        Gson().toJson(
            Annotations(
                dao.tags(), dao.songTags(), dao.comments(), dao.markers(), dao.listens()
            )
        )
    }

    /** Merges a backup into the current data; nothing existing is removed. */
    suspend fun importJson(json: String) = withContext(Dispatchers.IO) {
        val backup = Gson().fromJson(json, Annotations::class.java) ?: return@withContext
        mutex.withLock {
            val tagIds = backup.tags.associate { tag ->
                tag.id to (dao.tagByKey(tag.key)?.id ?: dao.insertTag(tag.copy(id = 0)))
            }
            dao.insertSongTags(backup.songTags.mapNotNull { link ->
                tagIds[link.tagId]?.let { link.copy(tagId = it) }
            })

            val comments = dao.comments().map { Triple(it.path, it.createdAt, it.text) }.toSet()
            backup.comments
                .filter { Triple(it.path, it.createdAt, it.text) !in comments }
                .forEach { dao.insertComment(it.copy(id = 0)) }

            val markers = dao.markers().map { Triple(it.path, it.position, it.label) }.toSet()
            backup.markers
                .filter { Triple(it.path, it.position, it.label) !in markers }
                .forEach { dao.insertMarker(it.copy(id = 0)) }

            val listens = dao.listens().map { it.path to it.playedAt }.toSet()
            backup.listens
                .filter { (it.path to it.playedAt) !in listens }
                .forEach { dao.insertListen(it.copy(id = 0)) }
        }
    }
}

@Keep
data class Annotations(
    val tags: List<TagEntity>,
    val songTags: List<SongTagEntity>,
    val comments: List<CommentEntity>,
    val markers: List<MarkerEntity>,
    val listens: List<ListenEntity>
)
