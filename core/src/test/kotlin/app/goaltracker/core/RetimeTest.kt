package app.goaltracker.core

import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.*

/** Evenings of a week: English 6 PM, Course 7 PM (1 h), Cases 8:15 PM (45 min), a walk at 9:15 PM. Dinner is at 10 PM. */
private val EVENINGS = """
    ## Goal: English
    - Sessions: 20
    - Length: 45 min
    - Days: daily
    - Time: 6 PM
    ## Goal: Course
    - Sessions: 20
    - Length: 1 h
    - Days: daily
    - Time: 7 PM
    ## Goal: Cases
    - Sessions: 10
    - Length: 45 min
    - Days: Mon, Wed, Fri
    - Time: 8:15 PM
    ## Habit: Walk
    - Length: 30 min
    - Days: daily
    - Time: 9:15 PM
    ## My day
    - Sleep: 11 PM to 7 AM
    - Dinner: daily, 10 PM to 10:30 PM
""".trimIndent()

class RetimeTest {
    private val mon = LocalDate.of(2027, 1, 4)
    private val s0 = Actions.usePlan(AppState(settings = Settings(calendar = HolidayCalendar.NONE)), mon, "a.md", SourceKind.FILE, null, PlanParser(mon).parse(EVENINGS))
    private fun AppState.day(n: Long = 0, today: LocalDate = mon) = Planner(this, today).sessionsOn(mon.plusDays(n))
    private fun AppState.of(name: String, n: Long = 0) = day(n).first { it.goal.spec.name == name }
    private fun AppState.end(name: String) = Planner(this, mon).let { p -> p.forecast(goals.first { it.spec.name == name }).onSchedule!! }
    private fun AppState.times(n: Long = 0) = day(n).associate { it.goal.spec.name to (it.at to it.length) }
    private fun hm(h: Int, m: Int = 0) = h * 60 + m
    private fun longer(to: Int, choices: Map<String, Actions.Cut> = emptyMap(), s: AppState = s0) = s.of("Course").let { Actions.retime(s, mon, it, it.at!!, to, choices) }

    @Test fun `a class done early gives its place to the next one`() {
        assertEquals(1, s0.of("English").number)
        val g = s0.goals.first { it.spec.name == "English" }; val s = Actions.didOneMore(s0, g.id, mon, hm(14))
        val today = s.day().filter { it.goal.id == g.id }
        assertEquals(listOf(Status.DONE to 1, null to 2), today.map { it.status to it.number }); assertEquals(listOf(hm(14), hm(18)), today.map { it.at })
        assertEquals(3, s.of("English", 1).number); assertEquals(s0.end("English").minusDays(1), s.end("English"))
        // The same from the session itself, with the real time. Also for one of a later day, while an earlier one is still open.
        val e = s0.of("English"); val a = Actions.didAlready(s0, e, mon, hm(13), 30)
        assertEquals(listOf(1 to (hm(13) to 30), 2 to (hm(18) to 45)), a.state.day().filter { it.goal.id == g.id }.map { it.number to (it.at to it.length) }); assertEquals(s0.end("English").minusDays(1), a.state.end("English"))
        assertEquals(s0.copy(nextId = a.state.nextId), Actions.unmark(a.state, a.slot)); assertEquals(a.state, StateJson.read(StateJson.write(a.state)))
        assertEquals(30, Planner(a.state, mon).week(mon, hm(14)).first { it.goal.id == g.id }.done)
        val t = Actions.didAlready(s0, s0.of("English", 1), mon, hm(13), 45).state
        assertEquals(listOf(1, 3, 4), (0L..2L).map { n -> t.day(n).first { it.goal.id == g.id && it.status == null }.number })
        // Its time later that day can hold only this class: a goal that is done leaves it empty.
        assertEquals(listOf(Status.DONE, Status.DONE, null), Actions.didOneMore(s, g.id, mon, hm(15)).day().filter { it.goal.id == g.id }.map { it.status })
    }

    @Test fun `without anything in the way only its own times change`() {
        val r = longer(hm(20, 15)); assertTrue(r.overlaps.isEmpty() && r.into.isEmpty())
        assertEquals(s0.times() + ("Course" to (hm(19) to 75)), r.state.times()); assertEquals(s0.times(1), r.state.times(1))
        for (g in listOf("English", "Course", "Cases")) assertEquals(s0.end(g), r.state.end(g))
        assertEquals(r.state, StateJson.read(StateJson.write(r.state)))
        // Shorter works too.
        assertEquals(hm(19) to 30, longer(hm(19, 30)).state.times()["Course"])
    }

    @Test fun `the next session keeps what is left and gets one more session`() {
        val r = longer(hm(20, 30)); val o = r.overlaps.single()
        assertEquals("Cases", o.session.goal.spec.name); assertEquals(hm(20, 30) to 30, o.from to o.left); assertEquals(Actions.Cut.SPLIT, o.chosen)
        assertEquals(listOf(Actions.Cut.SPLIT, Actions.Cut.LATER, Actions.Cut.SHORTER, Actions.Cut.NEXT), o.options.sortedBy { it.ordinal })
        assertEquals(hm(20, 30) to 30, r.state.times()["Cases"]); assertEquals(s0.times()["Walk"], r.state.times()["Walk"])
        // Number 1 goes on on Wednesday, and the later ones move by one.
        assertEquals(1, r.state.of("Cases", 2).number); assertEquals(2, r.state.of("Cases", 4).number); assertEquals(s0.end("Cases").plusDays(2), r.state.end("Cases"))
        // Its alerts come at the new time.
        assertEquals(hm(20, 20), Alerts.upcoming(Planner(r.state, mon), mon.atTime(19, 30)).first { it.kind == Alert.Kind.START }.time.let { it.hour * 60 + it.minute })
    }

