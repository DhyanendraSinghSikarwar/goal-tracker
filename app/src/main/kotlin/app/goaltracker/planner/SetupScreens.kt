package app.goaltracker.planner

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.goaltracker.core.Actions
import app.goaltracker.core.Answers
import app.goaltracker.core.AppState
import app.goaltracker.core.Cards
import app.goaltracker.core.GitHubLink
import app.goaltracker.core.GoalKind
import app.goaltracker.core.Need
import app.goaltracker.core.ParsedPlan
import app.goaltracker.core.PlanChange
import app.goaltracker.core.PlanParser
import app.goaltracker.core.Planner
import app.goaltracker.core.Range
import app.goaltracker.core.Settings
import app.goaltracker.core.SourceKind
import app.goaltracker.core.Words
import java.time.DayOfWeek
import java.time.LocalDate

/** The frame most screens share: a title, a body that scrolls, and buttons that stay in sight. */
fun Ui.frame(title: String, sub: String? = null, body: View, foot: View? = null, back: (() -> Unit)? = null, corner: View? = null): View {
    val head = row(
        back?.let { b -> FrameLayout(context).apply { addView(icon(Icon.BACK), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).also { it.marginStart = -dp(10) } }.tap("Back", b) },
        column(title(title), sub?.let { text(it, 15f, color = Colors.MUTED) }, gap = 2).grow(), corner, gap = 4,
    )
    val inner = column(head, body, gap = 14).pad(20, 14)
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Colors.PAPER)
        addView(scroll(inner), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        foot?.let { addView(column(it).pad(20, 12), LinearLayout.LayoutParams(MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)) }
    }
}

class StartScreen(app: MainActivity) : Screen(app) {
    override fun build(): View = ui.run {
        val adding = state.setUp
        frame(if (adding) "Add a plan" else "No plan yet", if (adding) "Your other plans stay as they are." else "Add one, and the app builds your day around it.", column(
            if (adding) null else prompt(adding),
            if (adding) null else own(),
            option(Icon.UPLOAD, "Upload a file", "An MD file from your phone") { app.pickPlan() },
            option(Icon.CLOUD, "Read it from GitHub", "A link to any public repo, no login") { app.show(GitHubScreen(app)) },
            option(Icon.PASTE, "Paste the text", "Copy a plan and paste it here") { app.show(PasteScreen(app, "")) },
            if (adding) prompt(adding) else null,
            if (adding) own() else null,
            option(Icon.PAGE, "Start from the template", "Change it to your own goals and hours") { app.show(PasteScreen(app, app.asset("template.md"))) },
            if (adding) null else space(8),
            if (adding) null else text("I have a backup file", 15f, Weight.BOLD, center = true).pad(8, 12).tap { app.pickBackup() },
            if (adding) null else text("Help", 15f, Weight.BOLD, center = true).pad(8, 12).tap { app.show(HelpScreen(app)) },
            gap = 10,
        ), back = if (adding) app::back else null)
    }

    /** Without a file yet, this is where to begin. */
    private fun prompt(adding: Boolean) = option(Icon.CHAT, "Get the prompt to make a schedule", "Claude or another assistant asks about your goals and writes the file") { Sheets.assistant(app, adding) }

    private fun own() = option(Icon.PLUS, "Add one goal", "Type its name, days and time. No file needed") { app.show(GoalForm(app)) }

    private fun option(icon: Icon, name: String, sub: String, action: () -> Unit) = ui.run {
        val badge = FrameLayout(context).apply { background = shape(Colors.ACCENT, 12); addView(icon(icon), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)) }
        row(badge, column(text(name, 17f, Weight.BOLD), note(sub)).grow(), gap = 14).box(Colors.PALE, 18).pad(14, 14).tap("$name. $sub", action)
    }
}

/** A plan that was read but isn't used yet. */
class Draft(val name: String, val source: SourceKind, val url: String?, val text: String, val parsed: ParsedPlan, val replaces: Int?) {
    val answers = HashMap<String, Answers>()

    /** Off when the person wants to keep the hours that are in the app. */
    var useDay = true

    /** Goals with a new name that the person wants to start from zero. */
    val startOver = HashSet<String>()

    fun renamed(state: AppState): Map<String, Int> = replaces?.let { Actions.renames(state, it, parsed) }.orEmpty()

    fun apply(state: AppState, today: LocalDate): AppState = Actions.usePlan(state, today, name, source, url, parsed, answers, replaces, useDay, renamed(state) - startOver)

