package app.goaltracker.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** One session on a day, with its number in the goal and what happened to it. */
data class Session(
    val slot: String,
    val goal: Goal,
    val date: LocalDate,
    /** Null when nothing was free that day. Such a session doesn't count towards the finish date. */
    val at: Int?,
    val length: Int,
    val number: Int?,
    val title: String?,
    val status: Status?,
    val extra: Boolean = false,
    val shiftedFor: String? = null,
    /** True when an earlier session with this number wasn't finished. */
    val continued: Boolean = false,
    /** True when this class had a session before and needs one more. */
    val again: Boolean = false,
    /** The classes after [number], when this session does more than one. */
    val more: List<Numbered> = emptyList(),
    /** How many classes it holds. Known for a past session too, whose numbers aren't. */
    val classes: Int = 1 + more.size,
) {
    val end: Int? get() = at?.plus(length)
    val numbers: List<Int> get() = listOfNotNull(number) + more.map { it.number }
    /** The names of its classes, where the plan has them. */
    val topics: List<String> get() = listOfNotNull(title) + more.mapNotNull { it.title }
    val topic: String? get() = topics.joinToString(" + ").ifEmpty { null }
    val sources: List<Source> get() = if (number == null) goal.spec.sourcesOf(null) else numbers.flatMap { goal.spec.sourcesOf(it) }.distinct()
    val places: List<Source> get() = if (number == null) goal.spec.placesOf(null) else numbers.flatMap { goal.spec.placesOf(it) }.distinct()
}

data class Forecast(
    val goal: Goal,
    val done: Int,
    val total: Int,
    /** Finish date if every session from now on is done. Null when the days never add up. */
    val onSchedule: LocalDate?,
    /** Finish date at the pace of the last four weeks. Null when there is no reason to doubt the schedule. */
    val atPace: LocalDate?,
    /** Of the sessions planned in the last four weeks: how many were planned, and how many got done. */
    val recentPlanned: Int,
    val recentDone: Int,
    val neverAtPace: Boolean,
) {
    val left: Int get() = total - done
    val finished: Boolean get() = total > 0 && left <= 0
    val expected: LocalDate? get() = if (neverAtPace) null else atPace ?: onSchedule
    /** Days the expected finish is after the date the person is working towards. */
    val daysLate: Int get() = daysBetween(goal.target, expected)
    val daysLateOnSchedule: Int get() = daysBetween(goal.target, onSchedule)
    private fun daysBetween(a: LocalDate?, b: LocalDate?) = if (a == null || b == null) 0 else maxOf(0, ChronoUnit.DAYS.between(a, b).toInt())
}

data class Milestone(val name: String, val goals: List<Goal>, val date: LocalDate?)

/** How one change moves one finish date. Negative days mean earlier. */
data class Shift(val name: String, val before: LocalDate?, val after: LocalDate?, val isMilestone: Boolean = false) {
    val days: Int? get() = if (before == null || after == null) null else ChronoUnit.DAYS.between(before, after).toInt()
}

/** One way to deal with missed sessions. */
data class CatchUp(val kind: Kind, val extras: List<Extra>, val finish: LocalDate?, val daysLate: Int) {
    enum class Kind { EXTRA_SESSIONS, KEEP_SCHEDULE, KEEP_PACE }
}

/**
 * Works out the whole schedule from one [AppState]: it walks forward day by day, puts every session
 * around the fixed hours, and counts each goal down to its finish date.
 */
class Planner(val state: AppState, val today: LocalDate) {

    private val layout = DayLayout(state.settings, state.events)
    private val active = state.goals.filter { it.active && it.days.isNotEmpty() || it.active && hasLooseSlots(it) }
    private val done = state.goals.associate { it.id to state.doneNumbers(it) }
    private val open = state.goals.associate { it.id to state.openNumbers(it).size }
    private val started = state.goals.associate { it.id to state.startedNumbers(it) }
    private val movesByDate = state.moves.values.groupBy { it.date }
    private val days = sortedMapOf<LocalDate, List<Session>>()
    private val finish = HashMap<Int, LocalDate>()
    private val regular = HashMap<Int, MutableList<LocalDate>>()

