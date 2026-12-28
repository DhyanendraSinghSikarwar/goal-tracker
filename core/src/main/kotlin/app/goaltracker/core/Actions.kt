package app.goaltracker.core

import java.time.DayOfWeek
import java.time.LocalDate

/** What the person fills in when a plan file leaves something out. */
data class Answers(val total: Int? = null, val length: Int? = null, val days: Set<DayOfWeek>? = null, val doneSoFar: Int? = null)

/** What a newly read plan would change, shown before it is used. */
data class PlanChange(val goal: String, val kind: Kind, val notes: List<String>, val before: LocalDate?, val after: LocalDate?) {
    enum class Kind { ADDED, REMOVED, CHANGED }
}

/** Everything a person can do. Each function returns a new state and touches nothing else. */
object Actions {

    // ---- plans ----

    /**
     * Adds a plan, or replaces the plan with the same id while keeping marks and changes made by hand.
     * With [useDay], the sleep and fixed hours in the file are used as well. A goal in [renamed] goes on
     * from the goal with that id, though its name is new.
     */
    fun usePlan(
        state: AppState, today: LocalDate, name: String, source: SourceKind, url: String?, parsed: ParsedPlan,
        answers: Map<String, Answers> = emptyMap(), replaces: Int? = null, useDay: Boolean = true,
        renamed: Map<String, Int> = replaces?.let { renames(state, it, parsed) }.orEmpty(),
    ): AppState {
        val planId = replaces ?: state.nextId
        var next = if (replaces == null) state.nextId + 1 else state.nextId
        val old = state.goals.filter { it.planId == planId }.associateBy { it.spec.key }
        val last = state.plans.firstOrNull { it.id == planId }
        val settings = when {
            !useDay || parsed.day == null -> state.settings
            last == null -> merge(state.settings, parsed.day)
            else -> newHours(state.settings, last.day, parsed.day)
        }
        val fresh = mutableListOf<Goal>()
        for (raw in parsed.goals) {
            val a = answers[raw.key] ?: Answers()
            val before = old[raw.key] ?: renamed[raw.key]?.let { id -> old.values.firstOrNull { it.id == id } }
            var spec = raw.copy(total = raw.total ?: a.total, length = raw.length ?: a.length, days = raw.days ?: a.days)
            a.doneSoFar?.let { n -> spec = spec.copy(doneAlready = (1..minOf(n, spec.total ?: n)).toSet()) }
            if (before != null) spec = keepHandChanges(before, spec).let { s ->
                // What the file never said was answered once. Keep that answer.
                s.copy(total = s.total ?: before.spec.total, length = s.length ?: before.spec.length, days = s.days ?: before.spec.days?.takeIf { raw.perWeek == null || raw.perWeek == it.size },
                    doneAlready = if (raw.doneAlready.isEmpty()) before.spec.doneAlready else s.doneAlready)
            }
            if (spec.days == null && spec.perWeek != null) spec = spec.copy(days = pickDays(state.copy(settings = settings, goals = state.goals.filter { it.planId != planId } + fresh), today, spec))
            fresh += before?.copy(spec = spec, gone = false) ?: Goal(next++, planId, spec, since = today)
        }
        val gone = old.values.filter { o -> fresh.none { it.id == o.id } }.map { it.copy(gone = true) }
        val plan = Plan(planId, name, source, url, today, parsed.day)
        var out = state.copy(
            plans = if (replaces == null) state.plans + plan else state.plans.map { if (it.id == planId) plan else it },
            goals = (state.goals.filter { it.planId != planId } + fresh + gone).sortedBy { it.id },
            settings = settings, nextId = next,
        )
        out = renumber(state, out)
        val planner = Planner(out, today)
        val was = Planner(state, today)
        // Holidays that came with the file aren't lateness either.
        val sameHolidays = sameHolidays(state.settings, settings)
        return out.copy(goals = out.goals.map { g ->
            val before = state.goal(g.id)
            when {
                g.gone || g.isHabit -> g
                before?.target == null -> g.copy(target = planner.forecast(g).onSchedule)
                sameHolidays && sameLength(before, g) -> g
                else -> g.copy(target = shifted(was, planner, g))
            }
        })
    }

