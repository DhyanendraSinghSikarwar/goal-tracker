package app.goaltracker.planner

import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.goaltracker.core.Actions
import app.goaltracker.core.Cards
import app.goaltracker.core.Evenings
import app.goaltracker.core.Jobs
import app.goaltracker.core.Alerts
import app.goaltracker.core.CatchUp
import app.goaltracker.core.DayLayout
import app.goaltracker.core.DayStyle
import app.goaltracker.core.Forecast
import app.goaltracker.core.Goal
import app.goaltracker.core.Range
import app.goaltracker.core.Session
import app.goaltracker.core.SourceKind
import app.goaltracker.core.StateJson
import app.goaltracker.core.Status
import app.goaltracker.core.Words
import java.time.DayOfWeek
import java.time.LocalDate

/** One whole day: sleep, fixed hours, sessions and free time, in order. */
class TodayScreen(app: MainActivity, date: LocalDate = LocalDate.now()) : Screen(app) {
    var date = date
        private set
    override val tab = Icon.TODAY
    private var followsToday = date == LocalDate.now()

    // What is open in the layouts that leave things out.
    var open: String? = null
    var allSources = false
    var earlier = false
    /** Which way the day comes in: -1 from the left, 1 from the right, 0 from below. Null when it is only drawn again. */
    private var enter: Int? = 0
    private var before = emptySet<String>()
    private var done = emptySet<String>()

    /** Goes to another day, as the arrows do. */
    fun goTo(d: LocalDate) = go(java.time.temporal.ChronoUnit.DAYS.between(date, d))
    fun choose(slot: String) { open = slot; allSources = false; app.refresh() }
    /** True once, right after the person marked it. */
    fun justDone(slot: String) = slot in done && slot !in before

    override fun build(): View = ui.run {
        if (followsToday) date = today
        val sessions = planner.sessionsOn(date)
        val style = state.look.day
        val now = sessions.filter { it.status == Status.DONE || it.status == Status.SHORT }.map { it.slot }.toSet()
        before = if (enter != null) now else done
        done = now
        val body = column().apply {
            if (date == today) notices()?.let { add(it) }
            holiday()?.let { add(it, if (childCount == 0) 0 else 10) }
            for ((j, r) in Jobs.on(state, date)) add(column(text("Interview: ${j.company}", 17f, Weight.BOLD), text(listOf(r.name, j.role).filter { it.isNotEmpty() }.joinToString(", "), 15f), gap = 2).box(Colors.CREAM, 18, Colors.ACCENT).pad(16, 12).tap("Interview: ${j.company}") { app.show(JobScreen(app, j.id)) }, if (childCount == 0) 0 else 10)
            if (style == DayStyle.FULL) add(shares(sessions), if (childCount == 0) 0 else 14)
            todos()?.let { add(it, 14) }
            if (style == DayStyle.FULL) timeline(sessions).forEachIndexed { i, v -> add(v, if (i == 0) 12 else 6) }
            else {
                val rows = DayViews(this@TodayScreen, sessions).rows(style, enter != null)
                rows.forEachIndexed { i, v -> add(v, if (i == 0) (if (childCount == 0) 0 else 14) else if (style == DayStyle.SHORT) 0 else when (style) { DayStyle.CLOCK -> 14; DayStyle.LINE -> 0; DayStyle.SHORT, DayStyle.FOCUS, DayStyle.GRID -> 4; else -> 6 }) }
                enter?.let { Motion.enter(rows, it) }
            }
            val lost = sessions.filter { it.at == null && it.status == null }
            for (s in lost) add(row(dot(Colors.of(s.goal, state.goals).dot), column(text("${s.goal.spec.name} doesn’t fit today", 16f, Weight.BOLD), note(s.shiftedFor?.let { "$it takes its time, and nothing else is free. It moves to the end." } ?: "No free time is left. It moves to the end."), gap = 2).grow())
                .box(Colors.ROSE, 14).pad(14, 12).tap { Sheets.session(app, s) }, 8)
            if (sessions.isEmpty()) add(note(if (date in state.settings.daysOff) "A day off. Nothing is planned." else "No sessions on this day."), 12)
            val cards = if (date == today) Cards.due(state, today).size else 0
            val more = listOfNotNull(if (cards > 0) "${Words.count(cards, "flashcard")} for today" to { app.show(CardsScreen(app)) } else null, "Something came up" to { Sheets.cameUp(app, date) }, "Add something to do" to { Sheets.todo(app, null, date) })
            if (style == DayStyle.FULL) more.forEachIndexed { i, (label, go) -> add(second(label, go), if (i == 0) 16 else 8) }
            else add(Flow(app, 8, 8).apply { for ((label, go) in more) addView(pill(label, Colors.PALE, action = go)) }, 20)
        }
        enter = null
        val moves = row(arrow(Icon.BACK, "Day before") { go(-1) }, arrow(Icon.NEXT, "Next day") { go(1) }, gap = 0)
        moves.layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        val label = when (date) { today -> "Today"; today.plusDays(1) -> "Tomorrow"; today.minusDays(1) -> "Yesterday"; else -> Words.dayLong(date.dayOfWeek) }
        val name = state.profile.name
        frame(label, if (date == today && name.isNotEmpty()) "Hi $name, it’s ${Words.dateLong(date)}" else Words.dateLong(date), body, corner = moves)
    }

    /** Says why a weekday looks like the weekend, with the way back. */
    private fun holiday(): View? = ui.run {
        val h = state.settings.holiday(date) ?: return@run null
        val weekend = date.dayOfWeek >= DayOfWeek.SATURDAY
        row(column(text(h.name, 16f, Weight.BOLD), text(if (weekend) "A holiday on your weekend" else "A holiday, so this day follows your ${Words.dayLong(state.settings.holidayAs)}", 14.5f), gap = 2).grow(),
            if (weekend || date < today) null else pill("Change", Colors.CARD) { Sheets.notHoliday(app, h) }.fit()).box(Colors.CREAM, 16).pad(14, 10)
    }

