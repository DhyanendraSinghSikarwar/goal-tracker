package app.goaltracker.planner

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.goaltracker.core.Alerts
import app.goaltracker.core.DayLayout
import app.goaltracker.core.DayStyle
import app.goaltracker.core.Session
import app.goaltracker.core.Status
import app.goaltracker.core.Words

/**
 * Six more ways to show one day. They build on the full day: the session of now is large, what is over is quiet,
 * and fixed hours are only a line. As in [DayViews], a tap on a session always leads to all of it.
 */
class DayLooks(private val screen: TodayScreen, sessions: List<Session>, private val entering: Boolean = false) {
    private val app = screen.app
    private val ui = app.ui
    private val date = screen.date
    private val today = app.planner.today
    private val now = if (date == today) app.nowMinutes() else if (date < today) DayLayout.DAY else 0
    private val placed = sessions.filter { it.at != null }.sortedBy { it.at }
    private val busy = app.planner.busyOn(date)
    private val awake = busy.filter { it.kind != DayLayout.Kind.SLEEP }
    private val night = busy.firstOrNull { it.kind == DayLayout.Kind.SLEEP && it.from > 12 * 60 }?.from ?: DayLayout.DAY
    private val wake = busy.firstOrNull { it.kind == DayLayout.Kind.SLEEP && it.from == 0 }?.to ?: 0
    private val next = placed.firstOrNull { it.status == null && it.end!! > now }
    private val finished = placed.count { did(it) }

    fun rows(style: DayStyle): List<View> = when (style) {
        DayStyle.LINE -> line(); DayStyle.PARTS -> dayParts(); DayStyle.CARDS -> cards(); DayStyle.STRIP -> strip(); DayStyle.NOW -> nowNext(); else -> calm()
    }

    private fun did(s: Session) = s.status == Status.DONE || s.status == Status.SHORT
    private fun over(s: Session) = s.status != null || s.end!! <= now && date <= today
    private fun runs(s: Session) = date == today && s === next && s.at!! <= now
    private fun tone(s: Session) = Colors.of(s.goal, app.state.goals)
    private fun name(s: Session) = Alerts.label(s)
    private fun span(from: Int, to: Int): String { val a = Words.time(from); val b = Words.time(to); return if (a.takeLast(3) == b.takeLast(3) && a.endsWith("M")) "${a.dropLast(3)} to $b" else "$a to $b" }
    private fun View.opens(s: Session) = ui.run { this@opens.tap("${name(s)} at ${Words.time(s.at!!)}${DayViews.tag(s, date, today, now, false)?.let { ", ${it.first}" } ?: ""}") { Sheets.session(app, s) } }

    private val timeWidth = if (ui.bigText) 84 else 68

    /** Gaps of half an hour or more between waking up and going to sleep. */
    private val free: List<Pair<Int, Int>> = buildList {
        var from = wake
        for (r in DayLayout.merge(awake + placed.map { DayLayout.Busy(it.at!!, minOf(DayLayout.DAY, it.end!!), "", DayLayout.Kind.SESSION) })) { if (r.from - from >= 30) add(from to r.from); from = maxOf(from, r.to) }
        if (night - from >= 30) add(from to night)
    }

    /** How far the day is, in one line and one bar. It takes the place of the long list of colours. */
    private fun summary(): View = ui.run {
        val left = placed.filter { !over(it) }.sumOf { it.length }
        column(row(text(if (finished > 0) "$finished of ${placed.size} done" else Words.count(placed.size, "session"), 17f, Weight.BOLD).grow(), text(if (left > 0) "${Words.length(left)} to go" else if (finished == placed.size) "All done" else "Nothing left", 14.5f, color = Colors.MUTED).fit()),
            bar(placed.sortedByDescending { did(it) }.map { (if (did(it)) tone(it).dot else fade(tone(it).dot, .22f)) to it.length.toFloat() }, placed.sumOf { it.length }.toFloat(), 8), gap = 9)
    }

