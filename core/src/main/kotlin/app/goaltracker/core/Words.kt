package app.goaltracker.core

import java.time.DayOfWeek
import java.time.LocalDate

/** Turns times, dates and days into the words shown on screen. */
object Words {
    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private val LONG = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")

    /** Set from the settings whenever they are read or changed. */
    @Volatile var clock24 = false

    fun time(minutes: Int): String {
        if (clock24) return "%02d:%02d".format(minutes / 60 % 24, minutes % 60)
        val h = minutes / 60 % 24
        val m = minutes % 60
        return "${(h + 11) % 12 + 1}${if (m == 0) "" else ":%02d".format(m)} ${if (h < 12) "AM" else "PM"}"
    }

    fun length(minutes: Int): String = when {
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0 -> "${minutes / 60} h"
        else -> "${minutes / 60} h ${minutes % 60}"
    }

    fun day(d: DayOfWeek): String = d.name.take(3).lowercase().replaceFirstChar { it.uppercase() }
    fun dayLong(d: DayOfWeek): String = d.name.lowercase().replaceFirstChar { it.uppercase() }

    fun days(days: Set<DayOfWeek>): String {
        val s = days.sorted()
        return when {
            s.size == 7 -> "every day"
            s == DayOfWeek.entries.take(5) -> "Mon to Fri"
            s.isEmpty() -> "no days"
            else -> s.joinToString(", ") { day(it) }
        }
    }

    fun month(d: LocalDate): String = LONG[d.monthValue - 1]
    fun date(d: LocalDate): String = "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]}"
    fun dateYear(d: LocalDate, today: LocalDate): String = if (d.year == today.year || d.toEpochDay() - today.toEpochDay() in 0..183) date(d) else "${date(d)} ${d.year}"
    fun dateLong(d: LocalDate): String = "${dayLong(d.dayOfWeek)}, ${d.dayOfMonth} ${LONG[d.monthValue - 1]}"

    fun count(n: Int, one: String, many: String = one + "s"): String = "$n ${if (n == 1) one else many}"

    /** "1", "1 and 2", "1, 2 and 3". */
    fun list(l: List<String>): String = if (l.size < 2) l.joinToString("") else "${l.dropLast(1).joinToString(", ")} and ${l.last()}"

    fun timeOf(s: GoalSpec): String = when {
        s.atByDay.isNotEmpty() -> s.atByDay.entries.sortedBy { it.key }.joinToString(", ") { "${day(it.key)} ${time(it.value)}" }
        s.at != null -> time(s.at)
        s.part == DayPart.ANY -> "any free time"
        else -> s.part.name.lowercase()
    }

    /** "5 days later", "on time", "2 days earlier". */
    fun shift(days: Int?): String = when {
        days == null -> "no finish date"
        days == 0 -> "same day"
        days > 0 -> "${count(days, "day")} later"
        else -> "${count(-days, "day")} earlier"
    }
}