    init { walk() }

    private fun hasLooseSlots(g: Goal) = state.extras.any { it.goalId == g.id } || state.moves.keys.any { it.startsWith("${g.id}|") }

    // ---- places in the schedule ----

    /** The unmarked places a goal has on a date, before they get a time. */
    private fun slotsOn(g: Goal, date: LocalDate): List<Slot> = buildList {
        val id = "${g.id}|$date"
        fun put(slot: String, at: Int?, length: Int, extra: Boolean, exact: Boolean = false) {
            if (slot !in state.skips) add(Slot(slot, g.id, date, at, g.spec.part, length, extra, if (g.isHabit) 1 else state.classesIn(slot), exact && at != null))
        }
        if (isRegular(g, date) && id !in state.moves) put(id, g.timeOn(state.settings.weekday(date)), g.length, false)
        g.spec.extra?.at?.get(state.settings.weekday(date))?.let { at -> if (g.onItsWay(date) && date <= g.spec.extra.until && "$id|x" !in state.moves) put("$id|x", at, g.length, true) }
        for (m in movesByDate[date].orEmpty()) if (m.slot.startsWith("${g.id}|")) put(m.slot, m.at, m.length ?: g.length, 'x' in m.slot, m.exact)
        for (x in state.extras) if (x.goalId == g.id && x.date == date && x.slot !in state.moves) put(x.slot, x.at, g.length, true)
    }

    private fun isRegular(g: Goal, date: LocalDate) =
        g.onItsWay(date) && state.settings.weekday(date) in g.days

    private fun Goal.onItsWay(date: LocalDate) = date >= since && (spec.start == null || date >= spec.start) && date !in state.settings.daysOff

    private fun walk() {
        val undone = active.associate { g -> g.id to ArrayDeque(state.openNumbers(g)) }
        val begun = done.flatMap { (id, ns) -> ns.map { id to it } }.toHashSet()
        val horizon = today.plusDays(HABIT_DAYS)
        val limit = today.plusDays(MAX_DAYS)
        var date = today
        while (date <= limit) {
            val open = active.filter { it.isHabit || undone.getValue(it.id).isNotEmpty() }
            if (date > horizon && open.none { !it.isHabit }) break
            val marked = markedOn(date)
            val slots = open.flatMap { slotsOn(it, date) }.filter { it.id !in state.marks }
            val taken = marked.mapNotNull { m -> m.at?.takeIf { m.status != Status.MISSED }?.let { DayLayout.Busy(it, it + m.length, "", DayLayout.Kind.SESSION) } }
            val placed = layout.place(date, slots, taken)
            // Session numbers follow the clock, so an earlier session gets the earlier number.
            val sessions = placed.sortedBy { it.at ?: Int.MAX_VALUE }.map { p ->
                val g = open.first { it.id == p.slot.goalId }
                val queue = undone.getValue(g.id)
                val numbers = if (g.isHabit || p.at == null) emptyList() else List(minOf(p.slot.classes, queue.size)) { queue.removeFirst() }
                val number = numbers.firstOrNull()
                if (!g.isHabit && p.at != null && number == null) return@map null
                if (number != null && queue.isEmpty()) finish[g.id] = date
                if (p.at != null) repeat(maxOf(1, numbers.size)) { regular.getOrPut(g.id) { mutableListOf() } += date }
                Session(p.slot.id, g, date, p.at, p.slot.length, number, number?.let(g::title), null, p.slot.extra, p.shiftedFor, number in started.getValue(g.id), number != null && !begun.add(g.id to number), numbers.drop(1).map { Numbered(it, g.title(it)) })
            }.filterNotNull()
            if (sessions.isNotEmpty() || marked.isNotEmpty()) days[date] = order(marked + sessions)
            date = date.plusDays(1)
        }
    }

