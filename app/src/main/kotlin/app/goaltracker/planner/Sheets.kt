package app.goaltracker.planner

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import app.goaltracker.core.Actions
import app.goaltracker.core.Alerts
import app.goaltracker.core.AppState
import app.goaltracker.core.Backup
import app.goaltracker.core.DayLayout
import app.goaltracker.core.DayPart
import app.goaltracker.core.Event
import app.goaltracker.core.Field
import app.goaltracker.core.FixedBlock
import app.goaltracker.core.DayStyle
import app.goaltracker.core.Goal
import app.goaltracker.core.Holiday
import app.goaltracker.core.Planner
import app.goaltracker.core.Range
import app.goaltracker.core.Release
import app.goaltracker.core.Session
import app.goaltracker.core.Shift
import app.goaltracker.core.Source
import app.goaltracker.core.Status
import app.goaltracker.core.Todo
import app.goaltracker.core.Words
import java.time.DayOfWeek
import java.time.LocalDate

/** The panels that slide over a screen. Every one shows what a change does before it is saved. */
object Sheets {

    private fun open(app: MainActivity, build: Ui.() -> View) = app.openSheet(app.ui.run { build().pad(20, 22) })

    /** "Spanish: 26 Feb is now 5 Mar, 7 days later", for every finish date a change moves. */
    private fun Ui.effect(app: MainActivity, after: AppState): View {
        val shifts = app.planner.shiftsTo(Planner(after, app.today()))
        if (shifts.isEmpty()) return text("No finish date moves.", 15.5f, Weight.SEMI).box(Colors.PALE, 16).pad(16, 12)
        return column(*shifts.sortedBy { it.isMilestone }.map { effectRow(it, app.today()) }.toTypedArray(), gap = 10).box(Colors.ACCENT, 18).pad(16, 12)
    }

    private fun Ui.effectRow(s: Shift, today: LocalDate): View = row(
        column(text(s.name, 16f, Weight.BOLD), text(Words.shift(s.days), 14.5f, Weight.SEMI)).grow(),
        text(s.before?.let { strike(Words.date(it)) } ?: "–", 16f).apply { layoutParams = wrap() },
        text(s.after?.let { Words.dateYear(it, today) } ?: "no date", 21f, Weight.HEAVY).apply { layoutParams = wrap() }, gap = 10)

    private fun wrap() = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
    private fun MainActivity.today() = planner.today

    /** Shown once, after the app was updated. */
    fun whatsNew(app: MainActivity, r: Release) = open(app) {
        column(title("New in version ${r.name}"), *r.notes.map { text("• $it") }.toTypedArray(), main("Good") { app.closeSheet() }.top(10), gap = 8)
    }

    fun confirm(app: MainActivity, title: String, text: String, yes: String, action: () -> Unit) = open(app) {
        column(title(title), text(text), main(yes) { app.closeSheet(); action() }.top(10), second("Cancel") { app.closeSheet() }, gap = 8)
    }

    // ---- one session ----

    /** Where to do it, then what to practise from: a row for each, which opens it. The first few, and the rest on a tap. */
    fun Ui.sources(app: MainActivity, s: Session, all: Boolean, showAll: () -> Unit): View? {
        val places = s.places
        val list = s.sources - places.toSet()
        if (places.isEmpty() && list.isEmpty()) return null
        val c = column(if (places.isEmpty()) null else text("Where to do it", 15f, Weight.BOLD))
        for (x in places) c.add(source(app, x), 6)
        if (list.isEmpty()) return c
        c.add(text(if (places.isEmpty()) "Where to practise" else "What to practise from", 15f, Weight.BOLD), if (places.isEmpty()) 0 else 14)
        val few = if (all || list.size <= FEW + 1) list else list.take(FEW)
        for (x in few) c.add(source(app, x), 6)
        if (few.size < list.size) c.add(pill("Show ${list.size - few.size} more", Colors.PALE) { showAll() }.apply { layoutParams = wrap() }, 6)
        return c
    }

    private fun Ui.source(app: MainActivity, x: Source): View {
        val url = x.url
        val r = row(icon(if (url == null) Icon.PAGE else Icon.LINK, Colors.INK, 20), text(x.name, 15f, Weight.SEMI).grow(), gap = 12).box(Colors.CARD, 14, Colors.LINE).pad(14, 11)
        return if (url == null) r else r.tap("Open ${x.name}") { app.openWeb(url) }
    }

    private const val FEW = 4

