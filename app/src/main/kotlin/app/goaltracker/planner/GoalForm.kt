package app.goaltracker.planner

import android.text.InputType
import android.view.View
import app.goaltracker.core.Actions
import app.goaltracker.core.AppState
import app.goaltracker.core.GoalKind
import app.goaltracker.core.GoalSpec
import app.goaltracker.core.Planner
import app.goaltracker.core.Source
import app.goaltracker.core.Words
import java.time.DayOfWeek

/** A goal without a file: the person fills in what a plan would say. */
class GoalForm(app: MainActivity) : Screen(app) {
    private var kind = GoalKind.COURSE
    private var name = ""
    private var topics = ""
    private var where = ""
    private var total = 20
    private var length = 60
    private var days: Set<DayOfWeek> = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)
    private var at: Int? = null
    private var start = today

    /** The goal this form added before the first day was built. Coming back to change it must not add it twice. */
    private var added: Int? = null
    private fun base(): AppState = added?.takeIf { !state.setUp }?.let { Actions.removeOwn(state, it) } ?: state

    private fun lines() = topics.lines().map { it.trim() }.filter { it.isNotEmpty() }

    private fun spec(): GoalSpec {
        val t = if (kind == GoalKind.COURSE) lines() else emptyList()
        return GoalSpec(name.trim(), kind, if (kind == GoalKind.COURSE) maxOf(total, t.size) else null, length, days, at = at, start = start.takeIf { it > today }, titles = t, places = place())
    }

    private fun place(): Map<Int, List<Source>> = where.trim().let { w -> if (w.isEmpty()) emptyMap() else mapOf(0 to listOf(if (Regex("https?://\\S+\\.\\S+").matches(w)) Source(w.substringAfter("://").trimEnd('/'), w) else Source(w))) }

    override fun build(): View = ui.run {
        // Redrawn alone, so that the text fields keep what is being typed.
        val finish = text("", 15.5f).box(Colors.CREAM, 16).pad(16, 12)
        fun told() {
            val g = spec()
            val after = if (g.days.isNullOrEmpty()) null else Actions.addGoal(base(), today, g.copy(name = g.name.ifEmpty { "\u0000" }))
            val f = after?.let { a -> Planner(a, today).forecast(a.goals.last()) }
            finish.text = when { g.days.isNullOrEmpty() -> "Choose at least one day."; kind == GoalKind.HABIT -> "A habit has no end. A missed day doesn’t reset anything."; f == null -> "You already have a goal with this name."
                f.onSchedule == null -> "Your fixed hours leave no room on ${Words.days(g.days!!)}."; else -> "${Words.count(g.total!!, "session")}, finished on ${Words.dateYear(f.onSchedule!!, today)} if you do them all." }
        }
        val body = column(gap = 8).apply {
            add(choice(listOf(GoalKind.COURSE to "It has an end", GoalKind.HABIT to "It is a habit"), kind) { kind = it; app.refresh() })
            add(text("Name", 15f, Weight.SEMI), 16)
            add(field(if (kind == GoalKind.COURSE) "For example, guitar lessons" else "For example, evening walk", name) { name = it; told() }, 6)
            if (kind == GoalKind.COURSE) add(stepper("How many", total, 1..999) { total = it; told() }, 16)
            add(stepper("Length of one", length, 5..480, if (length < 30) 5 else 15, Words::length) { val small = length < 30; length = it; if (small != it < 30) app.refresh() else told() }, 8)
            add(text("Days", 15f, Weight.SEMI), 16)
            add(dayPicker(days) { days = it; told() }, 6)
            add(setting("Time", at?.let(Words::time) ?: "When there is room") { pickTime(at ?: (18 * 60)) { at = it; app.refresh() } }, 16)
            if (at != null) add(second("Let the app choose the time") { at = null; app.refresh() }, 8)
            add(setting("Starts", if (start <= today) "Today" else Words.dateYear(start, today)) { pickDate(start, today) { start = it; app.refresh() } }, 8)
            add(text("Where you do it", 15f, Weight.SEMI), 16)
            add(field("A place, a book or a web address, or leave it empty", where) { where = it }, 6)
            if (kind == GoalKind.COURSE) {
                add(text("Topics, one on each line", 15f, Weight.SEMI), 16)
                add(field("You can leave this empty", topics, 4) { topics = it; told() }, 6)
            }
            add(finish, 14)
        }
        told()
        frame("Add a goal", null, body, main("Add it") {
            val g = spec()
            when {
                g.name.isEmpty() -> app.toast("Give it a name first.")
                g.days.isNullOrEmpty() -> app.toast("Choose at least one day.")
                else -> {
                    val after = Actions.addGoal(base(), today, g)
                    if (after == null) app.toast("You already have a goal with this name.")
                    else if (state.setUp) { app.reset(TodayScreen(app)); app.change("${g.name} added") { after } }
                    else { Store.set(app, after); added = after.goals.last().id; app.show(HoursScreen(app, true)) }
                }
            }
        }, app::back)
    }
}

/** Every session of a goal: what is still to do with its day, and what is done. */
class SessionsScreen(app: MainActivity, private val id: Int) : Screen(app) {
    private var done = false
    private var most = STEP

    override fun build(): View = ui.run {
        val g = state.goal(id) ?: return@run frame("Goal", null, note("This goal was removed."), back = app::back)
        val (did, left) = planner.allOf(g).partition { it.done }
        val list = if (done) did.reversed() else left
        val body = column().apply {
            add(choice(listOf(false to "To do, ${left.size}", true to "Done, ${did.size}"), done) { done = it; most = STEP; app.refresh() })
            if (list.isEmpty()) add(note(if (done) "Nothing is done yet." else "All done."), 16)
            for (f in list.take(most)) { add(Sheets.run { found(app, f, false) }, 2); add(line()) }
            if (list.size > most) add(second("Show ${minOf(STEP, list.size - most)} more") { most += STEP; app.refresh() }, 14)
        }
        frame(g.spec.name, "All sessions", body, back = app::back)
    }

    private companion object { const val STEP = 30 }
}
