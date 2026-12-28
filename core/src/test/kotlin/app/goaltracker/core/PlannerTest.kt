package app.goaltracker.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.random.Random
import kotlin.test.*

private val FILE = """
    # Plan: Riya
    ## Goal: Spanish
    - Sessions: 24
    - Length: 45 min
    - Days: Mon, Wed, Fri
    - Time: 6:15 PM
    - Start: 4 Jan 2027
    ## Goal: Practice
    - Sessions: 60
    - Length: 1 h 30 min
    - Days: Mon to Fri
    - Time: 7 AM
    - Start: 4 Jan 2027
    - Needed for: Ready to apply
    ## Goal: Course
    - Sessions: 30
    - Length: 2 hours
    - Days: Tue, Thu, Sat
    - Time: Tue, Thu 6:15 PM; Sat 4 PM
    - Start: 4 Jan 2027
    ## Goal: Project
    - Sessions: 16
    - Length: 3 h
    - Days: weekends
    - Time: 10 AM
    - Start: 4 Jan 2027
    - Needed for: ready to apply
    ## Habit: Gym
    - Length: 1 h
    - Days: Mon, Wed, Fri, Sun
    - Time: Mon, Wed, Fri 7:15 PM; Sun 6 PM
    ## My day
    - Sleep: 11 PM to 6:30 AM
    - Breakfast and travel: Mon to Fri, 8:30 to 10 AM
    - Office: Mon to Fri, 10 AM to 6 PM
""".trimIndent()

class PlannerTest {
    private val sun3 = d(1, 3)
    private fun d(m: Int, day: Int) = LocalDate.of(2027, m, day)
    private fun AppState.g(name: String) = goals.first { it.spec.name == name }
    private fun AppState.use(text: String, today: LocalDate, replaces: Int? = null, answers: Map<String, Answers> = emptyMap()) =
        Actions.usePlan(this, today, "plan.md", SourceKind.FILE, null, PlanParser(today).parse(text), answers, replaces)

    /** The dates in these tests are for ordinary weeks. Holidays have their own tests. */
    private val empty = AppState(settings = Settings(calendar = HolidayCalendar.NONE))
    private val fresh = empty.use(FILE, sun3)

    /** Plays the days one by one and marks every session, like a person would. */
    private fun play(s: AppState, from: LocalDate, to: LocalDate, miss: (Session) -> Boolean = { false }): AppState {
        var st = s
        var day = from
        while (day <= to) {
            for (x in Planner(st, day).sessionsOn(day)) if (x.status == null && x.at != null) st = Actions.mark(st, x, if (miss(x)) Status.MISSED else Status.DONE)
            day = day.plusDays(1)
        }
        return st
    }

    private fun missTwo() = play(fresh, d(1, 4), d(1, 15)) { it.goal.spec.name == "Spanish" && it.date >= d(1, 13) }

    @Test fun `finish dates of a fresh plan`() {
        val p = Planner(fresh, sun3)
        assertEquals(listOf(d(2, 26), d(3, 26), d(3, 13), d(2, 28)), listOf("Spanish", "Practice", "Course", "Project").map { p.forecast(fresh.g(it)).onSchedule })
        assertEquals(d(2, 26), fresh.g("Spanish").target)
        val m = p.milestones().single()
        assertEquals("Ready to apply", m.name); assertEquals(d(3, 26), m.date); assertEquals(2, m.goals.size)
    }

    @Test fun `a day holds everything at its time`() {
        val p = Planner(fresh, sun3)
        assertEquals(listOf("Practice" to 420, "Spanish" to 1095, "Gym" to 1155), p.sessionsOn(d(1, 6)).map { it.goal.spec.name to it.at })
        assertEquals(listOf("Sleep", "Breakfast and travel", "Office", "Sleep"), p.busyOn(d(1, 6)).map { it.name })
        assertEquals(listOf(10 * 60, 16 * 60), p.sessionsOn(d(1, 9)).map { it.at })
        assertEquals(2, p.sessionsOn(d(1, 6)).first { it.goal.spec.name == "Spanish" }.number)
    }

    @Test fun `two missed classes move the finish date, with the reason`() {
        val s = missTwo()
        val f = Planner(s, d(1, 15)).forecast(s.g("Spanish"))
        assertEquals(4, f.done); assertEquals(6, f.recentPlanned); assertEquals(4, f.recentDone); assertEquals(20, f.left)
        // 20 left at 3 a week from Monday 18 January: six full weeks, then Monday and Wednesday.
        assertEquals(d(3, 3), f.onSchedule); assertEquals(5, f.daysLateOnSchedule)
        // Two of three get done, so 20 classes take 30 places, which is ten weeks.
        assertEquals(d(3, 26), f.atPace); assertEquals(28, f.daysLate)
        assertEquals(d(3, 26), Planner(s, d(1, 15)).forecast(s.g("Practice")).onSchedule, "other goals don't move")
    }

    @Test fun `catching up brings the date back`() {
        val s = missTwo()
        val p = Planner(s, d(1, 15))
        val options = p.catchUp(s.g("Spanish"))
        assertEquals(listOf(CatchUp.Kind.EXTRA_SESSIONS, CatchUp.Kind.KEEP_SCHEDULE, CatchUp.Kind.KEEP_PACE), options.map { it.kind })
        val first = options[0]
        assertEquals(2, first.extras.size); assertEquals(d(2, 26), first.finish); assertEquals(0, first.daysLate)
        val after = Actions.catchUp(s, s.g("Spanish").id, first)
        val q = Planner(after, d(1, 15))
        assertEquals(d(2, 26), q.forecast(after.g("Spanish")).onSchedule)
        for (x in first.extras) noOverlap(q, x.date)
        // Doing the extras clears the backlog and the doubt about the pace.
        val done = play(after, d(1, 16), d(1, 17))
        val f = Planner(done, d(1, 18)).forecast(done.g("Spanish"))
        assertEquals(6, f.done); assertNull(f.atPace); assertEquals(0, f.daysLate)
        // Undo is just the state from before.
        assertEquals(s, after.copy(extras = s.extras, nextId = s.nextId))
    }

    @Test fun `accepting a later date moves the target only`() {
        val s = missTwo()
        val keep = Planner(s, d(1, 15)).catchUp(s.g("Spanish")).first { it.kind == CatchUp.Kind.KEEP_SCHEDULE }
        val after = Actions.catchUp(s, s.g("Spanish").id, keep)
        assertEquals(d(3, 3), after.g("Spanish").target)
        assertEquals(0, Planner(after, d(1, 15)).forecast(after.g("Spanish")).daysLateOnSchedule)
    }

    @Test fun `extra classes make the goal finish later by the days they need`() {
        val e = fresh.g("Spanish")
        val after = Actions.addSessions(fresh, e.id, 3)
        val shift = Planner(fresh, sun3).shiftsTo(Planner(after, sun3)).single()
        assertEquals("Spanish", shift.name); assertEquals(d(2, 26), shift.before); assertEquals(d(3, 5), shift.after); assertEquals(7, shift.days)
        assertEquals(d(2, 26), after.g("Spanish").target)
        assertEquals(24, Actions.addSessions(after, e.id, -3).g("Spanish").total)
        assertEquals(d(3, 26), Planner(Actions.addSessions(fresh, fresh.g("Practice").id, 0), sun3).milestones().single().date)
        val more = Planner(fresh, sun3).shiftsTo(Planner(Actions.addSessions(fresh, fresh.g("Practice").id, 5), sun3))
        assertEquals(listOf("Practice" to 7, "Ready to apply" to 7), more.map { it.name to it.days })
    }