    /** One session: did it get done, and what to do when the plan changes. The rare choices are behind More. */
    fun session(app: MainActivity, s: Session, all: Boolean = false, ended: Boolean = false) {
        val today = app.today()
        if (s.status != null) return marked(app, s)
        open(app) {
            val name = Alerts.label(s)
            val g = s.goal
            val time = s.at?.let { "${Words.time(it)} to ${Words.time(it + s.length)}" } ?: "no time free"
            // The question comes when the time is over. Before that, the session is what this is about.
            val over = ended || s.date < today || s.date == today && s.end?.let { it <= app.nowMinutes() } == true
            val tone = Colors.of(g, app.state.goals)
            val head = column(title(if (over) Alerts.question(s) else name), text(listOfNotNull(if (over && !g.isHabit) name else null, *s.topics.toTypedArray(), if (s.continued) "Goes on from last time" else if (s.again) "Once more" else null, "${Words.dateLong(s.date)}, $time").joinToString("\n"), 15.5f, color = Colors.MUTED), gap = 4)
            val c = column(head)
            sources(app, s, all) { session(app, s, true, ended) }?.let { c.add(it, 14) }
            noteRow(app, s.goal, s.number)?.let { c.add(it, 14) }
            if (s.date == today && !over) c.add(big(Icon.SHORT, if (Focus.current(app)?.slot == s.slot) "Open the timer" else "Start the timer", "${Words.length(s.length)}, then it asks if you finished", Colors.ACCENT, Colors.INK) { Focus.start(app, s); app.show(FocusScreen(app, s.slot)) }, 14)
            val part = over && planned(app, s) > 1
            if (part) {
                c.add(big(Icon.YES, "This part is done", lands(app, Actions.mark(app.state, s, Status.DONE), s, "The rest comes"), tone.fill, tone.text) { done(app, s) }, 16)
                c.add(big(Icon.YES, "All of it is done", "It needs no more sessions", tone.fill, tone.text) { allDone(app, s) }, 10)
            } else if (s.date <= today) {
                c.add(big(Icon.YES, if (g.isHabit) "Done" else if (s.classes > 1) (if (over) "Yes, ${all(s)}" else all(s).replaceFirstChar { it.uppercase() }) else if (over) "Yes, completed" else "Completed", null, tone.fill, tone.text) { done(app, s) }, 16)
                for (n in s.classes - 1 downTo 1) c.add(big(Icon.YES, if (n == 1) "Only the first" else "Only the first $n", if (s.classes - n == 1) "The other one comes next time" else "The others come next time", tone.fill, tone.text) { done(app, s, n) }, 10)
            }
            if (over) {
                if (!g.isHabit && !part) c.add(big(Icon.PART, "No, continue next time", goesOn(app, Actions.mark(app.state, s, Status.PART), s), Colors.CREAM, Colors.INK) { part(app, s) }, 10)
                if (s.at != null) c.add(big(Icon.PLUS, "It took longer", "Change its times, and the rest of the day moves along", Colors.PALE, Colors.INK) { times(app, s) }, 10)
                c.add(missedRow(app, s), 10)
                shortRow(app, s)?.let { c.add(it, 10) }
            } else {
                if (!g.isHabit && s.number != null) c.add(big(Icon.YES, "I did it already", "At another time. ${fills(app, Actions.didAlready(app.state, s, today, 0, s.length).state, s)}", tone.fill, tone.text) { already(app, s) }, if (s.date <= today) 10 else 16)
                val next = app.planner.nextAfter(s)
                if (g.isHabit) c.add(big(Icon.MOVE, "I can’t do this one", "It is left out, and doesn’t count as missed", Colors.CREAM, Colors.INK) { app.change("${g.spec.name} is left out this time") { Actions.skip(it, s, null) } }, 16)
                else if (s.number != null) {
                    val skipped = Actions.skip(app.state, s, next)
                    c.add(big(Icon.MOVE, "I can’t do this one", lands(app, skipped, s, "It goes to"), Colors.CREAM, Colors.INK) { app.change("$name goes to the next session") { Actions.skip(it, s, next) } }, 16)
                    val last = s.numbers.last()
                    val planned = app.state.rounds(g.id, last) > 1
                    val more = Actions.oneMore(app.state, g.id, last, if (planned) -1 else 1)
                    if (planned) c.add(big(Icon.NO, "I don’t need the extra session", finishes(app, more, g), Colors.PALE, Colors.INK) { app.change("The extra session is out") { Actions.oneMore(it, g.id, last, -1) } }, 10)
                    else c.add(big(Icon.PLUS, "I need one more session", lands(app, more, s, "The same class comes again"), Colors.PALE, Colors.INK) { app.change("${g.spec.name} $last comes once more") { Actions.oneMore(it, g.id, last) } }, 10)
                    val two = s.classes == 1
                    val both = Actions.classesIn(app.state, s, if (two) 2 else 1)
                    if (two && next != null || !two) c.add(big(Icon.PLANS, if (two) "Do two classes in it" else "Do only one class in it", finishes(app, both, g), Colors.PALE, Colors.INK) { app.change(if (two) "Two classes in this session" else "One class in this session") { Actions.classesIn(it, s, if (two) 2 else 1) } }, 10)
                }
                if (s.at != null) c.add(big(Icon.SHORT, "Make it longer or shorter", "Change its times this once, and the rest of the day moves along", Colors.PALE, Colors.INK) { times(app, s) }, 10)
                c.add(big(Icon.TODAY, "Pick another day or time", null, Colors.PALE, Colors.INK) { move(app, s) }, 10)
                if (s.at != null) c.add(big(Icon.SWAP, "Swap with another session", null, Colors.PALE, Colors.INK) { swap(app, s) }, 10)
            }
            c.add(second("More") { more(app, s, over) }, 10)
            c
        }
    }

    /** What is needed now and then. */
    private fun more(app: MainActivity, s: Session, over: Boolean): Unit = open(app) {
        val c = column(title(Alerts.label(s)))
        if (over) c.add(big(Icon.TODAY, "Pick another day or time", null, Colors.PALE, Colors.INK) { move(app, s) }, 14)
        else if (s.date == app.today()) {
            if (!s.goal.isHabit) c.add(big(Icon.PART, "Continue next time", goesOn(app, Actions.mark(app.state, s, Status.PART), s), Colors.PALE, Colors.INK) { part(app, s) }, 14)
            c.add(missedRow(app, s), 10)
            shortRow(app, s)?.let { c.add(it, 10) }
        }
        if (!s.extra) c.add(big(Icon.WEEK, "Move every ${Words.dayLong(app.state.settings.weekday(s.date))}", "To another day or time, from now on", Colors.PALE, Colors.INK) { move(app, s, every = true) }, 10)
        c.add(big(Icon.GOALS, "Open ${s.goal.spec.name}", "Its hours, days and finish date", Colors.PALE, Colors.INK) { app.show(GoalScreen(app, s.goal.id)) }, 10)
        c.add(second("Back") { session(app, s) }, 10)
        c
    }

    private fun Ui.missedRow(app: MainActivity, s: Session): View {
        val after = Actions.mark(app.state, s, Status.MISSED)
        return big(Icon.NO, "Missed", if (s.goal.isHabit) null else lands(app, after, s, "It comes again"), Colors.ROSE, Colors.ON_ROSE) { missed(app, s) }
    }

    private fun Ui.shortRow(app: MainActivity, s: Session): View? = s.goal.spec.backup?.let { b -> big(Icon.SHORT, "Short version", "${b.text}. The full one stays to be done", Colors.PALE, Colors.INK) { app.change("Short version done") { Actions.mark(it, s, Status.SHORT) } } }

    /** "It goes to tomorrow, 7:30 AM, and the later ones move by one. Spanish finishes 1 Mar, 3 days later." */
    private fun lands(app: MainActivity, after: AppState, s: Session, how: String): String {
        val p = Planner(after, app.today())
        val n = s.numbers.lastOrNull() ?: after.goal(s.goal.id)?.let { after.openNumbers(it).firstOrNull() }
        val from = maxOf(s.date, app.today())
        val next = (0L..120L).firstNotNullOfOrNull { d -> p.sessionsOn(from.plusDays(d)).firstOrNull { it.goal.id == s.goal.id && it.status == null && it.slot != s.slot && (n == null || n in it.numbers) } }
        return listOfNotNull(next?.let { "$how ${whenOf(app, it)}, and the later ones move by one" }, finishes(app, after, s.goal)).joinToString(". ")
    }

    /** What comes into the place of a session that was done early: "Spanish 3 takes this place. Finishes 1 Mar, 2 days earlier". */
    private fun fills(app: MainActivity, after: AppState, s: Session): String {
        val new = Planner(after, app.today()).sessionsOn(s.date).firstOrNull { it.slot == s.slot }
        return (if (new?.number != null) "${Alerts.label(new)} takes this place. " else "This place is free then. ") + finishes(app, after, s.goal)
    }