    companion object {
        /** Plans in use. One from an unfinished first set-up isn't yet. */
        private fun known(app: MainActivity) = if (app.state.setUp) app.state.plans else emptyList()

        /** Phones name a second download "plan (1).md". It is still the same plan. */
        private fun plain(name: String) = name.replace(Regex("""\s*\(\d+\)(?=\.[^.]*$|$)"""), "").trim().lowercase()

        /** A file with the name of an uploaded plan is a new version of it. So is any file that was picked for the plan [of]. */
        fun file(app: MainActivity, name: String, text: String, of: Int? = null): Draft {
            val old = known(app).firstOrNull { it.id == of } ?: known(app).firstOrNull { (it.source == SourceKind.FILE || it.source == SourceKind.PASTED) && plain(it.name) == plain(name) }
            return Draft(old?.name ?: name, old?.source ?: SourceKind.FILE, null, text, PlanParser(LocalDate.now()).parse(text), old?.id)
        }

        fun pasted(app: MainActivity, text: String): Draft {
            val p = PlanParser(LocalDate.now()).parse(text)
            val name = p.title.ifEmpty { p.goals.firstOrNull()?.name ?: "My plan" }
            val old = known(app).firstOrNull { (it.source == SourceKind.FILE || it.source == SourceKind.PASTED) && it.name == name }
            return Draft(name, SourceKind.PASTED, null, text, p, old?.id)
        }

        fun github(app: MainActivity, name: String, url: String, text: String): Draft =
            Draft(name, SourceKind.GITHUB, url, text, PlanParser(LocalDate.now()).parse(text), known(app).firstOrNull { it.url == url }?.id)

/** The ready prompt for an assistant: the first one makes a schedule, the second one changes it. */
        fun prompt(app: MainActivity, change: Boolean): String = PROMPT.findAll(app.asset("CREATE_SCHEDULE_PROMPT.md")).map { it.groupValues[1].trim() }.toList()[if (change) 1 else 0]

        private val PROMPT = Regex("````text\n(.*?)````", RegexOption.DOT_MATCHES_ALL)
    }
}

class PasteScreen(app: MainActivity, var text: String, private val cards: Boolean = false) : Screen(app) {
    override fun build(): View = ui.run {
        val box = field("# Online course\nSessions: 30\nLength: 2 hours\nDays: Tue, Thu, Sat", text, 14) { text = it }.apply { textSize = 15f }
        frame(if (cards) "Paste your cards" else "Paste a plan", "Change anything you like before you use it.", box, column(
            if (cards) main("Read these cards") { app.show(CardsCheckScreen(app, null, text)) }
            else main("Read this plan") { if (text.isBlank()) app.toast("Paste a plan first.") else CheckScreen.open(app, Draft.pasted(app, text)) },
            second("Save it as a file") { app.saveFile(if (cards) "my-cards.md" else "my-plan.md", "text/markdown", text) }, gap = 8,
        ), app::back)
    }
}

class GitHubScreen(app: MainActivity, private var link: String = "") : Screen(app) {
    private class Found(val path: String, val text: String?, val goals: Int)
    private var found: List<Found>? = null
    private var others = 0
    private var busy = false
    private var error: String? = null
    private var parsed: GitHubLink? = null

    override fun build(): View = ui.run {
        val box = field("github.com/name/repo", link, type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) { link = it }
        val list = found
        val body = column(note("Paste the link to a public repo, a folder or one file."), box, gap = 8).apply {
            error?.let { add(text(it, 15f, color = Colors.RED).box(Colors.ROSE, 14).pad(14, 12), 12) }
            if (busy) add(text("Reading from GitHub…", 16f, Weight.SEMI), 16)
            if (list != null && !busy) {
                val plans = list.filter { it.goals > 0 }
                add(heading(if (plans.isEmpty()) "No plan files here yet" else "${Words.count(plans.size, "file")} found"), 18)
                if (plans.isEmpty()) {
                    add(note("${Words.count(list.size + others, "MD file")} in this place, but none lists goals the way the app reads them. Claude can turn one into a plan file: copy the prompt and send it with your file."), 6)
                    add(second("Get the prompt to make a schedule") { Sheets.assistant(app, false) }, 10)
                }
                for (f in plans) add(row(column(text(f.path.substringAfterLast('/'), 17f, Weight.BOLD), note(listOfNotNull(f.path.substringBeforeLast('/', "").ifEmpty { null }, Words.count(f.goals, if (Cards.isCards(f.text.orEmpty())) "flashcard" else "goal")).joinToString(" · "))).grow(), pill("Use", Colors.ACCENT))
                    .box(Colors.PALE, 16).pad(14, 12).tap("Use ${f.path}") { use(f) }, 8)
                if (others > 0) add(note("I looked at the first ${list.size} files. Paste a link to a folder or a file to reach the other $others."), 10)
            }
            add(column(text("Read only", 15f, Weight.BOLD), note("The app needs no login and never changes anything on GitHub. When the plan changes there, tap Refresh to read it again."), gap = 2).box(Colors.PALE, 16).pad(14, 12), 18)
        }
        frame("Read from GitHub", null, body, main(if (busy) "Reading…" else "Find plans") { if (!busy) find() }, app::back)
    }