    /**
     * Goals with a new name that look like a goal which left the plan: the key of the new one, and the id of
     * the old one. Most session names are the same, or the days, times and length are. Only clear pairs count.
     */
    fun renames(state: AppState, planId: Int, parsed: ParsedPlan): Map<String, Int> {
        val all = state.goals.filter { it.planId == planId }
        val names = parsed.goals.map { it.key }.toSet()
        val left = all.filter { !it.gone && it.spec.key !in names }
        val fresh = parsed.goals.filter { n -> all.none { it.spec.key == n.key } }
        fun alike(o: GoalSpec, n: GoalSpec): Boolean {
            if (o.kind != n.kind) return false
            val a = o.titles.map { it.lowercase() }.toSet(); val b = n.titles.map { it.lowercase() }.toSet()
            if (a.isNotEmpty() && b.isNotEmpty() && a.count { it in b } * 2 >= minOf(a.size, b.size)) return true
            val timed = o.at != null || o.atByDay.isNotEmpty()
            return timed && o.days == n.days && o.length == n.length && o.at == n.at && o.atByDay == n.atByDay && o.start == n.start && o.total == n.total
        }
        return fresh.mapNotNull { n ->
            val o = left.filter { alike(it.spec, n) }.singleOrNull() ?: return@mapNotNull null
            if (fresh.count { alike(o.spec, it) } == 1) n.key to o.id else null
        }.toMap()
    }

    private fun sameLength(a: Goal, b: Goal) = a.total == b.total && a.days == b.days && a.spec.start == b.spec.start && a.spec.extra == b.spec.extra

    /** When the plan itself got longer or shorter, the target moves by as much, and lateness so far is kept. */
    private fun shifted(before: Planner, after: Planner, g: Goal): LocalDate? {
        val old = before.state.goal(g.id) ?: return null
        val a = before.forecast(old).onSchedule ?: return old.target
        val b = after.forecast(g).onSchedule ?: return old.target
        return old.target?.plusDays(b.toEpochDay() - a.toEpochDay())
    }

    /** A goal whose days or times were changed on purpose gets a new target. Lateness from before stays. */
    fun followEdits(before: AppState, after: AppState, today: LocalDate): AppState {
        val was by lazy { Planner(before, today) }
        val now by lazy { Planner(after, today) }
        return after.copy(goals = after.goals.map { g ->
            val old = before.goal(g.id)
            if (old == null || old.spec == g.spec || g.isHabit || old.target == null) g else g.copy(target = shifted(was, now, g))
        })
    }

    private fun keepHandChanges(old: Goal, new: GoalSpec): GoalSpec {
        var s = new
        val o = old.spec
        for (f in old.changedByHand) s = when (f) {
            Field.TOTAL -> s.copy(total = o.total)
            Field.LENGTH -> s.copy(length = o.length)
            Field.DAYS -> s.copy(days = o.days, perWeek = null)
            Field.TIME -> s.copy(at = o.at, atByDay = o.atByDay, part = o.part)
            Field.START -> s.copy(start = o.start)
            Field.MILESTONE -> s.copy(milestone = o.milestone)
            Field.BACKUP -> s.copy(backup = o.backup)
        }
        return s
    }

    /** A done session keeps its mark when the plan gives it another number. */
    private fun renumber(before: AppState, plan: AppState): AppState {
        val after = plan.copy(again = plan.again.map { a ->
            val n = if (a.title == null) 0 else plan.goal(a.goalId)?.takeIf { !it.gone }?.spec?.titles.orEmpty().indexOfFirst { it.equals(a.title, ignoreCase = true) } + 1
            if (n > 0) a.copy(number = n) else a
        })
        // Two marks must never share a number, or one done session would be lost.
        // Notes go with their session too. A note whose session left the plan stays at its number, unless that one has its own.
        val moved = after.notes.map { n ->
            val g = after.goal(n.goalId)
            if (n.title == null || g == null || g.gone) n else (g.spec.titles.indexOfFirst { it.equals(n.title, ignoreCase = true) } + 1).let { if (it > 0) n.copy(number = it) else n }
        }.sortedByDescending { it.title?.equals(after.goal(it.goalId)?.title(it.number), ignoreCase = true) == true }.distinctBy { it.goalId to it.number }.sortedBy { it.date }
        val used = HashMap<Pair<Int, Int>, Int>()
        return after.copy(notes = moved, marks = after.marks.mapValues { (_, m) ->
            val g = after.goal(m.goalId)
            val same = m.status != Status.DONE && m.status != Status.PART || g == null || g.gone || before.goal(m.goalId)?.spec?.titles == g.spec.titles
            val now = m.classes.map { c ->
                val n = if (same || c.title == null) 0 else g!!.spec.titles.indexOfFirst { it.equals(c.title, ignoreCase = true) } + 1
                var free = if (n > 0) n else c.number
                // A class can be done as often as it needs sessions.
                if (m.status == Status.DONE) { while ((used[m.goalId to free] ?: 0) >= after.rounds(m.goalId, free)) free++; used.merge(m.goalId to free, 1, Int::plus) }
                c.copy(number = free)
            }
            if (now == m.classes) m else m.copy(number = now.first().number, more = now.drop(1))
        })
    }

