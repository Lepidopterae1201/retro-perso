package code.name.monkey.retromusic.cut

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/** The shape of a song with a selection between two handles that can be dragged. */
class WaveformView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    var peaks = FloatArray(0)
        set(value) { field = value; invalidate() }
    var duration = 1L
    var start = 0L
        private set
    var end = 1L
        private set
    var removing = false
        set(value) { field = value; invalidate() }

    /** Moment being played, negative when nothing is. */
    var position = -1L
        set(value) { field = value; invalidate() }
    var accent = Color.GRAY
    var onSelectionChanged: () -> Unit = {}

    private var movingStart = true
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    private val margin = 12 * density

    // The part of the song on screen while zoomed; no span means the whole song.
    private var zoomStart = 0L
    private var zoomSpan = 0L
    private val shownStart get() = if (zoomSpan > 0) zoomStart else 0L
    private val shownSpan get() = if (zoomSpan > 0) zoomSpan else duration
    private var heldX = 0f
    private var fingerX = 0f

    /** Zooms around the handle, which stays under the finger. */
    private val zoom = Runnable {
        val span = minOf(ZOOM_SPAN, duration / 4).coerceAtLeast(MINIMUM * 2)
        if (span < duration) {
            val fraction = ((fingerX - margin) / (width - 2 * margin)).coerceIn(0f, 1f)
            zoomStart = (if (movingStart) start else end) - (fraction * span).toLong()
            zoomSpan = span
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            invalidate()
        }
    }

    fun select(from: Long, to: Long) {
        start = from.coerceIn(0, (duration - MINIMUM).coerceAtLeast(0))
        end = to.coerceIn(start + MINIMUM, maxOf(duration, start + MINIMUM))
        invalidate()
        onSelectionChanged()
    }

    private fun x(time: Long) = margin + (width - 2 * margin) * (time - shownStart) / shownSpan

    private fun time(x: Float) =
        (shownStart + ((x - margin) / (width - 2 * margin) * shownSpan).toLong()).coerceIn(0, duration)

    /** The loudest of the slices between two moments, nothing outside the song. */
    private fun peak(from: Long, to: Long): Float {
        if (peaks.isEmpty() || to <= 0 || from >= duration) return 0f
        val first = (from.coerceAtLeast(0) * peaks.size / duration).toInt().coerceAtMost(peaks.size - 1)
        val last = (to * peaks.size / duration).toInt().coerceIn(first + 1, peaks.size)
        var loudest = 0f
        for (i in first until last) loudest = maxOf(loudest, peaks[i])
        return loudest
    }

    override fun onDraw(canvas: Canvas) {
        val middle = height / 2f
        val step = (width - 2 * margin) / BARS
        for (i in 0 until BARS) {
            val from = shownStart + shownSpan * i / BARS
            val to = shownStart + shownSpan * (i + 1) / BARS
            if (to <= 0 || from >= duration) continue
            val left = margin + i * step
            val inside = from >= start && from < end
            paint.color = if (inside != removing) accent else Color.GRAY
            paint.alpha = if (inside != removing) 255 else 90
            val half = maxOf(density, peak(from, to) * middle * 0.95f)
            canvas.drawRect(left, middle - half, left + step * 0.8f, middle + half, paint)
        }
        paint.color = accent
        paint.alpha = 255
        for (time in listOf(start, end)) {
            canvas.drawRect(x(time) - density, 0f, x(time) + density, height.toFloat(), paint)
            canvas.drawCircle(x(time), if (time == start) margin else height - margin, margin * 0.8f, paint)
        }
        if (position >= 0) {
            paint.color = Color.RED
            canvas.drawRect(x(position) - density, 0f, x(position) + density, height.toFloat(), paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility") // The buttons below move the handles too.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        if (event.action == MotionEvent.ACTION_DOWN) {
            parent.requestDisallowInterceptTouchEvent(true)
            movingStart = abs(event.x - x(start)) < abs(event.x - x(end))
        }
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                fingerX = event.x
                // A finger that moves starts the wait again; a trembling one does not.
                if (event.action == MotionEvent.ACTION_DOWN || abs(event.x - heldX) > STILL * density) {
                    heldX = event.x
                    removeCallbacks(zoom)
                    if (zoomSpan == 0L) postDelayed(zoom, HOLD)
                }
                val time = time(event.x)
                if (movingStart) select(minOf(time, end - MINIMUM), end) else select(start, maxOf(time, start + MINIMUM))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> endZoom()
        }
        return true
    }

    private fun endZoom() {
        removeCallbacks(zoom)
        zoomSpan = 0
        invalidate()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(zoom)
        super.onDetachedFromWindow()
    }

    companion object {
        const val MINIMUM = 500L
        private const val BARS = 300
        private const val HOLD = 500L
        private const val STILL = 4
        private const val ZOOM_SPAN = 10_000L
    }
}