    /** Small things without a time. A tap on the box ticks one, a tap on its words changes it. */
    private fun todos(): View? = ui.run {
        val list = state.todosOn(date, today)
        if (list.isEmpty()) return@run null
        column(heading("To do"), *list.map { t ->
            val done = t.done != null
            val box = FrameLayout(context).apply {
                background = shape(if (done) Colors.INK else Colors.CARD, 8, Colors.INK)
                if (done) addView(icon(Icon.YES, Colors.ON_INK, 16, 3f), FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
            }
            val tick = FrameLayout(context).apply { addView(box, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)); isSelected = done }
                .tap(if (done) "Not done yet: ${t.text}" else "Done: ${t.text}") { app.change(if (done) null else "Done: ${t.text}") { Actions.tickTodo(it, t.id, today) } }
            row(tick, text(if (done) strike(t.text) else t.text, 16f, color = if (done) Colors.MUTED else Colors.INK).pad(4, 12).tap("Change ${t.text}") { Sheets.todo(app, t) }.grow(), gap = 0)
        }.toTypedArray())
    }

    private fun go(days: Long) { date = date.plusDays(days); followsToday = date == today; enter = if (days < 0) -1 else 1; open = null; allSources = false; earlier = false; app.refresh(true) }

    private fun arrow(icon: Icon, label: String, action: () -> Unit) = ui.run {
        FrameLayout(context).apply { addView(icon(icon), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)) }.tap(label, action)
    }

    private fun notices(): View? = ui.run {
        val out = mutableListOf<View>()
        app.alertTrouble()?.let { t ->
            out += row(column(text(if (t == MainActivity.AlertTrouble.NOTIFICATIONS) "Alerts are off" else "Alerts may come late", 16f, Weight.BOLD), note(if (t == MainActivity.AlertTrouble.NOTIFICATIONS) "Allow notifications to hear about each session." else "Allow alarms, so they come at the right minute."), gap = 2).grow(), pill("Turn on", Colors.INK, Colors.ON_INK) { app.fixAlerts() })
                .box(Colors.CREAM, 16, Colors.ACCENT).pad(14, 10)
        }
        Updater.pending(app)?.let { r ->
            out += row(column(text("Version ${r.name} is ready", 16f, Weight.BOLD), note("Your plans and marks stay."), gap = 2).grow(), pill("Update", Colors.INK, Colors.ON_INK) { app.show(UpdateScreen(app)) }).box(Colors.CREAM, 16, Colors.ACCENT).pad(14, 10)
        }
        // Asked once. The name is only used to greet the person.
        if (YouScreen.asksName(app)) out += column(text("What should the app call you?", 16f, Weight.BOLD), note("Your name stays on this phone."), row(pill("Add my name", Colors.INK, Colors.ON_INK) { Sheets.name(app) }, pill("Skip", Colors.CARD) { YouScreen.nameAsked(app); app.refresh() }, gap = 8).top(8), gap = 2).box(Colors.CREAM, 16, Colors.ACCENT).pad(14, 12)
        if (AutoBackup.failed(app)) out += row(column(text("The backup stopped", 16f, Weight.BOLD), note("The folder can’t be reached any more."), gap = 2).grow(), pill("Fix", Colors.INK, Colors.ON_INK) { Sheets.backups(app) }).box(Colors.CREAM, 16, Colors.ACCENT).pad(14, 10)
        else if (AutoBackup.offer(app, state)) out += column(text("Keep your progress safe", 16f, Weight.BOLD), note("It is only on this phone. The app can save a copy by itself each day."), row(pill("Choose a folder", Colors.INK, Colors.ON_INK) { Sheets.backups(app) }, pill("No", Colors.CARD) { AutoBackup.noOffer(app); app.refresh() }, gap = 8).top(8), gap = 2).box(Colors.CREAM, 16, Colors.ACCENT).pad(14, 12)
        val timer = Focus.current(app)
        if (timer != null) out += row(column(text(timer.name, 16f, Weight.BOLD, Colors.ON_INK), text(if (timer.paused) "The timer is paused" else "The timer runs", 14f, color = Colors.ON_INK), gap = 2).grow(), pill("Open", Colors.ACCENT) { app.show(FocusScreen(app, timer.slot)) }).box(Colors.INK, 16).pad(14, 10)
        // The time of a session is over: ask, and keep asking until there is an answer.
        val open = planner.waiting(app.nowMinutes()).filter { it.slot != timer?.slot }
        open.firstOrNull()?.let { s ->
            val day = when (s.date) { today -> ""; today.minusDays(1) -> "Yesterday, "; else -> "${Words.day(s.date.dayOfWeek)} ${Words.date(s.date)}, " }
            val habit = s.goal.isHabit
            val part = Sheets.planned(app, s) > 1
            val pills = listOfNotNull(
                if (part) pill("This part is done", Colors.INK, Colors.ON_INK) { Sheets.done(app, s) } else null,
                if (part) pill("All of it is done", Colors.CARD) { Sheets.allDone(app, s) } else pill(if (habit) "Yes" else if (s.classes > 1) "Yes, ${Sheets.all(s)}" else "Yes, completed", Colors.INK, Colors.ON_INK) { Sheets.done(app, s) },
                if (s.classes > 1) pill("Only some", Colors.CARD) { Sheets.session(app, s) } else null,
                if (habit || part) null else pill("No, continue next time", Colors.CARD) { Sheets.part(app, s) },
                pill("It took longer", Colors.CARD) { Sheets.times(app, s) },
                pill("I missed it", Colors.CARD) { Sheets.missed(app, s) },
                if (open.size > 1) pill("${open.size - 1} more to answer", Colors.CREAM) { Sheets.unmarked(app) } else null,
            )
            out += column(text(Alerts.question(s), 17f, Weight.BOLD), text(listOfNotNull(Alerts.label(s), s.topic).joinToString(". "), 15f), note("$day${Words.time(s.at!!)} to ${Words.time(s.end!!)}").apply { setTextColor(Colors.INK) },
                open.firstOrNull { it.date < today && !it.goal.isHabit }?.let(::comesAgain)?.let { note(it).apply { setTextColor(Colors.INK) } },
                Flow(app, 8, 8).apply { pills.forEach(::addView) }.top(8), gap = 2).box(Colors.ACCENT, 18).pad(16, 14)
        }
        for (t in planner.testsDue()) {
            val g = state.goal(t.goalId) ?: continue
            out += row(column(text("Short test, 10 min", 16f, Weight.BOLD), note("${g.spec.name} ${t.number}${t.title?.let { ": $it" } ?: ""}. Say it in your own words."), gap = 2).grow(), pill("Done", Colors.CARD) { app.change("Test done") { Actions.testDone(it, t) } })
                .box(Colors.of(g, state.goals).fill, 16).pad(14, 10)
        }
        if (out.isEmpty()) null else column(*out.toTypedArray(), gap = 8)
    }

    /** Without an answer the class counts as not taken, so it is planned again. Saying yes later moves the rest back. */
    private fun comesAgain(s: Session): String? {
        val next = (0L..60L).firstNotNullOfOrNull { n -> planner.sessionsOn(today.plusDays(n)).firstOrNull { it.goal.id == s.goal.id && it.status == null && it.number != null } } ?: return null
        val on = when (next.date) { today -> "today"; today.plusDays(1) -> "tomorrow"; else -> "on ${Words.day(next.date.dayOfWeek)} ${Words.date(next.date)}" }
        val was = if (s.date == today.minusDays(1)) "yesterday" else "${Words.day(s.date.dayOfWeek)} ${Words.date(s.date)}"
        return "${s.goal.spec.name} had no answer $was, so it comes again $on. If you did it, say yes, and the rest moves back."
    }

    /** The bar over the day: how the 24 hours are used. */
    private fun shares(sessions: List<Session>): View = ui.run {
        val parts = LinkedHashMap<String, Pair<Int, Int>>()
        fun put(name: String, color: Int, min: Int) { parts[name] = color to (parts[name]?.second ?: 0) + min }
        val busy = planner.busyOn(date)
        for (b in busy) if (b.kind == DayLayout.Kind.SLEEP) put("Sleep", Colors.SLEEP_DOT, b.to - b.from)
        for (b in busy) if (b.kind != DayLayout.Kind.SLEEP) put(b.name, Colors.FIXED_DOT, b.to - b.from)
        for (s in sessions) if (s.at != null && s.status != Status.MISSED) put(s.goal.spec.name, Colors.of(s.goal, state.goals).dot, s.length)
        val used = DayLayout.merge(busy + sessions.filter { it.at != null && it.status != Status.MISSED }.map { DayLayout.Busy(it.at!!, minOf(DayLayout.DAY, it.end!!), "", DayLayout.Kind.SESSION) }).sumOf { it.to - it.from }
        val free = DayLayout.DAY - used
        if (free > 0) put("Free", Colors.VIVID, free)
        val words = parts.entries.joinToString("   ") { "${it.key} ${Words.length(it.value.second)}" }
        column(bar(parts.values.map { it.first to it.second.toFloat() }, parts.values.sumOf { it.second }.toFloat()), Flow(app, 12, 4).apply {
            for ((n, v) in parts) addView(row(dot(v.first), text("$n ${Words.length(v.second)}", 13.5f, Weight.SEMI), gap = 5))
        }, gap = 8).apply { contentDescription = words }
    }

    private class Line(val at: Int, val view: View)

    private fun timeline(sessions: List<Session>): List<View> = ui.run {
        val lines = mutableListOf<Line>()
        val busy = planner.busyOn(date)
        val sleep = busy.filter { it.kind == DayLayout.Kind.SLEEP }
        val wake = sleep.firstOrNull { it.from == 0 }?.to ?: 0
        val now = app.nowMinutes()
        val next = if (date == today) sessions.firstOrNull { it.status == null && it.at != null && it.end!! > now } else null
        for (b in busy) {
            if (b.kind == DayLayout.Kind.SLEEP && b.from == 0) continue
            val until = if (b.kind == DayLayout.Kind.SLEEP) state.settings.sleep.to else b.to
            val dark = b.kind == DayLayout.Kind.SLEEP
            val card = column(text(b.name, 16f, Weight.BOLD, if (dark) Colors.ON_SLEEP else Colors.INK), text("until ${Words.time(until)}", 13.5f, color = if (dark) Colors.ON_SLEEP else Colors.INK)).box(if (dark) Colors.SLEEP else Colors.FIXED, 14).pad(14, 9)
            val event = state.events.firstOrNull { b.kind == DayLayout.Kind.EVENT && it.name == b.name && (it.date == date || it.date.plusDays(1) == date) }
            if (event != null) card.tap("${b.name}, change") { Sheets.event(app, event) }
            lines += Line(b.from, card)
        }
        for (s in sessions) {
            val at = s.at ?: continue
            val tone = Colors.of(s.goal, state.goals)
            val missed = s.status == Status.MISSED
            val tag = DayViews.tag(s, date, today, now, s === next)?.let { (word, strong) ->
                if (missed) pill(word, Colors.RED, Colors.ON_INK) else if (strong) pill(word, Colors.INK, Colors.ON_INK) else pill(word, Colors.CARD, tone.text)
            }?.apply { layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT) }
            val name = Alerts.label(s)
            val sub = listOfNotNull(s.topic, if (s.continued) "goes on from last time" else if (s.again) "once more" else null, "until ${Words.time(s.end!!)}", s.shiftedFor?.let { "moved for $it" }, if (s.extra && s.status == null) "extra" else null).joinToString(" · ")
            val ink = if (missed) Colors.RED else tone.text
            // Every place opens right here. Without one, a single thing to practise from does, and more than one are in the session.
            val open = s.status == null
            val spots = if (!open) emptyList() else s.places.map { it.name to it.url }.ifEmpty { listOfNotNull(Alerts.where(s)?.let { it to s.sources.singleOrNull()?.url }) }
            val where = spots.map { (w, url) ->
                row(icon(if (url != null || s.places.isEmpty() && s.sources.any { it.url != null }) Icon.LINK else Icon.PAGE, ink, 16), text(w, 13.5f, Weight.SEMI, ink).grow(), gap = 6).pad(0, if (spots.size > 1) 5 else 7).also { v -> if (url != null) v.tap("Open $w") { app.openWeb(url) } }
            }
            lines += Line(at, row(column(text(name, 16f, Weight.BOLD, ink), text(sub, 13.5f, color = ink), if (s.status == null) state.note(s.goal.id, s.number)?.let { text("Note: ${it.text}", 13.5f, color = ink) } else null, *where.toTypedArray()).grow(), tag).apply {
                box(if (missed) Colors.PAPER else tone.fill, 14, if (missed) Colors.RED else if (s === next) Colors.INK else null); pad(14, 9)
                tap("$name at ${Words.time(at)}, $sub") { Sheets.session(app, s) }
            })
        }
        for ((k, g) in planner.skippedOn(date)) if (date >= today) {
            val at = (state.moves[k.slot]?.at ?: g.timeOn(state.settings.weekday(date))) ?: continue
            lines += Line(at, row(text(if (g.isHabit) "${g.spec.name} is left out" else "${g.spec.name} goes to the next session", 14.5f, color = Colors.MUTED).grow(), pill("Put it back", Colors.PALE) { app.change("${g.spec.name} is back") { Actions.putBack(it, k.slot) } }.apply { layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT) }, gap = 8)
                .box(Colors.PAPER, 14, Colors.DASHED, dashed = true).pad(14, 5))
        }
        // Free time fills the gaps of half an hour or more.
        val used = DayLayout.merge(busy + sessions.filter { it.at != null }.map { DayLayout.Busy(it.at!!, minOf(DayLayout.DAY, it.end!!), "", DayLayout.Kind.SESSION) })
        var from = wake
        for (r in used + Range(DayLayout.DAY, DayLayout.DAY)) {
            if (r.from - from >= 30) lines += Line(from, text("Free, ${Words.length(r.from - from)}", 14.5f, color = Colors.MUTED).box(Colors.PAPER, 14, Colors.DASHED, dashed = true).pad(14, 7))
            from = maxOf(from, r.to)
        }
        lines.sortedBy { it.at }.map { l ->
            LinearLayout(context).apply {
                addView(text(Words.time(l.at), 13.5f, Weight.SEMI, Colors.MUTED).apply { setPadding(0, dp(10), 0, 0) }, LinearLayout.LayoutParams(dp(72), WRAP_CONTENT))
                addView(l.view, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
        }
    }
}

