package app.goaltracker.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate

class HolidayTest {
    private fun d(m: Int, day: Int) = LocalDate.of(2027, m, day)
    private val sun3 = d(1, 3)

    private val file = """
        # Plan
        ## Goal: Course
        - Sessions: 20
        - Length: 1 h
        - Days: Mon, Wed, Fri, Sat
        - Time: Mon 9 PM, Wed 9 PM, Fri 9 PM, Sat 9 AM
        ## Goal: Weekdays only
        - Sessions: 10
        - Length: 30 min
        - Days: Mon to Fri
        - Time: 7 AM
        ## Habit: Walk
        - Length: 30 min
        - Days: Sun
        - Time: 8 AM
        ## My day
        - Sleep: 11 PM to 6:30 AM
        - Office: Mon to Fri, 10 AM to 6 PM
    """.trimIndent()

    private fun state(text: String = file, from: AppState = AppState()) = Actions.usePlan(from, sun3, "a.md", SourceKind.FILE, null, PlanParser(sun3).parse(text)).copy(setUp = true)
    private fun AppState.on(date: LocalDate) = Planner(this, sun3).sessionsOn(date).map { "${it.goal.spec.name} ${it.at?.let(Words::time)}" }
    private fun AppState.end(name: String) = Planner(this, sun3).let { p -> p.forecast(goals.first { it.spec.name == name }) }

    @Test fun `every holiday of the list falls on the day the state gave`() {
        val all = Settings().holidays(d(1, 1), d(12, 31))
        assertEquals(26, all.size)
        assertEquals("THU FRI TUE SAT WED THU TUE FRI MON WED WED THU MON WED MON SUN THU SAT SAT THU SAT SUN FRI SUN SAT SUN", all.joinToString(" ") { it.date.dayOfWeek.name.take(3) })
        assertEquals("Republic Day", Settings().holiday(d(1, 26))!!.name)
        assertEquals(listOf(d(1, 26), d(8, 15), d(10, 2)), Settings(calendar = HolidayCalendar.INDIA).holidays(d(1, 1), d(12, 31)).map { it.date })
        assertTrue(Settings(calendar = HolidayCalendar.NONE).holidays(d(1, 1), d(12, 31)).isEmpty())
    }

    @Test fun `a holiday has the sessions and hours of the weekend`() {
        val s = state()
        // Thursday the 14th has the 9 AM course of Saturday, no office, and not the goal that is for weekdays.
        assertEquals(listOf("Course 9 AM"), s.on(d(1, 14)))
        assertEquals(listOf("Weekdays only 7 AM"), s.on(d(1, 7)))
        assertTrue(DayLayout(s.settings, emptyList()).busy(d(1, 14)).none { it.name == "Office" })
        assertEquals(listOf("Walk 8 AM"), Actions.holidays(s, sun3) { it.copy(holidayAs = DayOfWeek.SUNDAY) }.on(d(1, 14)))
        // A holiday on a weekend day changes nothing, whatever it follows.
        val sunday = Actions.makeHoliday(s, d(1, 10), "Fair", sun3)
        assertEquals(listOf("Walk 8 AM"), sunday.on(d(1, 10)))
    }

    @Test fun `any day can become a holiday and stop being one, and nobody is late because of it`() {
        val s = state()
        assertEquals(d(1, 19), s.end("Weekdays only").onSchedule!!)
        val out = Actions.notHoliday(s, d(1, 14), sun3)
        assertEquals(listOf("Weekdays only 7 AM"), out.on(d(1, 14)))
        assertEquals(d(1, 18), out.end("Weekdays only").onSchedule!!)
        assertEquals(0, out.end("Weekdays only").daysLateOnSchedule)
        val more = Actions.makeHoliday(s, d(1, 6), "  Village fair ", sun3)
        assertEquals("Village fair", more.settings.holiday(d(1, 6))!!.name)
        assertEquals(listOf("Course 9 AM"), more.on(d(1, 6)))
        assertEquals(d(1, 20), more.end("Weekdays only").onSchedule!!)
        assertEquals(d(1, 20), more.goals.first { it.spec.name == "Weekdays only" }.target)
        assertEquals(0, more.end("Weekdays only").daysLateOnSchedule)
        // Both ways back give the first state.
        assertEquals(s, Actions.notHoliday(more, d(1, 6), sun3))
        assertEquals(s, Actions.makeHoliday(out, d(1, 14), "", sun3))
        assertNull(Actions.notHoliday(s, d(1, 14), sun3).settings.holiday(d(1, 14)))
    }

