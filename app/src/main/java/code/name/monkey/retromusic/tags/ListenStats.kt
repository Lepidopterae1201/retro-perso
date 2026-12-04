package code.name.monkey.retromusic.tags

import code.name.monkey.retromusic.db.ListenEntity
import java.util.Calendar
import java.util.TimeZone

object ListenStats {
    /** A playback counts after half of the song or four minutes, whichever comes first. */
    fun isSignificant(playedMillis: Long, duration: Long): Boolean =
        duration > 0 && playedMillis >= minOf(duration / 2, 4 * 60_000L)

    enum class Period(val days: Int) { WEEK(7), MONTH(30), YEAR(365), ALL(0) }

    fun since(period: Period, now: Long): Long =
        if (period == Period.ALL) 0 else now - period.days * 86_400_000L

    /** Most frequent keys first, with their number of listens. */
    fun top(listens: List<ListenEntity>, limit: Int, key: (ListenEntity) -> String): List<Pair<String, Int>> =
        listens.groupingBy(key).eachCount().toList()
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
            .take(limit)

    /** First and last instant of the local days picked, given as UTC midnights by the date picker. */
    fun dayRange(first: Long, last: Long, zone: TimeZone = TimeZone.getDefault()): LongRange {
        fun local(utc: Long, days: Int): Long {
            val day = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utc }
            return Calendar.getInstance(zone).apply {
                clear()
                set(day[Calendar.YEAR], day[Calendar.MONTH], day[Calendar.DAY_OF_MONTH])
                add(Calendar.DAY_OF_MONTH, days)
            }.timeInMillis
        }
        return local(first, 0)..local(last, 1) - 1
    }

    /** [timeline] with the empty days or months between [from] and [to] shown as zero. */
    fun filledTimeline(listens: List<ListenEntity>, byMonth: Boolean, from: Long, to: Long): List<Pair<Long, Int>> {
        val counts = timeline(listens, byMonth).toMap()
        val calendar = Calendar.getInstance()
        val slots = mutableListOf<Pair<Long, Int>>()
        var slot = startOf(from, byMonth, calendar)
        while (slot <= to) {
            slots += slot to (counts[slot] ?: 0)
            calendar.timeInMillis = slot
            calendar.add(if (byMonth) Calendar.MONTH else Calendar.DAY_OF_MONTH, 1)
            slot = calendar.timeInMillis
        }
        return slots
    }

    private fun startOf(time: Long, byMonth: Boolean, calendar: Calendar): Long {
        calendar.timeInMillis = time
        if (byMonth) calendar.set(Calendar.DAY_OF_MONTH, 1)
        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }

    /** Listens per day, or per month for long periods, oldest first. */
    fun timeline(listens: List<ListenEntity>, byMonth: Boolean): List<Pair<Long, Int>> {
        val calendar = Calendar.getInstance()
        return listens.groupingBy { startOf(it.playedAt, byMonth, calendar) }.eachCount().toList().sortedBy { it.first }
    }
}
