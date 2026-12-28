package app.goaltracker.planner

import android.view.View
import app.goaltracker.core.Job
import app.goaltracker.core.JobRound
import app.goaltracker.core.JobStage
import app.goaltracker.core.Jobs
import app.goaltracker.core.Words
import java.time.LocalDate

/** Job applications: where each one stands, its interviews, and what was asked in them. */
class JobsScreen(app: MainActivity) : Screen(app) {
    override fun build(): View = ui.run {
        val list = Jobs.sorted(state, today); val asked = Jobs.questions(list)
        val body = column().apply {
            if (list.isEmpty()) add(text("Keep each company in one place: where it stands, when the next interview is, and what they asked. You can copy the questions for a tutor or an assistant."))
            else {
                add(Flow(app, 8, 8).apply { for (s in JobStage.entries) { val n = list.count { it.stage == s }; if (n > 0) addView(pill("${s.label}: $n")) } })
                for (j in list) {
                    val next = Jobs.next(j, today); val n = Jobs.questions(listOf(j))
                    val said = listOfNotNull(next?.let { "${it.name}: ${day(it.date!!, today)}" }, if (n > 0) Words.count(n, "question") else null).joinToString(" · ")
                    add(row(column(text(j.company, 17f, Weight.BOLD), if (j.role.isEmpty()) null else text(j.role, 15f), if (said.isEmpty()) null else note(said), gap = 1).grow(), pill(j.stage.label, if (next != null) Colors.ACCENT else Colors.CARD).fit()).box(Colors.PALE, 16).pad(14, 12)
                        .tap(listOf(j.company, j.role, j.stage.label, said).filter { it.isNotEmpty() }.joinToString(", ")) { app.show(JobScreen(app, j.id)) }, 8)
                }
            }
            if (asked > 0) { add(second("Copy all ${Words.count(asked, "question")}") { app.copy("The list", Jobs.text(list)) }, 20); add(second("Share them") { app.share(Jobs.text(list)) }, 8) }
        }
        frame("Applications", null, body, main("Add an application") { edit(app, null) }, app::back)
    }

    companion object {
        fun day(d: LocalDate, today: LocalDate) = when (d) { today -> "today"; today.plusDays(1) -> "tomorrow"; else -> Words.dateYear(d, today) }

        fun edit(app: MainActivity, old: Job?) {
            var j = old ?: Job(0, "", date = LocalDate.now())
            fun draw(): Unit = app.openSheet(app.ui.run {
                column(title(if (old == null) "Add an application" else "Change it"),
                    field("Company", j.company) { j = j.copy(company = it) }.top(12), field("Role", j.role) { j = j.copy(role = it) }.top(8), field("Link, contact or anything to remember", j.note, 2) { j = j.copy(note = it) }.top(8),
                    setting(if (j.stage == JobStage.PLANNED) "Since" else "Date", Words.dateYear(j.date, LocalDate.now())) { pickDate(j.date) { d -> j = j.copy(date = d); draw() } }.top(10),
                    main("Save") { if (j.company.isBlank()) app.toast("Type the company first.") else app.change("Saved") { Jobs.save(it, j) } }.top(14),
                    if (old == null) null else second("Delete it") { app.back(); app.back(); app.change("${old.company} deleted") { Jobs.remove(it, old.id) } }.top(8),
                    second("Cancel") { app.closeSheet() }.top(8)).pad(20, 22)
            })
            draw()
        }
    }
}

class JobScreen(app: MainActivity, private val id: Int) : Screen(app) {
    override fun build(): View = ui.run {
        val j = state.jobs.firstOrNull { it.id == id } ?: return@run frame("Applications", null, text("This one is gone."), back = app::back)
        val body = column().apply {
            add(text("Where it stands", 15f, Weight.SEMI))
            add(Flow(app, 8, 8).apply { for (s in JobStage.entries) addView((if (s == j.stage) pill(s.label, Colors.INK, Colors.ON_INK) { } else pill(s.label) { app.change(null) { Jobs.save(it, j.copy(stage = s, date = today)) } }).apply { isSelected = s == j.stage }) }, 6)
            add(note("${j.stage.label} since ${Words.dateYear(j.date, today)}"), 6)
            if (j.note.isNotEmpty()) add(text(j.note).apply { setTextIsSelectable(true) }.box(Colors.CREAM, 16).pad(16, 12), 12)
            add(heading("Interviews"), 22)
            j.rounds.forEachIndexed { i, r ->
                add(column(row(text(r.name, 17f, Weight.BOLD).grow(), r.date?.let { note(JobsScreen.day(it, today).replaceFirstChar { c -> c.uppercase() }).fit() }), *r.questions.map { text("• $it", 15.5f) }.toTypedArray(), if (r.questions.isEmpty()) note("What did they ask? Tap to write it down.") else null, if (r.note.isBlank()) null else note(r.note), gap = 4)
                    .box(Colors.PALE, 16).pad(14, 12).tap("Change ${r.name}") { round(j, i) }, 8)
            }
            if (j.rounds.isEmpty()) add(note("None yet."), 4)
            add(second("Add an interview") { round(j, null) }, 10)
            if (Jobs.questions(listOf(j)) > 0) { add(second("Copy these questions") { app.copy("The list", Jobs.text(listOf(j))) }, 8); add(second("Share them") { app.share(Jobs.text(listOf(j))) }, 8) }
        }
        frame(j.company, j.role.ifEmpty { null }, body, main("Change it") { JobsScreen.edit(app, j) }, app::back)
    }

    private fun round(j: Job, index: Int?) {
        var r = index?.let { j.rounds[it] } ?: JobRound("Round ${j.rounds.size + 1}", today)
        fun draw(): Unit = app.openSheet(ui.run {
            column(title(if (index == null) "Add an interview" else "Change the interview"),
                field("Name, like Round 1 or HR call", r.name) { r = r.copy(name = it) }.top(12),
                setting("Date", r.date?.let { Words.dateYear(it, today) } ?: "Not set") { pickDate(r.date ?: today) { d -> r = r.copy(date = d); draw() } }.top(8),
                field("What they asked, one question on each line", r.asked, 5) { r = r.copy(asked = it) }.top(8), field("How it went", r.note, 2) { r = r.copy(note = it) }.top(8),
                main("Save") { app.change("Saved") { Jobs.round(it, j.id, index, r.copy(name = r.name.trim().ifEmpty { "Interview" }, asked = r.asked.trim(), note = r.note.trim()), today) } }.top(14),
                if (index == null) null else second("Delete it") { app.change("Interview deleted") { Jobs.round(it, j.id, index, null, today) } }.top(8),
                second("Cancel") { app.closeSheet() }.top(8)).pad(20, 22)
        })
        draw()
    }
}