    @Test fun `marks stay when a day becomes a holiday`() {
        var s = state()
        val session = Planner(s, d(1, 6)).sessionsOn(d(1, 6)).first { it.goal.spec.name == "Weekdays only" }
        s = Actions.mark(s, session, Status.DONE)
        val after = Actions.makeHoliday(s, d(1, 6), "", d(1, 6))
        assertEquals(s.marks, after.marks)
        assertEquals(1, Planner(after, d(1, 6)).forecast(after.goals.first { it.spec.name == "Weekdays only" }).done)
    }

    @Test fun `a save from before holidays gets the usual list once, without lateness`() {
        val none = state(from = AppState(settings = Settings(calendar = HolidayCalendar.NONE)))
        val json = StateJson.write(none).replace("\"calendar\":\"NONE\",", "")
        val old = StateJson.read(json)
        assertNull(old.settings.calendar)
        val now = Actions.adoptHolidays(old, sun3)
        assertEquals(HolidayCalendar.TELANGANA, now.settings.calendar)
        assertEquals(0, now.end("Weekdays only").daysLateOnSchedule)
        assertEquals(state().goals.map { it.target }, now.goals.map { it.target })
        assertSame(now, Actions.adoptHolidays(now, sun3))
        assertSame(none, Actions.adoptHolidays(none, sun3))
    }

    @Test fun `a plan file names the list, single days and what they follow`() {
        val p = PlanParser(sun3).parse("$file\n- Holidays: India; 14 Jan 2027 Harvest festival, Pongal; Tue, 2 Feb 2027 (Fair); 3 Feb 2027, 4 Feb 2027 - Long name\n- Holidays follow: Sunday")
        assertEquals(emptyList<Problem>(), p.problems)
        assertEquals(HolidayCalendar.INDIA, p.day!!.calendar)
        assertEquals(mapOf(d(1, 14) to "Harvest festival, Pongal", d(2, 2) to "Fair", d(2, 3) to "Holiday", d(2, 4) to "Long name"), p.day!!.holidays)
        assertEquals(DayOfWeek.SUNDAY, p.day!!.holidayAs)
        val bad = PlanParser(sun3).parse("$file\n- Holidays: Mars\n- Holidays follow: Monday")
        assertEquals(2, bad.problems.size)
    }

    @Test fun `a new version of the plan brings its holidays and keeps what was changed by hand`() {
        val one = "$file\n- Holidays: Telangana; 6 Jan 2027 Fair; 7 Jan 2027 Second day"
        var s = state(one)
        s = Actions.notHoliday(s, d(1, 26), sun3)
        s = Actions.makeHoliday(s, d(2, 9), "Mine", sun3)
        s = Actions.holidays(s, sun3) { it.copy(holidayAs = DayOfWeek.SUNDAY) }
        val two = "$file\n- Holidays: Telangana; 6 Jan 2027 Fair; 11 Feb 2027 New one"
        val next = Actions.usePlan(s, sun3, "a.md", SourceKind.FILE, null, PlanParser(sun3).parse(two), replaces = s.plans.single().id)
        assertEquals(setOf(d(1, 6), d(2, 9), d(2, 11)), next.settings.ownHolidays.keys)
        assertEquals(setOf(d(1, 26)), next.settings.notHolidays)
        assertEquals(DayOfWeek.SUNDAY, next.settings.holidayAs)
        assertEquals(listOf(0, 0), next.goals.filter { !it.isHabit }.map { Planner(next, sun3).forecast(it).daysLateOnSchedule })
        assertEquals(next, StateJson.read(StateJson.write(next)))
        val said = Actions.hourChanges(s.settings, next.settings)
        assertTrue(said.any { it == "Holiday: 11 Feb, New one" }, "$said")
        assertTrue(said.any { it == "No holiday any more: 7 Jan" }, "$said")
    }

