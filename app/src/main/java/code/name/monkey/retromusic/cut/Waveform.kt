package code.name.monkey.retromusic.cut

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** The loudest sample of each slice of a song, between 0 and 1. */
object Waveform {

    suspend fun read(file: File, duration: Long, slices: Int, onProgress: (FloatArray) -> Unit) {
        val context = currentCoroutineContext()
        val peaks = FloatArray(slices)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.path)
            val index = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return
            val format = extractor.getTrackFormat(index)
            extractor.selectTrack(index)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var buffers = 0
            while (true) {
                context.ensureActive()
                if (!inputDone) {
                    val input = codec.dequeueInputBuffer(10_000)
                    if (input >= 0) {
                        val read = extractor.readSampleData(codec.getInputBuffer(input)!!, 0)
                        if (read < 0) {
                            codec.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(input, 0, read, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val output = codec.dequeueOutputBuffer(info, 10_000)
                if (output >= 0) {
                    val samples = codec.getOutputBuffer(output)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                    var peak = 0
                    // One sample in eight is enough to draw.
                    for (i in 0 until info.size / 2 step 8) peak = maxOf(peak, abs(samples[i].toInt()))
                    val slice = (info.presentationTimeUs / 1000 * slices / duration.coerceAtLeast(1))
                        .toInt().coerceIn(0, slices - 1)
                    peaks[slice] = maxOf(peaks[slice], peak / 32768f)
                    codec.releaseOutputBuffer(output, false)
                    if (++buffers % 500 == 0) onProgress(peaks.copyOf())
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            onProgress(peaks.copyOf())
        } catch (e: java.io.IOException) {
            e.printStackTrace()
        } catch (e: RuntimeException) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            e.printStackTrace() // The song can still be cut without its picture.
        } finally {
            codec?.release()
            extractor.release()
        }
    }
}