    @Test fun `something that comes up pushes a session to another time or another day`() {
        val e = Actions.addEvent(fresh, "Doctor", d(1, 6), 18 * 60, 19 * 60)
        val s = Planner(e, sun3).sessionsOn(d(1, 6)).first { it.goal.spec.name == "Spanish" }
        assertEquals("Doctor", s.shiftedFor); assertNotNull(s.at); assertTrue(s.at!! >= 19 * 60)
        noOverlap(Planner(e, sun3), d(1, 6))
        assertEquals(emptyList(), Planner(fresh, sun3).shiftsTo(Planner(e, sun3)))
        // A whole evening gone: the class doesn't fit, so the finish date moves by one class.
        val full = Actions.addEvent(fresh, "Wedding", d(1, 6), 18 * 60, 23 * 60)
        val p = Planner(full, sun3)
        val lost = p.sessionsOn(d(1, 6)).first { it.goal.spec.name == "Spanish" }
        assertNull(lost.at); assertEquals("Wedding", lost.shiftedFor); assertNull(lost.number)
        assertEquals(listOf("Spanish" to 3), Planner(fresh, sun3).shiftsTo(p).map { it.name to it.days })
    }

    @Test fun `a day off moves every goal of that weekday`() {
        val s = Actions.dayOff(fresh, d(1, 6), true)
        assertEquals(setOf("Spanish", "Practice", "Ready to apply"), Planner(fresh, sun3).shiftsTo(Planner(s, sun3)).map { it.name }.toSet())
        assertEquals(emptyList(), Planner(s, sun3).sessionsOn(d(1, 6)))
        assertEquals(fresh, Actions.dayOff(s, d(1, 6), false))
    }

    @Test fun `moving one session keeps the count, moving every one changes the weekday`() {
        val e = fresh.g("Spanish")
        val one = Actions.move(fresh, "${e.id}|2027-01-08", d(1, 9), 14 * 60)
        val p = Planner(one, sun3)
        assertTrue(p.sessionsOn(d(1, 8)).none { it.goal.id == e.id }); assertEquals(840, p.sessionsOn(d(1, 9)).first { it.goal.id == e.id }.at)
        assertEquals(d(2, 26), p.forecast(one.g("Spanish")).onSchedule)
        val all = Actions.moveEvery(fresh, e.id, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY, 14 * 60)
        assertEquals(d(2, 27), Planner(all, sun3).forecast(all.g("Spanish")).onSchedule)
        assertEquals(1095, all.g("Spanish").timeOn(DayOfWeek.MONDAY)); assertEquals(840, all.g("Spanish").timeOn(DayOfWeek.SATURDAY))
    }