    private fun markedOn(date: LocalDate): List<Session> = state.marks.values.filter { it.date == date }.mapNotNull { m ->
        state.goal(m.goalId)?.let { Session(m.slot, it, date, m.at, m.length, m.number, m.title, m.status, m.extra, more = m.more) }
    }

    private fun order(s: List<Session>) = s.sortedBy { it.at ?: Int.MAX_VALUE }

    // ---- what a day looks like ----

    fun sessionsOn(date: LocalDate): List<Session> = if (date >= today) days[date].orEmpty() else {
        val open = active.flatMap { slotsOn(it, date) }.filter { it.id !in state.marks }
        val placed = layout.place(date, open)
        order(markedOn(date) + placed.map { p -> Session(p.slot.id, state.goal(p.slot.goalId)!!, date, p.at, p.slot.length, null, null, null, p.slot.extra, p.shiftedFor, classes = p.slot.classes) })
    }

    /** The next session of the same goal, or null when there is none in the next months. */
    fun nextAfter(s: Session): Session? = (0L..NEXT_DAYS).firstNotNullOfOrNull { n ->
        val d = s.date.plusDays(n)
        if (d < today) null else sessionsOn(d).firstOrNull { it.goal.id == s.goal.id && it.slot != s.slot && it.status == null && it.at != null && (n > 0 || it.at > (s.at ?: 0)) }
    }

    /** Places of the day that the person can't use. */
    fun skippedOn(date: LocalDate): List<Pair<Skip, Goal>> = state.skips.values.filter { it.date == date }.mapNotNull { k -> state.goal(k.slot.substringBefore('|').toInt())?.takeIf { it.active }?.let { k to it } }

    fun busyOn(date: LocalDate): List<DayLayout.Busy> = layout.busy(date)

    /** Past sessions that nobody marked, newest first. */
    fun unmarked(back: Int = 14): List<Session> =
        (1..back).flatMap { n -> sessionsOn(today.minusDays(n.toLong())).filter { it.status == null && it.at != null } }

    /** Sessions whose time is over and that have no answer yet, the latest first. [now] is in minutes of today. */
    fun waiting(now: Int): List<Session> = sessionsOn(today).filter { it.status == null && it.at != null && it.end!! <= now }.reversed() + unmarked()

    fun testsDue(): List<ShortTest> = if (!state.settings.shortTests) emptyList() else state.tests.filter { !it.done && it.date <= today && state.goal(it.goalId)?.active == true }

    // ---- finish dates ----

    fun forecast(goal: Goal): Forecast {
        val total = goal.total + if (goal.isHabit) 0 else (1..goal.total).sumOf { state.rounds(goal.id, it) - 1 }
        val doneCount = total - (open[goal.id] ?: 0)
        val (planned, did) = recent(goal)
        val sched = finish[goal.id]
        val left = total - doneCount
        var pace: LocalDate? = null
        var never = false
        if (!goal.isHabit && left > 0 && planned >= MIN_SESSIONS_FOR_PACE && did < planned) {
            if (did == 0) never = true else {
                pace = paceDate(goal, left, did, planned)
                never = pace == null
            }
        }
        return Forecast(goal, doneCount, total, sched, pace, planned, did, never)
    }

    /** Planned and done in the last four weeks. Extra sessions count as done but not as planned. */
    fun recent(goal: Goal, daysBack: Int = 27): Pair<Int, Int> {
        val from = maxOf(today.minusDays(daysBack.toLong()), goal.since, goal.spec.start ?: goal.since)
        var planned = 0
        var did = 0
        // A session that goes on next time is neither missed nor done. It already moved the finish date.
        for (m in state.marks.values) if (m.goalId == goal.id && m.date in from..today && m.status != Status.PART) {
            if (!m.extra) planned += maxOf(1, m.classes.size)
            if (m.status == Status.DONE) did += maxOf(1, m.classes.size)
        }
        var d = from
        while (d < today) {
            planned += slotsOn(goal, d).filter { it.id !in state.marks && !it.extra }.sumOf { it.classes }
            d = d.plusDays(1)
        }
        return planned to did
    }