    private fun find() {
        val l = GitHubLink.parse(link.trim())
        found = null; parsed = l
        if (l == null) { error = "This isn’t a GitHub link. It should look like github.com/name/repo."; app.refresh(); return }
        error = null; busy = true; app.hideKeyboard(); app.refresh()
        app.background({
            if (l.isFile) { val t = GitHub.read(l); listOf(Found(l.path, t, count(t))) to 0 } else {
                val all = GitHub.list(l).sortedBy { it.count { c -> c == '/' } }
                all.take(LOOK_AT).map { p -> val t = GitHub.read(l, p); Found(p, t, count(t)) } to maxOf(0, all.size - LOOK_AT)
            }
        }) { r ->
            busy = false
            r.onSuccess { (f, more) -> found = f; others = more; if (l.isFile && f.single().goals > 0) use(f.single()) }.onFailure { error = it.message }
            if (app.current === this) app.refresh()
        }
    }

    private fun count(text: String) = if (Cards.isCards(text)) Cards.parse(text).cards.size else PlanParser(LocalDate.now()).parse(text).goals.size

    private fun use(f: Found) { val l = parsed ?: return; CheckScreen.open(app, Draft.github(app, f.path.substringAfterLast('/'), l.rawUrl(f.path), f.text ?: return)) }

    companion object { private const val LOOK_AT = 40 }
}

/** Shows what a plan holds, asks for what is missing, and for a plan that is already in use shows what would change. */
class CheckScreen(app: MainActivity, private val draft: Draft) : Screen(app) {
    override fun build(): View = if (draft.replaces != null) changes() else fresh()

    /** Before the first day is built, going back and reading the same plan again must not add it twice. */
    private fun base(): AppState {
        if (state.setUp) return state
        val plans = state.plans.filter { it.name != draft.name || it.source != draft.source || it.url != draft.url }
        return state.copy(plans = plans, goals = state.goals.filter { g -> plans.any { it.id == g.planId } })
    }

    private fun open(): List<Pair<String, Need>> = draft.parsed.goals.flatMap { g ->
        val a = draft.answers[g.key] ?: Answers()
        g.missing.filter { n -> when (n) { Need.SESSIONS -> a.total == null; Need.LENGTH -> a.length == null; Need.DAYS -> a.days.isNullOrEmpty() } }.map { g.name to it }
    }