    // ---- goals made in the app ----

    /** Adds a goal that was typed in the app. All of them share one plan. Null when one has that name already. */
    fun addGoal(state: AppState, today: LocalDate, spec: GoalSpec): AppState? {
        val plan = state.plans.firstOrNull { it.source == SourceKind.BY_HAND } ?: Plan(state.nextId, "My own goals", SourceKind.BY_HAND, readOn = today)
        val first = state.plans.none { it.id == plan.id }
        if (state.goals.any { it.planId == plan.id && it.spec.key == spec.key }) return null
        val id = state.nextId + if (first) 1 else 0
        val out = state.copy(plans = if (first) state.plans + plan else state.plans, goals = state.goals + Goal(id, plan.id, spec, since = today), nextId = id + 1)
        return if (spec.kind == GoalKind.HABIT) out else out.copy(goals = out.goals.map { if (it.id == id) it.copy(target = Planner(out, today).forecast(it).onSchedule) else it })
    }

    /** Changes the name or the topics of such a goal. Its marks stay. Null when another one has the new name. */
    fun editOwn(state: AppState, id: Int, today: LocalDate, change: (GoalSpec) -> GoalSpec): AppState? {
        val g = state.goal(id) ?: return state
        val spec = change(g.spec)
        if (state.goals.any { it.id != id && it.planId == g.planId && it.spec.key == spec.key }) return null
        return followEdits(state, renumber(state, state.copy(goals = state.goals.map { if (it.id == id) it.copy(spec = spec) else it })), today)
    }

    /** Its plan goes with the last one. */
    fun removeOwn(state: AppState, id: Int): AppState {
        val g = state.goal(id) ?: return state
        val out = dropGoals(state, setOf(id))
        return if (out.goals.any { it.planId == g.planId }) out else out.copy(plans = out.plans.filter { it.id != g.planId })
    }

    fun changes(before: AppState, after: AppState, planId: Int, today: LocalDate): List<PlanChange> {
        val a = Planner(before, today)
        val b = Planner(after, today)
        return after.goals.filter { it.planId == planId }.mapNotNull { g ->
            val old = before.goal(g.id)
            val was = old?.takeIf { it.active }?.let { a.forecast(it).onSchedule }
            val now = g.takeIf { it.active }?.let { b.forecast(it).onSchedule }
            when {
                old == null || old.gone && !g.gone -> PlanChange(g.spec.name, PlanChange.Kind.ADDED, emptyList(), null, now)
                g.gone && !old.gone -> PlanChange(g.spec.name, PlanChange.Kind.REMOVED, emptyList(), was, null)
                g.gone -> null
                else -> {
                    val notes = notes(old, g)
                    if (notes.isEmpty() && was == now) null else PlanChange(g.spec.name, PlanChange.Kind.CHANGED, notes, was, now)
                }
            }
        }
    }

    private fun notes(o: Goal, n: Goal): List<String> = buildList {
        if (o.spec.key != n.spec.key) add("New name. It was ${o.spec.name}")
        if (o.total != n.total) add("${o.total} sessions are now ${n.total}")
        if (o.spec.length != n.spec.length) add("Length: ${Words.length(o.length)} is now ${Words.length(n.length)}")
        if (o.days != n.days) add("Days: ${Words.days(o.days)} are now ${Words.days(n.days)}")
        if (o.spec.at != n.spec.at || o.spec.atByDay != n.spec.atByDay || o.spec.part != n.spec.part) add("The time changed to ${Words.timeOf(n.spec)}")
        if (o.spec.extra != n.spec.extra) add(n.spec.extra?.let { x -> "Extra sessions ${x.at.toSortedMap().entries.joinToString(" and ") { (d, t) -> "${Words.day(d)} ${Words.time(t)}" }}, until ${Words.date(x.until)}" } ?: "No extra sessions any more")
        if (o.spec.titles != n.spec.titles && o.total == n.total) add("Session names changed")
        if (o.spec.sources != n.spec.sources) add(if (o.spec.sources.isEmpty()) "Now says where to practise from" else "Where to practise from changed")
        if (o.spec.places != n.spec.places) add(if (o.spec.places.isEmpty()) "Now says where to do it" else "Where to do it changed")
        if (o.spec.milestone != n.spec.milestone) add(n.spec.milestone?.let { "Now needed for: $it" } ?: "No longer needed for: ${o.spec.milestone}")
        if (o.spec.start != n.spec.start) add(n.spec.start?.let { "Starts ${Words.date(it)}" } ?: "Start date taken out")
    }

