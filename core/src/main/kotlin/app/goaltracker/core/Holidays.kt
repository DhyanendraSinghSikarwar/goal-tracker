package app.goaltracker.core

import java.time.LocalDate
import java.time.Month

/** Lists of public holidays to choose from. The person can add days to it and take days out. */
enum class HolidayCalendar(val label: String) { TELANGANA("Telangana"), INDIA("India, national days"), NONE("None") }

/** A public holiday. [moon] says that its date can still move by a day when the moon is seen. */
data class Holiday(val date: LocalDate, val name: String, val moon: Boolean = false)

object Holidays {
    /**
     * The general holidays of Telangana, as the state announced them on 30 November 2026 (G.O.Rt.No.1743).
     * The list for a year comes out near the end of the year before it. Add it here then.
     */
    private val telangana: List<Holiday> = year(2027,
        "14 1 Bhogi", "15 1 Sankranti", "26 1 Republic Day", "6 3 Maha Shivaratri", "10 3 Ramzan, Eid-ul-Fitr*", "11 3 Day after Ramzan*", "23 3 Holi", "26 3 Good Friday",
        "5 4 Babu Jagjivan Ram’s birthday", "7 4 Ugadi", "14 4 Dr B.R. Ambedkar’s birthday", "15 4 Sri Rama Navami", "17 5 Bakrid, Eid-ul-Adha*", "16 6 Muharram*", "2 8 Bonalu",
        "15 8 Independence Day", "26 8 Sri Krishna Ashtami", "4 9 Vinayaka Chavithi", "2 10 Gandhi Jayanti", "7 10 Saddula Bathukamma", "9 10 Dasara", "10 10 Day after Dasara",
        "29 10 Deepavali", "14 11 Guru Nanak Jayanti", "25 12 Christmas", "26 12 Day after Christmas",
    )

    private val byDate = telangana.associateBy { it.date }

    private fun year(year: Int, vararg days: String) = days.map { line ->
        val (d, m, name) = line.split(" ", limit = 3)
        Holiday(LocalDate.of(year, m.toInt(), d.toInt()), name.removeSuffix("*"), name.endsWith("*"))
    }

    fun on(calendar: HolidayCalendar?, date: LocalDate): Holiday? = when (calendar) {
        HolidayCalendar.TELANGANA -> byDate[date]
        HolidayCalendar.INDIA -> when (date.dayOfMonth to date.month) {
            26 to Month.JANUARY -> Holiday(date, "Republic Day")
            15 to Month.AUGUST -> Holiday(date, "Independence Day")
            2 to Month.OCTOBER -> Holiday(date, "Gandhi Jayanti")
            else -> null
        }
        HolidayCalendar.NONE, null -> null
    }

    /** The last day the list knows about, or null when it goes on for ever. */
    fun knownUntil(calendar: HolidayCalendar?): LocalDate? = if (calendar == HolidayCalendar.TELANGANA) LocalDate.of(telangana.last().date.year, 12, 31) else null

    /** The calendar with this name in a plan file. */
    fun named(text: String): HolidayCalendar? = text.trim().lowercase().let { t -> when {
        t.startsWith("telangana") -> HolidayCalendar.TELANGANA
        t.startsWith("india") || t.startsWith("national") -> HolidayCalendar.INDIA
        t == "none" || t == "no" -> HolidayCalendar.NONE
        else -> null
    } }
}