/** Puts children next to each other and starts a new line when they don't fit. */
class Flow(app: MainActivity, private val h: Int, private val v: Int) : android.view.ViewGroup(app) {
    private val d = app.resources.displayMetrics.density
    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws)
        setMeasuredDimension(w, arrange(w, false))
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { arrange(r - l, true) }
    private fun arrange(w: Int, place: Boolean): Int {
        var x = 0; var y = 0; var line = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (!place) c.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (x > 0 && x + c.measuredWidth > w) { x = 0; y += line + (v * d).toInt(); line = 0 }
            if (place) c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
            x += c.measuredWidth + (h * d).toInt(); line = maxOf(line, c.measuredHeight)
        }
        return y + line
    }
}

class WeekScreen(app: MainActivity, private var monday: LocalDate = app.state.settings.weekOf(LocalDate.now())) : Screen(app) {
    override val tab = Icon.WEEK

    override fun build(): View = ui.run {
        val end = monday.plusDays(6)
        val body = column().apply {
            add(MonthScreen.choice(app, false, monday))
            for (n in 0L..6L) {
                val d = monday.plusDays(n)
                val chips = Flow(app, 6, 6)
                for (e in state.events.filter { it.date == d }) chips.addView(chip("${e.name} ${Words.time(e.from)}", Colors.FIXED, Colors.INK, null))
                for (t in state.todosOn(d, today).filter { it.done == null }) chips.addView(chip("To do: ${t.text}", Colors.CARD, Colors.INK, Colors.LINE).apply { tap("To do: ${t.text}, ${Words.dateLong(d)}") { Sheets.todo(app, t) } })
                for (s in planner.sessionsOn(d)) {
                    val tone = Colors.of(s.goal, state.goals)
                    val time = s.at?.let { " ${Words.time(it)}" } ?: ""
                    val (label, fill, ink, edge) = when {
                        s.status == Status.MISSED -> Chip(strike(s.goal.spec.name), Colors.CARD, Colors.RED, Colors.RED)
                        s.status == Status.DONE -> Chip("✓ ${s.goal.spec.name}", tone.fill, tone.text, null)
                        s.status == Status.PART -> Chip("${s.goal.spec.name}, not finished", tone.fill, tone.text, null)
                        s.at == null -> Chip("${s.goal.spec.name}, no room", Colors.ROSE, Colors.RED, null)
                        s.classes > 1 -> Chip("${s.goal.spec.name} ×${s.classes}$time", tone.fill, tone.text, null)
                        s.extra -> Chip("${s.goal.spec.name}$time", tone.fill, tone.text, Colors.INK)
                        else -> Chip("${s.goal.spec.name}$time", tone.fill, tone.text, null)
                    }
                    chips.addView(chip(label, fill, ink, edge).apply { tap("${s.goal.spec.name}$time, ${Words.dateLong(d)}") { Sheets.session(app, s) } })
                }
                if (chips.childCount == 0) chips.addView(note(if (d in state.settings.daysOff) "Day off" else "Free").pad(0, 6))
                val name = column(text(Words.day(d.dayOfWeek), 14f, Weight.BOLD), text("${d.dayOfMonth}", 20f, Weight.HEAVY)).apply { layoutParams = LinearLayout.LayoutParams((dp(44) * resources.configuration.fontScale.coerceAtLeast(1f)).toInt(), WRAP_CONTENT); if (d == today) { box(Colors.ACCENT, 12); pad(7, 4) } else pad(7, 4) }
                    .tap("Open ${Words.dateLong(d)}") { app.reset(TodayScreen(app, d)) }
                val holiday = state.settings.holiday(d)?.let { note(it.name).pad(0, 2) }
                add(row(name, (if (holiday == null) chips else column(chips, holiday)).grow(), gap = 10).apply { gravity = Gravity.TOP }.pad(0, 9)); add(line())
            }
            if (planner.state.extras.any { it.date in monday..end }) add(note("A black outline marks a session that was added to catch up."), 10)
        }
        val moves = row(arrow(Icon.BACK, "Week before") { monday = monday.minusDays(7); app.refresh(true) }, arrow(Icon.NEXT, "Next week") { monday = monday.plusDays(7); app.refresh(true) }, gap = 0)
        moves.layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        frame(if (monday == state.settings.weekOf(today)) "This week" else "Week", "${Words.date(monday)} to ${Words.date(end)}", body, corner = moves)
    }