    fun removePlan(state: AppState, planId: Int): AppState {
        val ids = state.goals.filter { it.planId == planId }.map { it.id }.toSet()
        return dropGoals(state.copy(plans = state.plans.filter { it.id != planId }), ids)
    }

    private fun dropGoals(s: AppState, ids: Set<Int>) = s.copy(
        goals = s.goals.filter { it.id !in ids }, marks = s.marks.filterValues { it.goalId !in ids },
        moves = s.moves.filterKeys { it.substringBefore('|').toInt() !in ids }, skips = s.skips.filterKeys { it.substringBefore('|').toInt() !in ids }, joins = s.joins.filterKeys { it.substringBefore('|').toInt() !in ids }, again = s.again.filter { it.goalId !in ids }, extras = s.extras.filter { it.goalId !in ids }, tests = s.tests.filter { it.goalId !in ids },
        notes = s.notes.filter { it.goalId !in ids },
    )

    /** "3 a week" without days: spread over the week, on the days with most room. */
    fun pickDays(state: AppState, today: LocalDate, spec: GoalSpec): Set<DayOfWeek> {
        val n = spec.perWeek ?: return emptySet()
        val usual = state.copy(settings = state.settings.copy(calendar = HolidayCalendar.NONE, ownHolidays = emptyMap()))
        val planner = Planner(usual, today)
        // The choice is for ordinary weeks.
        val layout = DayLayout(usual.settings, emptyList())
        val monday = today.plusDays(7).with(DayOfWeek.MONDAY)
        val room = (0L..6L).associate { i ->
            val d = monday.plusDays(i)
            val busy = layout.busy(d) + planner.sessionsOn(d).mapNotNull { s -> s.at?.let { DayLayout.Busy(it, it + s.length, "", DayLayout.Kind.SESSION) } }
            d.dayOfWeek to (DayLayout.DAY - DayLayout.merge(busy).sumOf { it.to - it.from })
        }
        val picked = sortedSetOf<DayOfWeek>()
        repeat(n) {
            picked += DayOfWeek.entries.filter { it !in picked }.maxByOrNull { d ->
                val gap = picked.minOfOrNull { p -> Math.floorMod(d.value - p.value, 7).let { minOf(it, 7 - it) } } ?: 3
                room.getValue(d) + gap * 240
            }!!
        }
        return picked
    }

    // ---- sessions ----

    /** Says what happened to a session. [only] is how many of its classes got done, when it holds more than one. */
    fun mark(state: AppState, s: Session, status: Status, only: Int? = null): AppState {
        val g = state.goal(s.goal.id) ?: return state
        val old = state.marks[s.slot]
        val numbers = if (g.isHabit) emptyList() else if (old?.status == Status.DONE) old.classes.map { it.number } else {
            // A past session doesn't know its numbers, so it takes the next ones that are open.
            val open = state.openNumbers(g)
            (s.numbers.filter { it in open } + open.filter { it !in s.numbers }.distinct()).take(maxOf(1, s.classes))
        }.let { if (only == null) it else it.take(only) }
        if (status == Status.DONE && !g.isHabit && numbers.isEmpty()) return state
        val classes = numbers.map { Numbered(it, g.title(it)) }
        val m = Mark(s.slot, g.id, s.date, status, numbers.firstOrNull(), classes.firstOrNull()?.title, s.at, s.length, s.extra, classes.drop(1))
        return state.copy(marks = state.marks + (s.slot to m), tests = if (status == Status.DONE || old?.status != Status.DONE) state.tests else withoutTests(state, old))
    }

    fun unmark(state: AppState, slot: String): AppState {
        val old = state.marks[slot] ?: return state
        return state.copy(marks = state.marks - slot, tests = withoutTests(state, old))
    }