    private fun fresh(): View = ui.run {
        val base = base()
        val after = draft.apply(base, today)
        val p = Planner(after, today)
        val mine = after.goals.filter { it.planId !in base.plans.map { x -> x.id } }
        val body = column().apply {
            for (g in mine) {
                val tone = Colors.of(g, after.goals)
                val raw = draft.parsed.goals.first { it.key == g.spec.key }
                val f = p.forecast(g)
                val waiting = raw.missing.any { n -> open().any { it.first == raw.name && it.second == n } }
                val facts = listOfNotNull(if (g.isHabit) null else g.spec.total?.let { Words.count(it, "session") }, g.spec.length?.let(Words::length), g.spec.days?.let(Words::days), Words.timeOf(g.spec)).joinToString(" · ")
                val right = when { waiting -> pill("Needs you", Colors.ROSE, Colors.RED); g.isHabit -> note("habit"); else -> column(note("finish").apply { gravity = Gravity.END }, text(f.onSchedule?.let { Words.dateYear(it, today) } ?: "no room", 17f, Weight.BOLD).apply { gravity = Gravity.END }) }
                right.layoutParams = LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
                val card = column(row(dot(tone.dot), column(text(g.spec.name, 17f, Weight.BOLD), note(facts)).grow(), right)).box(Colors.CARD, 18, Colors.LINE).pad(14, 14)
                val a = draft.answers[raw.key] ?: Answers()
                fun save(x: Answers) { draft.answers[raw.key] = x }
                if (Need.SESSIONS in raw.missing) card.add(stepper("How many sessions?", a.total ?: 0, 0..999, show = { if (it == 0) "?" else "$it" }) { n -> save((draft.answers[raw.key] ?: Answers()).copy(total = n.takeIf { it > 0 })); app.refresh() }, 10)
                if (Need.LENGTH in raw.missing) card.add(stepper("How long is one?", a.length ?: 0, 0..480, 15, { if (it == 0) "?" else Words.length(it) }) { n -> save((draft.answers[raw.key] ?: Answers()).copy(length = n.takeIf { it > 0 })); app.refresh() }, 10)
                if (Need.DAYS in raw.missing) { card.add(text("On which days?", 16f, Weight.BOLD), 10); card.add(dayPicker(a.days.orEmpty()) { d -> save((draft.answers[raw.key] ?: Answers()).copy(days = d)); app.refresh() }, 6) }
                if (raw.kind == GoalKind.COURSE && g.spec.total != null) card.add(stepper("Done so far", g.spec.doneAlready.size, 0..g.spec.total!!) { n -> save((draft.answers[raw.key] ?: Answers()).copy(doneSoFar = n)); app.refresh() }, 10)
                if (!waiting && !g.isHabit && f.onSchedule == null && !f.finished) card.add(note("Your fixed hours leave no room for this on ${Words.days(g.days)}. You can change either one later."), 8)
                add(card, 10)
            }
            problems()?.let { add(it, 14) }
            if (draft.parsed.day != null) add(note("The file also has your hours. You check them on the next screen."), 12)
        }
        val left = open()
        frame("Check your goals", draft.name, body, column(
            main(if (left.isEmpty()) "Looks right" else "Fill in ${Words.count(left.size, "answer")} first") {
                if (left.isNotEmpty()) app.toast("${left.first().first} still needs ${when (left.first().second) { Need.SESSIONS -> "its number of sessions"; Need.LENGTH -> "a length"; Need.DAYS -> "its days" }}.")
                else {
                    val adding = state.setUp
                    Store.set(app, draft.apply(base(), today))
                    if (adding) app.reset(TodayScreen(app)) // the plan is in now, so Back leads to the day
                    app.show(HoursScreen(app, true))
                }
            }), app::back)
    }

    private fun problems(): View? = draft.parsed.problems.takeIf { it.isNotEmpty() }?.let { l ->
        ui.run { column(text("Lines I couldn’t use", 15f, Weight.BOLD), *l.map { note("Line ${it.line}: ${it.message}") }.toTypedArray(), gap = 4).box(Colors.CREAM, 16, Colors.ACCENT).pad(14, 12) }
    }

    private fun changes(): View = ui.run {
        val id = draft.replaces!!
        val after = draft.apply(state, today)
        val list = Actions.changes(state, after, id, today)
        val hours = draft.parsed.day?.let { Actions.hourChanges(state.settings, Actions.newHours(state.settings, state.plans.first { p -> p.id == id }.day, it)) }.orEmpty()
        val same = list.isEmpty() && hours.isEmpty()
        val body = column().apply {
            if (same) add(text("Nothing changed in this plan since you last read it."))
            for (c in list) add(column(
                text(when (c.kind) { PlanChange.Kind.ADDED -> "${c.goal} is new"; PlanChange.Kind.REMOVED -> "${c.goal} is no longer in the plan"; else -> c.goal }, 18f, Weight.BOLD),
                *c.notes.map { text(it, 15.5f) }.toTypedArray(),
                if (c.kind == PlanChange.Kind.REMOVED) text("It leaves your schedule. Your marks are kept in case it returns.", 15.5f) else null,
                if (c.before != c.after && c.after != null) row(
                    column(note("finish was").apply { setTextColor(Colors.INK) }, text(c.before?.let { strike(Words.date(it)) } ?: "–", 18f, Weight.BOLD)).grow(),
                    column(note("would be").apply { setTextColor(Colors.INK); gravity = Gravity.END }, text(Words.date(c.after!!), 30f, Weight.HEAVY).apply { gravity = Gravity.END }).grow()) else null,
                gap = 6,
            ).box(Colors.ACCENT, 20).pad(16, 14), 10)
            for ((key, old) in draft.renamed(state)) {
                val was = state.goal(old)!!.spec.name
                add(toggle("Go on from $was, with its marks", key !in draft.startOver) { if (it) draft.startOver -= key else draft.startOver += key; app.refresh() }, 8)
            }
            if (hours.isNotEmpty()) {
                add(column(text("Your fixed hours", 18f, Weight.BOLD), *(if (draft.useDay) hours else listOf("The hours in the app stay as they are.")).map { text(it, 15.5f) }.toTypedArray(), gap = 6).box(Colors.PALE, 20).pad(16, 14), 10)
                add(toggle("Use the hours in this file", draft.useDay) { draft.useDay = it; app.refresh() }, 8)
            }
            if (!same) add(note("What you already marked as done stays done."), 12)
            problems()?.let { add(it, 14) }
        }
        val left = open().filter { (name, need) -> after.goals.first { it.planId == id && it.spec.name == name }.spec.missing.contains(need) }
        frame("What changed", draft.name, body, column(
            if (same) main("Done") { app.back() } else main("Use the new plan") {
                if (left.isNotEmpty()) app.toast("${left.first().first} is missing its ${when (left.first().second) { Need.SESSIONS -> "number of sessions"; Need.LENGTH -> "length"; Need.DAYS -> "days" }}. Add it to the plan file.")
                else { app.reset(GoalsScreen(app)); app.change("New plan in use") { after } }
            },
            if (same) null else second("Keep the old one") { app.back() }, gap = 8), app::back)
    }

