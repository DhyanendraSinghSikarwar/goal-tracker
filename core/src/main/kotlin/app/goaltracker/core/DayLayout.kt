package app.goaltracker.core

import java.time.LocalDate

/** A session before it has a place in the day. */
data class Slot(
    val id: String,
    val goalId: Int,
    val date: LocalDate,
    /** Fixed time, or null when the app picks one. */
    val at: Int?,
    val part: DayPart,
    val length: Int,
    val extra: Boolean = false,
    /** How many classes are done in it. */
    val classes: Int = 1,
    /** Stays at [at], whatever else is there. */
    val exact: Boolean = false,
)

/** A session with its place in the day. [at] is null when nothing was free. */
data class Placed(val slot: Slot, val at: Int?, val shiftedFor: String? = null)

/** Puts the sessions of one day around sleep, fixed hours and one-off events. */
class DayLayout(private val settings: Settings, events: List<Event>) {

    private val eventsByDate = events.groupBy { it.date }

    data class Busy(val from: Int, val to: Int, val name: String, val kind: Kind)

    enum class Kind { SLEEP, FIXED, EVENT, SESSION }

    /** Sleep, fixed hours and events of the date, cut at midnight. */
    fun busy(date: LocalDate): List<Busy> = buildList {
        fun add(from: Int, to: Int, name: String, kind: Kind, today: Boolean, yesterday: Boolean) {
            if (from < to) { if (today) add(Busy(from, to, name, kind)) } else {
                if (yesterday && to > 0) add(Busy(0, to, name, kind))
                if (today) add(Busy(from, DAY, name, kind))
            }
        }
        add(settings.sleep.from, settings.sleep.to, "Sleep", Kind.SLEEP, today = true, yesterday = true)
        for (b in settings.fixed) add(b.from, b.to, b.name, Kind.FIXED, settings.weekday(date) in b.days, settings.weekday(date.minusDays(1)) in b.days)
        for (e in eventsByDate[date].orEmpty()) add(e.from, e.to, e.name, Kind.EVENT, today = true, yesterday = false)
        for (e in eventsByDate[date.minusDays(1)].orEmpty()) if (e.to < e.from) add(Busy(0, e.to, e.name, Kind.EVENT))
    }.sortedBy { it.from }

    fun place(date: LocalDate, slots: List<Slot>, taken: List<Busy> = emptyList()): List<Placed> {
        val busy = (busy(date) + taken).toMutableList()
        val out = HashMap<String, Placed>()
        fun take(s: Slot, at: Int, shiftedFor: String?) {
            busy += Busy(at, at + s.length, "", Kind.SESSION)
            out[s.id] = Placed(s, at, shiftedFor)
        }
        for (s in slots) if (s.exact) take(s, s.at!!, null)
        // Fixed times first. One that clashes looks for another time the same day.
        val clashing = mutableListOf<Pair<Slot, String>>()
        for (s in slots.filter { it.at != null && !it.exact }.sortedBy { it.at }) {
            val at = s.at!!
            val clash = busy.firstOrNull { it.from < at + s.length && at < it.to } ?: if (at + s.length > DAY) Busy(0, 0, "midnight", Kind.SLEEP) else null
            if (clash == null) take(s, at, null) else clashing += s to clash.name.ifEmpty { "another session" }
        }
        for ((s, why) in clashing) free(busy, s.length, partOf(s.at!!))?.let { take(s, it, why) } ?: run { out[s.id] = Placed(s, null, why) }
        for (s in slots.filter { it.at == null }) free(busy, s.length, s.part)?.let { take(s, it, null) } ?: run { out[s.id] = Placed(s, null) }
        return slots.map { out.getValue(it.id) }
    }

    /** First free start in the part of the day, else anywhere. Leaves the free time the person asked for. */
    fun free(busy: List<Busy>, length: Int, part: DayPart): Int? {
        val used = merge(busy)
        if (DAY - used.sumOf { it.to - it.from } - length < settings.freeMinutes) return null
        val order = if (part == DayPart.ANY) listOf(DayPart.EVENING, DayPart.MORNING, DayPart.AFTERNOON) else listOf(part, DayPart.EVENING, DayPart.MORNING, DayPart.AFTERNOON)
        for (p in order.distinct()) {
            val (from, to) = when (p) {
                DayPart.MORNING -> 5 * 60 to 12 * 60
                DayPart.AFTERNOON -> 12 * 60 to 17 * 60
                else -> 17 * 60 to DAY
            }
            var start = 0
            for (b in used + Range(DAY, DAY)) {
                // A 15-minute breath after whatever came before, on the quarter hour.
                val s = maxOf(if (start == 0) 0 else start + PAUSE, from).let { (it + 14) / 15 * 15 }
                if (s < to && s + length <= b.from) return s
                start = b.to
            }
        }
        return null
    }

    companion object {
        const val DAY = 24 * 60
        private const val PAUSE = 15

        fun partOf(at: Int): DayPart = if (at < 12 * 60) DayPart.MORNING else if (at < 17 * 60) DayPart.AFTERNOON else DayPart.EVENING

        fun merge(busy: List<Busy>): List<Range> {
            val out = mutableListOf<Range>()
            for (b in busy.sortedBy { it.from }) {
                val last = out.lastOrNull()
                if (last != null && b.from <= last.to) out[out.size - 1] = Range(last.from, maxOf(last.to, b.to)) else out += Range(b.from, b.to)
            }
            return out
        }
    }
}