    /** Writes the note of a session, or takes it away when [text] is blank. */
    fun note(state: AppState, goalId: Int, number: Int, today: LocalDate, text: String): AppState {
        val g = state.goal(goalId) ?: return state
        val rest = state.notes.filterNot { it.goalId == goalId && it.number == number }
        return state.copy(notes = if (text.isBlank()) rest else rest + Note(goalId, number, g.title(number), today, text.trim()))
    }

    private fun withoutTests(state: AppState, m: Mark) = state.tests.filterNot { t -> t.goalId == m.goalId && m.classes.any { it.number == t.number } }

    // ---- when a session doesn't work out ----

    /** "I can't do this one": its class goes into [next], and every later one moves by one. It doesn't count as missed. */
    fun skip(state: AppState, s: Session, next: Session?): AppState {
        val more = state.joins[s.slot]?.add ?: 0
        val out = state.copy(skips = state.skips + (s.slot to Skip(s.slot, s.date)), joins = state.joins - s.slot)
        // Classes that were put into it go along.
        return if (more == 0 || next == null) out else classesIn(out, next, state.classesIn(next.slot) + more)
    }

    fun putBack(state: AppState, slot: String): AppState = state.copy(skips = state.skips - slot)

    /** "I need one more session": the same class again in the next place, and every later one moves by one. [by] can be -1 to take that back. */
    fun oneMore(state: AppState, goalId: Int, number: Int, by: Int = 1): AppState {
        val g = state.goal(goalId) ?: return state
        val n = maxOf(0, state.rounds(goalId, number) - 1 + by)
        val rest = state.again.filterNot { it.goalId == goalId && it.number == number }
        return state.copy(again = if (n == 0) rest else rest + Again(goalId, number, g.title(number), n))
    }

    /** Does [count] classes in one session. The ones after it come forward. */
    fun classesIn(state: AppState, s: Session, count: Int): AppState {
        val add = count.coerceIn(1, AppState.MOST_CLASSES) - 1
        return state.copy(joins = if (add == 0) state.joins - s.slot else state.joins + (s.slot to Join(s.slot, add)))
    }

    /** Two sessions change places. */
    fun swap(state: AppState, a: Session, b: Session): AppState = move(move(state, a.slot, b.date, b.at), b.slot, a.date, a.at)

    /** "I did one more": a session outside the schedule. */
    fun didOneMore(state: AppState, goalId: Int, today: LocalDate, at: Int?): AppState {
        val g = state.goal(goalId) ?: return state
        val x = Extra(state.nextId, goalId, today, at)
        val s = Session(x.slot, g, today, at, g.length, null, null, null, extra = true)
        return mark(state.copy(extras = state.extras + x, nextId = state.nextId + 1), s, Status.DONE)
    }

    /** [slot] is where the mark is. */
    data class Early(val state: AppState, val slot: String)

    /** A coming session that was done already, at a time of its own. Its place stays in the schedule and takes the next open class. */
    fun didAlready(state: AppState, s: Session, date: LocalDate, at: Int, length: Int): Early {
        // It gets a mark but no place, so taking the mark off puts everything back.
        val slot = Extra(state.nextId, s.goal.id, date, at).slot
        return Early(mark(state.copy(nextId = state.nextId + 1), s.copy(slot = slot, date = date, at = at, length = length, extra = true), Status.DONE), slot)
    }

    fun move(state: AppState, slot: String, date: LocalDate, at: Int?, length: Int? = null): AppState =
        state.copy(moves = state.moves + (slot to Move(slot, date, at, length)))

    // ---- when a session took longer ----

    /** What happens to a session that another one runs into. */
    enum class Cut {
        /** It starts late, ends as planned, and gets one more session for the rest. */
        SPLIT,
        /** All of it, right after the other one. */
        LATER,
        /** It starts late, ends as planned, and that is enough. */
        SHORTER,
        /** Not that day. Its class goes to the next session. */
        NEXT,
    }

    /** A session that has only [left] minutes now, from [from]. [laterAt] is where all of it would fit. */
    data class Overlap(val session: Session, val from: Int, val left: Int, val laterAt: Int, val options: List<Cut>, val chosen: Cut)

    /** [into] are the fixed hours it runs into. They stay as they are. */
    data class Retimed(val state: AppState, val overlaps: List<Overlap>, val into: List<DayLayout.Busy>)