    companion object {
        /** A file of flashcards goes to its own screen, however it came in. */
        fun open(app: MainActivity, draft: Draft) = app.show(if (Cards.isCards(draft.text)) CardsCheckScreen(app, draft.name.takeIf { draft.source != SourceKind.PASTED }, draft.text) else if (draft.parsed.goals.isEmpty()) NoGoalsScreen(app, draft) else CheckScreen(app, draft))
    }
}

class NoGoalsScreen(app: MainActivity, private val draft: Draft) : Screen(app) {
    override fun build(): View = ui.run {
        frame("No goals found", draft.name, column(
            text("The app looks for goals written like this:"),
            text("## Goal: Online course\n- Sessions: 30\n- Length: 2 hours\n- Days: Tue, Thu, Sat", 15f, Weight.SEMI, Colors.ON_INK).box(Colors.INK, 16).pad(16, 14),
            text("Claude can turn your file into a plan. Copy the prompt, send them to Claude with your file, and upload what comes back."),
            gap = 14), column(main("Get the prompt to make a schedule") { Sheets.assistant(app, false) }, second("Try another file") { app.back() }, gap = 8), app::back)
    }
}

/** Sleep, office, travel and the other hours that study stays out of. */
class HoursScreen(app: MainActivity, private val first: Boolean) : Screen(app) {
    override fun build(): View = ui.run {
        val s = state.settings
        fun set(change: (Settings) -> Settings) = app.change(null) { it.copy(settings = change(it.settings)) }
        val body = column(gap = 8).apply {
            add(setting("Sleep", "${Words.time(s.sleep.from)} to ${Words.time(s.sleep.to)}") {
                ui.pickTime(s.sleep.from) { a -> ui.pickTime(s.sleep.to) { b -> if (a != b) set { it.copy(sleep = Range(a, b)) } } }
            })
            for ((i, b) in s.fixed.withIndex()) add(setting(b.name, "${Words.days(b.days).replaceFirstChar { it.uppercase() }}\n${Words.time(b.from)} to ${Words.time(b.to)}") { Sheets.block(app, i) }, 8)
            add(second("Add fixed hours, like office or travel") { Sheets.block(app, null) }, 8)
            add(stepper("Free time a day", s.freeMinutes, 0..600, 30, { if (it == 0) "none" else Words.length(it) }) { n -> set { it.copy(freeMinutes = n) } }, 18)
            if (first) add(stepper("Alert before", s.alertMinutes, 0..60, 5, { if (it == 0) "at start" else "$it min" }) { n -> set { it.copy(alertMinutes = n) } }, 8)
            if (first) add(toggle("Ask me after each session", s.askAfter) { on -> set { it.copy(askAfter = on) } }, 8)
            add(toggle("Short tests that come back", s.shortTests) { on -> set { it.copy(shortTests = on) } }, 8)
            add(setting("Public holidays", s.calendar?.label ?: "None") { app.show(HolidaysScreen(app)) }, 18)
            add(heading("Days off"), 18)
            for (d in s.daysOff.filter { it >= today }.sorted()) add(row(text(Words.dateLong(d)).grow(), pill("Remove") { set { it.copy(daysOff = it.daysOff - d) } }).box(Colors.PALE, 14).pad(16, 4), 8)
            add(second("Add a day off") { ui.pickDate(today, today) { d -> set { it.copy(daysOff = it.daysOff + d) } } }, 8)
        }
        frame("Your fixed hours", "Study only goes into the hours that are left.", body,
            if (first) main("Build my day") {
                app.change(null) { st -> val p = Planner(st, today); st.copy(setUp = true, goals = st.goals.map { g -> if (g.isHabit || st.setUp && g.target != null) g else g.copy(target = p.forecast(g).onSchedule) }) }
                app.reset(TodayScreen(app)); app.askForAlerts()
            } else null, app::back)
    }
}
