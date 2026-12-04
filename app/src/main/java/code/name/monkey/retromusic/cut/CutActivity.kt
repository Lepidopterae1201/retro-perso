package code.name.monkey.retromusic.cut

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.SeekBar
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import code.name.monkey.retromusic.extensions.applyAccent
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.activities.base.AbsThemeActivity
import code.name.monkey.retromusic.databinding.ActivityCutBinding
import code.name.monkey.retromusic.extensions.accentColor
import code.name.monkey.retromusic.extensions.colorButtons
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.helper.MusicPlayerRemote
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.repository.SongRepository
import code.name.monkey.retromusic.tags.TagRepository
import code.name.monkey.retromusic.util.MusicUtil
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject

/** Keeps or removes a part of a song, then saves a copy or replaces the file. */
class CutActivity : AbsThemeActivity() {

    private lateinit var binding: ActivityCutBinding
    private val songRepository by inject<SongRepository>()
    private val tagRepository by inject<TagRepository>()
    private lateinit var song: Song
    private lateinit var source: File
    private var player: MediaPlayer? = null

    /** The result waiting for the permission to overwrite the original. */
    private var pending: Pair<File, CutPlan>? = null

    private val writePermission =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            val waiting = pending
            pending = null
            if (it.resultCode == Activity.RESULT_OK && waiting != null) {
                overwrite(waiting.first, waiting.second)
            } else {
                busy(false)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCutBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applyAccent()
        binding.toolbar.setNavigationOnClickListener { finish() }

        song = songRepository.song(intent.getLongExtra(EXTRA_SONG, -1))
        source = File(song.data)
        if (!source.isFile || !AudioCutter.supports(source) || song.duration <= WaveformView.MINIMUM) {
            showToast(R.string.cut_unsupported)
            finish()
            return
        }
        binding.songTitle.text = "${song.title}\n${song.artistName}"
        binding.waveform.apply {
            accent = accentColor()
            duration = song.duration
            onSelectionChanged = {
                showTimes()
                resetPreview()
            }
            select(0, song.duration)
        }
        binding.mode.addOnButtonCheckedListener { _, id, checked ->
            if (checked) {
                binding.waveform.removing = id == R.id.remove
                showTimes()
                resetPreview()
            }
        }
        step(binding.startBack, -STEP, 0)
        step(binding.startForward, STEP, 0)
        step(binding.endBack, 0, -STEP)
        step(binding.endForward, 0, STEP)
        binding.preview.setOnClickListener { if (playing == null) play() else pausePreview() }
        binding.rewind.setOnClickListener { seekTo(heard - SKIP) }
        binding.fastForward.setOnClickListener { seekTo(heard + SKIP) }
        binding.seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    heard = progress.toLong()
                    binding.heardTime.text = getString(R.string.cut_heard, time(heard), time(plan().length))
                }
            }

            override fun onStartTrackingTouch(bar: SeekBar) {
                dragging = true
            }

            override fun onStopTrackingTouch(bar: SeekBar) {
                dragging = false
                seekTo(bar.progress.toLong())
            }
        })
        binding.save.setOnClickListener { chooseHowToSave() }
        showTimes()
        resetPreview()

        lifecycleScope.launch(Dispatchers.Default) {
            // One slice every 20 ms, enough to stay sharp when zoomed.
            val slices = (song.duration / 20).toInt().coerceIn(300, 100_000)
            Waveform.read(source, song.duration, slices) { peaks ->
                binding.waveform.post { binding.waveform.peaks = peaks }
            }
        }
    }

    private fun step(button: android.view.View, start: Long, end: Long) {
        button.setOnClickListener {
            binding.waveform.select(binding.waveform.start + start, binding.waveform.end + end)
        }
    }

    private fun plan() = with(binding.waveform) { CutPlan(start, end, removing, song.duration) }

    private fun time(millis: Long) = String.format(
        Locale.getDefault(), "%d:%04.1f", millis / 60_000, millis % 60_000 / 100 / 10f
    )

    private fun showTimes() {
        binding.startTime.text = time(binding.waveform.start)
        binding.endTime.text = time(binding.waveform.end)
        binding.resultTime.text = getString(R.string.cut_result_length, time(plan().length))
        // Nothing to save while the result is empty or the same song.
        binding.save.isEnabled = plan().length in 1 until song.duration
    }

    /** Where the listening is, in the result. */
    private var heard = 0L

    /** Back to the interesting part: the beginning, or just before the join. */
    private fun resetPreview() {
        stopPreview()
        val plan = plan()
        heard = if (plan.remove) (plan.start - LEAD).coerceAtLeast(0) else 0
        binding.seek.max = plan.length.toInt()
        showHeard()
    }

    private fun showHeard() {
        binding.seek.progress = heard.toInt()
        binding.heardTime.text = getString(R.string.cut_heard, time(heard), time(plan().length))
    }

    private fun seekTo(position: Long) {
        val plan = plan()
        heard = position.coerceIn(0, plan.length)
        showHeard()
        player?.let {
            val original = plan.original(heard)
            it.jump(original)
            binding.waveform.position = original
        }
    }

    private fun createPlayer(): MediaPlayer? {
        val created = MediaPlayer()
        return try {
            created.setDataSource(source.path)
            created.prepare()
            created.setOnSeekCompleteListener { seeking = false }
            created
        } catch (e: IOException) {
            created.release()
            showToast(R.string.cut_failed)
            null
        }
    }

    private var seeking = false

    private fun MediaPlayer.jump(position: Long) {
        seeking = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            seekTo(position, MediaPlayer.SEEK_CLOSEST)
        } else {
            seekTo(position.toInt())
        }
    }

    /** Plays what the result will sound like, skipping what is cut away. */
    private fun play() {
        MusicPlayerRemote.pauseSong()
        val started = player ?: createPlayer() ?: return
        player = started
        val plan = plan()
        if (heard >= plan.length) heard = 0
        started.jump(plan.original(heard))
        started.start()
        binding.preview.setText(R.string.cut_pause)
        playing?.cancel()
        playing = lifecycleScope.launch {
            while (isActive) {
                delay(20)
                if (seeking) continue
                val now = started.currentPosition.toLong()
                if (plan.remove && now >= plan.start && now < plan.end && plan.end < plan.duration) {
                    started.jump(plan.end)
                    continue
                }
                val finished = !started.isPlaying ||
                    (if (plan.remove) plan.end >= plan.duration && now >= plan.start else now >= plan.end)
                binding.waveform.position = now
                heard = if (finished) plan.length else plan.move(now) ?: heard
                if (!dragging) showHeard()
                if (finished) break
            }
            pausePreview()
        }
    }

    private var playing: Job? = null
    private var dragging = false

    private fun pausePreview() {
        playing?.cancel()
        playing = null
        player?.takeIf { it.isPlaying }?.pause()
        binding.preview.setText(R.string.cut_preview)
    }

    private fun stopPreview() {
        pausePreview()
        player?.release()
        player = null
        seeking = false
        binding.waveform.position = -1
    }

    private fun chooseHowToSave() {
        stopPreview()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.cut_save)
            .setItems(arrayOf(getString(R.string.cut_save_copy), getString(R.string.cut_replace))) { _, which ->
                if (which == 0) save(replace = false) else confirmReplace()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
            .colorButtons()
    }

    private fun confirmReplace() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.cut_replace)
            .setMessage(getString(R.string.cut_replace_confirm, source.name))
            .setPositiveButton(R.string.cut_replace) { _, _ -> save(replace = true) }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
            .colorButtons()
    }

    private fun busy(busy: Boolean) {
        binding.progress.isVisible = busy
        binding.save.isEnabled = !busy
        binding.preview.isEnabled = !busy
        listOf(binding.rewind, binding.fastForward, binding.seek).forEach { it.isEnabled = !busy }
        binding.waveform.isEnabled = !busy
    }

    private fun save(replace: Boolean) {
        val plan = plan()
        busy(true)
        lifecycleScope.launch {
            val result = File(cacheDir, "cut." + source.extension.lowercase())
            try {
                withContext(Dispatchers.IO) { AudioCutter.render(source, plan, result) }
                if (!replace) {
                    withContext(Dispatchers.IO) { saveCopy(result) }
                    showToast(R.string.cut_copy_saved)
                    finish()
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    pending = result to plan
                    val request = MediaStore.createWriteRequest(contentResolver, listOf(songUri()))
                    writePermission.launch(IntentSenderRequest.Builder(request).build())
                } else {
                    overwrite(result, plan)
                }
            } catch (e: Exception) {
                fail(e)
            } catch (e: OutOfMemoryError) {
                fail(e)
            }
        }
    }

    private fun fail(error: Throwable) {
        error.printStackTrace()
        showToast(R.string.cut_failed)
        busy(false)
    }

    private fun songUri(): Uri = MusicUtil.getSongFileUri(song.id)

    /** The original is set aside first, and put back if writing fails. */
    private fun overwrite(result: File, plan: CutPlan) {
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val backup = File(filesDir, "before-cut-" + source.name)
                    source.copyTo(backup, overwrite = true)
                    try {
                        write(result)
                    } catch (e: Exception) {
                        write(backup)
                        throw e
                    }
                    backup.delete()
                    result.delete()
                }
                tagRepository.moveMarkers(song, plan)
                MediaScannerConnection.scanFile(applicationContext, arrayOf(source.path), null, null)
                showToast(R.string.cut_replaced)
                finish()
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    private fun write(from: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val output = contentResolver.openOutputStream(songUri(), "wt") ?: throw IOException()
            output.use { out -> from.inputStream().use { it.copyTo(out) } }
        } else {
            from.copyTo(source, overwrite = true)
        }
    }

    /** Next to the original when the system allows it, in Music otherwise. */
    private fun saveCopy(result: File) {
        val name = "${source.nameWithoutExtension}-cut.${source.extension}"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val root = Environment.getExternalStorageDirectory().path + "/"
            val folder = source.parent.orEmpty() + "/"
            val beside = folder.takeIf { it.startsWith(root) }?.removePrefix(root)
            try {
                insert(result, name, beside ?: (Environment.DIRECTORY_MUSIC + "/"))
            } catch (e: IllegalArgumentException) {
                insert(result, name, Environment.DIRECTORY_MUSIC + "/")
            }
        } else {
            var target = File(source.parentFile, name)
            var number = 1
            while (target.exists()) {
                target = File(source.parentFile, "${source.nameWithoutExtension}-cut (${number++}).${source.extension}")
            }
            result.copyTo(target)
            MediaScannerConnection.scanFile(applicationContext, arrayOf(target.path), null, null)
        }
        result.delete()
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun insert(result: File, name: String, folder: String) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(
                MediaStore.MediaColumns.MIME_TYPE,
                if (source.extension.equals("mp3", true)) "audio/mpeg" else "audio/mp4"
            )
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = contentResolver.insert(collection, values) ?: throw IOException()
        try {
            val output = contentResolver.openOutputStream(uri) ?: throw IOException()
            output.use { out -> result.inputStream().use { it.copyTo(out) } }
        } catch (e: IOException) {
            contentResolver.delete(uri, null, null)
            throw e
        }
        contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    }

    override fun onStop() {
        stopPreview()
        super.onStop()
    }

    companion object {
        private const val EXTRA_SONG = "song"
        private const val STEP = 100L
        private const val LEAD = 3000L
        private const val SKIP = 5000L

        fun open(context: Context, song: Song) {
            context.startActivity(Intent(context, CutActivity::class.java).putExtra(EXTRA_SONG, song.id))
        }
    }
}