    /**
     * Gives a session its real times, also after it was marked. Every open session it runs into gets what [choices] says for
     * its slot, or else the first of its options. One that starts later can run into the next one, so that is asked too.
     */
    fun retime(state: AppState, today: LocalDate, s: Session, from: Int, to: Int, choices: Map<String, Cut> = emptyMap()): Retimed {
        require(from < to && to <= DayLayout.DAY)
        fun AppState.set(o: Session, at: Int, length: Int) = copy(moves = moves + (o.slot to Move(o.slot, o.date, at, length, exact = true)))
        fun meets(a: Int, b: Int, c: Int, d: Int) = a < d && c < b
        val planner = Planner(state, today)
        val day = planner.sessionsOn(s.date)
        val busy = planner.busyOn(s.date)
        val open = day.filter { it.slot != s.slot && it.status == null && it.at != null }
        val taken = day.filter { it.slot != s.slot && it.status != null && it.status != Status.MISSED && it.at != null }
        var out = state.set(s, from, to - from)
        state.marks[s.slot]?.let { m -> out = out.copy(marks = out.marks + (s.slot to m.copy(at = from, length = to - from))) }
        val overlaps = mutableListOf<Overlap>()
        val claimed = mutableListOf(Range(from, to))
        // What was planned on a day that is over stays as it was.
        if (s.date >= today) for (o in open.sortedBy { it.at }) {
            var a = o.at!!
            var b = o.end!!
            val hits = claimed.filter { meets(it.from, it.to, a, b) }
            if (hits.isEmpty()) continue
            for (h in hits) if (h.from <= a) a = maxOf(a, h.to) else b = minOf(b, h.from)
            val left = maxOf(0, b - a)
            var later = hits.maxOf { it.to }
            while (true) later = claimed.filter { meets(it.from, it.to, later, later + o.length) }.maxOfOrNull { it.to } ?: break
            val fits = later + o.length <= DayLayout.DAY && busy.none { meets(it.from, it.to, later, later + o.length) } && taken.none { meets(it.at!!, it.end!!, later, later + o.length) }
            val options = listOfNotNull(if (o.number != null && left >= SHORTEST) Cut.SPLIT else null, if (fits) Cut.LATER else null, if (left >= SHORTEST) Cut.SHORTER else null, Cut.NEXT)
            val chosen = choices[o.slot]?.takeIf { it in options } ?: options.first()
            overlaps += Overlap(o, a, left, later, options, chosen)
            when (chosen) {
                Cut.SPLIT -> { out = oneMore(out.set(o, a, left), o.goal.id, o.numbers.last()); claimed += Range(a, b) }
                Cut.SHORTER -> { out = out.set(o, a, left); claimed += Range(a, b) }
                Cut.LATER -> { out = out.set(o, later, o.length); claimed += Range(later, later + o.length) }
                Cut.NEXT -> out = skip(out, o, planner.nextAfter(o))
            }
        }
        // The others don't move because of it.
        val after = Planner(out, today).sessionsOn(s.date).associate { it.slot to it.at }
        for (o in open) if (overlaps.none { it.session.slot == o.slot } && o.slot in after && after[o.slot] != o.at) out = out.set(o, o.at!!, o.length)
        val into = busy.filter { meets(it.from, it.to, from, to) && (s.at == null || !meets(it.from, it.to, s.at, s.end!!)) }
        return Retimed(out, overlaps, into)
    }

    /** Less than this isn't worth starting. */
    private const val SHORTEST = 5

    /** Changes one weekday of a goal for good: another day, another time, or both. */
    fun moveEvery(state: AppState, goalId: Int, from: DayOfWeek, to: DayOfWeek, at: Int?): AppState = editGoal(state, goalId, Field.DAYS, Field.TIME) { s ->
        val days = (s.days.orEmpty() - from + to).toSortedSet()
        val times = days.mapNotNull { d -> (if (d == to) at else s.atByDay[d] ?: s.at)?.let { d to it } }.toMap()
        if (times.isNotEmpty() && times.values.toSet().size == 1 && times.size == days.size) s.copy(days = days, perWeek = null, at = times.values.first(), atByDay = emptyMap())
        else s.copy(days = days, perWeek = null, at = null, atByDay = times)
    }

    fun editGoal(state: AppState, goalId: Int, vararg fields: Field, change: (GoalSpec) -> GoalSpec): AppState =
        state.copy(goals = state.goals.map { if (it.id == goalId) it.copy(spec = change(it.spec), changedByHand = it.changedByHand + fields) else it })

    fun pause(state: AppState, goalId: Int, paused: Boolean): AppState = state.copy(goals = state.goals.map { if (it.id == goalId) it.copy(paused = paused) else it })