    private data class Chip(val label: CharSequence, val fill: Int, val ink: Int, val edge: Int?)

    private fun chip(label: CharSequence, fill: Int, ink: Int, edge: Int?) = ui.run { text(label, 14f, Weight.SEMI, ink).apply { box(fill, 10, edge); pad(10, 7) } }

    private fun arrow(icon: Icon, label: String, action: () -> Unit) = ui.run {
        FrameLayout(context).apply { addView(icon(icon), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)) }.tap(label, action)
    }
}

/** A month at a glance: a dot for each session. A tap opens the day. */
class MonthScreen(app: MainActivity, private var first: LocalDate) : Screen(app) {
    override val tab = Icon.WEEK

    override fun build(): View = ui.run {
        val start = state.settings.weekOf(first)
        val next = first.plusMonths(1)
        val body = column().apply {
            add(choice(app, true, if (today >= first && today < next) today else first))
            add(LinearLayout(context).apply { for (n in 0L..6L) addView(text(Words.day(start.plusDays(n).dayOfWeek), 13f, Weight.SEMI, Colors.MUTED, center = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }, 14)
            var d = start
            while (d < next) {
                add(LinearLayout(context).apply { repeat(7) { addView(cell(d), LinearLayout.LayoutParams(0, dp(62), 1f)); d = d.plusDays(1) } }, 4)
            }
            val ends = state.goals.filter { it.active && !it.isHabit }.map(planner::forecast).filter { f -> !f.finished && f.onSchedule?.let { it >= first && it < next } == true }.sortedBy { it.onSchedule }
            val events = state.events.filter { it.date >= first && it.date < next }.sortedBy { it.date }
            if (ends.isNotEmpty()) { add(heading("Finishes this month"), 18); for (f in ends) add(line(f.goal.spec.name, f.onSchedule!!, Colors.of(f.goal, state.goals).dot), 8) }
            val holidays = state.settings.holidays(first, next.minusDays(1))
            if (holidays.isNotEmpty()) { add(heading("Holidays"), 18); for (h in holidays) add(line(h.name, h.date, Colors.LINE), 8) }
            if (events.isNotEmpty()) { add(heading("Also in this month"), 18); for (e in events) add(line(e.name, e.date, Colors.FIXED_DOT), 8) }
        }
        val moves = row(arrow(Icon.BACK, "Month before") { first = first.minusMonths(1); app.refresh(true) }, arrow(Icon.NEXT, "Next month") { first = first.plusMonths(1); app.refresh(true) }, gap = 0)
        moves.layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        frame("${Words.month(first)} ${first.year}", "Tap a day to open it", body, corner = moves)
    }

    private fun line(name: String, on: LocalDate, color: Int) = ui.run {
        row(dot(color), text(name, 16f, Weight.BOLD).grow(), text(Words.date(on), 16f).apply { layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT) }).pad(0, 6)
            .tap("$name, ${Words.date(on)}") { app.reset(TodayScreen(app, on)) }
    }

    private fun cell(d: LocalDate): View = ui.run {
        if (d.month != first.month) return@run View(context)
        val sessions = planner.sessionsOn(d).filter { it.at != null || it.status != null }
        val now = d == today
        val holiday = state.settings.holiday(d)
        column(text("${d.dayOfMonth}", 15f, if (now) Weight.HEAVY else Weight.SEMI, if (holiday != null) Colors.RED else Colors.INK, center = true)).apply {
            gravity = Gravity.CENTER_HORIZONTAL; if (now) box(Colors.CREAM, 12, Colors.ACCENT); pad(0, 5)
            // What was missed is grey. A very full day shows its first eight.
            for (l in sessions.take(8).chunked(4)) add(row(*l.map { dot(if (it.status == Status.MISSED) Colors.LINE else Colors.of(it.goal, state.goals).dot, 7) }.toTypedArray(), gap = 3).apply { gravity = Gravity.CENTER }, 4)
        }.tap("${Words.dateLong(d)}, ${holiday?.let { "${it.name}, " }.orEmpty()}${if (sessions.isEmpty()) "nothing planned" else Words.count(sessions.size, "session")}") { app.reset(TodayScreen(app, d)) }
    }

    private fun arrow(icon: Icon, label: String, action: () -> Unit) = ui.run {
        FrameLayout(context).apply { addView(icon(icon), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)) }.tap(label, action)
    }

