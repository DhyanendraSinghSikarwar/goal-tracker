package app.goaltracker.planner

import android.view.View
import app.goaltracker.core.Actions
import app.goaltracker.core.Holiday
import app.goaltracker.core.HolidayCalendar
import app.goaltracker.core.Holidays
import app.goaltracker.core.Settings
import app.goaltracker.core.Words
import java.time.DayOfWeek
import java.time.LocalDate

/** Public holidays: which list to use, the day of the weekend they follow, and every one that is coming. */
class HolidaysScreen(app: MainActivity) : Screen(app) {
    private var most = STEP

    override fun build(): View = ui.run {
        val s = state.settings
        fun set(done: String, change: (Settings) -> Settings) = app.change(done) { Actions.holidays(it, today, change) }
        val body = column().apply {
            add(text("List of holidays", 15f, Weight.SEMI))
            for (c in HolidayCalendar.entries) add(row(text(c.label, 16f, Weight.BOLD).grow(), if (c == s.calendar) icon(Icon.YES, Colors.INK, 20) else null).box(if (c == s.calendar) Colors.CREAM else Colors.CARD, 14, if (c == s.calendar) Colors.INK else Colors.LINE).pad(16, 13)
                .tap(c.label) { if (c != s.calendar) set("Holidays changed") { it.copy(calendar = c) } }.apply { isSelected = c == s.calendar }, 6)
            add(text("On a holiday, do what I do on", 15f, Weight.SEMI), 18)
            add(choice(listOf(DayOfWeek.SATURDAY to "Saturday", DayOfWeek.SUNDAY to "Sunday"), s.holidayAs) { d -> set("Holidays follow your ${Words.dayLong(d)}") { it.copy(holidayAs = d) } }, 6)
            add(main("Make a day a holiday") { ui.pickDate(today, today) { Sheets.holiday(app, it) } }, 18)

            val all = s.holidays(today, today.plusYears(1))
            add(heading("Coming holidays"), 22)
            if (all.isEmpty()) add(note("None. Choose a list above, or make a day a holiday."), 6)
            for (h in all.take(most)) { add(coming(h), 4); add(line(), 4) }
            if (all.size > most) add(second("Show more") { most += STEP; app.refresh() }, 8)
            Holidays.knownUntil(s.calendar)?.let { add(note("The list goes up to ${Words.dateYear(it, LocalDate.MIN)}. The next one comes with an update of the app, once it is announced."), 10) }

            val worked = s.notHolidays.filter { it >= today && Holidays.on(s.calendar, it) != null }.sorted()
            if (worked.isNotEmpty()) add(heading("Taken out by you"), 22)
            for (d in worked) add(row(column(text(Holidays.on(s.calendar, d)!!.name, 16f, Weight.BOLD), note(whenOf(d))).grow(), pill("Put it back", Colors.PALE) { app.change("${Words.date(d)} is a holiday again") { Actions.makeHoliday(it, d, "", today) } }.fit()).pad(0, 6), 4)
        }
        frame("Holidays", "A holiday has the hours and sessions of your weekend.", body, back = app::back)
    }

    private fun coming(h: Holiday): View = ui.run {
        val weekend = h.date.dayOfWeek >= DayOfWeek.SATURDAY
        val more = if (weekend) "On your weekend anyway" else if (h.moon) "It can move by a day" else null
        row(column(text(h.name, 16f, Weight.BOLD), note(listOfNotNull(whenOf(h.date), more).joinToString(". ")), gap = 1).grow(),
            pill("Remove", Colors.PALE) { Sheets.notHoliday(app, h) }.fit()).pad(0, 6)
    }

    private fun whenOf(d: LocalDate) = "${Words.day(d.dayOfWeek)}, ${Words.dateYear(d, today)}"

    companion object { private const val STEP = 12 }
}