    /** Each future session counts for the share that really gets done. */
    private fun paceDate(goal: Goal, left: Int, did: Int, planned: Int): LocalDate? {
        val known = regular[goal.id].orEmpty()
        var credit = 0L
        for (d in known) { credit += did; if (credit >= left.toLong() * planned) return d }
        var d = (known.lastOrNull() ?: today).plusDays(1)
        val limit = today.plusDays(MAX_DAYS)
        while (d <= limit) {
            if (isRegular(goal, d)) { credit += did; if (credit >= left.toLong() * planned) return d }
            d = d.plusDays(1)
        }
        return null
    }

    fun milestones(): List<Milestone> = active.filter { !it.isHabit && it.spec.milestone != null }
        .groupBy { it.spec.milestone!!.trim().lowercase() }.values.map { gs ->
            val open = gs.map(::forecast).filter { !it.finished }
            val date = if (open.any { it.expected == null }) null else open.maxOfOrNull { it.expected!! }
            Milestone(gs.first().spec.milestone!!.trim(), gs, date)
        }

    /** Sessions of the goal that are done by the date if the schedule holds. */
    fun doneBy(goal: Goal, date: LocalDate): Int =
        forecast(goal).let { f -> minOf(f.total, f.done + days.subMap(today, date.plusDays(1)).values.sumOf { l -> l.filter { it.goal.id == goal.id && it.status == null }.sumOf { it.numbers.size } }) }

    // ---- catching up ----

    fun catchUp(goal: Goal): List<CatchUp> {
        val f = forecast(goal)
        val target = goal.target ?: return emptyList()
        if (goal.isHabit || f.finished) return emptyList()
        val out = mutableListOf<CatchUp>()
        val behind = f.left - (doneBy(goal, target) - f.done)
        if (behind > 0) {
            val extras = findExtras(goal, minOf(behind, MOST_EXTRAS), target)
            if (extras.isNotEmpty()) {
                val end = Planner(state.copy(extras = state.extras + extras, nextId = state.nextId + extras.size), today).forecast(goal).onSchedule
                if (end != null && (f.onSchedule == null || end < f.onSchedule)) out += CatchUp(CatchUp.Kind.EXTRA_SESSIONS, extras, end, late(target, end))
            }
        }
        if (f.onSchedule != null) out += CatchUp(CatchUp.Kind.KEEP_SCHEDULE, emptyList(), f.onSchedule, late(target, f.onSchedule))
        if (f.atPace != null && f.atPace != f.onSchedule) out += CatchUp(CatchUp.Kind.KEEP_PACE, emptyList(), f.atPace, late(target, f.atPace))
        return out
    }

    private fun late(a: LocalDate, b: LocalDate) = maxOf(0, ChronoUnit.DAYS.between(a, b).toInt())

