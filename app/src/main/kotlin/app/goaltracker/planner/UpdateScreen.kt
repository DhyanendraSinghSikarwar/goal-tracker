package app.goaltracker.planner

import android.graphics.Color
import android.view.View
import android.widget.LinearLayout
import app.goaltracker.core.Release
import app.goaltracker.core.Words

/** The app's own updates: look, read what is new, download, install, skip, and all earlier versions. */
class UpdateScreen(app: MainActivity) : Screen(app) {
    override fun build(): View = ui.run {
        val step = Updater.step
        val r = Updater.pending(app, true)
        val body = column().apply {
            when (step) {
                is Updater.Step.Loading -> add(column(text("Downloading version ${step.release.name}", 18f, Weight.BOLD), bar(listOf(Colors.INK to step.percent.toFloat()), 100f), text("${step.percent}%", 15f, Weight.SEMI), gap = 10).box(Colors.YELLOW, 20).pad(18, 16))
                is Updater.Step.NeedsPermission -> add(column(text("One setting first", 18f, Weight.BOLD), text("Android asks once whether Goal Tracker may install its own updates. Turn on “Allow from this source”, come back, and tap Install."), gap = 6).box(Colors.YELLOW, 20).pad(18, 16))
                is Updater.Step.Asking -> add(column(text("Android asks you now", 18f, Weight.BOLD), text("Tap Update there. Your plans and marks stay."), gap = 6).box(Colors.YELLOW, 20).pad(18, 16))
                else -> {
                    if (step is Updater.Step.Failed) add(text(step.message, 16f, Weight.SEMI, Colors.RED).box(Colors.ROSE, 16).pad(16, 14))
                    if (r != null) add(column(text("Version ${r.name} is ready", 20f, Weight.HEAVY), text(listOfNotNull(r.date?.let { Words.dateYear(it, today) }, size(r)).joinToString(", "), 14f), *lines(r), gap = 6).box(Colors.YELLOW, 20).pad(18, 16), 10)
                    else if (step === Updater.Step.Latest) add(column(text("You have the newest version", 18f, Weight.BOLD), text("Version ${app.version()}"), gap = 4).box(Colors.YELLOW, 20).pad(18, 16), 10)
                }
            }
            add(toggle("Tell me about new versions", Updater.automatic(app)) { Updater.automatic(app, it) }, 14)
            val all = Updater.known(app)
            if (all.isNotEmpty()) {
                add(heading("All versions"), 22)
                val mine = Updater.installed(app)
                for (v in all) add(version(v, if (v.code == mine) "On this phone" else if (v.code > mine) "New" else null), 8)
            }
            add(note("The app looks once a day, and when you open it. It only asks GitHub for the list of versions. It sends nothing about you or your plans."), 16)
        }
        val busy = step is Updater.Step.Loading
        val buttons = column(gap = 8).apply {
            when {
                busy -> add(second("Cancel") { Updater.cancel() })
                step is Updater.Step.NeedsPermission && !Updater.mayInstall(app) -> { add(main("Open the setting") { app.allowInstalls() }); add(second("Not now") { app.back() }, 8) }
                r != null -> {
                    add(main(if (step is Updater.Step.NeedsPermission || step is Updater.Step.Asking) "Install" else "Download and install") { Updater.install(app, r) })
                    add(second("Skip version ${r.name}") { Updater.skip(app, r); app.toast("Skipped. The next version is offered again."); app.back() }, 8)
                }
                else -> add(main(if (step === Updater.Step.Checking) "Looking…" else "Check for updates") { Updater.check(app) })
            }
        }
        frame("App updates", "You have version ${app.version()}", body, buttons, app::back)
    }

    private fun size(r: Release) = "%.1f MB".format(java.util.Locale.US, r.size / 1_000_000.0)

    private fun lines(r: Release) = ui.run { r.notes.map { text("• $it", 15.5f) }.toTypedArray() }

    private fun version(v: Release, tag: String?): LinearLayout = ui.run {
        column(row(column(text(v.name, 16f, Weight.BOLD), v.date?.let { note(Words.dateYear(it, today)) }).grow(), tag?.let { pill(it, Color.WHITE).apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT) } }), *v.notes.map { text("• $it", 14.5f) }.toTypedArray(), gap = 4).box(Colors.PALE, 16).pad(16, 12)
    }
}