    companion object {
        /** Goes between the week and the month around [day]. */
        fun choice(app: MainActivity, month: Boolean, day: LocalDate): View = app.ui.choice(listOf(false to "Week", true to "Month"), month) { m ->
            if (m != month) app.reset(if (m) MonthScreen(app, day.withDayOfMonth(1)) else WeekScreen(app, app.state.settings.weekOf(day)))
        }
    }
}

class GoalsScreen(app: MainActivity) : Screen(app) {
    override val tab = Icon.GOALS

    override fun build(): View = ui.run {
        val m1 = today.plusMonths(1)
        val m2 = today.plusMonths(2)
        val body = column().apply {
            for (m in planner.milestones()) add(row(column(text(m.name, 17f, Weight.BOLD, Colors.ON_INK), text("When ${m.goals.joinToString(" and ") { it.spec.name }} ${if (m.goals.size == 1) "is" else "are"} done", 13.5f, color = Colors.ON_INK), gap = 2).grow(),
                text(m.date?.let { Words.dateYear(it, today) } ?: "no date", 26f, Weight.HEAVY, Colors.ON_INK).apply { layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT) }).box(Colors.INK, 20).pad(16, 14), 10)
            val courses = state.goals.filter { !it.gone && !it.isHabit }
            for (g in courses) {
                val tone = Colors.of(g, state.goals)
                val f = planner.forecast(g)
                val a = planner.doneBy(g, m1)
                val b = planner.doneBy(g, m2)
                val right = when { g.paused -> "paused"; f.finished -> "finished"; f.onSchedule == null -> "no room"; else -> Words.dateYear(f.onSchedule!!, today) }
                add(column(
                    row(text(g.spec.name, 17f, Weight.BOLD).grow(), text(right, 17f, Weight.BOLD).apply { layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT) }),
                    bar(listOf(tone.dot to f.done.toFloat(), fade(tone.dot, .5f) to (a - f.done).toFloat(), fade(tone.dot, .22f) to (b - a).toFloat()), f.total.toFloat()),
                    note("${f.done} of ${f.total} now · ${if (a == f.total) "all" else "$a"} by ${Words.date(m1)}${if (a == f.total) "" else " · ${if (b == f.total) "all" else "$b"} by ${Words.date(m2)}"}"),
                    late(f)?.let { text(it, 14.5f, Weight.SEMI, Colors.RED) }, gap = 7,
                ).pad(0, 13).tap("${g.spec.name}, $right") { app.show(GoalScreen(app, g.id)) }, if (childCount == 0) 0 else 2)
                add(line())
            }
            for (g in state.goals.filter { !it.gone && it.isHabit }) {
                val (planned, did) = planner.recent(g)
                val tone = Colors.of(g, state.goals)
                add(column(row(text(g.spec.name, 17f, Weight.BOLD).grow(), text(if (g.paused) "paused" else "habit", 17f, Weight.BOLD).apply { layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT) }),
                    bar(listOf(tone.dot to did.toFloat()), maxOf(planned, 1).toFloat()), note(if (planned == 0) "Starts soon" else "$did of $planned in the last 4 weeks. A missed day doesn’t reset it."), gap = 7).pad(0, 13).tap(g.spec.name) { app.show(GoalScreen(app, g.id)) }, 2)
                add(line())
            }
            if (courses.isNotEmpty()) add(note("The strong colour is done, the next is one month from now, and the faintest is two months, if you keep to the plan."), 12)
            add(main("Add a goal") { app.show(GoalForm(app)) }, 14)
            add(second("Look back at your week") { app.show(ReviewScreen(app)) }, 14)
            if (courses.isNotEmpty()) add(second("Find a session") { app.show(FindScreen(app)) }, 8)
        }
        frame("Goals", Words.dateLong(today), body)
    }

    private fun late(f: Forecast): String? = when {
        f.finished || !f.goal.active -> null
        f.neverAtPace -> "No finish date at your pace"
        f.daysLate > 0 -> "${Words.date(f.expected!!)} at your pace, ${Words.count(f.daysLate, "day")} later"
        else -> null
    }
}