    private fun tick(s: Session, size: Int = 26, ink: Int = tone(s).dot): View = ui.run {
        val box = FrameLayout(context).apply {
            background = shape(if (did(s)) ink else android.graphics.Color.TRANSPARENT, size / 2, if (s.status == Status.MISSED) Colors.RED else ink)
            if (did(s)) addView(icon(Icon.YES, Colors.PAPER, size * 6 / 10, 3.4f).also { v -> if (screen.justDone(s.slot)) Motion.pop(v) }, FrameLayout.LayoutParams(dp(size * 6 / 10), dp(size * 6 / 10), Gravity.CENTER))
            else if (s.status == Status.MISSED) addView(icon(Icon.NO, Colors.RED, size / 2, 3f), FrameLayout.LayoutParams(dp(size / 2), dp(size / 2), Gravity.CENTER))
        }
        FrameLayout(context).apply { addView(box, FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)) }
            .also { v -> if (s.status == null && date <= today) v.tap("${name(s)} is done") { Sheets.done(app, s) } }
    }

    private fun buttons(s: Session): View = ui.run {
        Flow(app, 8, 8).apply {
            if (date <= today) addView(pill(if (s.goal.isHabit) "Done" else if (s.classes > 1) "All of it is done" else "Completed", Colors.INK, Colors.ON_INK) { Sheets.done(app, s) })
            if (date == today) addView(pill(if (Focus.current(app)?.slot == s.slot) "Open the timer" else "Timer", Colors.CARD) { if (Focus.current(app)?.slot != s.slot) Focus.start(app, s); app.show(FocusScreen(app, s.slot)) })
        }
    }

    /** What the person has to know about a session beside its name: its topic, that it goes on, their note. */
    private fun about(s: Session): String? = listOfNotNull(s.topic, if (s.continued) "goes on from last time" else if (s.again) "once more" else null, s.shiftedFor?.let { "moved for $it" }, if (s.status == null) app.state.note(s.goal.id, s.number)?.let { "Note: ${it.text}" } else null).joinToString(" · ").ifEmpty { null }

    /** "Missed", "Finished?" and the like, at a session that is over and has no tick. */
    private fun word(s: Session): View? = ui.run { if (did(s)) null else DayViews.tag(s, date, today, now, false)?.let { text(it.first, 13f, Weight.BOLD, if (s.status == Status.PART) Colors.MUTED else Colors.RED).fit() } }

    /** Fixed hours and appointments. An appointment can be changed with a tap. */
    private fun fixed(b: DayLayout.Busy, v: View): View {
        val e = app.state.events.firstOrNull { b.kind == DayLayout.Kind.EVENT && it.name == b.name && (it.date == date || it.date.plusDays(1) == date) } ?: return v
        return ui.run { v.tap("${b.name}, change") { Sheets.event(app, e) } }
    }

    /** Opens or folds what is over, where it is. */
    private fun fold() { screen.earlier = !screen.earlier; app.refresh() }

    private fun place(s: Session, ink: Int): View? = ui.run {
        val p = s.places.firstOrNull() ?: return@run null
        row(icon(if (p.url != null) Icon.LINK else Icon.PAGE, ink, 16), text(p.name, 14f, Weight.SEMI, ink).grow(), gap = 7).pad(0, 6).also { v -> p.url?.let { u -> v.tap("Open ${p.name}") { app.openWeb(u) } } }
    }

    private sealed class Part(val at: Int) { class S(val s: Session) : Part(s.at!!); class B(val b: DayLayout.Busy) : Part(b.from); class F(val from: Int, val to: Int) : Part(from) }
    private fun parts(gaps: Boolean = true): List<Part> = (placed.map { Part.S(it) } + awake.map { Part.B(it) } + if (gaps) free.map { Part.F(it.first, it.second) } else emptyList()).sortedBy { it.at }

    // ---- 1. The day line ----

    fun line(): List<View> = ui.run {
        val out = mutableListOf(summary(), space(6))
        val all = parts()
        val gone = all.filter { it is Part.S && over(it.s) || it is Part.B && it.b.to <= now || it is Part.F && it.to <= now }
        val show = screen.earlier || date != today
        val list = if (show) all else all - gone.toSet()
        if (date == today && gone.any { it is Part.S }) out += rail(null, Colors.MUTED, true, false, first = true, last = list.isEmpty(), dashed = false, row(text("Earlier: ${gone.count { it is Part.S && did(it.s) }} of ${gone.count { it is Part.S }} done", 14.5f, Weight.SEMI, Colors.MUTED).grow(), pill(if (show) "Hide" else "Show", Colors.PALE) { fold() }.fit(), gap = 8).pad(0, 2))
        list.forEachIndexed { i, p ->
            val first = i == 0 && (date != today || gone.none { it is Part.S }); val last = i == list.lastIndex
            out += when (p) {
                is Part.S -> {
                    val s = p.s; val t = tone(s); val quiet = over(s)
                    val body = if (runs(s)) column(text(name(s), 19f, Weight.HEAVY, t.text), about(s)?.let { text(it, 15f, color = t.text) },
                        bar(listOf(t.dot to (now - s.at!!).toFloat(), fade(t.dot, .25f) to (s.end!! - now).toFloat()), s.length.toFloat(), 6).also { (it.layoutParams as LinearLayout.LayoutParams).topMargin = dp(8) }, text("${Words.length(s.end!! - now)} left", 14f, Weight.BOLD, t.text).top(4), place(s, t.text), buttons(s).top(8), gap = 2).box(t.fill, 20).pad(16, 14)
                    else row(column(text(name(s), 16.5f, Weight.BOLD, if (quiet) Colors.MUTED else Colors.INK), text(listOfNotNull(about(s), Words.length(s.length)).joinToString(" · "), 14f, color = Colors.MUTED), gap = 1).grow(), word(s), gap = 8).pad(0, 6)
                    rail(s.at, if (s.status == Status.MISSED) Colors.RED else t.dot, did(s), runs(s), first, last, false, body.opens(s))
                }
                is Part.B -> rail(p.b.from, Colors.LINE, false, false, first, last, false, fixed(p.b, text("${p.b.name}, until ${Words.time(p.b.to)}", 14.5f, color = Colors.MUTED).pad(0, 7)))
                is Part.F -> rail(null, Colors.LINE, false, false, first, last, true, text("${Words.length(p.to - p.from)} free", 14f, Weight.SEMI, Colors.MUTED).pad(0, 5))
            }
        }
        out
    }

    private fun rail(at: Int?, color: Int, done: Boolean, large: Boolean, first: Boolean, last: Boolean, dashed: Boolean, body: View): View = ui.run {
        LinearLayout(context).apply {
            addView(text(at?.let { Words.time(it) } ?: "", 13.5f, if (large) Weight.HEAVY else Weight.SEMI, if (large) Colors.INK else Colors.MUTED).apply { setPadding(0, dp(if (large) 16 else 8), 0, 0) }, LinearLayout.LayoutParams(dp(timeWidth), WRAP_CONTENT))
            addView(Rail(app, color, done, large, first, last, dashed), LinearLayout.LayoutParams(dp(30), MATCH_PARENT))
            addView(body, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).also { it.marginStart = dp(8); it.topMargin = dp(if (large) 4 else 2); it.bottomMargin = dp(if (large) 8 else 4) })
        }
    }

    // ---- 2. Parts of the day ----

    fun dayParts(): List<View> = ui.run {
        val out = mutableListOf(summary(), space(4))
        for ((title, from, to) in listOf(Triple("Morning", 0, 12 * 60), Triple("Afternoon", 12 * 60, 17 * 60), Triple("Evening", 17 * 60, DayLayout.DAY + 1))) {
            val mine = placed.filter { it.at!! in from until to }
            val fixed = awake.filter { it.from in from until to }
            if (mine.isEmpty() && fixed.isEmpty()) continue
            val gone = date == today && mine.isNotEmpty() && mine.all { over(it) }
            val closed = gone && !screen.earlier
            val head = row(text(title, 19f, Weight.HEAVY, if (gone) Colors.MUTED else Colors.INK).grow(), text(if (gone) "${mine.count { did(it) }} of ${mine.size} done" else if (mine.isEmpty()) "" else "${Words.count(mine.size, "session")}, ${Words.length(mine.sumOf { it.length })}", 14f, Weight.SEMI, Colors.MUTED).fit(), if (gone) icon(Icon.NEXT, Colors.MUTED, 18).apply { rotation = if (closed) 90f else -90f } else null, gap = 8).pad(4, 12)
            if (gone) head.tap("$title, ${if (closed) "show" else "hide"}") { fold() }
            if (closed) { out += head.box(Colors.PALE, 18).pad(16, 12); continue }
            out += head
            val card = column().box(Colors.CARD, 20, Colors.LINE).pad(4, 4)
            val rows = (mine.map { it.at!! to partRow(it) } + fixed.map { it.from to fixed(it, row(FrameLayout(context).apply { addView(dot(Colors.FIXED_DOT, 8), FrameLayout.LayoutParams(dp(8), dp(8), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(dp(48), dp(36)) }, text(it.name, 15f, color = Colors.MUTED).grow(), text(span(it.from, it.to), 13.5f, color = Colors.MUTED).fit(), gap = 4).apply { setPadding(dp(4), dp(2), dp(14), dp(2)) }) }).sortedBy { it.first }.map { it.second }
            rows.forEachIndexed { i, v -> if (i > 0) card.add(line().apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(1)).also { it.marginStart = dp(56); it.marginEnd = dp(12) } }); card.add(v) }
            out += card
        }
        out
    }

    private fun partRow(s: Session): View = ui.run {
        val t = tone(s); val on = s === next && date == today
        row(tick(s, ink = if (on) t.text else t.dot), column(text(name(s), 16.5f, Weight.BOLD, if (over(s)) Colors.MUTED else if (on) t.text else Colors.INK), about(s)?.takeIf { !over(s) }?.let { text(it, 14f, color = if (on) t.text else Colors.MUTED) }, if (on) place(s, t.text) else null, gap = 1).grow(),
            column(text(Words.time(s.at!!), 14.5f, Weight.BOLD, if (over(s)) Colors.MUTED else if (on) t.text else Colors.INK).apply { gravity = Gravity.END }, (word(s) ?: text(if (runs(s)) "Now" else if (on) "Next" else Words.length(s.length), 13f, if (on) Weight.BOLD else Weight.REGULAR, if (on) t.text else Colors.MUTED)).apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT); (this as android.widget.TextView).gravity = Gravity.END }).fit(), gap = 4)
            .box(if (on) t.fill else Colors.CARD, 17).apply { setPadding(dp(4), dp(9), dp(14), dp(9)) }.opens(s)
    }

    // ---- 3. Cards, two next to each other ----

    fun cards(): List<View> = ui.run {
        val out = mutableListOf(summary(), space(4))
        var pair = mutableListOf<View>()
        fun flush() { if (pair.isEmpty()) return
            if (pair.size == 1) { out += pair[0].top(6); pair = mutableListOf(); return }
            out += LinearLayout(context).apply { for ((i, v) in pair.withIndex()) addView(v, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).also { if (i > 0) it.marginStart = dp(10) }) }.top(6); pair = mutableListOf() }
        val gone = if (date == today) placed.filter { over(it) } else emptyList()
        if (gone.isNotEmpty()) out += Flow(app, 6, 6).apply { for (s in gone) addView(row(if (did(s) || s.status == Status.MISSED) icon(if (did(s)) Icon.YES else Icon.NO, if (did(s)) Colors.MUTED else Colors.RED, 14, 3f).also { v -> if (screen.justDone(s.slot)) Motion.pop(v) } else word(s), text(s.goal.spec.name, 13.5f, Weight.SEMI, Colors.MUTED).fit(), gap = 6).box(Colors.PALE, 18).pad(12, 9).apply { minimumHeight = dp(40) }.opens(s)) }
        for (p in parts(gaps = false)) when (p) {
            is Part.F -> Unit
            is Part.B -> if (p.b.to > now || date != today) { flush(); out += fixed(p.b, row(line().apply { layoutParams = LinearLayout.LayoutParams(0, dp(1), 1f) }, text("${p.b.name}, ${span(p.b.from, p.b.to)}", 13.5f, Weight.SEMI, Colors.MUTED).fit(), line().apply { layoutParams = LinearLayout.LayoutParams(0, dp(1), 1f) }, gap = 10).pad(0, 8)) }
            is Part.S -> if (p.s !in gone) {
                val s = p.s; val t = tone(s)
                if (s === next) { flush()
                    out += column(row(pill(if (runs(s)) "Now, ${Words.length(s.end!! - now)} left" else if (date == today) "Next, in ${Words.length(s.at!! - now)}" else "First", Colors.INK, Colors.ON_INK).fit(), text(span(s.at!!, s.end!!), 14f, Weight.SEMI, t.text).apply { gravity = Gravity.END }.grow()), text(name(s), 22f, Weight.HEAVY, t.text).top(10), about(s)?.let { text(it, 15.5f, color = t.text) }, place(s, t.text), buttons(s).top(8), gap = 2).box(t.fill, 24).pad(18, 16).opens(s)
                } else { pair += column(text(Words.time(s.at!!), 14f, Weight.BOLD, t.text), text(name(s), 17f, Weight.HEAVY, t.text).top(6), about(s)?.let { text(it, 14f, color = t.text) }, row(text(Words.length(s.length), 13f, Weight.SEMI, t.text).grow(), if (did(s)) icon(Icon.YES, t.text, 18, 3f) else word(s), gap = 6).top(8), gap = 1).box(if (over(s)) fade(t.dot, .1f) else t.fill, 20).pad(14, 13).opens(s); if (pair.size == 2) flush() }
            }
        }
        flush(); out
    }

    // ---- 4. The week on top, the day under it ----

    fun strip(): List<View> = ui.run {
        val monday = app.state.settings.weekOf(date)
        val days = LinearLayout(context).apply {
            for (i in 0L..6L) { val d = monday.plusDays(i); val on = d == date; val list = app.planner.sessionsOn(d).filter { it.at != null }; val n = list.count { did(it) }
                addView(column(text(Words.day(d.dayOfWeek).take(3), 12.5f, Weight.SEMI, if (on) Colors.ON_INK else Colors.MUTED, center = true), text("${d.dayOfMonth}", 18f, Weight.HEAVY, if (on) Colors.ON_INK else Colors.INK, center = true),
                    FrameLayout(context).apply { addView(bar(listOf(Colors.VIVID to n.toFloat(), (if (on) fade(Colors.ON_INK, .35f) else Colors.LINE) to (list.size - n).toFloat()), list.size.toFloat(), 5), FrameLayout.LayoutParams(dp(24), dp(5), Gravity.CENTER)) }, gap = 3).box(if (on) Colors.INK else Colors.PAPER, 16).pad(0, 9).tap(Words.dateLong(d)) { if (d != date) screen.goTo(d) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).also { if (i > 0) it.marginStart = dp(4) }) }
        }
        val out = mutableListOf<View>(days, row(text(if (finished > 0) "$finished of ${placed.size} done" else Words.count(placed.size, "session"), 17f, Weight.BOLD).grow(), text("${Words.length(placed.sumOf { it.length })} planned, ${Words.length(free.sumOf { it.second - it.first })} free", 14f, color = Colors.MUTED).fit()).pad(0, 6))
        for (p in parts(gaps = false)) out += when (p) {
            is Part.F -> View(context)
            is Part.B -> LinearLayout(context).apply { addView(View(context), LinearLayout.LayoutParams(dp(timeWidth + 6), 1)); addView(fixed(p.b, text("${p.b.name}, ${span(p.b.from, p.b.to)}", 14f, color = Colors.MUTED).pad(0, 5)), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
            is Part.S -> { val s = p.s; val t = tone(s); val on = s === next && date == today
                LinearLayout(context).apply {
                    addView(column(text(Words.time(s.at!!), 15f, Weight.BOLD, if (over(s)) Colors.MUTED else Colors.INK), text(Words.time(s.end!!), 13f, color = Colors.MUTED)).apply { setPadding(0, dp(9), 0, 0) }, LinearLayout.LayoutParams(dp(timeWidth + 6), WRAP_CONTENT))
                    val card = LinearLayout(context).apply {
                        addView(View(context).apply { background = shape(if (s.status == Status.MISSED) Colors.RED else t.dot, 3) }, LinearLayout.LayoutParams(dp(5), MATCH_PARENT))
                        addView(column(text(name(s), 16.5f, Weight.BOLD, if (over(s)) Colors.MUTED else if (on) t.text else Colors.INK), about(s)?.let { text(it, 14f, color = if (on) t.text else Colors.MUTED) }, if (on) place(s, t.text) else null, gap = 1).apply { setPadding(dp(12), 0, dp(8), 0) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                        if (did(s)) addView(icon(Icon.YES, t.text, 20, 3f).also { v -> if (screen.justDone(s.slot)) Motion.pop(v) }, LinearLayout.LayoutParams(dp(20), dp(20)).also { it.gravity = Gravity.CENTER_VERTICAL }) else if (on) addView(pill(if (runs(s)) "Now" else "Next", Colors.INK, Colors.ON_INK), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).also { it.gravity = Gravity.CENTER_VERTICAL })
                        else word(s)?.let { v -> addView(v, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).also { it.gravity = Gravity.CENTER_VERTICAL }) }
                    }.box(if (on) t.fill else Colors.PAPER, 14).pad(10, 9)
                    addView(card.opens(s), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                } }
        }
        out
    }

    // ---- now and next, in words that need no explaining ----

    fun nowNext(): List<View> = ui.run {
        val out = mutableListOf<View>()
        val on = next?.takeIf { runs(it) }
        val coming = placed.filter { it.status == null && it !== on && it.at!! >= now }
        fun label(w: String, more: String?) = row(text(w, 15f, Weight.HEAVY).fit(), more?.let { note(it).grow() }, gap = 8).pad(0, 4)
        if (date == today) {
            if (on != null) { val t = tone(on)
                out += label("Now", "until ${Words.time(on.end!!)}")
                out += column(text(name(on), 23f, Weight.HEAVY, t.text), about(on)?.let { text(it, 16f, color = t.text) }, bar(listOf(t.dot to (now - on.at!!).toFloat(), fade(t.dot, .25f) to (on.end!! - now).toFloat()), on.length.toFloat(), 10).also { (it.layoutParams as LinearLayout.LayoutParams).topMargin = dp(12) },
                    text("${Words.length(on.end!! - now)} left of ${Words.length(on.length)}", 14f, Weight.SEMI, t.text).top(5), place(on, t.text), buttons(on).top(8), gap = 2).box(t.fill, 24).pad(18, 16).opens(on)
            } else {
                val b = awake.firstOrNull { now in it.from until it.to }; val until = b?.to ?: coming.firstOrNull()?.at
                out += label("Now", until?.let { "until ${Words.time(it)}" }); out += text(b?.name ?: "Free time", 19f, Weight.BOLD).box(Colors.PALE, 20).pad(18, 14).let { v -> if (b != null) fixed(b, v) else v }
            }
        }
        coming.firstOrNull()?.let { s -> val t = tone(s)
            out += label(if (date == today) "Next" else "First", if (date == today) "in ${Words.length(s.at!! - now)}, at ${Words.time(s.at!!)}" else "at ${Words.time(s.at!!)}").apply { setPadding(0, dp(12), 0, dp(4)) }
            out += row(View(context).apply { background = shape(t.dot, 3); layoutParams = LinearLayout.LayoutParams(dp(5), dp(44)) }, column(text(name(s), 18f, Weight.BOLD), note(listOfNotNull(about(s), Words.length(s.length)).joinToString(" · ")), gap = 1).grow(), gap = 12).box(Colors.CARD, 20, Colors.LINE).pad(16, 13).opens(s)
        }
        val rest = coming.drop(1)
        val events = awake.filter { it.kind == DayLayout.Kind.EVENT && it.from > now }
        if (rest.isNotEmpty() || events.isNotEmpty()) { out += label(if (date == today) "Later today" else "After that", if (rest.isEmpty()) null else "${Words.count(rest.size, "session")}, ${Words.length(rest.sumOf { it.length })}").apply { setPadding(0, dp(12), 0, dp(2)) }
            out += (rest.map { it.at!! to small(it) } + events.map { it.from to fixed(it, row(text(Words.time(it.from), 14f, Weight.SEMI, Colors.MUTED).apply { layoutParams = LinearLayout.LayoutParams(dp(timeWidth + 2), WRAP_CONTENT) }, text("${it.name}, until ${Words.time(it.to)}", 15f, color = Colors.MUTED).grow(), gap = 10).pad(0, 9)) }).sortedBy { it.first }.map { it.second } }
        val gone = placed.filter { it !== on && it !in coming }
        if (gone.isNotEmpty()) {
            val open = screen.earlier || date != today
            out += row(text("$finished of ${placed.size} done${if (date == today) " so far" else ""}", 15f, Weight.SEMI).grow(), if (date == today) pill(if (open) "Hide" else "Show", Colors.PALE) { fold() }.fit() else null).pad(0, 10)
            if (open) out += gone.map { small(it) }
        }
        out
    }

    private fun small(s: Session): View = ui.run {
        row(text(Words.time(s.at!!), 14f, Weight.SEMI, Colors.MUTED).apply { layoutParams = LinearLayout.LayoutParams(dp(timeWidth + 2), WRAP_CONTENT) }, dot(tone(s).dot, 10), text(name(s), 16f, Weight.SEMI, if (over(s)) Colors.MUTED else Colors.INK).grow(),
            if (did(s)) icon(Icon.YES, tone(s).dot, 18, 3f).also { v -> if (screen.justDone(s.slot)) Motion.pop(v) } else word(s), gap = 10).pad(0, 9).opens(s)
    }

    // ---- the full day, calmer ----

    fun calm(): List<View> = ui.run {
        val out = mutableListOf(summary(), space(6))
        for (p in parts()) {
            val body: View = when (p) {
                is Part.S -> { val s = p.s; val t = tone(s); val on = s === next && date == today
                    if (over(s)) row(text(name(s), 15.5f, Weight.SEMI, Colors.MUTED).grow(), if (did(s)) icon(Icon.YES, t.dot, 18, 3f).also { v -> if (screen.justDone(s.slot)) Motion.pop(v) } else word(s)).box(fade(t.dot, .08f), 14).pad(14, 9).opens(s)
                    else row(column(text(name(s), if (on) 19f else 16.5f, Weight.BOLD, t.text), about(s)?.let { text(it, 14.5f, color = t.text) }, text(if (runs(s)) "${Words.length(s.end!! - now)} left, until ${Words.time(s.end!!)}" else "until ${Words.time(s.end!!)}", 13.5f, if (runs(s)) Weight.BOLD else Weight.REGULAR, t.text), if (on) place(s, t.text) else null, if (on) buttons(s).top(6) else null, gap = 1).grow(), if (on) null else pill(Words.length(s.length), Colors.CARD, t.text).fit(), gap = 8).box(t.fill, if (on) 20 else 14).pad(16, if (on) 14 else 10).opens(s) }
                is Part.B -> fixed(p.b, text("${p.b.name}, until ${Words.time(p.b.to)}", 14.5f, Weight.SEMI, Colors.MUTED).box(Colors.PALE, 12).pad(14, 7))
                is Part.F -> text("${Words.length(p.to - p.from)} free", 14f, color = Colors.MUTED).pad(14, 3)
            }
            val gap = p is Part.F
            out += LinearLayout(context).apply { addView(text(if (gap) "" else Words.time(p.at), 13.5f, Weight.SEMI, Colors.MUTED).apply { setPadding(0, dp(9), 0, 0) }, LinearLayout.LayoutParams(dp(timeWidth), WRAP_CONTENT)); addView(body, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
        }
        out
    }
}

/** The line that joins the parts of a day, with a mark at each. */
private class Rail(c: Context, private val color: Int, private val done: Boolean, private val large: Boolean, private val first: Boolean, private val last: Boolean, private val dashed: Boolean) : View(c) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val yes = IconDrawable(Icon.YES, Colors.PAPER, 3.6f)
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onDraw(c: Canvas) {
        val x = width / 2f; val y = (if (large) 26 else 18) * d
        p.color = Colors.LINE; p.strokeWidth = 2.5f * d; p.style = Paint.Style.STROKE
        if (dashed) p.pathEffect = DashPathEffect(floatArrayOf(3 * d, 5 * d), 0f)
        c.drawLine(x, if (first) y else 0f, x, if (last) y else height.toFloat(), p); p.pathEffect = null
        if (dashed) return
        val r = (if (large) 11 else 8) * d
        p.style = Paint.Style.FILL; p.color = Colors.PAPER; c.drawCircle(x, y, r + 3 * d, p)
        p.color = color; c.drawCircle(x, y, r, p)
        if (large) { p.color = Colors.PAPER; c.drawCircle(x, y, 5 * d, p) }
        if (done) { val k = (5 * d).toInt(); yes.setBounds((x - k).toInt(), (y - k).toInt(), (x + k).toInt(), (y + k).toInt()); yes.draw(c) }
    }
}