    @Test fun `the rest is planned once, whatever the answer to the shorter session is`() {
        val cut = longer(hm(20, 30)).state; val x = cut.of("Cases")
        for (st in listOf(Status.DONE, Status.PART)) { val m = Actions.mark(cut, x, st); assertEquals(listOf(1, 2), listOf(m.of("Cases", 2), m.of("Cases", 4)).map { it.number }, "$st"); assertEquals(cut.end("Cases"), m.end("Cases")) }
        // Not finished twice needs a third one. Done after that, it is over.
        val twice = Actions.mark(Actions.mark(cut, x, Status.PART), Actions.mark(cut, x, Status.PART).of("Cases", 2), Status.PART); assertEquals(1, twice.of("Cases", 4).number)
        assertEquals(2, Actions.mark(twice, twice.of("Cases", 4), Status.DONE).of("Cases", 7).number)
        val both = Actions.mark(cut, x, Status.DONE).let { Actions.mark(it, it.of("Cases", 2), Status.PART) }; assertEquals(1, both.of("Cases", 4).number)
    }

    @Test fun `the other choices`() {
        val slot = s0.of("Cases").slot
        val enough = longer(hm(20, 30), mapOf(slot to Actions.Cut.SHORTER)).state; assertEquals(hm(20, 30) to 30, enough.times()["Cases"]); assertEquals(s0.end("Cases"), enough.end("Cases"))
        val next = longer(hm(20, 30), mapOf(slot to Actions.Cut.NEXT)).state; assertNull(next.times()["Cases"]); assertEquals(1, next.of("Cases", 2).number); assertEquals(s0.end("Cases").plusDays(2), next.end("Cases"))
        // All of it later runs up to the walk. One more minute, and the walk is asked about.
        val later = longer(hm(20, 30), mapOf(slot to Actions.Cut.LATER)); assertEquals(1, later.overlaps.size); assertEquals(hm(20, 30) to 45, later.state.times()["Cases"])
        val chain = longer(hm(20, 45), mapOf(slot to Actions.Cut.LATER)); assertEquals(listOf("Cases", "Walk"), chain.overlaps.map { it.session.goal.spec.name })
        assertEquals(hm(21, 30) to 30, chain.state.times()["Walk"]); assertEquals(Actions.Cut.LATER, chain.overlaps[1].chosen)
    }

    @Test fun `hours that stay as they are`() {
        // All of Cases doesn't fit before dinner. The walk loses its time as well.
        val r = longer(hm(21, 40)); assertEquals(listOf(listOf(Actions.Cut.NEXT), listOf(Actions.Cut.SHORTER, Actions.Cut.NEXT)), r.overlaps.map { it.options }); assertTrue(r.into.isEmpty())
        val late = longer(hm(22, 15)); assertEquals(listOf("Dinner"), late.into.map { it.name }); assertEquals(hm(19) to 195, late.state.times()["Course"]); assertEquals(setOf("English", "Course"), late.state.times().keys)
        assertEquals(DayLayout.DAY, longer(DayLayout.DAY).state.of("Course").end)
    }

    @Test fun `it can start earlier, and be changed after it is done`() {
        val c = s0.of("Course"); val r = Actions.retime(s0, mon, c, hm(18, 30), hm(20)); val o = r.overlaps.single()
        assertEquals("English", o.session.goal.spec.name); assertEquals(hm(18) to 30, r.state.times()["English"]); assertEquals(1, r.state.of("English", 1).number)
        val done = Actions.mark(s0, c, Status.DONE); val d = done.of("Course"); val m = Actions.retime(done, mon, d, d.at!!, hm(20, 30))
        assertEquals(90, m.state.marks.getValue(d.slot).length); assertEquals(Status.DONE, m.state.of("Course").status); assertEquals("Cases", m.overlaps.single().session.goal.spec.name)
        // Taking the mark off keeps the real times.
        assertEquals(hm(19) to 90, Actions.unmark(m.state, d.slot).times()["Course"])
        // On a day that is over, nothing else is asked.
        val tue = mon.plusDays(1); val past = Planner(s0, tue).sessionsOn(mon).first { it.goal.spec.name == "Course" }; val p = Actions.retime(s0, tue, past, hm(19), hm(20, 45)); assertTrue(p.overlaps.isEmpty())
        assertEquals(hm(20, 15), p.state.day(0, tue).first { it.goal.spec.name == "Cases" }.at)
    }

    @Test fun `any times and choices keep the day in order`() {
        val r = Random(7)
        repeat(1500) {
            val s = s0.day(it % 3L).random(r); val from = r.nextInt(17 * 4, 22 * 4) * 15; val to = minOf(DayLayout.DAY, from + r.nextInt(1, 16) * 15)
            val x = Actions.retime(s0, mon, s, from, to, s0.day(it % 3L).associate { o -> o.slot to Actions.Cut.entries.random(r) })
            val day = x.state.day(it % 3L).filter { o -> o.at != null }.sortedBy { o -> o.at }
            for ((a, b) in day.zipWithNext()) assertTrue(a.end!! <= b.at!!, "$it: ${a.goal.spec.name} runs into ${b.goal.spec.name}")
            assertEquals(from to to, day.first { o -> o.slot == s.slot }.let { o -> o.at to o.end }); assertEquals(x.state, StateJson.read(StateJson.write(x.state)))
        }
    }
}