/** One goal: its finish date, why it moved, the ways to catch up, and everything that can be changed. */
class GoalScreen(app: MainActivity, private val id: Int) : Screen(app) {
    private var choice = 0
    private var allSources = false

    override fun build(): View = ui.run {
        val g = state.goal(id) ?: return@run frame("Goal", null, note("This goal was removed."), back = app::back)
        val body = column().apply {
            if (g.isHabit) {
                val (planned, did) = planner.recent(g)
                add(column(text("$did of $planned", 34f, Weight.HEAVY), text("done in the last 4 weeks. One missed day doesn’t reset anything.")).box(Colors.ACCENT, 20).pad(18, 16))
            } else finish(planner.forecast(g))
            val own = state.plans.firstOrNull { it.id == g.planId }?.source == SourceKind.BY_HAND
            add(heading("Plan"), 22)
            if (own) add(setting("Name", g.spec.name) { Sheets.rename(app, g) }, 8)
            if (own && !g.isHabit) add(setting("Topics", if (g.spec.titles.isEmpty()) "none yet" else Words.count(g.spec.titles.size, "topic")) { Sheets.topics(app, g) }, 8)
            add(setting("Days", Words.days(g.days).replaceFirstChar { it.uppercase() }) { Sheets.days(app, g) }, 8)
            add(setting("Time", Words.timeOf(g.spec).replaceFirstChar { it.uppercase() }) { Sheets.time(app, g) }, 8)
            add(setting("Length", Words.length(g.length)) { Sheets.length(app, g) }, 8)
            g.spec.extra?.takeIf { it.until >= today }?.let { x -> add(note("Extra sessions ${x.at.toSortedMap().entries.joinToString(" and ") { (d, t) -> "${Words.day(d)} ${Words.time(t)}" }}, until ${Words.date(x.until)}."), 8) }
            if (!g.isHabit) add(setting("Sessions", "${g.total}${if (g.added != 0) " (${if (g.added > 0) "+" else ""}${g.added} in the app)" else ""}") { Sheets.extraClasses(app, g) }, 8)
            if (!g.isHabit) add(setting("All sessions", "${planner.forecast(g).done} done") { app.show(SessionsScreen(app, g.id)) }, 8)
            if (!g.isHabit) add(setting("Needed for", g.spec.milestone ?: "nothing yet") { Sheets.milestone(app, g) }, 8)
            add(setting("Backup plan", g.spec.backup?.text ?: "none yet") { Sheets.backup(app, g) }, 8)
            // What comes next, and where to practise it.
            (0L..60L).firstNotNullOfOrNull { n -> planner.sessionsOn(today.plusDays(n)).firstOrNull { it.goal.id == g.id && it.status == null } }?.let { s ->
                Sheets.run { sources(app, s, allSources) { allSources = true; app.refresh() } }?.let {
                    add(heading("Next: ${s.topic ?: Alerts.label(s)}"), 18); add(it, 8)
                }
            }
            add(second("I did one more today") { app.change("One more ${g.spec.name} done") { Actions.didOneMore(it, g.id, today, app.nowMinutes()) } }, 18)
            add(second(if (g.paused) "Start again" else "Pause this goal") { app.change(if (g.paused) "Started again" else "Paused") { Actions.pause(it, g.id, !g.paused) } }, 8)
            if (own) add(second("Remove this goal") { Sheets.confirm(app, "Remove ${g.spec.name}?", "Everything you marked in it goes too.", "Remove") { app.back(); app.change("${g.spec.name} removed") { Actions.removeOwn(it, g.id) } } }, 8)
        }
        frame(g.spec.name, state.plans.firstOrNull { it.id == g.planId }?.name, body, back = app::back)
    }

