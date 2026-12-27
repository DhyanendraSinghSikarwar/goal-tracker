package app.goaltracker.core

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate

/** Minutes after midnight, from and to. [to] may be earlier than [from] when it runs past midnight. */
data class Range(val from: Int, val to: Int)

/** What a "Time:" line says: one time, a time for some days, or a part of the day. */
data class Times(val at: Int? = null, val byDay: Map<DayOfWeek, Int> = emptyMap(), val part: DayPart = DayPart.ANY) {

    companion object {
        private const val TIME = "(?:\\d{1,2}(?:[:.]\\d{2})?\\s*(?:a\\.?m\\b\\.?|p\\.?m\\b\\.?)|\\d{1,2}:\\d{2}|noon|midnight)"
        private const val DAY = "(?:sun(?:day)?|mon(?:day)?|tue(?:s|sday)?|wed(?:nesday)?|thu(?:r|rs|rsday)?|fri(?:day)?|sat(?:urday)?)s?"
        private const val TO = "\\s*(?:to|-|–|until|till|through)\\s*"
        private val timeRe = Regex(TIME)
        private val dayRe = Regex("\\b$DAY\\b")
        private val daySpan = Regex("\\b($DAY)$TO($DAY)\\b")
        private val rangeRe = Regex("($TIME|\\b\\d{1,2})$TO($TIME)")
        private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

        private fun dayOf(word: String): DayOfWeek = DayOfWeek.entries.first { it.name.take(3).equals(word.take(3), ignoreCase = true) }

        /** "6:15 PM", "6.15 pm", "18:15", "noon". */
        fun time(text: String): Int? {
            val s = text.trim().lowercase()
            if (s == "noon") return 720
            if (s == "midnight") return 0
            Regex("(\\d{1,2})(?:[:.](\\d{2}))?\\s*([ap])\\.?m\\.?").matchEntire(s)?.destructured?.let { (h, m, half) ->
                val min = m.ifEmpty { "0" }.toInt()
                if (h.toInt() !in 1..12 || min > 59) return null
                return (h.toInt() % 12 + (if (half == "p") 12 else 0)) * 60 + min
            }
            Regex("(\\d{1,2}):(\\d{2})").matchEntire(s)?.destructured?.let { (h, m) ->
                if (h.toInt() < 24 && m.toInt() < 60) return h.toInt() * 60 + m.toInt()
            }
            return null
        }

        /** "45 min", "1 h 30 min", "1.5 hours", "1h30", "90". Between 5 minutes and 12 hours. */
        fun length(text: String): Int? {
            val s = text.trim().lowercase()
            val h = Regex("^(\\d+(?:\\.\\d+)?)\\s*(?:hours|hour|hrs|hr|h)(?![a-z])\\.?\\s*(?:and\\s*)?(\\d+)?").find(s)
            val n = if (h != null) Math.round(h.groupValues[1].toDouble() * 60).toInt() + (h.groupValues[2].toIntOrNull() ?: 0)
            else Regex("^(\\d+)\\s*(?:minutes|minute|mins|min|m)?(?![a-z0-9])").find(s)?.groupValues?.get(1)?.toIntOrNull()
            return n?.takeIf { it in 5..720 }
        }

        /** "Mon, Wed, Fri", "Mon to Fri", "weekdays", "daily". */
        fun days(text: String): Set<DayOfWeek>? {
            var s = text.lowercase()
            if (Regex("\\b(every ?day|daily|all days|7 days)\\b").containsMatchIn(s)) return DayOfWeek.entries.toSet()
            val out = sortedSetOf<DayOfWeek>()
            if (Regex("\\bweekdays?\\b").containsMatchIn(s)) out += DayOfWeek.entries.take(5)
            if (Regex("\\bweekends?\\b").containsMatchIn(s)) out += DayOfWeek.entries.drop(5)
            s = daySpan.replace(s) { m ->
                var d = dayOf(m.groupValues[1])
                val end = dayOf(m.groupValues[2])
                while (d != end) { out += d; d = d.plus(1) }
                out += end
                " "
            }
            dayRe.findAll(s).forEach { out += dayOf(it.value) }
            return out.takeIf { it.isNotEmpty() }
        }

        /** "3 a week", "3x per week", "3". */
        fun perWeek(text: String): Int? =
            Regex("([1-7])\\s*(?:x|times|sessions|classes|days)?\\s*(?:a|per|each|every)?\\s*(?:week|weekly)?\\.?")
                .matchEntire(text.trim().lowercase())?.groupValues?.get(1)?.toInt()

        /** "4 Jan 2027", "Jan 4, 2027", "2027-01-04", "today". 04/01/2027 is refused: it can mean two days. */
        fun date(text: String, today: LocalDate): LocalDate? {
            val s = text.trim().lowercase().replace(Regex("^(sun|mon|tue|wed|thu|fri|sat)[a-z]*,?\\s+"), "").replace(Regex("(\\d)(st|nd|rd|th)\\b"), "$1")
            if (s == "today" || s == "now") return today
            fun of(y: String, m: Int, d: String): LocalDate? = try {
                if (y.isNotEmpty()) LocalDate.of(y.toInt(), m, d.toInt())
                else (-1..1).map { LocalDate.of(today.year + it, m, d.toInt()) }.first { it >= today.minusDays(60) }
            } catch (_: DateTimeException) { null }
            Regex("^(\\d{4})-(\\d{1,2})-(\\d{1,2})\\b").find(s)?.destructured?.let { (y, m, d) -> return of(y, m.toInt(), d) }
            Regex("^(\\d{1,2})\\s+([a-z]{3,9})\\.?,?\\s*(\\d{4})?\\b").find(s)?.destructured?.let { (d, m, y) -> return of(y, months.indexOf(m.take(3)) + 1, d) }
            Regex("^([a-z]{3,9})\\.?\\s+(\\d{1,2})\\b,?\\s*(\\d{4})?").find(s)?.destructured?.let { (m, d, y) -> return of(y, months.indexOf(m.take(3)) + 1, d) }
            return null
        }

        /** "10 AM to 6 PM", "22:00 - 06:00", "10 to 6 PM". */
        fun range(text: String): Range? {
            val m = rangeRe.find(text.lowercase()) ?: return null
            val to = time(m.groupValues[2]) ?: return null
            val first = m.groupValues[1].trim()
            val from = time(first) ?: first.toIntOrNull()?.takeIf { it < 24 }?.let { h ->
                if ('m' in m.groupValues[2]) { val pm = (h % 12 + 12) * 60; if (pm < to) pm else h % 12 * 60 } else h * 60
            }
            return if (from == null || from == to) null else Range(from, to)
        }

        fun withoutRange(text: String): String = rangeRe.replace(text.lowercase(), " ")

        /** "6:15 PM", "evening", "Mon, Wed 6:15 PM; Sat 4 PM". */
        fun parse(text: String): Times? {
            val s = text.lowercase()
            var at: Int? = null
            val byDay = sortedMapOf<DayOfWeek, Int>()
            var last = 0
            for (m in timeRe.findAll(s)) {
                val t = time(m.value)
                val named = days(s.substring(last, m.range.first))
                last = m.range.last + 1
                if (t == null) continue
                if (named != null) named.forEach { byDay[it] = t } else if (at == null) at = t
            }
            if (at != null || byDay.isNotEmpty()) return Times(at, byDay)
            return when {
                "morning" in s -> Times(part = DayPart.MORNING)
                "afternoon" in s -> Times(part = DayPart.AFTERNOON)
                "evening" in s || "night" in s -> Times(part = DayPart.EVENING)
                Regex("\\bany").containsMatchIn(s) -> Times(part = DayPart.ANY)
                else -> null
            }
        }

        fun backup(text: String): Backup {
            val s = text.lowercase()
            val at = Regex("\\b(?:at|by|around)\\s+($TIME)").find(s)?.groupValues?.get(1)?.let { time(it) }
            val len = Regex("(\\d+)\\s*(?:minutes|minute|mins|min|m)\\b").find(s)?.groupValues?.get(1)?.toIntOrNull()
            return Backup(text.trim(), len ?: 15, at)
        }
    }
}
