package app.goaltracker.core

import java.io.File
import java.time.DayOfWeek.*
import java.time.LocalDate
import kotlin.test.*

class ParserTest {
    private val today = LocalDate.of(2026, 12, 27)
    private fun parse(s: String) = PlanParser(today).parse(s.trimIndent())

    @Test fun `the template in docs reads without a single problem`() {
        val p = PlanParser(today).parse(File("../docs/plan-file/template.md").readText())
        assertEquals(emptyList(), p.problems)
        assertEquals("My plan", p.title)
        assertEquals(listOf("Spanish classes", "Online course", "Walk"), p.goals.map { it.name })
        assertTrue(p.goals.all { it.missing.isEmpty() })
        val (spanish, course, walk) = p.goals
        assertEquals(24, spanish.total); assertEquals(45, spanish.length); assertEquals(19 * 60, spanish.at)
        assertEquals(setOf(MONDAY, WEDNESDAY, FRIDAY), spanish.days)
        assertEquals(LocalDate.of(2027, 1, 4), spanish.start)
        assertEquals(Backup("15 min at 9 PM", 15, 21 * 60), spanish.backup)
        assertEquals(3, course.perWeek); assertNull(course.days); assertEquals(DayPart.EVENING, course.part)
        assertEquals(GoalKind.HABIT, walk.kind); assertNull(walk.total)
        assertEquals(ParsedDay(Range(1350, 390), listOf(FixedBlock("College", setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY), 540, 960),
            FixedBlock("Travel", setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY), 510, 540)), listOf(LocalDate.of(2027, 1, 1)), 120, 10, HolidayCalendar.TELANGANA, emptyMap(), SATURDAY), p.day)
    }

    @Test fun `a session says where to practise from`() {
        val p = parse("""
            ## Goal: Coding
            - Practice from: [All questions](https://example.org/my plan/list.md#easy)
            - Length: 45 min
            - Days: daily
            ### Sessions
            1. Two Sum: find the pair
               Practise from: [Two Sum](https://example.org/two-sum/); [Notes (part 1)](https://example.org/a_(b)); page 12 of my notebook
            2. Free practice
            3. Dates
               Learn from: https://example.org/dates
        """)
        assertEquals(emptyList(), p.problems)
        val g = p.goals.single()
        assertEquals(listOf("Two Sum: find the pair", "Free practice", "Dates"), g.titles)
        val every = Source("All questions", "https://example.org/my%20plan/list.md#easy")
        assertEquals(listOf(Source("Two Sum", "https://example.org/two-sum/"), Source("Notes (part 1)", "https://example.org/a_(b)"), Source("page 12 of my notebook"), every), g.sourcesOf(1))
        assertEquals(listOf(every), g.sourcesOf(2))
        assertEquals(listOf(Source("https://example.org/dates", "https://example.org/dates"), every), g.sourcesOf(3))
        assertEquals(listOf(every), g.sourcesOf(null))
    }

    @Test fun `only web addresses become links`() {
        val p = parse("""
            ## Goal: Coding
            - Sessions: 3
            - Length: 45 min
            - Days: daily
            - Practise from: [Bad](javascript:alert(1)); [File](file:///sdcard/x)
        """)
        assertEquals(listOf(Source("Bad"), Source("File")), p.goals.single().sourcesOf(1))
        assertEquals(2, p.problems.size)
    }

    @Test fun `one goal with a top heading works too`() {
        val g = parse("""
            # Online course

            Sessions: 30
            Length: 2 hours
            Days: Tue, Thu, Sat
            Time: evening
            Start: 4 Jan 2027

            ## Sessions
            1. Getting started
            2. Working with tables
        """).goals.single()
        assertEquals("Online course", g.name); assertEquals(30, g.total); assertEquals(listOf("Getting started", "Working with tables"), g.titles)
    }

    @Test fun `bold keys, code fences, ticks and bullets are fine`() {
        val g = parse("""
            ```markdown
            ## Course
            * **Length:** 1 h 30 min
            * **Days:** weekdays
            ### Classes
            - [x] First: the start
            - [ ] Second
            - [x] Third
            ```
        """).goals.single()
        assertEquals(3, g.total); assertEquals(90, g.length); assertEquals(5, g.days!!.size); assertEquals(setOf(1, 3), g.doneAlready); assertEquals("First: the start", g.titles[0])
    }

    @Test fun `what is missing is asked for, never guessed`() {
        val g = parse("## Goal: SQL\n- Length: 45 min").goals.single()
        assertEquals(listOf(Need.SESSIONS, Need.DAYS), g.missing)
    }

    @Test fun `an ordinary document has no goals`() {
        val p = parse("# Notes\n\nSome text: with a colon.\n\n## Your week\n| When | What |\n| --- | --- |\n| Monday | Coding |\n1. One\n2. Two")
        assertEquals(emptyList(), p.goals); assertEquals(emptyList(), p.problems)
    }

    @Test fun `unclear lines are reported with their line number`() {
        val p = parse("## Goal: A\n- Sessions: many\n- Length: 45 min\n- Days: Mon\n- Start: 04/01/2027\n## My day\n- Office: long")
        assertEquals(listOf(2, 5, 7), p.problems.map { it.line })
        assertEquals(listOf(Need.SESSIONS), p.goals.single().missing)
    }

    @Test fun `different times on different days`() {
        val g = parse("## Goal: A\n- Sessions: 4\n- Length: 1h\n- Time: Mon, Wed 6:15 PM; Sat 4 PM").goals.single()
        assertEquals(setOf(MONDAY, WEDNESDAY, SATURDAY), g.days)
        assertEquals(mapOf(MONDAY to 1095, WEDNESDAY to 1095, SATURDAY to 960), g.atByDay)
    }

    @Test fun `times, lengths, days and dates`() {
        assertEquals(1095, Times.time("6.15 pm")); assertEquals(0, Times.time("12 AM")); assertEquals(720, Times.time("12 p.m.")); assertNull(Times.time("25:00")); assertNull(Times.time("13 pm"))
        assertEquals(listOf(45, 90, 90, 90, 90, 120, null), listOf("45 min", "90", "1.5 hours", "1h30", "1 hour 30 minutes", "2 hours", "3").map(Times::length))
        assertEquals(setOf(FRIDAY, SATURDAY, SUNDAY, MONDAY), Times.days("Fri to Mon")); assertEquals(7, Times.days("daily")!!.size); assertNull(Times.days("sometimes"))
        assertEquals(setOf(SATURDAY, SUNDAY, WEDNESDAY), Times.days("weekends and Wednesday"))
        assertEquals(Range(600, 1080), Times.range("10 to 6 PM")); assertEquals(Range(1320, 360), Times.range("22:00 - 06:00"))
        assertEquals(LocalDate.of(2027, 1, 4), Times.date("Jan 4", today)); assertEquals(LocalDate.of(2026, 12, 15), Times.date("15 Dec", today))
        assertEquals(LocalDate.of(2027, 1, 4), Times.date("Monday, 4th January 2027", today)); assertNull(Times.date("31 Feb 2027", today)); assertNull(Times.date("4/1/2027", today))
    }

    @Test fun `github links`() {
        fun raw(s: String) = GitHubLink.parse(s)!!.rawUrl()
        assertEquals("https://raw.githubusercontent.com/o/r/main/my%20plans/a%2Bb.md", raw("https://github.com/o/r/blob/main/my%20plans/a+b.md"))
        assertEquals("https://raw.githubusercontent.com/o/r/HEAD/x.md", GitHubLink.parse("github.com/o/r.git")!!.rawUrl("x.md"))
        assertEquals(GitHubLink("o", "r", "dev", "a/b", false), GitHubLink.parse("https://github.com/o/r/tree/dev/a/b/"))
        assertEquals(GitHubLink("o", "r", "main", "a.md", true), GitHubLink.parse("https://raw.githubusercontent.com/o/r/refs/heads/main/a.md"))
        for (bad in listOf("", "hello", "https://example.com/o/r", "https://github.com/o", "https://github.com/o/r/issues/1", "https://github.com/o/../r/x")) assertNull(GitHubLink.parse(bad), bad)
        assertTrue(GitHubLink.mayRead(GitHubLink.parse("o/r")!!.listUrl))
        for (bad in listOf("http://api.github.com/x", "https://github.com/x", "https://api.github.com@evil.com/", "https://api.github.com:8443/", "file:///etc/passwd")) assertFalse(GitHubLink.mayRead(bad), bad)
    }
}