    /** When it was, because the hours count in the week. Its place in the schedule goes to the next class. */
    private fun already(app: MainActivity, s: Session) {
        val now = app.nowMinutes(); var day = app.today()
        var to = maxOf(5, now / 5 * 5); var from = maxOf(0, to - s.length)
        fun draw(): Unit = open(app) {
            val r = Actions.didAlready(app.state, s, day, from, to - from)
            val c = column(title("When did you do it?"), text(listOfNotNull(Alerts.label(s), s.topic).joinToString(". "), color = Colors.MUTED), gap = 4)
            c.add(choice(listOf(app.today() to "Today", app.today().minusDays(1) to "Yesterday"), day) { d -> day = d; if (d < app.today() && from >= to) to = from + s.length; draw() }, 14)
            c.add(setting("From", Words.time(from)) { pickTime(from) { from = it; if (to <= it) to = minOf(DayLayout.DAY, it + s.length); draw() } }, 8)
            c.add(setting("To", Words.time(to)) { pickTime(to % DayLayout.DAY) { val t = if (it == 0) DayLayout.DAY else it; if (t <= from) from = maxOf(0, t - s.length); to = t; draw() } }, 8)
            c.add(text("${whenOf(app, s).replaceFirstChar { it.uppercase() }}: ${fills(app, r.state, s)}", 15.5f, Weight.SEMI).box(Colors.ACCENT, 18).pad(16, 12), 14)
            c.add(main("Save") {
                if (day == app.today() && from >= now) app.toast("That is still to come.")
                else { answered(app, s); app.change("${Alerts.label(s)} done") { Actions.didAlready(it, s, day, from, to - from).state }; if (app.state.settings.shortTests && app.state.marks[r.slot]?.number != null) recall(app, r.slot) }
            }, 14)
            c.add(second("Cancel") { app.closeSheet() }, 8)
            c
        }
        draw()
    }

    private fun finishes(app: MainActivity, after: AppState, g: Goal): String {
        val p = Planner(after, app.today())
        val end = after.goal(g.id)?.let { p.forecast(it).onSchedule } ?: return "The finish date is worked out again"
        val days = app.planner.shiftsTo(p).firstOrNull { it.name == g.spec.name }?.days
        return "Finishes ${Words.dateYear(end, app.today())}" + if (days == null || days == 0) ", as before" else ", ${Words.shift(days)}"
    }

    private fun Ui.big(icon: Icon, label: String, sub: String?, fill: Int, ink: Int, action: () -> Unit) =
        row(icon(icon, ink, 26, 3f), column(text(label, 18f, Weight.BOLD, ink), sub?.let { text(it, 14f, color = ink) }).grow(), gap = 14).box(fill, 18).pad(18, 14).tap(listOfNotNull(label, sub).joinToString(". "), action)

    /** The note of a session, or an offer to write one. */
    private fun Ui.noteRow(app: MainActivity, g: Goal, number: Int?): View? {
        if (number == null || g.isHabit) return null
        val n = app.state.note(g.id, number)
        return row(icon(Icon.PASTE, Colors.INK, 20), text(n?.text ?: "Add a note", 15f, if (n == null) Weight.SEMI else Weight.REGULAR).grow(), gap = 12).box(if (n == null) Colors.CARD else Colors.CREAM, 14, Colors.LINE).pad(14, 11)
            .tap(if (n == null) "Add a note" else "Change the note: ${n.text}") { note(app, g, number, "Your note") }
    }

    private fun note(app: MainActivity, g: Goal, number: Int, title: String) = open(app) {
        val old = app.state.note(g.id, number)
        val box = field("Where you stopped, or what was hard", old?.text ?: "", 3)
        column(title(title), note("${g.spec.name} $number${g.title(number)?.let { ". $it" } ?: ""}. You see it the next time."), box.top(12),
            main("Save") { app.change(if (box.text.isBlank() && old == null) null else "Note saved") { Actions.note(it, g.id, number, app.today(), box.text.toString()) } }.top(14),
            second(if (old == null) "No note" else "Cancel") { app.closeSheet() }.top(8), gap = 4)
    }

    /** The prompt that makes or changes a schedule, to give to Claude or another assistant. */
    fun assistant(app: MainActivity, canChange: Boolean, first: Boolean = false) {
        var change = first
        fun draw(): Unit = open(app) {
            column(title(if (change) "Get the prompt to change a schedule" else "Get the prompt to make a schedule"),
                text(if (change) "Copy the prompt into a chat, paste your present file and say what to add or change. Then load the answer with “Upload a new version”. Your marks stay." else "Copy the prompt into a chat with Claude or another assistant. It asks about your goals and hours, and writes the file. Then load it here."),
                if (canChange) choice(listOf(false to "New schedule", true to "Change mine"), change) { change = it; draw() }.top(10) else null,
                main("Copy the prompt") { app.copy("Prompt", Draft.prompt(app, change)); app.closeSheet() }.top(12), second("Send it to another app") { app.share(Draft.prompt(app, change)); app.closeSheet() }, second("Close") { app.closeSheet() }, gap = 8)
        }
        draw()
    }