    /** Extra classes came up: the goal gets longer, so its finish date moves. Marks and the target stay. */
    fun addSessions(state: AppState, goalId: Int, count: Int): AppState =
        state.copy(goals = state.goals.map { g -> if (g.id != goalId || g.isHabit) g else g.copy(added = maxOf(g.added + count, -(g.spec.total ?: 0) + state.doneNumbers(g).size)) })

    /** Something else came up: the day makes room for it. */
    fun addEvent(state: AppState, name: String, date: LocalDate, from: Int, to: Int): AppState =
        state.copy(events = state.events + Event(state.nextId, name.ifBlank { "Busy" }, date, from, to), nextId = state.nextId + 1)

    fun removeEvent(state: AppState, id: Int): AppState = state.copy(events = state.events.filter { it.id != id })

    // ---- small things to do once ----

    fun addTodo(state: AppState, text: String, date: LocalDate): AppState = state.copy(todos = state.todos + Todo(state.nextId, text.trim(), date), nextId = state.nextId + 1)

    fun editTodo(state: AppState, id: Int, text: String, date: LocalDate): AppState = state.copy(todos = state.todos.map { if (it.id == id) it.copy(text = text.trim(), date = date) else it })

    /** Ticks it, or takes the tick off. */
    fun tickTodo(state: AppState, id: Int, today: LocalDate): AppState = state.copy(todos = state.todos.map { if (it.id == id) it.copy(done = if (it.done == null) today else null) else it })

    fun removeTodo(state: AppState, id: Int): AppState = state.copy(todos = state.todos.filter { it.id != id })

    fun dayOff(state: AppState, date: LocalDate, off: Boolean): AppState =
        state.copy(settings = state.settings.copy(daysOff = if (off) state.settings.daysOff + date else state.settings.daysOff - date))

    // ---- public holidays ----

    private fun sameHolidays(a: Settings, b: Settings) = a.calendar == b.calendar && a.ownHolidays.keys == b.ownHolidays.keys && a.notHolidays == b.notHolidays && a.holidayAs == b.holidayAs

    /** Changes the holidays. Nobody is late because of one, so the dates people work towards move along. */
    fun holidays(state: AppState, today: LocalDate, change: (Settings) -> Settings): AppState {
        val after = state.copy(settings = change(state.settings))
        if (sameHolidays(state.settings, after.settings)) return after
        val was = Planner(state, today)
        val now = Planner(after, today)
        return after.copy(goals = after.goals.map { g -> if (g.gone || g.isHabit || g.target == null) g else g.copy(target = shifted(was, now, g)) })
    }

    /** Makes any day a holiday. A day of the list that was taken out goes back with its own name. */
    fun makeHoliday(state: AppState, date: LocalDate, name: String, today: LocalDate): AppState = holidays(state, today) { s ->
        val listed = Holidays.on(s.calendar, date) != null
        s.copy(notHolidays = s.notHolidays - date, ownHolidays = if (listed && name.isBlank()) s.ownHolidays - date else s.ownHolidays + (date to name.trim().ifEmpty { "Holiday" }))
    }

    /** Takes a holiday out, whether it came from the list or was added. */
    fun notHoliday(state: AppState, date: LocalDate, today: LocalDate): AppState = holidays(state, today) { s ->
        s.copy(ownHolidays = s.ownHolidays - date, notHolidays = if (Holidays.on(s.calendar, date) != null) s.notHolidays + date else s.notHolidays)
    }

    /** A save from before the app knew holidays gets the usual list, once. */
    fun adoptHolidays(state: AppState, today: LocalDate): AppState =
        if (state.settings.calendar != null) state else holidays(state, today) { it.copy(calendar = Settings().calendar) }

    // ---- catching up ----

    fun catchUp(state: AppState, goalId: Int, choice: CatchUp): AppState = when (choice.kind) {
        CatchUp.Kind.EXTRA_SESSIONS -> state.copy(extras = state.extras + choice.extras, nextId = maxOf(state.nextId, (choice.extras.maxOfOrNull { it.id } ?: 0) + 1), goals = retarget(state, goalId, choice.finish))
        else -> state.copy(goals = retarget(state, goalId, choice.finish))
    }

    private fun retarget(state: AppState, goalId: Int, date: LocalDate?) = state.goals.map { if (it.id == goalId && date != null) it.copy(target = maxOf(it.target ?: date, date)) else it }

    // ---- short tests ----

    enum class Recall(val days: List<Long>) { LITTLE(listOf(1, 7)), SOME(listOf(3, 17)), MOST(listOf(7, 30)) }