    /** Free time in the next two weeks: days without this goal first, then the days with most room. */
    private fun findExtras(goal: Goal, need: Int, target: LocalDate): List<Extra> {
        data class Option(val date: LocalDate, val at: Int, val same: Boolean, val room: Int)
        val options = mutableListOf<Option>()
        for (n in 1..14) {
            val d = today.plusDays(n.toLong())
            if (d > target || d in state.settings.daysOff) continue
            val here = sessionsOn(d)
            val busy = layout.busy(d) + here.mapNotNull { s -> s.at?.let { DayLayout.Busy(it, it + s.length, "", DayLayout.Kind.SESSION) } }
            val at = layout.free(busy, goal.length, DayPart.ANY.let { if (state.settings.weekday(d) >= DayOfWeek.SATURDAY) DayPart.AFTERNOON else it }) ?: continue
            options += Option(d, at, here.any { it.goal.id == goal.id }, DayLayout.DAY - DayLayout.merge(busy).sumOf { it.to - it.from })
        }
        val week = options.filter { it.date <= today.plusDays(7) }
        val pool = (if (week.count { !it.same } >= need) week else options).sortedWith(compareBy({ it.same }, { -it.room }, { it.date }))
        return pool.take(need).sortedBy { it.date }.mapIndexed { i, o -> Extra(state.nextId + i, goal.id, o.date, o.at) }
    }

    /** What a change does to every finish date. */
    fun shiftsTo(after: Planner): List<Shift> {
        val goals = state.goals.filter { !it.isHabit }.mapNotNull { g ->
            val b = if (g.active) forecast(g).onSchedule else null
            val a = after.state.goal(g.id)?.takeIf { it.active }?.let { after.forecast(it).onSchedule }
            if (a == b || (a == null && after.state.goal(g.id)?.active != true)) null else Shift(g.spec.name, b, a)
        }
        val old = milestones().associateBy { it.name.lowercase() }
        val stones = after.milestones().mapNotNull { m -> old[m.name.lowercase()]?.takeIf { it.date != m.date }?.let { Shift(m.name, it.date, m.date, true) } }
        return goals + stones
    }

    // ---- looking back ----

    data class Totals(val sessions: Int, val minutes: Int, val goals: Int)

    /** Everything done since the start: sessions, the time they took, and goals that are finished. */
    fun totals(): Totals {
        val done = state.marks.values.filter { it.status == Status.DONE || it.status == Status.PART }
        return Totals(done.count { it.status == Status.DONE }, done.sumOf { it.length }, state.goals.count { !it.gone && !it.isHabit && forecast(it).finished })
    }

    /** Minutes and sessions of one goal in one week: what was planned until now, and what was done. */
    data class Week(val goal: Goal, val planned: Int, val done: Int, val sessions: Int, val doneSessions: Int)

    /**
     * The week that starts on [monday], up to now. A session that goes on next time counts with its time,
     * because the time was spent. The short version counts with the length of the backup plan.
     */
    fun week(monday: LocalDate, now: Int): List<Week> = state.goals.filter { it.active }.mapNotNull { g ->
        val list = (0L..6L).map { monday.plusDays(it) }.filter { it <= today }.flatMap { d -> sessionsOn(d).filter { it.goal.id == g.id && it.at != null && (it.status != null || d < today || it.end!! <= now) } }
        val planned = list.filter { !it.extra }
        fun minutes(s: Session) = when (s.status) { Status.DONE, Status.PART -> s.length; Status.SHORT -> minOf(s.length, g.spec.backup?.length ?: 0); else -> 0 }
        if (list.isEmpty()) null else Week(g, planned.sumOf { it.length }, list.sumOf(::minutes), planned.size, list.count { it.status == Status.DONE || it.status == Status.PART })
    }

    /** How much of the planned time of a day was done, from 0 to 1, or null when nothing was planned. Habits don't count here. */
    fun share(date: LocalDate): Double? {
        val list = sessionsOn(date).filter { !it.goal.isHabit && it.at != null }; val planned = list.filter { !it.extra }.sumOf { it.length }
        val done = list.sumOf { s -> when (s.status) { Status.DONE, Status.PART -> s.length; Status.SHORT -> minOf(s.length, s.goal.spec.backup?.length ?: 0); else -> 0 } }
        return if (planned == 0) null else minOf(1.0, done.toDouble() / planned)
    }

    /** The goal whose finish is most days after its date, or null when none is late. */
    fun behind(): Forecast? = active.filter { !it.isHabit }.map(::forecast).filter { !it.finished && (it.neverAtPace || it.daysLate > 0) }
        .maxByOrNull { if (it.neverAtPace) Int.MAX_VALUE else it.daysLate }