    private fun LinearLayout.finish(f: Forecast) = ui.run {
        val g = f.goal
        val target = g.target
        // Late on the calendar is a fact. Late only at the recent pace is a warning.
        val late = f.daysLateOnSchedule > 0 || f.neverAtPace
        when {
            f.finished -> add(column(text("Finished", 34f, Weight.HEAVY), text("All ${f.total} sessions are done.")).box(Colors.ACCENT, 20).pad(18, 16))
            f.neverAtPace || f.onSchedule == null -> add(column(text("No finish date", 30f, Weight.HEAVY), text(if (f.neverAtPace) "None of the last ${f.recentPlanned} sessions got done." else "Your fixed hours leave no room on ${Words.days(g.days)}.")).box(Colors.ACCENT, 20).pad(18, 16))
            late && target != null -> add(column(
                row(column(text("was", 14f), text(strike(Words.date(target)), 20f, Weight.BOLD)).grow(), column(text(if (f.atPace != null) "now, at your pace" else "now", 14f).apply { gravity = Gravity.END }, text(Words.dateYear(f.expected!!, today), 34f, Weight.HEAVY).apply { gravity = Gravity.END }).grow()),
                text("${Words.count(f.daysLate, "day")} later", 17f, Weight.BOLD), gap = 8).box(Colors.ACCENT, 20).pad(18, 14))
            else -> add(column(text("finishes on", 14f), text(Words.dateYear(f.onSchedule!!, today), 34f, Weight.HEAVY), text(if (target != null && f.onSchedule!! < target) "${Words.count((target.toEpochDay() - f.onSchedule!!.toEpochDay()).toInt(), "day")} earlier than planned" else "On time", 17f, Weight.BOLD)).box(Colors.ACCENT, 20).pad(18, 14))
        }
        add(bar(listOf(Colors.of(g, state.goals).dot to f.done.toFloat()), f.total.toFloat()), 14)
        add(note("${f.done} of ${f.total} done, ${f.left} left"), 6)
        val parts = state.marks.values.count { it.goalId == g.id && it.status == Status.PART }
        if (parts > 0 && !f.finished) add(note(if (parts == 1) "One session wasn’t finished, so you go on with it the next time. That moved the finish date." else "$parts sessions weren’t finished, so you go on with them the next time. That moved the finish date."), 6)
        val options = planner.catchUp(g)
        if (f.recentDone < f.recentPlanned && !f.finished && (late || f.daysLate > 0)) {
            add(text((if (late) "Why: in" else "In") + " the last 4 weeks you planned ${f.recentPlanned} and did ${f.recentDone}. " + when {
                f.neverAtPace -> "At that pace it doesn’t finish."
                f.atPace == null -> "The ${f.left} left take until ${Words.date(f.onSchedule!!)}."
                else -> "At that pace, the ${f.left} left take until ${Words.date(f.atPace!!)}."
            }), 12)
        }
        if (late && options.isNotEmpty()) {
            choice = choice.coerceIn(options.indices)
            add(heading("What do you want to do?"), 18)
            options.forEachIndexed { i, o ->
                val on = i == choice
                val name = when (o.kind) {
                    CatchUp.Kind.EXTRA_SESSIONS -> "Do ${Words.count(o.extras.size, "extra session")}"
                    CatchUp.Kind.KEEP_SCHEDULE -> "Miss no more"
                    CatchUp.Kind.KEEP_PACE -> "Keep this pace"
                }
                val mark = View(context).apply { background = shape(Colors.CARD, 11, Colors.INK, if (on) 7 else 2); layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)) }
                val end = column(text(o.finish?.let { Words.date(it) } ?: "–", 16f, Weight.HEAVY).apply { gravity = Gravity.END }, note(if (o.daysLate == 0) "on time" else "${Words.count(o.daysLate, "day")} later").apply { gravity = Gravity.END })
                end.layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
                val sub = if (o.extras.isEmpty()) null else note(o.extras.joinToString(", ") { "${Words.day(it.date.dayOfWeek)} ${it.date.dayOfMonth}" })
                add(row(mark, column(text(name, 16f, Weight.BOLD), sub, gap = 2).grow(), end).box(if (on) Colors.CREAM else Colors.CARD, 16, if (on) Colors.INK else Colors.LINE).pad(14, 12).tap(name) { choice = i; app.refresh() }.apply { isSelected = on }, 8)
            }
            val o = options[choice]
            add(main("Use this") { app.change(if (o.extras.isEmpty()) "New finish date set" else "${Words.count(o.extras.size, "session")} added, nothing else moved") { Actions.catchUp(it, g.id, o) } }, 12)
        }
    }
}

