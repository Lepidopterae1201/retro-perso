package code.name.monkey.retromusic.cut

/** What remains of a song of [duration] ms after keeping or removing [start] until [end]. */
data class CutPlan(val start: Long, val end: Long, val remove: Boolean, val duration: Long) {

    val kept: List<LongRange>
        get() = if (remove) {
            listOf(0 until start, end until duration).filterNot { it.isEmpty() }
        } else {
            listOf(start until end)
        }

    val length get() = if (remove) duration - (end - start) else end - start

    /** The moment of the original heard at [position] of the result. */
    fun original(position: Long) = when {
        !remove -> start + position
        position < start -> position
        else -> position + (end - start)
    }

    /** Where a moment of the original ends up in the result; null when it was cut away. */
    fun move(position: Long): Long? = when {
        !remove -> if (position in start until end) position - start else null
        position < start -> position
        position < end -> null
        else -> position - (end - start)
    }

    fun keeps(position: Long) = if (remove) position < start || position >= end
    else position >= start && position < end
}
