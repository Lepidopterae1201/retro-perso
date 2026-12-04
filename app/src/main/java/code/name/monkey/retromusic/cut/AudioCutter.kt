package code.name.monkey.retromusic.cut

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey

/** Writes the result of a [CutPlan] to a file, without encoding anything again. Blocking. */
object AudioCutter {

    private val MPEG4 = setOf("m4a", "mp4", "m4b", "aac")

    fun supports(source: File) = source.extension.lowercase().let { it == "mp3" || it in MPEG4 - "aac" }

    fun render(source: File, plan: CutPlan, target: File) {
        if (source.extension.equals("mp3", ignoreCase = true)) {
            target.writeBytes(Mp3Cutter.cut(source.readBytes(), plan))
        } else {
            cutMpeg4(source, plan, target)
            copyTags(source, target)
        }
        if (target.length() == 0L) throw IOException("Empty result")
    }

    private fun cutMpeg4(source: File, plan: CutPlan, target: File) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(source.path)
            val index = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("No audio")
            val format = extractor.getTrackFormat(index)
            // Lossless ALAC and others cannot go through the system muxer.
            if (format.getString(MediaFormat.KEY_MIME) != MediaFormat.MIMETYPE_AUDIO_AAC) {
                throw IOException("Not AAC")
            }
            extractor.selectTrack(index)
            muxer = MediaMuxer(target.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val track = muxer.addTrack(format)
            muxer.start()
            val size = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
            } else 0
            val buffer = ByteBuffer.allocate(maxOf(size, 1 shl 18))
            val info = MediaCodec.BufferInfo()
            var removed = 0L
            var previous = 0L
            var written = 0
            while (true) {
                val read = extractor.readSampleData(buffer, 0)
                if (read < 0) break
                val time = extractor.sampleTime
                if (plan.keeps(time / 1000)) {
                    info.set(0, read, (time - removed).coerceAtLeast(0), MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    muxer.writeSampleData(track, buffer, info)
                    written++
                } else {
                    removed += time - previous
                }
                previous = time
                extractor.advance()
            }
            if (written == 0) throw IOException("Nothing left")
            muxer.stop()
        } catch (e: IllegalStateException) {
            throw IOException(e)
        } catch (e: IllegalArgumentException) {
            throw IOException(e)
        } finally {
            muxer?.release()
            extractor.release()
        }
    }

    /** The muxer writes no tags: they are copied afterwards, as far as possible. */
    private fun copyTags(source: File, target: File) {
        runCatching {
            val from = AudioFileIO.read(source).tag ?: return
            val file = AudioFileIO.read(target)
            val to = file.tagOrCreateAndSetDefault
            FieldKey.values().forEach { key ->
                runCatching { from.getFirst(key) }.getOrNull()?.takeIf { it.isNotEmpty() }
                    ?.let { runCatching { to.setField(key, it) } }
            }
            from.firstArtwork?.let { to.setField(it) }
            file.commit()
        }.onFailure { it.printStackTrace() }
    }
}
