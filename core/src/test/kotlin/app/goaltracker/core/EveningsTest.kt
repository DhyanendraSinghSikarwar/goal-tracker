package app.goaltracker.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

class EveningsTest {
    private val mon = LocalDate.of(2027, 3, 1)
    private val plan = "## Goal: Course\n- Sessions: 90\n- Length: 1 h\n- Days: daily\n- Time: 6 PM\n## Habit: Morning run\n- Length: 30 min\n- Days: daily\n- Time: 7 AM\n"
    private val s0 = Actions.usePlan(AppState(settings = Settings(calendar = HolidayCalendar.NONE)), mon, "a.md", SourceKind.FILE, null, PlanParser(mon).parse(plan)).copy(setUp = true)

    @Test fun `the answers are kept, and the workout answers its habit`() {
        val p = Planner(s0, mon); assertEquals("Morning run", Evenings.workout(p, mon)!!.goal.spec.name)
        val s = Evenings.save(p, Evening(mon, slept = true, moved = true, energy = 3))
        assertEquals(Status.DONE, Planner(s, mon).sessionsOn(mon).first { it.goal.isHabit }.status); assertEquals(3, Evenings.of(s, mon).energy)
        val t = Evenings.save(Planner(s, mon), Evening(mon, slept = false, moved = false, energy = 1)) // the mark was there before, so it stays
        assertEquals(1, t.evenings.size); assertEquals(Status.DONE, Planner(t, mon).sessionsOn(mon).first { it.goal.isHabit }.status)
        assertEquals(t, StateJson.read(StateJson.write(t))); assertTrue(Evenings.save(Planner(t, mon), Evening(mon)).evenings.isEmpty())
        assertEquals(Status.MISSED, Planner(Evenings.save(p, Evening(mon, moved = false)), mon).sessionsOn(mon).first { it.goal.isHabit }.status)
    }

    @Test fun `after some weeks it shows which days went better`() {
        var s = s0
        for (n in 0L until 21L) {
            val d = mon.plusDays(n); val good = n % 3 != 0L; val p = Planner(s, d); val c = p.sessionsOn(d).first { !it.goal.isHabit }
            s = Actions.mark(s, c, if (good) Status.DONE else Status.MISSED); s = Evenings.save(Planner(s, d), Evening(d, slept = good, moved = n % 2 == 0L, energy = 2))
            if (n == 5L) assertNull(Evenings.look(Planner(s, d)).slept)
        }
        val l = Evenings.look(Planner(s, mon.plusDays(20)))
        assertEquals(21, l.days); assertEquals(Evenings.Pattern(1.0, 0.0, 14, 7), l.slept); assertTrue(l.slept!!.clear); assertEquals("64%", Evenings.percent(l.moved!!.yes))
        // The weekdays are equally good here, because every third day was missed.
        assertNull(l.best)
    }

    @Test fun `it is asked at its time, until it is answered`() {
        val s = s0.copy(settings = s0.settings.copy(evening = 23 * 60)); val now = mon.atTime(12, 0)
        val a = Alerts.upcoming(Planner(s, mon), now).filter { it.kind == Alert.Kind.EVENING }; assertEquals(14, a.size); assertEquals(mon.atTime(23, 0), a.first().time)
        assertEquals(13, Alerts.upcoming(Planner(Evenings.save(Planner(s, mon), Evening(mon, energy = 2)), mon), now).count { it.kind == Alert.Kind.EVENING }); assertEquals(s, StateJson.read(StateJson.write(s)))
    }

    @Test fun `the timer adds up by goal and day`() {
        val g = s0.goals.first().id; var s = Evenings.studied(Evenings.studied(s0, g, mon, 25), g, mon, 10); s = Evenings.studied(s, g, mon.plusDays(1), 0); s = Evenings.studied(s, 99, mon, 5)
        assertEquals(listOf(Studied(g, mon, 35)), s.studied); assertEquals(mapOf(g to 35), Evenings.studied(s, mon, mon.plusDays(6))); assertTrue(Evenings.studied(s, mon.plusDays(1), mon.plusDays(6)).isEmpty()); assertEquals(s, StateJson.read(StateJson.write(s)))
    }

    @Test fun `applications with their rounds and questions`() {
        var s = Jobs.save(AppState(), Job(0, " Acme ", "Data scientist", date = mon)); s = Jobs.save(s, Job(0, "Borealis", date = mon.plusDays(1))); assertEquals(listOf("Borealis", "Acme"), Jobs.sorted(s, mon).map { it.company })
        s = Jobs.round(s, 1, null, JobRound("Round 1", mon.plusDays(3), "- What is a p-value?\n\nExplain recall", "Slow start"), mon); assertEquals(JobStage.ROUNDS, s.jobs.first().stage)
        assertEquals("Acme", Jobs.sorted(s, mon).first().company); assertEquals(1, Jobs.on(s, mon.plusDays(3)).size); assertEquals(2, Jobs.questions(s.jobs)); assertEquals(s, StateJson.read(StateJson.write(s)))
        assertEquals("# Questions I was asked in interviews\n\n## Acme, Data scientist: Round 1, 2027-03-04\n- What is a p-value?\n- Explain recall\nHow it went: Slow start\n", Jobs.text(s.jobs))
        val over = Jobs.save(s, s.jobs.first().copy(stage = JobStage.OVER)); assertTrue(Jobs.on(over, mon.plusDays(3)).isEmpty()); assertEquals("Acme", Jobs.sorted(over, mon).last().company)
        assertTrue(Jobs.round(s, 1, 0, null, mon).jobs.first().rounds.isEmpty()); assertEquals(1, Jobs.remove(s, 1).jobs.size)
    }
}