    fun name(app: MainActivity) = open(app) {
        val box = field("Your name", type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        column(title("What should the app call you?"), box.top(12),
            main("Save") { val n = box.text.toString().trim(); if (n.isEmpty()) app.toast("Type your name first.") else { YouScreen.nameAsked(app); app.change("Hi $n") { it.copy(profile = it.profile.copy(name = n)) } } }.top(12), second("Cancel") { app.closeSheet() }, gap = 8)
    }

    /** A session in a list: its name, topic, note and day. A tap opens it. */
    fun Ui.found(app: MainActivity, f: Planner.Found, named: Boolean): View {
        val today = app.today()
        val name = "${f.goal.spec.name} ${f.number}"
        val day = f.date?.let { if (it == today) "Today" else "${Words.day(it.dayOfWeek)} ${Words.dateYear(it, today)}" } ?: if (f.done) "" else "No date"
        val said = if (f.done && named) listOf("Done", day).filter { it.isNotEmpty() }.joinToString(", ") else day
        val top = if (named) name else f.title.ifEmpty { "Session ${f.number}" }
        return row(if (named) dot(Colors.of(f.goal, app.state.goals).dot) else if (f.title.isEmpty()) null else text("${f.number}", 15f, Weight.SEMI, Colors.MUTED).apply { layoutParams = LinearLayout.LayoutParams(dp(34), WRAP_CONTENT) },
            column(text(top, 16f, Weight.BOLD), if (named && f.title.isNotEmpty()) text(f.title, 14.5f) else null, f.note?.let { note("Note: $it") }, gap = 2).grow(),
            text(said, 14.5f, Weight.SEMI).apply { gravity = Gravity.END; layoutParams = LinearLayout.LayoutParams(dp(84), WRAP_CONTENT) }).pad(0, 10)
            .tap("$name, ${if (f.done) "done" else day}") {
                app.hideKeyboard()
                val s = f.session ?: f.date?.let { d -> app.planner.sessionsOn(d).firstOrNull { it.goal.id == f.goal.id && f.number in it.numbers } }
                if (s != null) session(app, s) else if (named) app.show(GoalScreen(app, f.goal.id))
            }
    }

    // ---- goals made in the app ----

    fun rename(app: MainActivity, g: Goal) = open(app) {
        val box = field("Name", g.spec.name)
        column(title("Name"), box.top(12), main("Save") {
            val n = box.text.toString().trim(); val after = Actions.editOwn(app.state, g.id, app.today()) { it.copy(name = n) }
            if (n.isEmpty()) app.toast("Give it a name first.") else if (after == null) app.toast("You already have a goal with this name.") else app.change("Name changed") { after }
        }.top(12), second("Cancel") { app.closeSheet() }, gap = 8)
    }

    fun topics(app: MainActivity, g: Goal) = open(app) {
        val box = field("One on each line", g.spec.titles.joinToString("\n"), 8)
        column(title("Topics"), text("One on each line, in the order you want to do them."), box.top(12), main("Save") {
            val l = box.text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            Actions.editOwn(app.state, g.id, app.today()) { it.copy(titles = l, total = maxOf(it.total ?: 0, l.size)) }?.let { after -> app.change("Topics saved") { after } }
        }.top(12), second("Cancel") { app.closeSheet() }, gap = 8)
    }

    /** The look stays, because it isn't progress. The undo bar can still bring everything back. */
    fun deleteAll(app: MainActivity) = open(app) {
        column(title("Delete everything?"), text("All plans, marks and notes go, and your name, hours and settings too. Backup files you saved stay where they are."),
            main("Save a backup first") { app.closeSheet(); app.saveBackup() }.top(12),
            second("Delete everything") { app.closeSheet(); Focus.stop(app, keep = false); PhoneUse.forget(app); app.reset(StartScreen(app)); app.change("Everything is deleted") { AppState(look = it.look) } }, second("Cancel") { app.closeSheet() }, gap = 8)
    }

    /** How a day is laid out. The choice shows at once, with the way back. */
    fun layouts(app: MainActivity): Unit = open(app) {
        val c = column(title("Day layout"), text("Every session keeps all its choices, one tap away."), gap = 4)
        for ((group, styles) in DayStyle.entries.groupBy { it.group }.toSortedMap()) { c.add(heading(group.label), 18); for (x in styles) {
            val on = app.state.look.day == x
            val sketch = Sketch(app, x).apply { layoutParams = LinearLayout.LayoutParams(dp(46), dp(60)) }
            c.add(row(sketch, column(text(x.label, 16.5f, Weight.BOLD), text(x.about, 14.5f, color = Colors.MUTED), gap = 1).grow(), if (on) icon(Icon.YES, Colors.INK, 20) else null, gap = 14)
                .box(if (on) Colors.CREAM else Colors.CARD, 16, if (on) Colors.INK else Colors.LINE).pad(14, 11).apply { isSelected = on }
                .tap("${x.label}. ${x.about}") { app.reset(TodayScreen(app)); app.change(if (on) null else x.label) { it.copy(look = it.look.copy(day = x)) } }, 10)
        } }
        c.add(second("Close") { app.closeSheet() }, 14)
        c
    }

    fun quiet(app: MainActivity) {
        var r = app.state.settings.quiet ?: Range(22 * 60, 7 * 60)
        fun draw(): Unit = open(app) {
            column(title("Quiet hours"), text("Alerts still come in these hours, but without a sound."),
                setting("From", Words.time(r.from)) { pickTime(r.from) { if (it != r.to) r = r.copy(from = it); draw() } }.top(12), setting("To", Words.time(r.to)) { pickTime(r.to) { if (it != r.from) r = r.copy(to = it); draw() } },
                main("Save") { app.change("Quiet hours set") { it.copy(settings = it.settings.copy(quiet = r)) } }.top(12),
                if (app.state.settings.quiet != null) second("Turn them off") { app.change("Quiet hours are off") { it.copy(settings = it.settings.copy(quiet = null)) } } else null, second("Cancel") { app.closeSheet() }, gap = 8)
        }
        draw()
    }

    /** The automatic backup: what it does, where it goes, and how to stop it. */
    fun backups(app: MainActivity) = open(app) {
        val on = AutoBackup.folder(app) != null
        val last = AutoBackup.savedOn(app)
        column(title("Automatic backup"), text(if (AutoBackup.failed(app)) "The last backup didn’t work. Choose the folder again." else if (on) "Goes to ${AutoBackup.folderName(app)}. Last saved ${last?.let { if (it == app.today()) "today" else "on ${Words.date(it)}" } ?: "never"}." else "The app saves your plans and marks in a folder you choose, each day that something changed. It keeps the last 7 days."),
            note("The files stay in that folder when you remove the app. To be safe when the phone is lost, pick a folder that is copied to your computer or cloud."),
            main(if (on) "Choose another folder" else "Choose a folder") { app.pickFolder() }.top(12), if (on) second("Turn it off") { AutoBackup.off(app); app.closeSheet(); app.refresh() } else null, second("Close") { app.closeSheet() }, gap = 8)
    }

    private fun marked(app: MainActivity, s: Session) = open(app) {
        val said = when (s.status) { Status.DONE -> "Done"; Status.SHORT -> "Short version done"; Status.PART -> "Not finished"; else -> "Missed" }
        column(title(Alerts.label(s)), text("${Words.dateLong(s.date)}. Marked as: $said", 15.5f, color = Colors.MUTED), if (s.status == Status.PART) text(goesOn(app, app.state, s, false), 15.5f) else null, noteRow(app, s.goal, s.number)?.top(6), main("Take the mark off") { app.change("Mark taken off") { Actions.unmark(it, s.slot) } }.top(14), if (s.at != null && s.status != Status.MISSED) second("Change its times") { times(app, s) } else null, second("Open ${s.goal.spec.name}") { app.show(GoalScreen(app, s.goal.id)) }, gap = 8)
    }

    /** A timer that still runs for a session with an answer is over. */
    private fun answered(app: MainActivity, s: Session) { if (Focus.current(app)?.slot == s.slot) Focus.stop(app) }

    /** "both completed", "all 3 completed". */
    fun all(s: Session) = if (s.classes == 2) "both completed" else "all ${s.classes} completed"

    /** [only] is how many of its classes got done, when it holds more than one. */
    fun done(app: MainActivity, s: Session, only: Int? = null, before: (AppState) -> AppState = { it }) {
        answered(app, s)
        val start = before(app.state)
        val after = Actions.mark(start, s, Status.DONE, only)
        val label = after.marks[s.slot]?.classes?.takeIf { it.isNotEmpty() }?.let { "${s.goal.spec.name} ${Words.list(it.map { c -> "${c.number}" })}" } ?: s.goal.spec.name
        app.change("$label done") { after }
        val mark = app.state.marks[s.slot] ?: return
        if (app.state.settings.shortTests && mark.number != null) recall(app, s.slot)
    }

    /** How many sessions its last class still has, this one included. More than one means that the rest has its session already. */
    fun planned(app: MainActivity, s: Session): Int {
        val open = app.state.openNumbers(app.state.goal(s.goal.id) ?: return 0)
        val n = s.numbers.lastOrNull() ?: open.firstOrNull() ?: return 0
        return open.count { it == n }
    }

    /** Done for good: the sessions that were still planned for it go away. */
    fun allDone(app: MainActivity, s: Session) {
        val n = s.numbers.lastOrNull() ?: app.state.openNumbers(s.goal).firstOrNull() ?: return done(app, s)
        done(app, s, before = { Actions.oneMore(it, s.goal.id, n, 1 - planned(app, s)) })
    }

    /** Where the rest is done, and what that does to the finish date. */
    private fun goesOn(app: MainActivity, after: AppState, s: Session, moves: Boolean = true): String {
        val p = Planner(after, app.today())
        val g = after.goal(s.goal.id) ?: return ""
        val n = after.marks[s.slot]?.number
        if (n in after.doneNumbers(g)) return "The rest is done."
        val next = generateSequence(app.today()) { it.plusDays(1) }.take(60).firstNotNullOfOrNull { d -> p.sessionsOn(d).firstOrNull { it.goal.id == g.id && it.status == null && it.number == n } }
        val end = p.forecast(g).onSchedule
        val days = if (moves) app.planner.shiftsTo(p).firstOrNull { it.name == g.spec.name }?.days else null
        return listOfNotNull(next?.let { "You go on with it on ${Words.day(it.date.dayOfWeek)} ${Words.date(it.date)}" } ?: "You go on with it next time",
            end?.let { "${g.spec.name} finishes ${Words.dateYear(it, app.today())}" + if (days != null && days != 0) ", ${Words.shift(days)}" else "" }).joinToString(". ") + "."
    }

    fun part(app: MainActivity, s: Session) {
        answered(app, s)
        val after = Planner(Actions.mark(app.state, s, Status.PART), app.today())
        val end = after.state.goal(s.goal.id)?.let { after.forecast(it).onSchedule }
        app.change(end?.let { "You go on with it next time. New finish date: ${Words.dateYear(it, app.today())}" } ?: "You go on with it next time") { Actions.mark(it, s, Status.PART) }
        app.state.marks[s.slot]?.number?.let { note(app, s.goal, it, "Where did you stop?") }
    }

    fun missed(app: MainActivity, s: Session) {
        answered(app, s)
        app.change("Marked as missed") { Actions.mark(it, s, Status.MISSED) }
        val g = app.state.goal(s.goal.id) ?: return
        if (!g.isHabit && app.planner.forecast(g).let { it.daysLateOnSchedule > 0 || it.neverAtPace }) app.show(GoalScreen(app, g.id))
    }

    /** Saying it from memory, more than once and spread out, is what makes it stay. */
    private fun recall(app: MainActivity, slot: String) = open(app) {
        val f = app.state.marks[slot]?.let { m -> app.state.goal(m.goalId)?.let { app.planner.forecast(it) } }
        val c = column(title("Well done"), f?.let { text("${it.done} of ${it.total} sessions${if (it.finished) ". You finished it." else ""}", 16f, Weight.SEMI) }, gap = 4)
        c.add(text("Close your notes. How much can you still say in your own words?", 17f, Weight.BOLD), 16)
        for ((r, label, sub) in listOf(Triple(Actions.Recall.LITTLE, "A little", "Short tests tomorrow and in a week"), Triple(Actions.Recall.SOME, "Some of it", "Short tests in 3 days and in 17 days"), Triple(Actions.Recall.MOST, "Most of it", "Short tests in a week and in a month")))
            c.add(row(text(label, 17f, Weight.BOLD).grow(), note(sub).grow()).box(Colors.PALE, 16).pad(16, 14).tap("$label. $sub") { app.closeSheet(); Store.update(app) { Actions.planTests(it, slot, r, app.today()) }; app.refresh() }, 8)
        c.add(second("No tests for this one") { app.closeSheet() }, 12)
        c
    }

    fun unmarked(app: MainActivity): Unit = open(app) {
        val list = app.planner.waiting(app.nowMinutes()).sortedBy { it.date }
        val c = column(title("Did you finish these?"), gap = 4)
        for (s in list.take(20)) {
            fun set(st: Status) { Store.update(app) { Actions.mark(it, s, st) }; app.refresh(); if (app.planner.waiting(app.nowMinutes()).isEmpty()) app.closeSheet() else unmarked(app) }
            val pills = listOfNotNull(pill(if (s.goal.isHabit) "Yes" else "Yes, completed", Colors.INK, Colors.ON_INK) { set(Status.DONE) }, if (s.goal.isHabit) null else pill("Continue next time", Colors.CARD) { set(Status.PART) }, pill("Missed", Colors.CARD) { set(Status.MISSED) })
            c.add(column(text(s.goal.spec.name, 16f, Weight.BOLD), note("${Words.day(s.date.dayOfWeek)} ${Words.date(s.date)}${s.at?.let { ", ${Words.time(it)}" } ?: ""}"), Flow(app, 6, 6).apply { pills.forEach(::addView) }.top(6)).box(Colors.PALE, 16).pad(14, 10), 8)
        }
        c.add(second("Close") { app.closeSheet() }, 14)
        c
    }

    // ---- when it took longer ----

    /** The real times of a session. For every session it runs into, it asks what to do with the rest. */
    fun times(app: MainActivity, s: Session) {
        val now = app.nowMinutes()
        val ended = s.date == app.today() && now > s.end!!
        var from = s.at!!
        // Asked right after the session, "longer" means until now.
        var to = if (ended && now <= s.end!! + 180) minOf(DayLayout.DAY, (now + 4) / 5 * 5) else s.end!!
        val choices = HashMap<String, Actions.Cut>()
        fun draw(): Unit = open(app) {
            fun with(more: Map<String, Actions.Cut>) = Actions.retime(app.state, app.today(), s, from, to, more)
            val r = with(choices)
            val c = column(title(if (ended || s.status != null || s.date < app.today()) "When was it?" else "Change its times"), text("${Alerts.label(s)}, planned ${Words.time(s.at!!)} to ${Words.time(s.end!!)}", color = Colors.MUTED), gap = 4)
            c.add(setting("From", Words.time(from)) { pickTime(from) { if (it >= to) to = minOf(DayLayout.DAY, it + s.length); from = it; draw() } }, 14)
            c.add(setting("To", Words.time(to)) { pickTime(to % DayLayout.DAY) { val t = if (it == 0) DayLayout.DAY else it; if (t <= from) app.toast("A session ends on its own day, by midnight.") else to = t; draw() } }, 8)
            c.add(Flow(app, 8, 8).apply {
                for (n in listOf(15, 30, 60)) if (to + n <= DayLayout.DAY) addView(pill("${Words.length(n)} more", Colors.PALE) { to += n; draw() })
                if (to - 15 > from) addView(pill("15 min less", Colors.PALE) { to -= 15; draw() })
            }, 10)
            for (o in r.overlaps) c.add(overlap(app, s, o, ::with, choices) { choices[o.session.slot] = it; draw() }, 14)
            for (b in r.into) c.add(note("It runs into ${b.name}, ${Words.time(b.from)} to ${Words.time(b.to)}. That stays as it is."), 10)
            c.add(effect(app, r.state), 14)
            c.add(main("Save") { app.change("Times changed") { with(choices).state } }, 14)
            c.add(second("Cancel") { app.closeSheet() }, 8)
            c
        }
        draw()
    }

    private fun Ui.overlap(app: MainActivity, s: Session, o: Actions.Overlap, with: (Map<String, Actions.Cut>) -> Actions.Retimed, choices: Map<String, Actions.Cut>, choose: (Actions.Cut) -> Unit): View {
        val x = o.session
        val left = Words.length(o.left)
        val c = column(text("${Alerts.label(x)} was planned for ${Words.time(x.at!!)}", 17f, Weight.BOLD),
            text(if (o.left < x.length && o.left > 0) "Only $left of its ${Words.length(x.length)} are left now. What should happen?" else "Its time is gone now. What should happen?", 15.5f), gap = 2)
        for (k in o.options) {
            val after by lazy { with(choices + (x.slot to k)).state }
            val (label, sub) = when (k) {
                Actions.Cut.SPLIT -> "Do $left, and add a session to finish it" to lands(app, after, x, "The rest comes")
                Actions.Cut.LATER -> "Do all of it later" to "${Words.time(o.laterAt)} to ${Words.time(o.laterAt + x.length)}"
                Actions.Cut.SHORTER -> "$left is enough" to "${Words.time(o.from)} to ${Words.time(o.from + o.left)}" + if (x.goal.isHabit) "" else ", with no extra session"
                Actions.Cut.NEXT -> "Leave it out that day" to if (x.goal.isHabit) "It doesn’t count as missed" else lands(app, after, x, "It goes to")
            }
            val on = k == o.chosen
            c.add(row(column(text(label, 16f, Weight.BOLD), text(sub, 14f, color = Colors.MUTED), gap = 1).grow(), if (on) icon(Icon.YES, Colors.INK, 20) else null, gap = 10)
                .box(if (on) Colors.CREAM else Colors.CARD, 14, if (on) Colors.INK else Colors.LINE).pad(14, 11).apply { isSelected = on }.tap("$label. $sub") { choose(k) }, 8)
        }
        return c
    }

    // ---- moving ----

    private fun whenOf(app: MainActivity, s: Session) = when (s.date) { app.today() -> "today"; app.today().plusDays(1) -> "tomorrow"; else -> "${Words.day(s.date.dayOfWeek)} ${Words.date(s.date)}" } + (s.at?.let { ", ${Words.time(it)}" } ?: "")

    /** What else changes on a day: "Reading moves to 6 PM that day." */
    private fun Ui.pushed(app: MainActivity, after: AppState, date: LocalDate, but: Set<String>): View? {
        val was = app.planner.sessionsOn(date).associate { it.slot to it.at }
        val lines = Planner(after, app.today()).sessionsOn(date).filter { it.status == null && it.slot !in but && it.slot in was && was[it.slot] != it.at }
            .map { x -> x.at?.let { "${x.goal.spec.name} moves to ${Words.time(it)} that day." } ?: "${x.goal.spec.name} doesn’t fit that day any more." }
        return if (lines.isEmpty()) null else text(lines.joinToString("\n"), 15.5f, Weight.SEMI, Colors.ON_ROSE).box(Colors.ROSE, 14).pad(14, 12)
    }

    /** The other sessions of the next days, to change places with one of them. */
    private fun swap(app: MainActivity, s: Session): Unit = open(app) {
        val c = column(title("Swap ${Alerts.label(s)} with"), gap = 4)
        val from = maxOf(app.today(), s.date.minusDays(3))
        for (n in 0L..9L) {
            val d = from.plusDays(n)
            val list = app.planner.sessionsOn(d).filter { it.goal.id != s.goal.id && it.status == null && it.at != null && (d > app.today() || it.at!! > app.nowMinutes()) }
            if (list.isEmpty()) continue
            c.add(text("${Words.day(d.dayOfWeek)} ${Words.date(d)}", 15f, Weight.BOLD), 14)
            for (x in list) c.add(row(dot(Colors.of(x.goal, app.state.goals).dot), text(Alerts.label(x), 16f, Weight.SEMI).grow(), text(Words.time(x.at!!), 15f, color = Colors.MUTED).apply { layoutParams = wrap() }, gap = 10).box(Colors.PALE, 14).pad(14, 12)
                .tap("${Alerts.label(x)}, ${whenOf(app, x)}") { swapWith(app, s, x) }, 6)
        }
        c.add(second("Cancel") { app.closeSheet() }, 12)
        c
    }

    private fun swapWith(app: MainActivity, a: Session, b: Session): Unit = open(app) {
        val after = Actions.swap(app.state, a, b)
        val p = Planner(after, app.today())
        fun now(x: Session, d: LocalDate) = p.sessionsOn(d).firstOrNull { it.slot == x.slot }.let { n -> "${x.goal.spec.name}: " + if (n?.at == null) "no room on ${Words.day(d.dayOfWeek)} ${Words.date(d)}" else whenOf(app, n) }
        val c = column(title("Swap these two?"), text(listOf(now(a, b.date), now(b, a.date)).joinToString("\n"), 16.5f, Weight.SEMI).box(Colors.PALE, 16).pad(16, 12).top(12))
        for (d in setOf(a.date, b.date)) pushed(app, after, d, setOf(a.slot, b.slot))?.let { c.add(it, 10) }
        c.add(effect(app, after), 12)
        c.add(main("Swap") { app.change("${a.goal.spec.name} and ${b.goal.spec.name} changed places") { Actions.swap(it, a, b) } }, 14)
        c.add(second("Back") { swap(app, a) }, 8)
        c
    }

    private fun move(app: MainActivity, s: Session, every: Boolean = false) {
        var date = maxOf(s.date, app.today())
        var at = s.at
        fun after(st: AppState) = if (every) Actions.followEdits(st, Actions.moveEvery(st, s.goal.id, st.settings.weekday(s.date), date.dayOfWeek, at), app.today()) else Actions.move(st, s.slot, date, at)
        fun draw(): Unit = open(app) {
            val a = after(app.state)
            val placed = Planner(a, app.today()).sessionsOn(date).firstOrNull { if (every) it.goal.id == s.goal.id else it.slot == s.slot }
            val clash = if (at == null) null else placed?.shiftedFor
            val c = column(title(if (every) "Move ${s.goal.spec.name}, every ${Words.dayLong(app.state.settings.weekday(s.date))}" else "Move ${Alerts.label(s)}"))
            c.add(setting("Day", if (every) "Every ${Words.dayLong(date.dayOfWeek)}" else "${Words.day(date.dayOfWeek)} ${Words.date(date)}") { pickDate(date, app.today()) { date = it; draw() } }, 14)
            c.add(setting("Time", at?.let(Words::time) ?: "Any free time") { pickTime(at ?: 18 * 60) { at = it; draw() } }, 8)
            // The day has a session of this goal already. The likely wish is to do both in it.
            val own = if (every || s.goal.isHabit || date == s.date) null else app.planner.sessionsOn(date).firstOrNull { it.goal.id == s.goal.id && it.slot != s.slot && it.status == null && it.at != null }
            if (clash != null) c.add(text(if (placed?.at != null) "$clash is at that time. It goes to ${Words.time(placed.at!!)} instead." else "$clash is at that time, and nothing else is free that day.", 15.5f, Weight.SEMI, Colors.RED).box(Colors.ROSE, 14).pad(14, 12), 10)
            if (own != null) c.add(second("Do both in the session at ${Words.time(own.at!!)}") { app.change("Two classes ${whenOf(app, own)}") { st -> Actions.skip(st, s, own).let { Actions.classesIn(it, own, it.classesIn(own.slot) + 1) } } }, 10)
            c.add(effect(app, a), 12)
            c.add(main("Save") { app.change("${s.goal.spec.name} moved") { after(it) } }, 14)
            c.add(second("Cancel") { app.closeSheet() }, 8)
            c
        }
        draw()
    }

    // ---- something came up ----

    fun cameUp(app: MainActivity, date: LocalDate) = open(app) {
        val day = maxOf(date, app.today())
        column(title("What came up?"),
            big(Icon.PLUS, "A course got more classes", "They come at its end, and its finish date moves", Colors.PALE, Colors.INK) { extraClasses(app, null) }.top(14),
            big(Icon.TODAY, "Something at a certain time", "The day makes room for it", Colors.PALE, Colors.INK) { event(app, null, day) }.top(10),
            big(Icon.YES, "Something small to do", "It has no time, and stays on the list until it is done", Colors.PALE, Colors.INK) { todo(app, null, day) }.top(10),
            big(Icon.NO, "No study on ${if (day == app.today()) "this day" else "${Words.day(day.dayOfWeek)} ${Words.date(day)}"}", "Make it a day off", Colors.PALE, Colors.INK) { dayOff(app, day) }.top(10),
            app.state.settings.holiday(day).let { h ->
                if (h != null) big(Icon.BACK, "It is no holiday for me", "Have a normal ${Words.dayLong(day.dayOfWeek)} on ${h.name}", Colors.PALE, Colors.INK) { notHoliday(app, h) }
                else big(Icon.WEEK, "It is a holiday", "The day follows your ${Words.dayLong(app.state.settings.holidayAs)}", Colors.PALE, Colors.INK) { holiday(app, day) }
            }.top(10),
            second("Cancel") { app.closeSheet() }.top(12))
    }

    fun extraClasses(app: MainActivity, goal: Goal?) {
        val goals = app.state.goals.filter { it.active && !it.isHabit }
        if (goals.isEmpty()) { app.toast("Add a goal with sessions first."); return }
        var g = goal ?: goals.first()
        var n = 1
        fun draw(): Unit = open(app) {
            val c = column(title("Extra sessions"), text("How many more sessions does ${g.spec.name} have now?"), gap = 4)
            if (goal == null && goals.size > 1) for (x in goals) c.add(row(dot(Colors.of(x, app.state.goals).dot), text(x.spec.name, 16f, Weight.BOLD).grow()).box(if (x.id == g.id) Colors.CREAM else Colors.CARD, 14, if (x.id == g.id) Colors.INK else Colors.LINE).pad(14, 12).tap(x.spec.name) { g = x; draw() }.apply { isSelected = x.id == g.id }, if (x == goals.first()) 12 else 6)
            c.add(stepper("Extra", n, -99..99, show = { if (it > 0) "+$it" else "$it" }) { n = it; draw() }, 12)
            c.add(effect(app, Actions.addSessions(app.state, g.id, n)), 12)
            c.add(main("Save") { app.change(if (n == 0) null else "${g.spec.name} has ${Words.count(kotlin.math.abs(n), if (n > 0) "more session" else "fewer session")}") { Actions.addSessions(it, g.id, n) } }, 14)
            c.add(second("Cancel") { app.closeSheet() }, 8)
            c
        }
        draw()
    }

    fun todo(app: MainActivity, old: Todo?, on: LocalDate = app.today()) {
        var text = old?.text ?: ""
        var date = maxOf(old?.date ?: on, app.today())
        fun draw(): Unit = open(app) {
            val box = field("For example, call the dentist", text) { text = it }
            column(title(if (old == null) "Something to do" else "Change it"), box.top(12),
                setting("Day", if (date == app.today()) "Today" else Words.dateLong(date)) { pickDate(date, app.today()) { date = it; draw() } }.top(10),
                main("Save") { if (text.isBlank()) app.toast("Type what it is first.") else app.change(if (old == null) "Added" else "Changed") { if (old == null) Actions.addTodo(it, text, date) else Actions.editTodo(it, old.id, text, date) } }.top(14),
                if (old != null) second("Remove it") { app.change("Removed") { Actions.removeTodo(it, old.id) } } else null, second("Cancel") { app.closeSheet() }, gap = 8)
        }
        draw()
    }

    fun event(app: MainActivity, old: Event?, on: LocalDate = old?.date ?: app.today()) {
        var name = old?.name ?: ""
        var date = on
        var from = old?.from ?: (18 * 60)
        var to = old?.to ?: (19 * 60)
        fun base(s: AppState) = if (old == null) s else Actions.removeEvent(s, old.id)
        fun draw(): Unit = open(app) {
            val box = field("What is it? For example, doctor", name)
            fun keep() { name = box.text.toString().trim() }
            val after = Actions.addEvent(base(app.state), name, date, from, to)
            val p = Planner(after, app.today())
            val moved = p.sessionsOn(date).filter { it.status == null && it.shiftedFor != null }
            val c = column(title(if (old == null) "Something came up" else "Change it"), box.top(12))
            c.add(setting("Day", "${Words.day(date.dayOfWeek)} ${Words.date(date)}") { keep(); pickDate(date, app.today()) { date = it; draw() } }, 8)
            c.add(setting("From", Words.time(from)) { keep(); pickTime(from) { val len = Math.floorMod(to - from, 1440); from = it; to = (it + len) % 1440; draw() } }, 8)
            c.add(setting("To", Words.time(to)) { keep(); pickTime(to) { if (it != from) to = it; draw() } }, 8)
            for (m in moved) c.add(text(m.at?.let { "${m.goal.spec.name} moves to ${Words.time(it)} that day." } ?: "${m.goal.spec.name} doesn’t fit that day any more.", 15.5f, Weight.SEMI), 10)
            c.add(effect(app, after), 12)
            c.add(main("Save") { keep(); app.change("The day has made room") { Actions.addEvent(base(it), name, date, from, to) } }, 14)
            if (old != null) c.add(second("Remove it") { app.change("${old.name} removed") { base(it) } }, 8)
            c.add(second("Cancel") { app.closeSheet() }, 8)
            c
        }
        draw()
    }

    private fun dayOff(app: MainActivity, date: LocalDate) = open(app) {
        column(title("${Words.dateLong(date)} off"), text("The sessions of that day move to the end."), effect(app, Actions.dayOff(app.state, date, true)).top(12),
            main("Take the day off") { app.change("Day off set") { Actions.dayOff(it, date, true) } }.top(14), second("Cancel") { app.closeSheet() }.top(8), gap = 4)
    }

    private fun weekend(d: LocalDate) = d.dayOfWeek >= DayOfWeek.SATURDAY

    /** Makes a day a holiday: it gets the hours and sessions of the weekend. */
    fun holiday(app: MainActivity, date: LocalDate) = open(app) {
        val box = field("A name, if you like", "")
        val as1 = Words.dayLong(app.state.settings.holidayAs)
        column(title("${Words.dateLong(date)}, a holiday"), text(if (weekend(date)) "It is on your weekend already, so your sessions stay as they are." else "The day gets the hours and sessions of your $as1. The usual ones go to their next day, and that doesn’t count as late."),
            box.top(12), effect(app, Actions.makeHoliday(app.state, date, "", app.today())).top(12),
            main("Make it a holiday") { val n = box.text.toString(); app.change("${Words.date(date)} is a holiday") { Actions.makeHoliday(it, date, n, app.today()) } }.top(14), second("Cancel") { app.closeSheet() }.top(8), gap = 4)
    }

    fun notHoliday(app: MainActivity, h: Holiday) = open(app) {
        column(title(h.name), text(if (weekend(h.date)) "It is on your weekend, so your sessions stay as they are." else "${Words.dateLong(h.date)} becomes a normal ${Words.dayLong(h.date.dayOfWeek)} again, with your usual hours and sessions."),
            effect(app, Actions.notHoliday(app.state, h.date, app.today())).top(12),
            main("Take the holiday out") { app.change("${Words.date(h.date)} is no holiday") { Actions.notHoliday(it, h.date, app.today()) } }.top(14), second("Cancel") { app.closeSheet() }.top(8), gap = 4)
    }

    // ---- changing a goal ----

    private fun edit(app: MainActivity, title: String, done: String, make: (AppState) -> AppState?, input: Ui.(redraw: () -> Unit) -> View) {
        val change = { s: AppState -> make(s)?.let { Actions.followEdits(s, it, app.today()) } }
        fun draw(): Unit = open(app) {
            val after = change(app.state)
            column(title(title), input { draw() }.top(14), after?.let { effect(app, it).top(12) }, main("Save") { val a = change(app.state); if (a == null) app.toast("Choose something first.") else app.change(done) { a } }.top(14), second("Cancel") { app.closeSheet() }.top(8))
        }
        draw()
    }

    fun days(app: MainActivity, g: Goal) {
        var days = g.days
        edit(app, "Days for ${g.spec.name}", "Days changed", { s -> if (days.isEmpty()) null else Actions.editGoal(s, g.id, Field.DAYS) { it.copy(days = days, perWeek = null, atByDay = it.atByDay.filterKeys { d -> d in days }, at = it.at ?: if (it.atByDay.isEmpty()) null else it.atByDay.values.first()) } }) { redraw -> dayPicker(days) { days = it; redraw() } }
    }

    fun time(app: MainActivity, g: Goal) {
        var at = g.spec.at ?: g.spec.atByDay.values.firstOrNull()
        var part = g.spec.part
        edit(app, "Time for ${g.spec.name}", "Time changed", { s -> Actions.editGoal(s, g.id, Field.TIME) { it.copy(at = at, atByDay = emptyMap(), part = part) } }) { redraw ->
            column(
                choice(listOf(true to "At a set time", false to "The app picks"), at != null) { at = if (it) 18 * 60 else null; redraw() },
                at?.let { t -> setting("Starts at", Words.time(t)) { pickTime(t) { at = it; redraw() } } }
                    ?: choice(listOf(DayPart.MORNING to "Morning", DayPart.AFTERNOON to "Noon", DayPart.EVENING to "Evening", DayPart.ANY to "Any"), part) { part = it; redraw() }, gap = 10)
        }
    }

    fun length(app: MainActivity, g: Goal) {
        var n = g.length
        edit(app, "Length of a session", "Length changed", { s -> Actions.editGoal(s, g.id, Field.LENGTH) { it.copy(length = n) } }) { redraw -> stepper("Length", n, 5..480, if (n < 30) 5 else 15, Words::length) { n = it; redraw() } }
    }

    fun milestone(app: MainActivity, g: Goal) = open(app) {
        val box = field("For example, ready for the exam", g.spec.milestone ?: "")
        val names = app.state.goals.mapNotNull { it.spec.milestone }.distinct()
        column(title("Needed for"), text("Goals needed for the same thing share one date."), box.top(12), *names.map { n -> second(n) { box.setText(n) }.top(8) }.toTypedArray(),
            main("Save") { val v = box.text.toString().trim().ifEmpty { null }; app.change("Saved") { s -> Actions.editGoal(s, g.id, Field.MILESTONE) { it.copy(milestone = v) } } }.top(14), second("Cancel") { app.closeSheet() }.top(8))
    }

    fun backup(app: MainActivity, g: Goal) {
        var len = g.spec.backup?.length ?: 15
        var at = g.spec.backup?.at ?: (21 * 60)
        edit(app, "On a bad day", "Backup plan saved", { s -> Actions.editGoal(s, g.id, Field.BACKUP) { it.copy(backup = Backup("${Words.length(len)} at ${Words.time(at)}", len, at)) } }) { redraw ->
            column(text("If I can’t do ${g.spec.name}, then I do"), stepper("Length", len, 5..120, 5, Words::length) { len = it; redraw() }, setting("At", Words.time(at)) { pickTime(at) { at = it; redraw() } },
                note("It keeps the habit going. The full session still has to be done, so the finish date stays honest."), gap = 10)
        }
    }

    // ---- fixed hours ----

    fun block(app: MainActivity, index: Int?) {
        val old = index?.let { app.state.settings.fixed.getOrNull(it) }
        var name = old?.name ?: ""
        var days = old?.days ?: java.time.DayOfWeek.entries.take(5).toSet()
        var from = old?.from ?: (10 * 60)
        var to = old?.to ?: (18 * 60)
        fun save(s: AppState, b: FixedBlock?): AppState {
            val l = s.settings.fixed.toMutableList()
            if (index != null && old != null) { if (b == null) l.removeAt(index) else l[index] = b } else if (b != null) l += b
            return s.copy(settings = s.settings.copy(fixed = l))
        }
        fun draw(): Unit = open(app) {
            val box = field("Name, like office", name)
            fun keep() { name = box.text.toString().trim() }
            val after = if (days.isEmpty()) null else save(app.state, FixedBlock(name, days, from, to))
            val c = column(title(if (old == null) "Add fixed hours" else old.name), box.top(12), dayPicker(days) { keep(); days = it; draw() }.top(10))
            c.add(setting("From", Words.time(from)) { keep(); pickTime(from) { if (it != to) from = it; draw() } }, 10)
            c.add(setting("To", Words.time(to)) { keep(); pickTime(to) { if (it != from) to = it; draw() } }, 8)
            if (app.state.setUp && after != null) c.add(effect(app, after), 12)
            c.add(main("Save") { keep(); if (days.isEmpty()) app.toast("Choose at least one day.") else app.change(null) { save(it, FixedBlock(name.ifEmpty { "Busy" }, days, from, to)) } }, 14)
            if (old != null) c.add(second("Remove") { app.change("${old.name} removed") { save(it, null) } }, 8)
            c.add(second("Cancel") { app.closeSheet() }, 8)
            c
        }
        draw()
    }
}
