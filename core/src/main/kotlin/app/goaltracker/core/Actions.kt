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
        return out.copy(goals = out.goals.map { g ->
            val before = state.goal(g.id)
            when {
                g.gone || g.isHabit -> g
                before?.target == null -> g.copy(target = planner.forecast(g).onSchedule)
                sameLength(before, g) -> g
                else -> g.copy(target = shifted(state, out, g, today))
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

    private fun sameLength(a: Goal, b: Goal) = a.total == b.total && a.days == b.days && a.spec.start == b.spec.start

    /** When the plan itself got longer or shorter, the target moves by as much, and lateness so far is kept. */
    private fun shifted(before: AppState, after: AppState, g: Goal, today: LocalDate): LocalDate? {
        val old = before.goal(g.id) ?: return null
        val a = Planner(before, today).forecast(old).onSchedule ?: return old.target
        val b = Planner(after, today).forecast(g).onSchedule ?: return old.target
        return old.target?.plusDays(b.toEpochDay() - a.toEpochDay())
    }

    /** A goal whose days or times were changed on purpose gets a new target. Lateness from before stays. */
    fun followEdits(before: AppState, after: AppState, today: LocalDate): AppState = after.copy(goals = after.goals.map { g ->
        val old = before.goal(g.id)
        if (old == null || old.spec == g.spec || g.isHabit || old.target == null) g else g.copy(target = shifted(before, after, g, today))
    })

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
    private fun renumber(before: AppState, after: AppState): AppState {
        val marks = after.marks.mapValues { (_, m) ->
            val title = m.title
            val g = after.goal(m.goalId)
            if (m.status != Status.DONE && m.status != Status.PART || title == null || g == null || g.gone || before.goal(m.goalId)?.spec?.titles == g.spec.titles) m else {
                val n = g.spec.titles.indexOfFirst { it.equals(title, ignoreCase = true) } + 1
                if (n > 0) m.copy(number = n) else m
            }
        }
        // Two marks must never share a number, or one done session would be lost.
        val used = HashSet<Pair<Int, Int>>()
        val fixed = marks.mapValues { (_, m) ->
            val n = m.number
            if (m.status != Status.DONE || n == null) return@mapValues m
            var free = n
            while (!used.add(m.goalId to free)) free++
            if (free == n) m else m.copy(number = free)
        }
        // Notes go with their session too. A note whose session left the plan stays at its number, unless that one has its own.
        val moved = after.notes.map { n ->
            val g = after.goal(n.goalId)
            if (n.title == null || g == null || g.gone) n else (g.spec.titles.indexOfFirst { it.equals(n.title, ignoreCase = true) } + 1).let { if (it > 0) n.copy(number = it) else n }
        }
        return after.copy(marks = fixed, notes = moved.sortedByDescending { it.title?.equals(after.goal(it.goalId)?.title(it.number), ignoreCase = true) == true }.distinctBy { it.goalId to it.number }.sortedBy { it.date })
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
        if (o.spec.titles != n.spec.titles && o.total == n.total) add("Session names changed")
        if (o.spec.sources != n.spec.sources) add(if (o.spec.sources.isEmpty()) "Now says where to practise from" else "Where to practise from changed")
        if (o.spec.milestone != n.spec.milestone) add(n.spec.milestone?.let { "Now needed for: $it" } ?: "No longer needed for: ${o.spec.milestone}")
        if (o.spec.start != n.spec.start) add(n.spec.start?.let { "Starts ${Words.date(it)}" } ?: "Start date taken out")
    }

    fun removePlan(state: AppState, planId: Int): AppState {
        val ids = state.goals.filter { it.planId == planId }.map { it.id }.toSet()
        return dropGoals(state.copy(plans = state.plans.filter { it.id != planId }), ids)
    }

    private fun dropGoals(s: AppState, ids: Set<Int>) = s.copy(
        goals = s.goals.filter { it.id !in ids }, marks = s.marks.filterValues { it.goalId !in ids },
        moves = s.moves.filterKeys { it.substringBefore('|').toInt() !in ids }, extras = s.extras.filter { it.goalId !in ids }, tests = s.tests.filter { it.goalId !in ids },
        notes = s.notes.filter { it.goalId !in ids },
    )

    /** "3 a week" without days: spread over the week, on the days with most room. */
    fun pickDays(state: AppState, today: LocalDate, spec: GoalSpec): Set<DayOfWeek> {
        val n = spec.perWeek ?: return emptySet()
        val planner = Planner(state, today)
        val layout = DayLayout(state.settings, emptyList())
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

    fun mark(state: AppState, s: Session, status: Status): AppState {
        val g = state.goal(s.goal.id) ?: return state
        val done = state.doneNumbers(g)
        val old = state.marks[s.slot]
        val number = if (g.isHabit) null else when {
            old?.status == Status.DONE -> old.number
            s.number != null && s.number !in done -> s.number
            else -> (1..g.total).firstOrNull { it !in done }
        }
        if (status == Status.DONE && !g.isHabit && number == null) return state
        val m = Mark(s.slot, g.id, s.date, status, number, number?.let(g::title), s.at, s.length, s.extra)
        return state.copy(marks = state.marks + (s.slot to m), tests = if (status == Status.DONE) state.tests else state.tests.filterNot { it.goalId == g.id && it.number == old?.number && old?.status == Status.DONE })
    }

    fun unmark(state: AppState, slot: String): AppState {
        val old = state.marks[slot] ?: return state
        return state.copy(marks = state.marks - slot, tests = state.tests.filterNot { it.goalId == old.goalId && it.number == old.number })
    }

    /** Writes the note of a session, or takes it away when [text] is blank. */
    fun note(state: AppState, goalId: Int, number: Int, today: LocalDate, text: String): AppState {
        val g = state.goal(goalId) ?: return state
        val rest = state.notes.filterNot { it.goalId == goalId && it.number == number }
        return state.copy(notes = if (text.isBlank()) rest else rest + Note(goalId, number, g.title(number), today, text.trim()))
    }

    /** "I did one more": a session outside the schedule. */
    fun didOneMore(state: AppState, goalId: Int, today: LocalDate, at: Int?): AppState {
        val g = state.goal(goalId) ?: return state
        val x = Extra(state.nextId, goalId, today, at)
        val s = Session(x.slot, g, today, at, g.length, null, null, null, extra = true)
        return mark(state.copy(extras = state.extras + x, nextId = state.nextId + 1), s, Status.DONE)
    }

    fun move(state: AppState, slot: String, date: LocalDate, at: Int?, length: Int? = null): AppState =
        state.copy(moves = state.moves + (slot to Move(slot, date, at, length)))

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

    fun dayOff(state: AppState, date: LocalDate, off: Boolean): AppState =
        state.copy(settings = state.settings.copy(daysOff = if (off) state.settings.daysOff + date else state.settings.daysOff - date))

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
        val n = m.number ?: return state
        val tests = recall.days.map { ShortTest(m.goalId, n, m.title, today.plusDays(it)) }
        return state.copy(tests = state.tests.filterNot { it.goalId == m.goalId && it.number == n } + tests)
    }

    fun testDone(state: AppState, test: ShortTest): AppState = state.copy(tests = state.tests.map { if (it == test) it.copy(done = true) else it })

    // ---- hours ----

    fun merge(s: Settings, d: ParsedDay): Settings = s.copy(
        sleep = d.sleep ?: s.sleep, fixed = d.fixed.ifEmpty { s.fixed }, daysOff = s.daysOff + d.daysOff,
        freeMinutes = d.freeMinutes ?: s.freeMinutes, alertMinutes = d.alertMinutes ?: s.alertMinutes,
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
        if (a.freeMinutes != b.freeMinutes) add("Free time a day: ${if (b.freeMinutes == 0) "none" else Words.length(b.freeMinutes)}")
        if (a.alertMinutes != b.alertMinutes) add("Alert: ${if (b.alertMinutes == 0) "at the start" else "${b.alertMinutes} min before"}")
    }
}
