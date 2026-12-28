package app.goaltracker.planner

import android.view.View
import app.goaltracker.core.Evening
import app.goaltracker.core.Evenings
import app.goaltracker.core.Status
import app.goaltracker.core.Words
import java.time.LocalDate
import java.time.LocalTime

/** Three questions at the end of the day. Each answer is one tap, and any of them can stay open. */
class EveningScreen(app: MainActivity, private val day: LocalDate = dayOf()) : Screen(app) {
    private var e = Evenings.of(app.state, day)
    private var touched = false

    override fun build(): View = ui.run {
        val habit = Evenings.workout(planner, day)
        // A workout that is marked already needs no second answer.
        if (!touched && e.moved == null) habit?.status?.let { s -> e = e.copy(moved = s != Status.MISSED) }
        val body = column().apply {
            ask("Did you sleep on time last night?", listOf(true to "Yes", false to "No"), e.slept, 0) { e = e.copy(slept = it) }
            ask("Did you work out today?", listOf(true to "Yes", false to "No"), e.moved, 24, if (habit != null && habit.status == null) "This also answers “${habit.goal.spec.name}”." else null) { e = e.copy(moved = it) }
            ask("How was your energy?", Evenings.ENERGY.mapIndexed { i, s -> i + 1 to s }, e.energy, 24) { e = e.copy(energy = it) }
        }
        frame("How was your day?", if (day == today) Words.dateLong(day) else "Yesterday, ${Words.dateLong(day)}", body,
            column(main("Save") { val x = e; app.back(); app.change(if (x.any) "Good night" else null) { Evenings.save(app.planner, x) } }, second("Not now") { app.back() }, gap = 8), app::back)
    }

    private fun <T> android.widget.LinearLayout.ask(question: String, options: List<Pair<T, String>>, now: T?, gap: Int, more: String? = null, set: (T?) -> Unit) = ui.run {
        add(heading(question), gap)
        if (more != null) add(note(more), 2)
        add(row(*options.map { (v, s) -> text(s, 16.5f, Weight.BOLD, if (v == now) Colors.ON_INK else Colors.INK, center = true).box(if (v == now) Colors.INK else Colors.PALE, 16).pad(8, 14).grow().tap("$question $s${if (v == now) ", chosen" else ""}") { touched = true; set(if (v == now) null else v); app.refresh() } }.toTypedArray(), gap = 8), 10)
    }

    companion object {
        /** After midnight the day that has just ended is still meant. */
        fun dayOf(): LocalDate = if (LocalTime.now().hour < 4) LocalDate.now().minusDays(1) else LocalDate.now()

        /** What the answers show, for "Your week". Null while there are none. */
        fun look(app: MainActivity): View? = app.ui.run {
            if (app.state.evenings.isEmpty()) return null
            val l = Evenings.look(app.planner)
            fun line(p: Evenings.Pattern, yes: String, no: String) = if (p.clear) "$yes you did ${Evenings.percent(p.yes)} of your plan, $no ${Evenings.percent(p.no)}." else "$yes and $no you did about the same share of your plan, ${Evenings.percent(p.yes)} and ${Evenings.percent(p.no)}."
            val lines = listOfNotNull(l.slept?.let { line(it, "After sleeping on time", "after a late night") }, l.moved?.let { line(it, "On days with a workout", "on other days") }, l.best?.let { "${Words.dayLong(it)}s go best: ${Evenings.percent(l.bestShare)} of the plan." })
            column(text("Your days", 18f, Weight.BOLD), *lines.map { text(it, 15.5f) }.toTypedArray(),
                note(if (lines.isEmpty()) "${Words.count(app.state.evenings.size, "evening")} answered. After about two weeks you see here which days go best." else "From ${Words.count(l.days, "day")} with answers. It shows what goes together, not why."), gap = 6).box(Colors.PALE, 20).pad(16, 14)
        }
    }
}