    fun planTests(state: AppState, slot: String, recall: Recall, today: LocalDate): AppState {
        val m = state.marks[slot] ?: return state
        val tests = m.classes.flatMap { c -> recall.days.map { ShortTest(m.goalId, c.number, c.title, today.plusDays(it)) } }
        return state.copy(tests = withoutTests(state, m) + tests)
    }

    fun testDone(state: AppState, test: ShortTest): AppState = state.copy(tests = state.tests.map { if (it == test) it.copy(done = true) else it })

    // ---- hours ----

    fun merge(s: Settings, d: ParsedDay): Settings = s.copy(
        sleep = d.sleep ?: s.sleep, fixed = d.fixed.ifEmpty { s.fixed }, daysOff = s.daysOff + d.daysOff,
        freeMinutes = d.freeMinutes ?: s.freeMinutes, alertMinutes = d.alertMinutes ?: s.alertMinutes,
        calendar = d.calendar ?: s.calendar, ownHolidays = s.ownHolidays + d.holidays, holidayAs = d.holidayAs ?: s.holidayAs,
    )

    /**
     * The hours after a plan was read again. Only what changed in the file since [old] is taken, so hours
     * changed or added in the app stay. [old] is null for a plan read by a version that didn't keep them.
     */
    fun newHours(s: Settings, old: ParsedDay?, new: ParsedDay): Settings {
        val names = new.fixed.map { it.name.lowercase() }
        val own = s.fixed.filter { it !in old?.fixed.orEmpty() && it.name.lowercase() !in names }
        return s.copy(
            sleep = new.sleep?.takeIf { it != old?.sleep } ?: s.sleep,
            fixed = if (new.fixed.isEmpty() || new.fixed == old?.fixed) s.fixed else new.fixed + own,
            daysOff = s.daysOff - (old?.daysOff.orEmpty() - new.daysOff.toSet()).toSet() + (new.daysOff - old?.daysOff.orEmpty().toSet()),
            freeMinutes = new.freeMinutes?.takeIf { it != old?.freeMinutes } ?: s.freeMinutes,
            alertMinutes = new.alertMinutes?.takeIf { it != old?.alertMinutes } ?: s.alertMinutes,
            calendar = new.calendar?.takeIf { it != old?.calendar } ?: s.calendar,
            ownHolidays = s.ownHolidays - (old?.holidays.orEmpty().keys - new.holidays.keys) + new.holidays.filter { (d, n) -> old?.holidays?.get(d) != n },
            holidayAs = new.holidayAs?.takeIf { it != old?.holidayAs } ?: s.holidayAs,
        )
    }

    /** What is different in the hours, one line each, to show before they are used. */
    fun hourChanges(a: Settings, b: Settings): List<String> = buildList {
        fun hours(x: FixedBlock) = "${Words.days(x.days)}, ${Words.time(x.from)} to ${Words.time(x.to)}"
        if (a.sleep != b.sleep) add("Sleep: ${Words.time(b.sleep.from)} to ${Words.time(b.sleep.to)}")
        for (x in b.fixed) if (x !in a.fixed) add("${x.name}: ${hours(x)}" + if (a.fixed.any { it.name.equals(x.name, true) }) "" else ", new")
        for (x in a.fixed) if (b.fixed.none { it.name.equals(x.name, true) }) add("${x.name} goes away")
        for (d in (b.daysOff - a.daysOff).sorted()) add("Day off: ${Words.date(d)}")
        for (d in (a.daysOff - b.daysOff).sorted()) add("No day off any more: ${Words.date(d)}")
        if (a.calendar != b.calendar) add("Public holidays: ${b.calendar?.label ?: "none"}")
        for ((d, n) in b.ownHolidays.toSortedMap()) if (d !in a.ownHolidays) add("Holiday: ${Words.date(d)}, $n")
        for (d in (a.ownHolidays.keys - b.ownHolidays.keys).sorted()) add("No holiday any more: ${Words.date(d)}")
        if (a.holidayAs != b.holidayAs) add("A holiday follows your ${Words.dayLong(b.holidayAs)}")
        if (a.freeMinutes != b.freeMinutes) add("Free time a day: ${if (b.freeMinutes == 0) "none" else Words.length(b.freeMinutes)}")
        if (a.alertMinutes != b.alertMinutes) add("Alert: ${if (b.alertMinutes == 0) "at the start" else "${b.alertMinutes} min before"}")
    }
}
