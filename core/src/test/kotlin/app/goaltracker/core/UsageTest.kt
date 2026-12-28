package app.goaltracker.core

import app.goaltracker.core.UseEvent.Kind.CLOSE
import app.goaltracker.core.UseEvent.Kind.DARK
import app.goaltracker.core.UseEvent.Kind.OPEN
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class UsageTest {
    private val zone = ZoneId.of("Europe/Madrid")
    private val day = LocalDate.of(2027, 3, 10)
    private val week = LocalDate.of(2027, 3, 8)
    private val min = Usage.MINUTE
    private fun at(h: Int, m: Int = 0, d: LocalDate = day) = d.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    private fun count(now: Long, vararg e: UseEvent, from: LocalDate = day, several: Boolean = true) = Usage.count(e.toList(), from, now, zone, several)

    @Test fun `counts the time between open and close`() {
        val c = count(at(12), UseEvent(at(9), OPEN, "video", "a"), UseEvent(at(9, 20), CLOSE, "video", "a"), UseEvent(at(10), OPEN, "mail", "m"), UseEvent(at(10, 5), CLOSE, "mail", "m"), UseEvent(at(11), OPEN, "video", "a"), UseEvent(at(11, 1), CLOSE, "video", "a"))
        assertEquals(mapOf("video" to 21 * min, "mail" to 5 * min), c.getValue(day))
    }

    @Test fun `an app that is open now counts up to now`() {
        assertEquals(30 * min, count(at(9, 30), UseEvent(at(9), OPEN, "video")).getValue(day)["video"])
        assertEquals(setOf("video"), Usage.open(listOf(UseEvent(at(9), OPEN, "video")), at(9, 30), true))
    }

    @Test fun `moving between two screens of one app is no gap and no double time`() {
        val e = arrayOf(UseEvent(at(9), OPEN, "video", "list"), UseEvent(at(9, 10), OPEN, "video", "player"), UseEvent(at(9, 10), CLOSE, "video", "list"), UseEvent(at(9, 30), CLOSE, "video", "player"))
        assertEquals(30 * min, count(at(12), *e).getValue(day)["video"])
    }

    @Test fun `a dark screen stops every app`() {
        val e = arrayOf(UseEvent(at(9), OPEN, "video"), UseEvent(at(9, 5), DARK), UseEvent(at(11), CLOSE, "video"))
        assertEquals(5 * min, count(at(12), *e).getValue(day)["video"]); assertTrue(Usage.open(e.toList(), at(12), true).isEmpty())
    }

    @Test fun `midnight splits the time between two days`() {
        val next = day.plusDays(1)
        val c = count(at(0, 40, next), UseEvent(at(23, 30), OPEN, "video"))
        assertEquals(30 * min, c.getValue(day)["video"]); assertEquals(40 * min, c.getValue(next)["video"])
        assertEquals(mapOf(next to mapOf("video" to 40 * min)), count(at(0, 40, next), UseEvent(at(23, 30), OPEN, "video"), from = next))
    }

    @Test fun `on older Android a new app in front ends the one before`() {
        val e = arrayOf(UseEvent(at(9), OPEN, "video"), UseEvent(at(9, 10), OPEN, "mail"), UseEvent(at(9, 30), CLOSE, "mail"))
        assertEquals(mapOf("video" to 10 * min, "mail" to 20 * min), count(at(12), *e, several = false).getValue(day))
    }

    @Test fun `a close without an open counts nothing`() = assertTrue(count(at(12), UseEvent(at(9), CLOSE, "video")).getValue(day).isEmpty())

    private fun used(minutes: Int, limit: UseLimit, before: Int = 0) = Usage(mapOf("video" to limit), mapOf(week to mapOf("video" to before * min), day to mapOf("video" to minutes * min)))

    @Test fun `warns at the limit, once, and again after more time while the app stays open`() {
        assertTrue(used(29, UseLimit(30)).due(day, week, setOf("video")).isEmpty())
        val u = used(30, UseLimit(30)); val w = u.due(day, week, setOf("video")).single()
        assertEquals(30, w.used); assertEquals(30, w.limit); assertEquals(0, w.step)
        val told = u.told(day, week, listOf("video"))
        assertTrue(told.due(day, week, setOf("video")).isEmpty())
        val later = told.copy(days = mapOf(day to mapOf("video" to 45 * min)))
        assertEquals(1, later.due(day, week, setOf("video")).single().step)
        assertTrue(later.due(day, week, emptySet()).isEmpty(), "not when the person has left the app")
        assertEquals(1, told.add(mapOf(day.plusDays(1) to mapOf("video" to 30 * min)), day.plusDays(1)).due(day.plusDays(1), week, emptySet()).size, "a new day warns again, even just after leaving")
    }

    @Test fun `a limit for the week counts all days since it began`() {
        val u = used(20, UseLimit(week = 60), before = 40)
        assertTrue(u.due(day, week, setOf("video")).single().weekly)
        assertTrue(u.copy(days = mapOf(week.minusDays(1) to mapOf("video" to 90 * min), day to mapOf("video" to 20 * min))).due(day, week, setOf("video")).isEmpty())
        val both = used(30, UseLimit(30, 60), before = 40)
        assertTrue(both.due(day, week, setOf("video")).single().weekly, "one message for both")
        assertTrue(both.told(day, week, listOf("video")).due(day, week, setOf("video")).isEmpty())
    }

    @Test fun `a limit that is passed already doesn't warn at once`() {
        val u = used(50, UseLimit()).copy(limits = emptyMap()).limit("video", UseLimit(30), day, week)
        assertTrue(u.due(day, week, setOf("video")).isEmpty()); assertEquals(10 * min, u.nextLook(day, week, setOf("video")))
        assertNull(u.limit("video", UseLimit(), day, week).nextLook(day, week, emptySet()))
    }

    @Test fun `looking only when the limit can be passed is never more than a minute late`() {
        val r = Random(7)
        repeat(300) {
            // A made-up afternoon: the app is open and closed at random.
            val e = ArrayList<UseEvent>(); var t = at(12); var open = false
            while (t < at(18)) { e += UseEvent(t, if (open) CLOSE else OPEN, "video"); open = !open; t += r.nextLong(5_000, 25 * min) }
            val limit = r.nextInt(1, 90); var u = Usage().limit("video", UseLimit(limit), day, week)
            var passed: Long? = null; var sum = 0L
            for ((a, b) in e.chunked(2).map { it[0].at to (it.getOrNull(1)?.at ?: at(19)) }) { if (passed == null && sum + b - a >= limit * min) passed = a + limit * min - sum; sum += b - a }
            var now = at(12); var looks = 0; var came: Long? = null
            while (now < at(19)) {
                looks++
                val front = Usage.open(e, now, true); u = u.add(Usage.count(e, day, now, zone, true), day)
                if (u.due(day, week, front).isNotEmpty()) { came = came ?: now; u = u.told(day, week, listOf("video")) }
                now += u.nextLook(day, week, front)!!
            }
            if (passed == null || passed > at(18, 58)) return@repeat
            assertTrue(came != null && came - passed in 0..60_000, "due at $passed, came at $came"); assertTrue(looks < 130, "$looks looks in 7 hours")
        }
    }

    @Test fun `what is saved comes back, and broken lines do no harm`() {
        val u = used(31, UseLimit(30, 200), before = 12).told(day, week, listOf("video"))
        assertEquals(u, Usage.read(u.write())); assertEquals(u, Usage.read(u.write() + "app x\nlimit\nday 2027-99-01\nhello\n")); assertEquals(Usage(), Usage.read(""))
    }

    @Test fun `old days go, and a day doesn't shrink when Android has forgotten it`() {
        val old = day.minusDays(40)
        val u = Usage(days = mapOf(old to mapOf("video" to min), week to mapOf("video" to 50 * min))).add(mapOf(week to emptyMap(), day to mapOf("video" to 3 * min)), day)
        assertEquals(setOf(week, day), u.days.keys); assertEquals(50 * min, u.on(week)["video"]); assertEquals(53 * min, u.total(week, day)["video"])
    }
}