class ReviewScreen(app: MainActivity, private var monday: LocalDate = app.state.settings.weekOf(LocalDate.now())) : Screen(app) {
    override fun build(): View = ui.run {
        val now = state.settings.weekOf(today)
        val week = planner.week(monday, app.nowMinutes())
        val advice = if (monday == now) planner.advice() else null
        val body = column().apply {
            add(row(second("Week before") { monday = monday.minusDays(7); app.refresh(true) }.grow(), if (monday < now) second("Week after") { monday = monday.plusDays(7); app.refresh(true) }.grow() else null, gap = 8))
            if (week.isEmpty()) add(text(if (monday == now) "Nothing to look back at yet this week." else "Nothing was planned in this week."), 14)
            else {
                val planned = week.sumOf { it.planned }; val done = week.sumOf { it.done }
                val timer = Evenings.studied(state, monday, monday.plusDays(6)); val counted = timer.values.sum()
                add(column(text(if (done == 0) "0 h" else Words.length(done), 34f, Weight.HEAVY), text("done of ${Words.length(planned)} planned${if (monday == now) " so far" else ""}"), if (counted > 0) text("${Words.length(counted)} counted by the timer", 16f, Weight.BOLD) else null).box(Colors.ACCENT, 20).pad(18, 14), 12)
                for (w in week.sortedByDescending { it.planned }) add(column(
                    row(text(w.goal.spec.name, 16f, Weight.BOLD).grow(), text("${if (w.done == 0) "0" else Words.length(w.done)} of ${Words.length(w.planned)}", 16f, Weight.BOLD).apply { layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT) }),
                    bar(listOf(Colors.of(w.goal, state.goals).dot to w.done.toFloat()), maxOf(w.planned, w.done).toFloat()), timer[w.goal.id]?.let { note("${Words.length(it)} with the timer") }, gap = 7).pad(0, 9).tap("${w.goal.spec.name}, ${Words.length(w.done)} of ${Words.length(w.planned)}") { app.show(GoalScreen(app, w.goal.id)) }, 4)
            }
            if (monday == now) planner.behind()?.let { f ->
                add(column(text("${f.goal.spec.name} is behind most", 18f, Weight.BOLD), text(if (f.neverAtPace) "At your pace it has no finish date." else "At your pace it finishes on ${Words.dateYear(f.expected!!, today)}, ${Words.count(f.daysLate, "day")} later than planned."), pill("See how to catch up", Colors.INK, Colors.ON_INK) { app.show(GoalScreen(app, f.goal.id)) }.apply { layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).also { it.topMargin = dp(8) } }, gap = 6).box(Colors.CREAM, 20, Colors.ACCENT).pad(18, 16), 16)
            }
            if (monday == now) EveningScreen.look(app)?.let { add(it, 16) }
            if (advice != null) {
                add(column(text("${Words.dayLong(advice.from)}s don’t work for ${advice.goal.spec.name}", 18f, Weight.BOLD), text("You missed ${advice.missed} of ${advice.planned} in 4 weeks. ${Words.dayLong(advice.to)} has room${advice.at?.let { " at ${Words.time(it)}" } ?: ""}."), gap = 6).box(Colors.PALE, 20).pad(18, 16), 14)
                add(main("Move it to ${Words.dayLong(advice.to)}") { app.change("${advice.goal.spec.name} moved to ${Words.dayLong(advice.to)}") { Actions.followEdits(it, Actions.moveEvery(it, advice.goal.id, advice.from, advice.to, advice.at), today) } }, 12)
                add(second("Keep ${Words.dayLong(advice.from)}") { app.back() }, 8)
            }
        }
        frame("Your week", "${Words.date(monday)} to ${Words.date(if (monday == now) today else monday.plusDays(6))}", body, back = app::back)
    }
}

/** Finds sessions by any word in their name, their goal's name or their note. */
class FindScreen(app: MainActivity) : Screen(app) {
    private var query = ""

    override fun build(): View = ui.run {
        val results = column()
        fun fill() {
            results.removeAllViews()
            val list = planner.find(query, MOST)
            if (query.isNotBlank() && list.isEmpty()) results.add(note("No session has these words."))
            for (f in list) {
                results.add(Sheets.run { found(app, f, true) }, 2)
                results.add(line())
            }
            if (list.size == MOST) results.add(note("These are the first $MOST. Type one more word to see fewer."), 10)
        }
        fill()
        frame("Find a session", null, column(field("A topic, like joins", query) { query = it; fill() }, results.top(10)), back = app::back)
    }

    private companion object { const val MOST = 40 }
}

/** Every plan in use, with the ways to change it. It opens from You. */
class PlansScreen(app: MainActivity) : Screen(app) {
    private var busy: Int? = null

    override fun build(): View = ui.run {
        val body = column().apply {
            for (p in state.plans) {
                val from = when (p.source) { SourceKind.GITHUB -> "GitHub"; SourceKind.FILE -> "Uploaded file"; SourceKind.PASTED -> "Pasted text"; SourceKind.BY_HAND -> "Made in the app" }
                val goals = state.goals.filter { it.planId == p.id && !it.gone }.joinToString(", ") { it.spec.name }
                add(column(text(p.name, 17f, Weight.BOLD), note(if (p.source == SourceKind.BY_HAND) from else "$from, read ${if (p.readOn == today) "today" else "on ${Words.date(p.readOn)}"}"), note(goals),
                    Flow(app, 8, 8).apply { listOf(
                        if (p.source == SourceKind.GITHUB) pill(if (busy == p.id) "Reading…" else "Refresh", Colors.ACCENT) { refresh(p.id, p.name, p.url!!) }
                        else if (p.source == SourceKind.BY_HAND) pill("Add a goal", Colors.ACCENT) { app.show(GoalForm(app)) }
                        else pill("Upload a new version", Colors.ACCENT) { app.pickPlan(p.id) },
                        if (p.source == SourceKind.GITHUB || p.source == SourceKind.BY_HAND) null else pill("Get the prompt to change it", Colors.CARD) { Sheets.assistant(app, true, first = true) },
                        pill("Remove", Colors.CARD) { Sheets.confirm(app, "Remove ${p.name}?", "Its goals and everything you marked in them go too.", "Remove") { app.change("${p.name} removed") { Actions.removePlan(it, p.id) } } }).filterNotNull().forEach(::addView) }.top(10), gap = 2).box(Colors.PALE, 18).pad(16, 14), 10)
            }
            add(main("Add a plan") { app.show(StartScreen(app)) }, 14)
            if (state.plans.isNotEmpty()) add(note("A new version of a plan keeps your marks and brings its new hours."), 14)
        }
        frame("Plans", null, body, back = app::back)
    }

    private fun refresh(id: Int, name: String, url: String) {
        if (busy != null) return
        busy = id; app.refresh()
        app.background({ GitHub.get(url) }) { r ->
            busy = null
            if (app.current === this) app.refresh()
            r.onSuccess { text ->
                val d = Draft.github(app, name, url, text)
                if (d.parsed.goals.isEmpty()) app.toast("This file has no goals any more. Your plan stays as it is.") else CheckScreen.open(app, d)
            }.onFailure { app.toast(it.message ?: "Couldn’t read the plan.") }
        }
    }

    companion object {
        fun restore(app: MainActivity, text: String) {
            val s = try { Actions.adoptHolidays(StateJson.read(text), app.planner.today) } catch (e: IllegalArgumentException) { app.toast(e.message ?: "Couldn’t read this backup."); return }
            fun use() { app.reset(if (s.setUp) TodayScreen(app) else StartScreen(app)); app.change("Backup restored") { s }; if (s.setUp) app.askForAlerts() }
            if (app.state.goals.isEmpty()) use() else Sheets.confirm(app, "Restore this backup?", "It replaces the ${Words.count(app.state.goals.size, "goal")} on this phone with the ${s.goals.size} in the backup.", "Restore") { use() }
        }
    }
}