    // ---- finding a session ----

    /** A session that a search found. [session] is null when it has no place in the schedule. */
    data class Found(val goal: Goal, val number: Int, val title: String, val date: LocalDate?, val done: Boolean, val session: Session?, val note: String?)

    /** Sessions with every word of [query] in their name, their goal's name or their note. The next ones come first. */
    fun find(query: String, max: Int = 60): List<Found> {
        val words = query.lowercase().split(' ', ',').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return found(state.goals.filter { !it.gone && !it.isHabit }, words).sortedWith(compareBy({ it.done }, { it.date == null }, { if (it.done) -(it.date?.toEpochDay() ?: 0) else it.date?.toEpochDay() ?: 0 })).take(max)
    }

    /** Every session of a goal, in its order. */
    fun allOf(goal: Goal): List<Found> = found(listOf(goal), emptyList())

    private fun found(goals: List<Goal>, words: List<String>): List<Found> {
        val placed = HashMap<Pair<Int, Int>, Session>()
        for (l in days.values) for (s in l) if (s.status == null) for (n in s.numbers) placed.putIfAbsent(s.goal.id to n, s)
        val marks = state.marks.values.filter { it.status == Status.DONE }.flatMap { m -> m.classes.map { (m.goalId to it.number) to m } }.toMap()
        val out = mutableListOf<Found>()
        for (g in goals) for (n in 1..g.total) {
            val title = g.title(n) ?: ""
            val note = state.note(g.id, n)?.text
            val all = "${g.spec.name} $n $title ${note ?: ""}".lowercase()
            if (words.any { it !in all }) continue
            val s = placed[g.id to n]
            val m = marks[g.id to n]
            out += Found(g, n, title, s?.date ?: m?.date, n in done.getValue(g.id), s, note)
        }
        return out
    }

    // ---- advice ----

    data class Advice(val goal: Goal, val from: DayOfWeek, val to: DayOfWeek, val at: Int?, val missed: Int, val planned: Int)

    /** A weekday that keeps going wrong, with a day that has room. Needs two misses to speak up. */
    fun advice(): Advice? {
        var best: Advice? = null
        for (g in active) {
            for (day in g.days) {
                var planned = 0
                var missed = 0
                for (n in 1L..28L) {
                    val d = today.minusDays(n)
                    if (state.settings.weekday(d) != day || d < g.since) continue
                    val s = sessionsOn(d).firstOrNull { it.goal.id == g.id && !it.extra } ?: continue
                    planned++
                    if (s.status != Status.DONE && s.status != Status.PART) missed++
                }
                if (missed < 2 || missed * 2 < planned) continue
                val next = (1L..7L).map { today.plusDays(it) }.filter { it.dayOfWeek !in g.days && it !in state.settings.daysOff && state.settings.holiday(it) == null }
                val to = next.mapNotNull { d ->
                    val busy = layout.busy(d) + sessionsOn(d).mapNotNull { s -> s.at?.let { DayLayout.Busy(it, it + s.length, "", DayLayout.Kind.SESSION) } }
                    layout.free(busy, g.length, DayPart.ANY)?.let { Triple(d.dayOfWeek, it, DayLayout.merge(busy).sumOf { b -> b.to - b.from }) }
                }.minByOrNull { it.third } ?: continue
                if (best == null || missed > best.missed) best = Advice(g, day, to.first, to.second, missed, planned)
            }
        }
        return best
    }

    companion object {
        private const val HABIT_DAYS = 70L
        private const val MAX_DAYS = 365L * 5
        private const val NEXT_DAYS = 120L
        const val MIN_SESSIONS_FOR_PACE = 3

        /** More than this at once is a plan nobody keeps. */
        private const val MOST_EXTRAS = 5
    }
}