    @Test fun `changing the days on purpose moves the target too`() {
        val s = missTwo()
        val e = Actions.followEdits(s, Actions.editGoal(s, s.g("Spanish").id, Field.DAYS) { it.copy(days = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)) }, d(1, 15))
        val f = Planner(e, d(1, 15)).forecast(e.g("Spanish"))
        assertEquals(d(3, 26), f.onSchedule); assertEquals(5, f.daysLateOnSchedule, "late by the two missed classes, as before")
        assertEquals(s.g("Practice"), e.g("Practice"))
    }

    @Test fun `days nobody marked count as not done and can be marked later`() {
        val p = Planner(fresh, d(1, 12))
        assertTrue(p.unmarked().isNotEmpty())
        assertEquals(0, p.forecast(fresh.g("Spanish")).done); assertTrue(p.forecast(fresh.g("Practice")).neverAtPace)
        val late = p.unmarked().first { it.goal.spec.name == "Spanish" }
        val s = Actions.mark(fresh, late, Status.DONE)
        assertEquals(1, Planner(s, d(1, 12)).forecast(s.g("Spanish")).done)
    }

    @Test fun `short version keeps the habit but not the count`() {
        val x = Planner(fresh, d(1, 4)).sessionsOn(d(1, 4)).first { it.goal.spec.name == "Spanish" }
        val s = Actions.mark(fresh, x, Status.SHORT)
        val f = Planner(s, d(1, 4)).forecast(s.g("Spanish"))
        assertEquals(0, f.done); assertEquals(d(3, 1), f.onSchedule)
        assertEquals(fresh, Actions.unmark(s, x.slot))
    }

    // ---- not finished ----

    private val TITLED = "# Plan: P\n## Goal: Cases\n- Sessions: 5\n- Length: 45 min\n- Days: Mon, Wed\n- Time: 8 AM\n- Start: 4 Jan 2027\n- Needed for: Ready\n### Sessions\n1. One\n2. Two\n3. Three\n4. Four\n5. Five"
    private fun AppState.on(day: LocalDate, name: String = "Cases", today: LocalDate = day) = Planner(this, today).sessionsOn(day).first { it.goal.spec.name == name }

    @Test fun `a session that wasn't finished goes on next time and moves the rest by one`() {
        val s0 = empty.use(TITLED, sun3)
        assertEquals(d(1, 18), Planner(s0, d(1, 4)).forecast(s0.g("Cases")).onSchedule)
        val s = Actions.mark(s0, s0.on(d(1, 4)), Status.PART)
        val p = Planner(s, d(1, 4))
        val next = p.sessionsOn(d(1, 6)).single()
        assertEquals(1, next.number); assertEquals("One", next.title); assertTrue(next.continued)
        val then = p.sessionsOn(d(1, 11)).single()
        assertEquals("Two", then.title); assertFalse(then.continued)
        val f = p.forecast(s.g("Cases"))
        assertEquals(d(1, 20), f.onSchedule, "one place later"); assertEquals(0, f.done); assertEquals(5, f.total)
        assertEquals(d(1, 20), p.milestones().single().date)
        assertEquals(listOf(2, 2), Planner(s0, d(1, 4)).shiftsTo(p).map { it.days })
        assertEquals(s0, Actions.unmark(s, s0.on(d(1, 4)).slot), "taking the mark off puts everything back")
    }

    @Test fun `a long session can go on twice and then counts once`() {
        var s = empty.use(TITLED, sun3)
        s = Actions.mark(s, s.on(d(1, 4)), Status.PART)
        s = Actions.mark(s, s.on(d(1, 6)), Status.PART)
        assertEquals(d(1, 25), Planner(s, d(1, 6)).forecast(s.g("Cases")).onSchedule)
        assertTrue(s.on(d(1, 11), today = d(1, 6)).continued)
        s = Actions.mark(s, s.on(d(1, 11)), Status.DONE)
        assertEquals(setOf(1), s.doneNumbers(s.g("Cases"))); assertEquals(emptySet(), s.startedNumbers(s.g("Cases")))
        assertEquals("Two", s.on(d(1, 13), today = d(1, 11)).title)
    }

    @Test fun `a session that goes on is neither a miss nor a doubt about the pace`() {
        var s = empty.use(TITLED.replace("Sessions: 5", "Sessions: 30"), sun3)
        for (day in listOf(d(1, 4), d(1, 11))) s = Actions.mark(s, s.on(day), Status.PART)
        for (day in listOf(d(1, 6), d(1, 13))) s = Actions.mark(s, s.on(day), Status.DONE)
        val f = Planner(s, d(1, 14)).forecast(s.g("Cases"))
        assertEquals(2 to 2, f.recentPlanned to f.recentDone); assertNull(f.atPace); assertFalse(f.neverAtPace)
        assertNull(Planner(s, d(1, 14)).advice())
    }

    @Test fun `a started session follows its name into a new version of the plan`() {
        val s0 = empty.use(TITLED, sun3)
        val s = Actions.mark(s0, s0.on(d(1, 4)), Status.PART)
        val after = s.use(TITLED.replace("1. One", "1. New\n2. One").replace("Sessions: 5", "Sessions: 6"), d(1, 5), s.plans.single().id)
        assertEquals(setOf(2), after.startedNumbers(after.g("Cases")))
        val p = Planner(after, d(1, 5))
        assertFalse(p.sessionsOn(d(1, 6)).single().continued); assertTrue(p.sessionsOn(d(1, 11)).single().continued)
    }

    @Test fun `the alert says that a session goes on`() {
        val s0 = empty.use(TITLED, sun3)
        val s = Actions.mark(s0, s0.on(d(1, 4)), Status.PART)
        val a = Alerts.upcoming(Planner(s, d(1, 4)), d(1, 4).atTime(9, 0)).first { it.kind == Alert.Kind.START }
        assertEquals("8 AM to 8:45 AM. Goes on from last time. One", a.text)
    }

    // ---- hours in a new version of a plan ----

    @Test fun `a new version brings its hours and keeps the marks`() {
        val s = play(fresh, d(1, 4), d(1, 8))
        val id = s.plans.single().id
        val text = FILE.replace("- Sleep: 11 PM to 6:30 AM", "- Sleep: 11:30 PM to 6 AM").replace("Office: Mon to Fri, 10 AM to 6 PM", "Office: Mon to Fri, 9 AM to 5 PM\n- Lunch walk: Sat, 1 PM to 2 PM")
        val after = s.use(text, d(1, 9), id)
        assertEquals(s.marks, after.marks); assertEquals(Range(23 * 60 + 30, 6 * 60), after.settings.sleep)
        assertEquals(listOf("Breakfast and travel", "Office", "Lunch walk"), after.settings.fixed.map { it.name }); assertEquals(9 * 60, after.settings.fixed[1].from)
        assertEquals(listOf("Sleep: 11:30 PM to 6 AM", "Office: Mon to Fri, 9 AM to 5 PM", "Lunch walk: Sat, 1 PM to 2 PM, new"), Actions.hourChanges(s.settings, after.settings))
        val kept = Actions.usePlan(s, d(1, 9), "plan.md", SourceKind.FILE, null, PlanParser(d(1, 9)).parse(text), replaces = id, useDay = false)
        assertEquals(s.settings, kept.settings)
    }

    @Test fun `a goal with a new name goes on from the old one`() {
        val s = play(fresh, d(1, 4), d(1, 8))
        val id = s.plans.single().id
        val text = FILE.replace("## Goal: Spanish", "## Goal: Italian")
        val after = s.use(text, d(1, 9), id)
        assertEquals(s.g("Spanish").id, after.g("Italian").id); assertEquals(s.marks, after.marks); assertEquals(s.goals.size, after.goals.size)
        assertEquals(s.g("Spanish").target, after.g("Italian").target)
        val c = Actions.changes(s, after, id, d(1, 9)).single()
        assertEquals("Italian", c.goal); assertEquals(PlanChange.Kind.CHANGED, c.kind); assertEquals(listOf("New name. It was Spanish"), c.notes)
        // Or it starts over, when the person says so.
        val over = Actions.usePlan(s, d(1, 9), "plan.md", SourceKind.FILE, null, PlanParser(d(1, 9)).parse(text), replaces = id, renamed = emptyMap())
        assertTrue(over.g("Spanish").gone); assertEquals(0, Planner(over, d(1, 9)).forecast(over.g("Italian")).done)
    }

    @Test fun `a new goal beside an old one is not a new name`() {
        fun renames(text: String) = Actions.renames(fresh, fresh.plans.single().id, PlanParser(sun3).parse(text))
        assertEquals(emptyMap(), renames(FILE)); assertEquals(emptyMap(), renames(FILE.replace("## My day", "## Goal: Chess\n- Sessions: 24\n- Length: 45 min\n- Days: Mon, Wed, Fri\n- Time: 6:15 PM\n- Start: 4 Jan 2027\n## My day")))
        // Another time as well as another name: nobody can tell, so it is a new goal.
        assertEquals(emptyMap(), renames(FILE.replace("## Goal: Spanish", "## Goal: Italian").replaceFirst("- Time: 6:15 PM", "- Time: 8 PM")))
        // Unless the sessions are the same ones.
        val s = empty.use(TITLED, sun3)
        val new = TITLED.replace("Goal: Cases", "Goal: Case studies").replace("8 AM", "9 AM").replace("5. Five", "5. Last")
        assertEquals(mapOf(PlanParser.keyFor("Case studies") to s.g("Cases").id), Actions.renames(s, s.plans.single().id, PlanParser(sun3).parse(new)))
    }

    @Test fun `hours changed in the app stay when the file has the same hours`() {
        val mine = FixedBlock("Choir", setOf(DayOfWeek.THURSDAY), 19 * 60, 20 * 60)
        var s = play(fresh, d(1, 4), d(1, 5))
        s = s.copy(settings = s.settings.copy(sleep = Range(0, 7 * 60), fixed = s.settings.fixed + mine, daysOff = setOf(d(1, 26))))
        val id = s.plans.single().id
        assertEquals(s.settings, s.use(FILE.replace("- Sessions: 60", "- Sessions: 65"), d(1, 6), id).settings)
        // Only what changed in the file is taken.
        val after = s.use(FILE.replace("Office: Mon to Fri, 10 AM", "Office: Mon to Fri, 9 AM"), d(1, 6), id)
        assertEquals(Range(0, 7 * 60), after.settings.sleep); assertTrue(mine in after.settings.fixed); assertEquals(setOf(d(1, 26)), after.settings.daysOff)
        assertEquals(9 * 60, after.settings.fixed.first { it.name == "Office" }.from)
    }

    @Test fun `a save of version 1 still opens, and its plan can bring new hours`() {
        val old = play(fresh, d(1, 4), d(1, 8)).let { s -> s.copy(plans = s.plans.map { it.copy(day = null) }) }
        val s = StateJson.read(StateJson.write(old).replace("\"version\":2", "\"version\":1"))
        assertEquals(old, s)
        val after = s.use(FILE.replace("- Office: Mon to Fri, 10 AM to 6 PM", "- Office: Mon to Fri, 9 AM to 6 PM"), d(1, 9), s.plans.single().id)
        assertEquals(s.marks, after.marks); assertEquals(9 * 60, after.settings.fixed.first { it.name == "Office" }.from); assertNotNull(after.plans.single().day)
    }

    @Test fun `one more session today counts once`() {
        val s = Actions.didOneMore(fresh, fresh.g("Spanish").id, d(1, 5), 20 * 60)
        val f = Planner(s, d(1, 5)).forecast(s.g("Spanish"))
        assertEquals(1, f.done)
        val again = Planner(s, d(1, 5)).sessionsOn(d(1, 5)).first { it.goal.spec.name == "Spanish" }
        assertEquals(Status.DONE, again.status); assertEquals(1, again.number)
    }

    @Test fun `reading a changed plan keeps marks and shows what moved`() {
        val s = play(fresh, d(1, 4), d(1, 8))
        val longer = FILE.replace("- Sessions: 60", "- Sessions: 65")
        val after = s.use(longer, d(1, 9), replaces = s.plans.single().id)
        assertEquals(s.marks, after.marks)
        val c = Actions.changes(s, after, s.plans.single().id, d(1, 9)).single()
        assertEquals("Practice", c.goal); assertEquals(listOf("60 sessions are now 65"), c.notes); assertEquals(d(3, 26), c.before); assertEquals(d(4, 2), c.after)
        assertEquals(d(4, 2), after.g("Practice").target)
        assertEquals(emptyList(), Actions.changes(s, s.use(FILE, d(1, 9), replaces = s.plans.single().id), s.plans.single().id, d(1, 9)))
    }

    @Test fun `a goal that leaves the plan and returns keeps its marks`() {
        val id = fresh.plans.single().id
        val s = play(fresh, d(1, 4), d(1, 8))
        val without = s.use(FILE.replace("## Goal: Spanish", "## Spanish notes").replaceFirst("- Sessions: 24\n- Length: 45 min\n- Days: Mon, Wed, Fri\n", ""), d(1, 9), id)
        assertTrue(without.g("Spanish").gone); assertTrue(Planner(without, d(1, 9)).sessionsOn(d(1, 11)).none { it.goal.spec.name == "Spanish" })
        assertEquals(PlanChange.Kind.REMOVED, Actions.changes(s, without, id, d(1, 9)).single().kind)
        val back = without.use(FILE, d(1, 9), id)
        assertEquals(3, Planner(back, d(1, 9)).forecast(back.g("Spanish")).done)
    }

    @Test fun `done sessions follow their names when the plan is reordered`() {
        val a = "## Goal: C\n- Length: 1h\n- Days: daily\n### Sessions\n1. One\n2. Two\n3. Three"
        val s0 = empty.use(a, d(1, 4))
        val s = play(s0, d(1, 4), d(1, 5))
        val b = "## Goal: C\n- Length: 1h\n- Days: daily\n### Sessions\n1. New\n2. One\n3. Two\n4. Three"
        val after = s.use(b, d(1, 6), s.plans.single().id)
        assertEquals(setOf(2, 3), after.doneNumbers(after.g("C")))
        assertEquals(listOf("New", "Three"), (6..7).map { Planner(after, d(1, 6)).sessionsOn(d(1, it)).single().title })
    }

    @Test fun `changes made by hand survive a refresh`() {
        val id = fresh.g("Spanish").id
        val s = Actions.editGoal(fresh, id, Field.TIME) { it.copy(at = 20 * 60, atByDay = emptyMap()) }
        val after = s.use(FILE.replace("- Sessions: 24", "- Sessions: 26"), sun3, s.plans.single().id)
        assertEquals(1200, after.g("Spanish").spec.at); assertEquals(26, after.g("Spanish").total)
    }

    @Test fun `answers fill what the file left out and are remembered`() {
        val text = "## Goal: SQL\n- Length: 1 h"
        val s = empty.use(text, sun3, answers = mapOf("sql" to Answers(total = 10, days = setOf(DayOfWeek.MONDAY), doneSoFar = 4)))
        assertEquals(6, Planner(s, sun3).forecast(s.g("SQL")).left)
        assertEquals(d(2, 8), s.g("SQL").target)
        val again = s.use(text, sun3, s.plans.single().id)
        assertEquals(10, again.g("SQL").total); assertEquals(4, again.g("SQL").spec.doneAlready.size)
    }

    @Test fun `three a week picks spread days with room`() {
        val s = empty.use("## Goal: A\n- Sessions: 9\n- Length: 2 h\n- Days: 3 a week\n- Time: evening\n## My day\n- Office: Mon to Fri, 9 AM to 6 PM", sun3)
        val days = s.g("A").days
        assertEquals(3, days.size); assertTrue(days.any { it >= DayOfWeek.SATURDAY })
        assertNotNull(s.g("A").target)
    }

    @Test fun `the app picks a free time and never one inside fixed hours`() {
        val s = empty.use("## Goal: A\n- Sessions: 5\n- Length: 1 h\n- Days: Mon to Fri\n- Time: evening\n## Goal: B\n- Sessions: 5\n- Length: 1 h\n- Days: Mon to Fri\n- Time: evening\n## My day\n- Office: Mon to Fri, 10 AM to 6 PM", sun3)
        assertEquals(listOf(18 * 60 + 15, 19 * 60 + 30), Planner(s, sun3).sessionsOn(d(1, 4)).map { it.at })
    }

    @Test fun `free time is kept free`() {
        val s = empty.use("## Goal: A\n- Sessions: 5\n- Length: 3 h\n- Days: Mon\n- Time: any\n## My day\n- Office: Mon to Fri, 8 AM to 8 PM\n- Free time: 2 h", sun3)
        val x = Planner(s, sun3).sessionsOn(d(1, 4)).single()
        assertNull(x.at, "12 h office, 7.5 h sleep and 3 h study leave 1.5 h, less than 2")
        assertNull(Planner(s, sun3).forecast(s.g("A")).onSchedule)
    }

    @Test fun `advice names the weekday that keeps going wrong`() {
        val s = play(fresh, d(1, 4), d(1, 17)) { it.goal.spec.name == "Spanish" && it.date.dayOfWeek == DayOfWeek.FRIDAY }
        val a = Planner(s, d(1, 18)).advice()!!
        assertEquals(DayOfWeek.FRIDAY, a.from); assertEquals(2, a.missed); assertTrue(a.to !in s.g("Spanish").days)
        assertNull(Planner(play(fresh, d(1, 4), d(1, 17)), d(1, 18)).advice())
    }

    @Test fun `alerts come before each session and stop once it is marked`() {
        val now = d(1, 4).atTime(6, 0)
        val a = Alerts.upcoming(Planner(fresh, d(1, 4)), now)
        assertEquals(d(1, 4).atTime(6, 50), a.first().time); assertEquals("Practice 1 starts in 10 minutes", a.first().title)
        assertTrue(a.zipWithNext().all { (x, y) -> x.time <= y.time }); assertTrue(a.all { it.time > now }); assertTrue(a.size <= 121)
        assertEquals(Alert.Kind.REOPEN, a.last().kind); assertEquals(a.size, a.map { it.key }.toSet().size)
        val s = Actions.mark(fresh, Planner(fresh, d(1, 4)).sessionsOn(d(1, 4)).first(), Status.DONE)
        assertTrue(Alerts.upcoming(Planner(s, d(1, 4)), now).none { it.slot == "${fresh.g("Practice").id}|2027-01-04" })
    }

    @Test fun `a missed session brings up its backup plan`() {
        val e = fresh.g("Spanish").id
        val s0 = Actions.editGoal(fresh, e, Field.BACKUP) { it.copy(backup = Times.backup("15 min at 9 PM")) }
        val x = Planner(s0, d(1, 4)).sessionsOn(d(1, 4)).first { it.goal.id == e }
        val now = d(1, 4).atTime(18, 20)
        fun backups(s: AppState) = Alerts.upcoming(Planner(s, d(1, 4)), now).filter { it.kind == Alert.Kind.BACKUP }
        assertEquals(0, backups(s0).size)
        assertEquals(listOf(d(1, 4).atTime(21, 0)), backups(Actions.mark(s0, x, Status.MISSED)).map { it.time })
        assertEquals(0, backups(Actions.mark(s0, x, Status.SHORT)).size)
        assertEquals(15, Alerts.upcoming(Planner(s0, d(1, 4)), now.minusHours(1)).first { it.slot == x.slot }.shortMinutes)
    }

    @Test fun `short tests come back`() {
        val x = Planner(fresh, d(1, 4)).sessionsOn(d(1, 4)).first()
        val s = Actions.planTests(Actions.mark(fresh, x, Status.DONE), x.slot, Actions.Recall.SOME, d(1, 4))
        assertEquals(listOf(d(1, 7), d(1, 21)), s.tests.map { it.date })
        assertEquals(0, Planner(s, d(1, 6)).testsDue().size)
        val due = Planner(s, d(1, 7)).testsDue().single()
        assertEquals(0, Planner(Actions.testDone(s, due), d(1, 7)).testsDue().size)
        assertEquals(emptyList(), Actions.unmark(s, x.slot).tests)
    }

    @Test fun `when a session is over it asks, until there is an answer`() {
        val day = d(1, 6)
        val s = play(fresh, sun3, d(1, 5))
        val p = Planner(s, day)
        val practice = p.sessionsOn(day).first { it.goal.spec.name == "Practice" }
        assertTrue(p.waiting(practice.end!! - 1).isEmpty())
        assertEquals(listOf(practice), p.waiting(practice.end!!))
        assertEquals(listOf("Gym", "Spanish", "Practice"), p.waiting(1439).map { it.goal.spec.name })
        // Two days later it still asks, and an answer ends it.
        assertTrue(Planner(s, d(1, 8)).waiting(0).any { it.slot == practice.slot })
        for (st in Status.entries) assertTrue(Planner(Actions.mark(s, practice, st), day).waiting(practice.end!!).isEmpty())
        val asks = Alerts.upcoming(p, day.atTime(6, 0), 1).filter { it.kind == Alert.Kind.ASK }
        assertEquals(listOf("Did you finish this topic?", "Did you finish this topic?", "Did you do Gym?"), asks.map { it.title })
        assertEquals(day.atTime(8, 30), asks.first().time)
    }

    @Test fun `where to practise comes with a new version, is saved, and is in the alert`() {
        val done = play(fresh, d(1, 4), d(1, 5))
        val new = FILE.replace("- Start: 4 Jan 2027\n- Needed for: Ready to apply", "- Start: 4 Jan 2027\n- Needed for: Ready to apply\n- Practise from: [Easy](https://example.org/easy); my notebook")
        val s = done.use(new, d(1, 5), replaces = done.plans.single().id)
        assertEquals(done.marks.size, s.marks.size)
        assertEquals(listOf(Source("Easy", "https://example.org/easy"), Source("my notebook")), s.g("Practice").spec.sourcesOf(3))
        assertEquals(s, StateJson.read(StateJson.write(s)))
        val alerts = Alerts.upcoming(Planner(s, d(1, 5)), d(1, 5).atTime(20, 0), 3).filter { it.kind == Alert.Kind.START }
        assertTrue(alerts.first { it.title.startsWith("Practice") }.text.endsWith("Where: Easy, and 1 more"))
        assertFalse(alerts.first { it.title.startsWith("Spanish") }.text.contains("Where"))
    }

    @Test fun `a note goes with its session`() {
        val plan = FILE.replace("- Needed for: ready to apply", "- Needed for: ready to apply\n### Sessions\n1. Set up\n2. First model\n3. Report")
        val a = empty.use(plan, sun3)
        val id = a.g("Project").id
        val b = Actions.note(a, id, 2, sun3, " Stopped at the second step ")
        assertEquals("Stopped at the second step", b.note(id, 2)?.text); assertNull(b.note(id, 1)); assertNull(b.note(id, null))
        assertEquals(b, StateJson.read(StateJson.write(b)))
        // The plan puts a session in front: the note follows the name.
        val c = b.use(plan.replace("1. Set up", "1. Read first\n1. Set up"), sun3, replaces = b.plans.single().id)
        assertEquals("Stopped at the second step", c.note(id, 3)?.text); assertNull(c.note(id, 2))
        assertTrue(Actions.note(b, id, 2, sun3, "").notes.isEmpty())
        assertTrue(Actions.removePlan(b, b.plans.single().id).notes.isEmpty())
    }

    @Test fun `the week shows hours done and planned, and the goal that is behind`() {
        val s = missTwo()
        val p = Planner(s, d(1, 15))
        val w = p.week(d(1, 11), 1439).associateBy { it.goal.spec.name }
        assertEquals(3 * 45, w["Spanish"]!!.planned); assertEquals(45, w["Spanish"]!!.done); assertEquals(1, w["Spanish"]!!.doneSessions)
        assertEquals(5 * 90, w["Practice"]!!.planned); assertEquals(5 * 90, w["Practice"]!!.done)
        assertNull(w["Project"]) // weekends only, and it is Friday
        assertEquals("Spanish", p.behind()!!.goal.spec.name)
        assertNull(Planner(fresh, sun3).behind())
        // The time of a session that goes on was spent. Before its time is over, a session isn't planned yet.
        val x = Planner(s, d(1, 18)).sessionsOn(d(1, 18)).first { it.goal.spec.name == "Practice" }
        assertTrue(Planner(s, d(1, 18)).week(d(1, 18), x.at!!).isEmpty())
        assertEquals(90, Planner(Actions.mark(s, x, Status.PART), d(1, 18)).week(d(1, 18), x.at!!).single().done)
    }

    @Test fun `a word finds its sessions`() {
        val plan = FILE.replace("- Needed for: ready to apply", "- Needed for: ready to apply\n### Sessions\n1. Set up Docker\n2. First model\n3. Docker again")
        var s = empty.use(plan, sun3)
        val id = s.g("Project").id
        val first = Planner(s, d(1, 9)).sessionsOn(d(1, 9)).first { it.goal.id == id }
        s = Actions.mark(s, first, Status.DONE)
        val p = Planner(s, d(1, 10))
        val f = p.find("docker")
        assertEquals(listOf(3, 1), f.map { it.number }); assertEquals(listOf(false, true), f.map { it.done })
        assertEquals(d(1, 9), f.last().date); assertEquals(d(1, 16), f.first().date); assertEquals(3, f.first().session!!.number)
        assertEquals(1, p.find("PROJECT docker again").size); assertTrue(p.find("nothing like it").isEmpty()); assertTrue(p.find("  ").isEmpty())
        assertEquals(2, Planner(Actions.note(s, id, 2, sun3, "read about overfitting"), d(1, 10)).find("overfit").single().number)
        // The second class of a session is found on the same day, before and after it is done.
        val both = Actions.classesIn(fresh, Planner(fresh, sun3).sessionsOn(d(1, 4)).first { it.goal.spec.name == "Spanish" }, 2); val q = Planner(both, sun3)
        assertEquals(d(1, 4), q.find("Spanish 2").first { it.number == 2 }.date)
        val did = Actions.mark(both, q.sessionsOn(d(1, 4)).first { it.goal.spec.name == "Spanish" }, Status.DONE)
        assertEquals(d(1, 4), Planner(did, d(1, 5)).find("Spanish 2").first { it.number == 2 }.date)
    }

    @Test fun `the widget names the next session`() {
        val s = fresh.copy(setUp = true)
        assertEquals("Add a plan", Glance.of(empty, sun3.atTime(9, 0)).name)
        assertEquals(Glance("Tomorrow, 7 AM", "Practice 1", "1 h 30", Planner(s, d(1, 5)).sessionsOn(d(1, 5)).first().slot), Glance.of(s, d(1, 4).atTime(23, 0)).copy(name = "Practice 1"))
        assertEquals("Now, until 8:30 AM", Glance.of(s, d(1, 4).atTime(7, 30)).top)
        assertEquals("6:15 PM", Glance.of(s, d(1, 4).atTime(8, 30)).top)
    }

    @Test fun `a goal typed in the app behaves like one from a file`() {
        val spec = GoalSpec("Guitar", total = 6, length = 30, days = setOf(DayOfWeek.TUESDAY), at = 20 * 60, titles = listOf("Chords", "Rhythm"))
        val a = Actions.addGoal(fresh, sun3, spec)!!; val g = a.g("Guitar")
        assertEquals(fresh.plans.size + 1, a.plans.size); assertEquals(SourceKind.BY_HAND, a.plans.last().source); assertEquals(d(2, 9), g.target); assertEquals(a, StateJson.read(StateJson.write(a)))
        assertNull(Actions.addGoal(a, sun3, spec.copy(name = "guitar")))
        val b = Actions.addGoal(a, sun3, GoalSpec("Walk", GoalKind.HABIT, length = 20, days = setOf(DayOfWeek.SUNDAY)))!!
        assertEquals(a.plans.size, b.plans.size); assertEquals(b.goals.size, b.goals.map { it.id }.toSet().size)
        // Its marks stay when the name and the topics change. A done topic keeps its mark at its new place.
        val s = Planner(b, sun3).open("Guitar", d(1, 5)); val done = Actions.mark(b, s, Status.DONE)
        assertNull(Actions.editOwn(done, g.id, sun3) { it.copy(name = "Walk") })
        val c = Actions.editOwn(done, g.id, sun3) { it.copy(name = "Bass", titles = listOf("Tuning", "Chords", "Rhythm")) }!!
        assertEquals(setOf(2), c.doneNumbers(c.g("Bass"))); assertEquals(1, Planner(c, d(1, 6)).open("Bass", d(1, 12)).number)
        val all = Planner(c, d(1, 6)).allOf(c.g("Bass")); assertEquals((1..6).toList(), all.map { it.number }); assertEquals(listOf(d(1, 12), d(1, 5), d(1, 19)), all.take(3).map { it.date }); assertEquals(listOf(false, true, false), all.take(3).map { it.done })
        // The plan goes with its last goal.
        val e = Actions.removeOwn(c, g.id); assertEquals(b.plans.size, e.plans.size); assertTrue(e.marks.values.none { it.goalId == g.id })
        assertEquals(fresh.plans, Actions.removeOwn(e, e.g("Walk").id).plans)
    }

    @Test fun `small things to do stay on the list until they are done`() {
        val a = Actions.addTodo(Actions.addTodo(fresh, " Call the dentist ", sun3), "Post a letter", d(1, 5))
        assertEquals(listOf("Call the dentist"), a.todosOn(sun3, sun3).map { it.text }); assertEquals(1, a.todosOn(d(1, 5), sun3).size)
        // Two days later both wait. The past shows only what was done then.
        assertEquals(2, a.todosOn(d(1, 6), d(1, 6)).size); assertTrue(a.todosOn(d(1, 5), d(1, 6)).isEmpty()); assertTrue(a.todosOn(d(1, 7), d(1, 6)).isEmpty())
        val b = Actions.tickTodo(a, a.todos.first().id, d(1, 6)); assertEquals(listOf("Post a letter", "Call the dentist"), b.todosOn(d(1, 6), d(1, 6)).map { it.text })
        assertEquals(listOf("Post a letter"), b.todosOn(d(1, 7), d(1, 7)).map { it.text }); assertEquals(1, b.todosOn(d(1, 6), d(1, 7)).size)
        assertEquals(b, StateJson.read(StateJson.write(b))); assertEquals(a, Actions.tickTodo(b, a.todos.first().id, d(1, 7)))
        assertEquals("Post it", Actions.editTodo(b, b.todos.last().id, "Post it", d(1, 9)).todosOn(d(1, 9), d(1, 7)).single().text)
        assertEquals(fresh.todos, a.todos.fold(b) { s, t -> Actions.removeTodo(s, t.id) }.todos)
    }

    @Test fun `the plan of the day comes in the morning when it is wanted`() {
        assertTrue(Alerts.upcoming(Planner(fresh, sun3), sun3.atTime(5, 0)).none { it.kind == Alert.Kind.DAY })
        val s = Actions.addTodo(fresh.copy(settings = fresh.settings.copy(morning = 390)), "Call the dentist", d(1, 4)); assertEquals(s, StateJson.read(StateJson.write(s)))
        val a = Alerts.upcoming(Planner(s, sun3), sun3.atTime(23, 0)).first { it.kind == Alert.Kind.DAY }
        assertEquals(d(1, 4).atTime(6, 30), a.time); val n = Planner(s, sun3).sessionsOn(d(1, 4)).size
        assertEquals("Today: $n sessions and 1 thing to do", a.title); assertTrue(a.text.startsWith("7 AM Practice 1\n") && a.text.endsWith("\nCall the dentist"))
    }

    // ---- into the next session, and several classes in one ----

    private fun Planner.open(name: String, on: LocalDate) = sessionsOn(on).single { it.goal.spec.name == name && it.status == null }
    private fun Planner.end(name: String) = forecast(state.g(name)).onSchedule

    @Test fun `a class that can't be done goes to the next place and the rest moves by one`() {
        val p = Planner(fresh, sun3); val s = p.open("Spanish", d(1, 4)); val next = p.nextAfter(s)!!
        assertEquals(d(1, 6), next.date)
        val after = Actions.skip(fresh, s, next); val q = Planner(after, sun3)
        assertTrue(q.sessionsOn(d(1, 4)).none { it.goal.spec.name == "Spanish" })
        assertEquals(1, q.open("Spanish", d(1, 6)).number); assertEquals(2, q.open("Spanish", d(1, 8)).number)
        assertEquals(p.sessionsOn(p.end("Spanish")!!).first { it.goal.spec.name == "Spanish" }.let { d(3, 1) }, q.end("Spanish"))
        assertEquals(fresh, Actions.putBack(after, s.slot)); assertEquals(after, StateJson.read(StateJson.write(after)))
        // It isn't missed later, and never asked about.
        val later = Planner(after, d(1, 5)); assertTrue(later.unmarked().none { it.goal.spec.name == "Spanish" }); assertEquals(0 to 0, later.recent(after.g("Spanish")))
        // Two in a row.
        val two = q.open("Spanish", d(1, 6)).let { Actions.skip(after, it, q.nextAfter(it)) }
        assertEquals(1, Planner(two, sun3).open("Spanish", d(1, 8)).number); assertEquals(d(3, 3), Planner(two, sun3).end("Spanish"))
    }

    @Test fun `a class without an answer moves by itself, and an answer later moves the rest back`() {
        val end = Planner(fresh, sun3).end("Spanish")
        val one = Planner(fresh, d(1, 5)); assertEquals(1, one.open("Spanish", d(1, 6)).number); assertTrue(one.end("Spanish")!! > end!!)
        val two = Planner(fresh, d(1, 8)); assertEquals(1, two.open("Spanish", d(1, 8)).number); assertTrue(two.end("Spanish")!! > one.end("Spanish")!!)
        // A goal with a place every weekday does the same.
        assertEquals(1, two.open("Practice", d(1, 8)).number)
        val did = two.unmarked().last { it.goal.spec.name == "Spanish" }.let { Actions.mark(fresh, it, Status.DONE) }
        assertEquals(2, Planner(did, d(1, 8)).open("Spanish", d(1, 8)).number); assertEquals(one.end("Spanish"), Planner(did, d(1, 8)).end("Spanish"))
    }

    @Test fun `one more session repeats the class in the next place`() {
        val p = Planner(fresh, sun3); val g = fresh.g("Spanish"); val s = p.open("Spanish", d(1, 4))
        val more = Actions.oneMore(fresh, g.id, s.number!!); val q = Planner(more, sun3)
        assertEquals(listOf(1, 1, 2), listOf(d(1, 4), d(1, 6), d(1, 8)).map { q.open("Spanish", it).number })
        assertTrue(q.open("Spanish", d(1, 6)).again); assertFalse(q.open("Spanish", d(1, 4)).again); assertEquals(d(3, 1), q.end("Spanish")); assertEquals(g.total + 1, q.forecast(g).total)
        assertEquals(fresh, Actions.oneMore(more, g.id, 1, -1)); assertEquals(more, StateJson.read(StateJson.write(more)))
        // Done once, it comes again. Done twice, the next class is on.
        val once = Actions.mark(more, s, Status.DONE); val r = Planner(once, d(1, 5)); assertEquals(1, r.open("Spanish", d(1, 6)).number); assertTrue(r.open("Spanish", d(1, 6)).again); assertEquals(1, r.forecast(g).done)
        val twice = Actions.mark(once, r.open("Spanish", d(1, 6)), Status.DONE); assertEquals(2, Planner(twice, d(1, 7)).open("Spanish", d(1, 8)).number); assertEquals(2, Planner(twice, d(1, 7)).forecast(g).done)
        // Also after it was done.
        val late = Actions.oneMore(Actions.mark(fresh, s, Status.DONE), g.id, 1); assertEquals(1, Planner(late, d(1, 5)).open("Spanish", d(1, 6)).number)
        // A new version of the plan keeps both sessions.
        assertEquals(twice.marks, twice.use(FILE, d(1, 7), replaces = twice.plans.single().id).marks)
    }

    @Test fun `two classes in one session finish the goal earlier and count as two`() {
        val p = Planner(fresh, sun3); val s = p.open("Spanish", d(1, 4))
        val two = Actions.classesIn(fresh, s, 2); val q = Planner(two, sun3); val t = q.open("Spanish", d(1, 4))
        assertEquals(listOf(1, 2), t.numbers); assertEquals("Spanish 1 and 2", Alerts.label(t)); assertEquals(s.length, t.length); assertTrue(q.end("Spanish")!! < p.end("Spanish")!!)
        assertEquals(fresh, Actions.classesIn(two, t, 1))
        val done = Actions.mark(two, t, Status.DONE); assertEquals(setOf(1, 2), done.doneNumbers(done.g("Spanish")))
        assertEquals(done, StateJson.read(StateJson.write(done))); assertEquals(2 to 2, Planner(done, d(1, 5)).recent(done.g("Spanish")))
        assertEquals(4, Actions.planTests(done, t.slot, Actions.Recall.SOME, d(1, 4)).tests.size)
        // Only the first got done: the second comes next.
        val half = Actions.mark(two, t, Status.DONE, only = 1); assertEquals(2, Planner(half, sun3).open("Spanish", d(1, 6)).number)
        val none = Planner(Actions.mark(two, t, Status.PART), sun3).open("Spanish", d(1, 6)); assertEquals(1, none.number); assertTrue(none.continued)
        // A day later, unanswered, it still stands for two.
        val late = Planner(two, d(1, 5)).unmarked().single { it.goal.spec.name == "Spanish" }; assertEquals(2, late.classes)
        assertEquals(listOf(1, 2), Actions.mark(two, late, Status.DONE).marks.getValue(late.slot).classes.map { it.number })
        // When it can't be done, both go into the next one.
        val gone = Planner(Actions.skip(two, t, q.nextAfter(t)), sun3); assertEquals(listOf(1, 2), gone.open("Spanish", d(1, 6)).numbers)
        // The last session holds only what is left.
        val end = p.sessionsOn(p.end("Spanish")!!).single { it.goal.spec.name == "Spanish" }
        assertEquals(1, Planner(Actions.classesIn(fresh, end, 3), sun3).open("Spanish", end.date).numbers.size)
    }

    @Test fun `every session of any goal can be left out, and two can change places`() {
        val p = Planner(fresh, sun3)
        for (n in 0L..13L) for (s in p.sessionsOn(sun3.plusDays(n))) {
            val next = p.nextAfter(s)!!
            val q = Planner(Actions.skip(fresh, s, next), sun3); val then = q.sessionsOn(next.date).single { it.slot == next.slot }
            assertTrue(q.sessionsOn(s.date).none { it.slot == s.slot }); assertEquals(s.number, then.number)
        }
        val a = p.open("Spanish", d(1, 4)); val b = p.open("Practice", d(1, 5))
        val q = Planner(Actions.swap(fresh, a, b), sun3)
        assertEquals(b.at, q.sessionsOn(d(1, 5)).single { it.slot == a.slot }.at); assertEquals(a.at, q.sessionsOn(d(1, 4)).single { it.slot == b.slot }.at)
    }

    @Test fun `profile and settings are saved, and older saves get the defaults`() {
        val a = fresh.copy(profile = Profile("Riya", "Pass the exam", d(6, 1), "abc"), look = Look(Theme.DARK, Accent.BLUE, TextSize.LARGE, DayStyle.CLOCK), settings = fresh.settings.copy(quiet = Range(1320, 420), weekStart = DayOfWeek.SUNDAY, clock24 = true))
        assertEquals(a, StateJson.read(StateJson.write(a)))
        val old = org.json.JSONObject(StateJson.write(fresh)).apply { remove("profile"); remove("look"); getJSONObject("settings").apply { listOf("quietFrom", "quietTo", "weekStart", "clock24").forEach(::remove) } }
        assertEquals(fresh, StateJson.read(old.toString()))
        assertTrue(a.settings.quietAt(1400)); assertTrue(a.settings.quietAt(0)); assertFalse(a.settings.quietAt(420)); assertFalse(a.settings.quietAt(720)); assertFalse(Settings().quietAt(0))
        assertEquals(d(1, 3), a.settings.weekOf(d(1, 9))); assertEquals(d(1, 10), a.settings.weekOf(d(1, 10))); assertEquals(d(1, 4), Settings().weekOf(d(1, 10)))
        try { Words.clock24 = true; assertEquals("18:05", Words.time(1085)); assertEquals("00:00", Words.time(1440)) } finally { Words.clock24 = false }
        val t = Planner(missTwo(), d(1, 15)).totals()
        assertEquals(missTwo().marks.values.count { it.status == Status.DONE }, t.sessions); assertEquals(0, t.goals)
    }

    @Test fun `everything survives saving and loading`() {
        var s = missTwo()
        s = Actions.catchUp(s, s.g("Spanish").id, Planner(s, d(1, 15)).catchUp(s.g("Spanish")).first())
        s = Actions.addEvent(Actions.addSessions(Actions.dayOff(s, d(2, 1), true), s.g("Course").id, 2), "Doctor", d(1, 20), 600, 700)
        s = Actions.move(s, "${s.g("Course").id}|2027-01-19", d(1, 24), null)
        s = Actions.editGoal(s, s.g("Gym").id, Field.BACKUP) { it.copy(backup = Backup("walk 20 min", 20, null)) }
        s = Actions.mark(s, Planner(s, d(1, 18)).sessionsOn(d(1, 18)).first { !it.goal.isHabit }, Status.PART)
        s = Actions.planTests(s, s.marks.values.first { it.number != null && it.status == Status.DONE }.slot, Actions.Recall.MOST, d(1, 15)).copy(setUp = true)
        assertEquals(s, StateJson.read(StateJson.write(s)))
        assertFailsWith<IllegalArgumentException> { StateJson.read("{}") }
        assertFailsWith<IllegalArgumentException> { StateJson.read("hello") }
        assertFailsWith<IllegalArgumentException> { StateJson.read(StateJson.write(s).replace("\"version\":2", "\"version\":3")) }
    }

    @Test fun `removing a plan leaves nothing behind`() {
        val s = Actions.removePlan(missTwo(), fresh.plans.single().id)
        assertEquals(0, s.goals.size + s.marks.size + s.plans.size + s.extras.size + s.tests.size)
    }

    /** Random weeks: whatever happens, the rules below hold every day. */
    @Test fun `random histories never break the rules`() {
        repeat(60) { seed ->
            val r = Random(seed)
            var s = fresh
            var day = d(1, 4)
            repeat(40) {
                val p = Planner(s, day)
                noOverlap(p, day)
                for (g in s.goals.filter { !it.isHabit }) {
                    val f = p.forecast(g)
                    assertEquals(f.total, f.done + f.left)
                    if (!f.finished && f.onSchedule != null) {
                        assertEquals(g.total, p.doneBy(g, f.onSchedule), "everything is done on the finish date")
                        assertTrue(p.doneBy(g, f.onSchedule.minusDays(1)) < g.total, "and not a day earlier")
                        f.atPace?.let { assertTrue(it >= f.onSchedule) }
                        for (c in p.catchUp(g)) if (c.kind == CatchUp.Kind.EXTRA_SESSIONS) assertTrue(c.finish!! < f.onSchedule)
                    }
                }
                when (r.nextInt(12)) {
                    0 -> s = Actions.addEvent(s, "Busy", day.plusDays(r.nextLong(0, 5)), 17 * 60, (18..23).random(r) * 60)
                    1 -> s = Actions.addSessions(s, s.goals.random(r).id, r.nextInt(-2, 4))
                    2 -> s = Actions.dayOff(s, day.plusDays(r.nextLong(1, 9)), true)
                    3 -> s.goals.random(r).let { g -> p.catchUp(g).randomOrNull(r)?.let { c -> s = Actions.catchUp(s, g.id, c) } }
                    4 -> p.sessionsOn(day.plusDays(2)).filter { it.status == null }.randomOrNull(r)?.let { x -> s = Actions.move(s, x.slot, day.plusDays(r.nextLong(0, 6)), null) }
                }
                for (x in Planner(s, day).sessionsOn(day)) if (x.status == null && x.at != null) when (r.nextInt(5)) {
                    4 -> if (!x.goal.isHabit) s = Actions.mark(s, x, Status.PART)
                    0 -> s = Actions.mark(s, x, Status.MISSED)
                    1 -> Unit
                    else -> s = Actions.mark(s, x, Status.DONE)
                }
                for (g in s.goals) { val n = s.marks.values.filter { it.goalId == g.id && it.status == Status.DONE }.mapNotNull { it.number }; assertEquals(n.size, n.toSet().size, "no session is done twice") }
                assertEquals(s, StateJson.read(StateJson.write(s)))
                day = day.plusDays(1)
            }
        }
    }

    private fun noOverlap(p: Planner, date: LocalDate) {
        val s = p.sessionsOn(date).filter { it.at != null && it.status != Status.MISSED }.sortedBy { it.at }
        for ((a, b) in s.zipWithNext()) assertTrue(a.end!! <= b.at!!, "$date: ${a.goal.spec.name} runs into ${b.goal.spec.name}")
        for (x in s.filter { it.status == null }) for (b in p.busyOn(date)) assertTrue(x.end!! <= b.from || x.at!! >= b.to, "$date: ${x.goal.spec.name} is inside ${b.name}")
    }

    @Test fun `ten years of sessions still work out quickly`() {
        val s = empty.use((1..12).joinToString("\n") { "## Goal: G$it\n- Sessions: 400\n- Length: 30 min\n- Days: 2 a week\n" }, sun3)
        val t = System.nanoTime()
        Planner(s, sun3).forecast(s.goals.first())
        assertTrue((System.nanoTime() - t) / 1_000_000 < 3000)
        assertTrue(ChronoUnit.DAYS.between(sun3, s.goals.first().target) > 1300)
    }
}