    @Test fun `days are chosen for ordinary weeks`() {
        val spec = GoalSpec("Swim", length = 60, perWeek = 5, total = 10)
        val usual = state(from = AppState(settings = Settings(calendar = HolidayCalendar.NONE)))
        assertEquals(Actions.pickDays(usual, d(1, 5), spec), Actions.pickDays(state(), d(1, 5), spec))
    }

    @Test fun `extra sessions run for a while, on the weekend and on holidays`() {
        val more = file.replace("Sat 9 AM\n", "Sat 9 AM\n- Extra sessions: Sat 11:30 AM, Sun 10:15 AM until 14 Jan 2027\n")
        assertEquals(emptyList<Problem>(), PlanParser(sun3).parse(more).problems)
        val s = state(more)
        assertEquals(listOf("Course 9 AM", "Course 11:30 AM"), s.on(d(1, 9)))
        assertEquals(listOf("Walk 8 AM", "Course 10:15 AM"), s.on(d(1, 10)))
        assertEquals(listOf("Course 9 AM", "Course 11:30 AM"), s.on(d(1, 14))) // A holiday, and the last day.
        assertEquals(listOf("Course 9 AM"), s.on(d(1, 16)))
        assertEquals(s, StateJson.read(StateJson.write(s)))
        // One of them can move, be left out and be marked like any other.
        val x = Planner(s, sun3).sessionsOn(d(1, 10)).last()
        assertTrue(x.extra)
        assertEquals(listOf("Walk 8 AM"), Actions.move(s, x.slot, d(1, 12), 15 * 60 + 60 * 5).on(d(1, 10)))
        assertEquals(1, Planner(Actions.move(s, x.slot, d(1, 12), 20 * 60), sun3).sessionsOn(d(1, 12)).count { it.goal.spec.name == "Course" })
        assertEquals(listOf("Walk 8 AM"), Actions.mark(s, x, Status.DONE).copy(marks = emptyMap(), skips = mapOf(x.slot to Skip(x.slot, x.date))).on(d(1, 10)))
        // Loaded over the plan without them, the target comes closer and nobody is early or late.
        val old = state()
        val next = Actions.usePlan(old, sun3, "a.md", SourceKind.FILE, null, PlanParser(sun3).parse(more), replaces = old.plans.single().id)
        assertEquals(0, next.end("Course").daysLateOnSchedule)
        assertTrue(next.end("Course").onSchedule!! < old.end("Course").onSchedule!!)
        assertEquals(1, PlanParser(sun3).parse(file.replace("Sat 9 AM\n", "Sat 9 AM\n- Extra sessions: Sat 11:30 AM\n")).problems.size)
    }

    @Test fun `a session says where to do it`() {
        val text = """
            ## Goal: SQL
            - Length: 1 h
            - Days: Mon to Fri
            - Where: [repo practice, folder sql, file 01.md](https://example.org/sql)
            ### Sessions
            1. Joins
               Practise from: [Two tables](https://example.org/two)
            2. Windows
               Where: the course book, page 12
        """.trimIndent()
        val p = PlanParser(sun3).parse(text)
        assertEquals(emptyList<Problem>(), p.problems)
        val s = Actions.usePlan(AppState(), sun3, "a.md", SourceKind.FILE, null, p)
        val (a, b) = listOf(4, 5).map { Planner(s, sun3).sessionsOn(d(1, it)).single() }
        assertEquals(listOf(Source("repo practice, folder sql, file 01.md", "https://example.org/sql")), a.places)
        assertEquals("repo practice, folder sql, file 01.md", Alerts.where(a))
        assertEquals(listOf("Two tables"), a.sources.map { it.name })
        assertEquals("the course book, page 12", Alerts.where(b))
        assertEquals(s, StateJson.read(StateJson.write(s)))
        assertTrue(Alerts.upcoming(Planner(s, sun3), sun3.atTime(9, 0)).first { it.kind == Alert.Kind.START }.text.endsWith("Where: repo practice, folder sql, file 01.md"))
    }
}
