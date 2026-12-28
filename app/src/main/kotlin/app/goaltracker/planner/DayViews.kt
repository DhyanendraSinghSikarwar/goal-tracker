package app.goaltracker.planner

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.goaltracker.core.Alerts
import app.goaltracker.core.DayLayout
import app.goaltracker.core.DayStyle
import app.goaltracker.core.Session
import app.goaltracker.core.Status
import app.goaltracker.core.Words
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** Small movements that show what changed. A phone that is set to remove animations gets none. */
object Motion {
    /** For tests, which look at a still screen. */
    internal var still = false
    val on: Boolean get() = !still && ValueAnimator.areAnimatorsEnabled()

    /** Slides in a little, from the side the person moves to. The first rows follow each other. */
    fun enter(views: List<View>, from: Int) {
        if (!on) return
        views.take(MOST).forEachIndexed { i, v ->
            v.alpha = 0f
            if (from == 0) v.translationY = 14 * v.resources.displayMetrics.density else v.translationX = from * 28 * v.resources.displayMetrics.density
            v.animate().alpha(1f).translationX(0f).translationY(0f).setDuration(200).setStartDelay(i * 24L).setInterpolator(DecelerateInterpolator()).start()
        }
    }

    /** What changes size inside [parent] next does it smoothly. */
    fun resize(parent: ViewGroup) { if (on) TransitionManager.beginDelayedTransition(parent, AutoTransition().setDuration(170)) }

    fun pop(v: View) {
        if (!on) return
        v.scaleX = 0.4f; v.scaleY = 0.4f
        v.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(2.4f)).start()
    }

    /** Calls [step] with 0 to 1 while [v] is on the screen, or once with 1. */
    fun grow(v: View, step: (Float) -> Unit) {
        if (!on) { step(1f); return }
        step(0f)
        val a = ValueAnimator.ofFloat(0f, 1f).apply { duration = 420; interpolator = DecelerateInterpolator(1.6f); addUpdateListener { step(it.animatedValue as Float) } }
        v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = a.start()
            override fun onViewDetachedFromWindow(v: View) = a.end()
        })
    }

    private const val MOST = 12
}

/**
 * The other ways to show one day. The full one is in [TodayScreen]. Each one leaves things out, so a tap on a session
 * always leads to all of it: its topic, its place and every change that is possible.
 */
class DayViews(private val screen: TodayScreen, private val sessions: List<Session>) {
    private val app = screen.app
    private val ui = app.ui
    private val date = screen.date
    private val today = app.planner.today
    private val now = app.nowMinutes()
    private val placed = sessions.filter { it.at != null }.sortedBy { it.at }
    private val busy = app.planner.busyOn(date)
    private val wake = busy.filter { it.kind == DayLayout.Kind.SLEEP && it.from == 0 }.maxOfOrNull { it.to } ?: 0
    private val next: Session? = if (date == today) placed.firstOrNull { it.status == null && it.end!! > now } else null

    /** The rows of the day. [entering] is true when the day comes on, so that a ring may be drawn slowly. */
    fun rows(style: DayStyle, entering: Boolean): List<View> = when (style) {
        DayStyle.FULL -> emptyList()
        DayStyle.SHORT -> short()
        DayStyle.FOCUS -> focus(entering)
        DayStyle.GRID -> listOf(grid())
        DayStyle.CLOCK -> clock(entering)
        else -> DayLooks(screen, sessions, entering).rows(style)
    }

    private fun tone(s: Session) = Colors.of(s.goal, app.state.goals)
    private fun tag(s: Session) = tag(s, date, today, now, s === next)
    private fun span(s: Session) = "${Words.time(s.at!!)} to ${Words.time(s.end!!)}"

    // ---- in short: one line for each session, and all of it on a tap ----

    private fun short(): List<View> = ui.run {
        val lines = mutableListOf<Pair<Int, View>>()
        for (b in busy) if (b.kind == DayLayout.Kind.EVENT) lines += b.from to event(b)
        else if (b.kind == DayLayout.Kind.FIXED) lines += b.from to row(note(Words.time(b.from)).time(), note("${b.name}, until ${Words.time(b.to)}").grow(), gap = 10).pad(0, 5)
        for (s in placed) lines += s.at!! to shortRow(s)
        lines.sortedBy { it.first }.map { it.second }
    }

    private fun View.time() = apply { layoutParams = LinearLayout.LayoutParams(ui.dp(if (ui.bigText) 84 else 70), WRAP_CONTENT) }

    private fun event(b: DayLayout.Busy): View = ui.run {
        val e = app.state.events.firstOrNull { it.name == b.name && (it.date == date || it.date.plusDays(1) == date) }
        val r = row(text(Words.time(b.from), 14f, Weight.SEMI).time(), text("${b.name}, until ${Words.time(b.to)}", 15f, Weight.SEMI).grow(), gap = 10).pad(0, 9)
        if (e == null) r else r.tap("${b.name}, change") { Sheets.event(app, e) }
    }

    private fun shortRow(s: Session): View = ui.run {
        val name = Alerts.label(s)
        val tone = tone(s)
        val arrow = icon(Icon.NEXT, Colors.MUTED, 18)
        val mark = when (s.status) {
            Status.DONE, Status.SHORT -> icon(Icon.YES, tone.text, 18, 3f).also { if (screen.justDone(s.slot)) Motion.pop(it) }
            null -> if (s === next) pill(if (s.at!! <= now) "Now" else "Next", Colors.INK, Colors.ON_INK).fit() else arrow
            else -> pill(if (s.status == Status.MISSED) "Missed" else "Continues", Colors.PALE).fit()
        }
        val quiet = s.status != null
        val head = row(text(Words.time(s.at!!), 14f, Weight.SEMI, if (quiet) Colors.MUTED else Colors.INK).time(),
            View(app).apply { background = shape(tone.dot, 2); layoutParams = LinearLayout.LayoutParams(dp(4), dp(26)) },
            text(name, 16f, Weight.BOLD, if (quiet) Colors.MUTED else Colors.INK).grow(), mark, gap = 10).pad(0, 9)
        // It opens and closes where it is. Only one is open at a time.
        val room = column()
        fun paint(open: Boolean) {
            room.removeAllViews()
            if (open) room.addView(details(s).apply { setPadding(0, dp(2), 0, dp(14)) })
            arrow.rotation = if (open) -90f else 90f
            head.tap("$name at ${Words.time(s.at!!)}, ${if (open) "show less" else "show all"}") {
                (head.parent?.parent?.parent as? ViewGroup)?.let(Motion::resize)
                screen.allSources = false
                if (screen.open == s.slot) screen.open = null else { opened?.invoke(); screen.open = s.slot }
                paint(screen.open == s.slot)
            }
            if (open) opened = { screen.open = null; paint(false) } else if (screen.open == null) opened = null
        }
        paint(screen.open == s.slot)
        column(column(head, room), line())
    }

    /** Closes the row that is open. */
    private var opened: (() -> Unit)? = null

    /** All that belongs to a session: what, when, where, what to open, the note, and the way to every change. */
    private fun details(s: Session): View = ui.run {
        val tone = tone(s)
        val c = column()
        for (t in s.topics) c.add(text(t, 16f, Weight.SEMI), 2)
        c.add(note(listOfNotNull("${span(s)}, ${Words.length(s.length)}", if (s.continued) "goes on from last time" else if (s.again) "once more" else null, s.shiftedFor?.let { "moved for $it" }).joinToString(". ")), 3)
        if (s.status == null) app.state.note(s.goal.id, s.number)?.let { c.add(text("Note: ${it.text}", 14.5f), 6) }
        if (s.status == null) Sheets.run { sources(app, s, screen.allSources) { screen.allSources = true; app.refresh() } }?.let { c.add(it, 10) }
        c.add(Flow(app, 8, 8).apply {
            if (s.status == null && date <= today) addView(pill(if (s.goal.isHabit) "Done" else if (s.classes > 1) "All of it is done" else "Completed", tone.fill, tone.text) { Sheets.done(app, s) })
            addView(pill(if (s.status == null) "Move, swap or change" else "Change", Colors.PALE) { Sheets.session(app, s) })
        }, 12)
        c
    }

    // ---- now and next: one session large, the others small ----

    private fun focus(entering: Boolean): List<View> = ui.run {
        val out = mutableListOf<View>()
        val open = placed.filter { it.status == null && (date != today || it.end!! > now) }
        val big = open.firstOrNull()
        if (big != null) {
            val tone = tone(big)
            val runs = date == today && big.at!! <= now
            val inside = busy.firstOrNull { date == today && !runs && it.kind != DayLayout.Kind.SLEEP && now in it.from until it.to }
            if (inside != null) out += note("${inside.name} until ${Words.time(inside.to)}")
            val left = if (runs) big.end!! - now else big.at!! - now
            val ring = Ring(app, tone.dot, fade(tone.dot, .25f), if (runs) 1f - left / big.length.toFloat() else 0f)
            if (entering) Motion.grow(ring) { ring.shown = it } else ring.shown = 1f
            val dial = FrameLayout(app).apply {
                addView(ring, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                val words = if (date != today) listOf(Words.time(big.at!!), Words.length(big.length)) else if (runs) listOf(Words.length(left), "left") else listOf("in ${Words.length(left)}", Words.time(big.at!!))
                addView(column(text(words[0], if (words[0].length > 9) 15f else 19f, Weight.HEAVY, tone.text, center = true), text(words[1], 13f, Weight.SEMI, tone.text, center = true)), FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, android.view.Gravity.CENTER))
                layoutParams = LinearLayout.LayoutParams(dp(if (bigText) 148 else 116), dp(if (bigText) 148 else 116))
            }
            val words = column(text(if (runs) "Now" else if (date == today) "Next" else "First", 14f, Weight.BOLD, tone.text), text(Alerts.label(big), 21f, Weight.HEAVY, tone.text), big.topic?.let { text(it, 15f, color = tone.text) }, gap = 2)
            val places = big.places.ifEmpty { big.sources.take(1) }
            val card = column(if (bigText) column(words, dial.apply { (layoutParams as LinearLayout.LayoutParams).gravity = android.view.Gravity.CENTER_HORIZONTAL }, gap = 12) else row(words.grow(), dial, gap = 12))
            for (p in places) card.add(row(icon(if (p.url != null) Icon.LINK else Icon.PAGE, tone.text, 16), text(p.name, 14f, Weight.SEMI, tone.text).grow(), gap = 8).pad(0, 8).also { v -> p.url?.let { u -> v.tap("Open ${p.name}") { app.openWeb(u) } } }, 8)
            card.add(Flow(app, 8, 8).apply {
                if (date <= today) addView(pill(if (big.goal.isHabit) "Done" else if (big.classes > 1) "All of it is done" else "Completed", Colors.INK, Colors.ON_INK) { Sheets.done(app, big) })
                if (date == today) addView(pill(if (Focus.current(app)?.slot == big.slot) "Open the timer" else "Start the timer", Colors.CARD) { if (Focus.current(app)?.slot != big.slot) Focus.start(app, big); app.show(FocusScreen(app, big.slot)) })
                addView(pill("All details", Colors.CARD) { Sheets.session(app, big) })
            }, 12)
            card.box(tone.fill, 24).pad(18, 16)
            card.tap("${Alerts.label(big)}, ${span(big)}, all details") { Sheets.session(app, big) }
            out += card
        }
        val later = open.drop(1)
        val events = busy.filter { it.kind == DayLayout.Kind.EVENT && (date != today || it.to > now) }
        if (later.isNotEmpty() || events.isNotEmpty()) out += heading("After that").apply { setPadding(0, dp(10), 0, 0) }
        out += (later.map { it.at!! to plain(it) } + events.map { it.from to event(it) }).sortedBy { it.first }.map { it.second }
        val over = placed - open.toSet()
        if (over.isNotEmpty()) {
            val done = placed.count { it.status == Status.DONE || it.status == Status.SHORT }
            val room = column()
            val button = pill("", Colors.PALE) { }.fit()
            fun paint() {
                button.text = if (screen.earlier) "Hide" else "Show"
                room.removeAllViews(); if (screen.earlier) for (s in over) room.add(plain(s))
            }
            button.setOnClickListener { (room.parent?.parent as? ViewGroup)?.let(Motion::resize); screen.earlier = !screen.earlier; paint() }
            paint()
            out += column(row(heading("$done of ${placed.size} done").grow(), button), bar(listOf(Colors.VIVID to done.toFloat()), placed.size.toFloat(), 8), room, gap = 6).apply { setPadding(0, dp(12), 0, dp(4)) }
        }
        out
    }

    /** A session in one line, which opens it. */
    private fun plain(s: Session): View = ui.run {
        val tone = tone(s)
        val quiet = s.status != null
        val word = tag(s)?.first?.takeIf { it != "Next" }
        row(text(Words.time(s.at!!), 14f, Weight.SEMI, if (quiet) Colors.MUTED else Colors.INK).time(), dot(tone.dot), text(Alerts.label(s), 16f, Weight.BOLD, if (quiet) Colors.MUTED else Colors.INK).grow(),
            word?.let { pill(it, Colors.PALE).fit().also { v -> if (screen.justDone(s.slot)) Motion.pop(v) } }, gap = 10).pad(0, 11).tap("${Alerts.label(s)} at ${Words.time(s.at!!)}") { Sheets.session(app, s) }
    }

    // ---- the time grid: as long as it takes, as in a calendar ----

    private fun grid(): View = ui.run {
        val g = Grid(app, wake, busy.filter { it.kind == DayLayout.Kind.SLEEP && it.to == DayLayout.DAY }.minOfOrNull { it.from } ?: DayLayout.DAY, if (date == today) now else null)
        for (b in busy) if (b.kind != DayLayout.Kind.SLEEP) {
            val v = text(b.name, 13.5f, Weight.SEMI, if (b.kind == DayLayout.Kind.EVENT) Colors.INK else Colors.MUTED).box(Colors.PALE, 10, if (b.kind == DayLayout.Kind.EVENT) Colors.INK else null).pad(10, 5)
            app.state.events.firstOrNull { b.kind == DayLayout.Kind.EVENT && it.name == b.name && (it.date == date || it.date.plusDays(1) == date) }?.let { e -> v.tap("${b.name}, change") { Sheets.event(app, e) } }
            g.add(b.from, b.to, v, fixed = b.kind == DayLayout.Kind.FIXED)
        }
        for (s in placed) {
            val tone = tone(s)
            val missed = s.status == Status.MISSED
            val ink = if (missed) Colors.RED else tone.text
            val name = Alerts.label(s)
            val word = tag(s)?.first
            val v = column(row(text(name, 14.5f, Weight.BOLD, ink).grow(), word?.let { text(it, 12.5f, Weight.BOLD, ink).fit().also { v -> if (screen.justDone(s.slot)) Motion.pop(v) } }, gap = 6),
                if (s.length >= LONG) s.topic?.let { text(it, 13f, color = ink) } else null)
                .box(if (missed) Colors.PAPER else tone.fill, 10, if (missed) Colors.RED else if (s === next) Colors.INK else null).pad(10, 5)
            g.add(s.at!!, minOf(DayLayout.DAY, s.end!!), v.tap("$name, ${span(s)}") { Sheets.session(app, s) })
        }
        g
    }

    // ---- the day clock: 24 hours as a ring ----

    private fun clock(entering: Boolean): List<View> = ui.run {
        val chosen = placed.firstOrNull { it.slot == screen.open } ?: next ?: placed.firstOrNull { it.status == null } ?: placed.firstOrNull()
        val parts = busy.map { Dial.Part(it.from, it.to, if (it.kind == DayLayout.Kind.SLEEP) Colors.SLEEP else Colors.FIXED_DOT, false, null) } +
            placed.map { Dial.Part(it.at!!, it.end!!, if (it.status == Status.MISSED) Colors.RED else tone(it).dot, it.status == Status.DONE || it.status == Status.SHORT, it.slot) }
        val dial = Dial(app, parts, chosen?.slot, if (date == today) now else null) { screen.choose(it) }
        if (entering) Motion.grow(dial) { dial.shown = it } else dial.shown = 1f
        val used = DayLayout.merge(busy + placed.map { DayLayout.Busy(it.at!!, minOf(DayLayout.DAY, it.end!!), "", DayLayout.Kind.SESSION) }).sumOf { it.to - it.from }
        val done = placed.count { it.status == Status.DONE || it.status == Status.SHORT }
        val middle = column(text(if (placed.isEmpty()) "Free" else "$done of ${placed.size}", 26f, Weight.HEAVY, center = true), text(if (placed.isEmpty()) "no sessions" else "done", 14f, Weight.SEMI, Colors.MUTED, center = true), note("${Words.length(DayLayout.DAY - used)} free").apply { gravity = android.view.Gravity.CENTER_HORIZONTAL })
        val whole = FrameLayout(app).apply {
            addView(dial, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)); addView(middle, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, android.view.Gravity.CENTER))
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(DIAL))
        }
        val out = mutableListOf<View>(whole)
        // The ring can only be seen and touched. These say the same in words.
        if (placed.isNotEmpty()) out += Flow(app, 8, 8).apply {
            for (s in placed) addView(row(dot(tone(s).dot, 10), text("${Words.time(s.at!!)} ${s.goal.spec.name}", 14f, Weight.SEMI, if (s === chosen) Colors.ON_INK else Colors.INK), gap = 7).box(if (s === chosen) Colors.INK else Colors.PALE, 20).pad(12, 9).apply { minimumHeight = dp(44); isSelected = s === chosen }.tap("${Alerts.label(s)} at ${Words.time(s.at!!)}") { screen.choose(s.slot) })
        }
        for (b in busy) if (b.kind == DayLayout.Kind.EVENT) out += event(b)
        if (chosen != null) out += column(row(text(Alerts.label(chosen), 18f, Weight.HEAVY).grow(), tag(chosen)?.let { pill(it.first, Colors.INK, Colors.ON_INK).fit().also { v -> if (screen.justDone(chosen.slot)) Motion.pop(v) } }), details(chosen), gap = 2).box(Colors.PAPER, 20, Colors.LINE).pad(16, 14)
        out
    }

    companion object {
        private const val LONG = 60
        private const val DIAL = 280

        /** The word at a session, and whether it stands out: Done, Next, Now, Missed. */
        fun tag(s: Session, date: java.time.LocalDate, today: java.time.LocalDate, now: Int, next: Boolean): Pair<String, Boolean>? = when {
            s.status == Status.DONE -> "Done" to false
            s.status == Status.SHORT -> "Short" to false
            s.status == Status.PART -> "Continues" to false
            s.status == Status.MISSED -> "Missed" to true
            next -> (if (s.at!! <= now) "Now" else "Next") to true
            date == today && s.end!! <= now -> "Finished?" to true
            else -> null
        }
    }
}

/** How much of a session is over, as a ring. */
private class Ring(c: Context, private val color: Int, private val back: Int, private val part: Float) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    var shown = 0f; set(v) { field = v; invalidate() }
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onDraw(c: Canvas) {
        val w = 9 * resources.displayMetrics.density
        paint.strokeWidth = w
        val r = RectF(w / 2, w / 2, width - w / 2, height - w / 2)
        paint.color = back; c.drawArc(r, 0f, 360f, false, paint)
        paint.color = color; if (part > 0) c.drawArc(r, -90f, 360 * part * shown, false, paint)
    }
}

/** 24 hours on a ring, midnight on top. A touch on a session chooses it. */
private class Dial(private val app: MainActivity, private val parts: List<Part>, private val chosen: String?, private val now: Int?, private val pick: (String) -> Unit) : View(app) {
    class Part(val from: Int, val to: Int, val color: Int, val done: Boolean, val slot: String?)

    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 12 * d; typeface = app.ui.font(Weight.SEMI) }
    var shown = 0f; set(v) { field = v; invalidate() }
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    private val thick get() = 26 * d
    // The words at the sides are wide, those above and below only high.
    private val radius get() = min(width / 2f - 52 * d, height / 2f - 26 * d) - thick / 2
    private fun angle(min: Int) = min / DayLayout.DAY.toFloat() * 360f

    override fun onDraw(c: Canvas) {
        val x = width / 2f; val y = height / 2f; val r = radius
        val box = RectF(x - r, y - r, x + r, y + r)
        paint.style = Paint.Style.STROKE; paint.strokeCap = Paint.Cap.BUTT
        paint.strokeWidth = thick; paint.color = Colors.PALE; c.drawArc(box, 0f, 360f, false, paint)
        for (p in parts) {
            val sweep = (angle(p.to) - angle(p.from)) * shown
            paint.color = p.color; paint.strokeWidth = if (p.slot == null) thick * .55f else if (p.slot == chosen) thick * 1.35f else thick
            c.drawArc(box, angle(p.from) - 90 + .6f, maxOf(.8f, sweep - 1.2f), false, paint)
            if (p.done) mark(c, x, y, r, (p.from + p.to) / 2)
        }
        words.color = Colors.MUTED
        for (h in 0 until 24 step 3) {
            val a = Math.toRadians(angle(h * 60) - 90.0); val far = r + thick * .7 + (if (h % 12 == 6) 20 else 12) * d
            c.drawText(if (h % 6 == 0) Words.time(h * 60) else "${if (Words.clock24) h else (h + 11) % 12 + 1}", x + (cos(a) * far).toFloat(), y + (sin(a) * far).toFloat() + 4 * d, words)
        }
        if (now != null) {
            val a = Math.toRadians(angle(now) - 90.0); paint.style = Paint.Style.STROKE; paint.strokeCap = Paint.Cap.ROUND; paint.strokeWidth = 3 * d; paint.color = Colors.RED
            c.drawLine(x + (cos(a) * (r - thick)).toFloat(), y + (sin(a) * (r - thick)).toFloat(), x + (cos(a) * (r + thick * .7)).toFloat(), y + (sin(a) * (r + thick * .7)).toFloat(), paint)
        }
    }

    private fun mark(c: Canvas, x: Float, y: Float, r: Float, at: Int) {
        val a = Math.toRadians(angle(at) - 90.0); val mx = x + (cos(a) * r).toFloat(); val my = y + (sin(a) * r).toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * d; strokeCap = Paint.Cap.ROUND; color = Colors.PAPER }
        c.drawLine(mx - 4 * d, my, mx - 1 * d, my + 3.5f * d, p); c.drawLine(mx - 1 * d, my + 3.5f * d, mx + 5 * d, my - 4 * d, p)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val dx = e.x - width / 2f; val dy = e.y - height / 2f; val far = hypot(dx, dy)
        if (far < radius - thick * 1.6f || far > radius + thick * 1.4f) return false
        if (e.action == MotionEvent.ACTION_UP) {
            val min = ((Math.toDegrees(atan2(dy, dx).toDouble()) + 450) % 360 / 360 * DayLayout.DAY).toInt()
            // Short sessions are thin on the ring, so the nearest one within half an hour counts.
            parts.filter { it.slot != null }.minByOrNull { if (min in it.from until it.to) 0 else kotlin.math.min(kotlin.math.abs(min - it.from), kotlin.math.abs(min - it.to)) }
                ?.takeIf { min in it.from - 30..it.to + 30 }?.let { performClick(); pick(it.slot!!) }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}

/** Blocks as high as they are long, with a line for each hour. Long fixed hours are drawn shorter, so that the day fits. */
private class Grid(private val app: MainActivity, private val start: Int, private val end: Int, private val now: Int?) : ViewGroup(app) {
    private class Item(val from: Int, val to: Int, val view: View, val fixed: Boolean) { var y = 0; var x = 0 }

    private val d = resources.displayMetrics.density
    private val items = mutableListOf<Item>()
    private val scale = resources.configuration.fontScale * app.ui.textScale
    private val hour = 82 * d
    private val side = ((58 * scale.coerceIn(1f, 1.5f)) * d).toInt()
    private var edges = listOf<Int>()
    private var tops = floatArrayOf()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12.5f * scale * d; typeface = app.ui.font(Weight.SEMI); color = Colors.MUTED }

    init { setWillNotDraw(false) }

    fun add(from: Int, to: Int, v: View, fixed: Boolean = false) {
        val a = maxOf(start, from); val b = min(end, to)
        if (a < b) { items += Item(a, b, v, fixed); addView(v) }
    }

    private fun squeezed(a: Int, b: Int) = items.any { it.fixed && it.to - it.from >= 120 && it.from <= a && b <= it.to }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws)
        edges = (items.flatMap { listOf(it.from, it.to) } + start + end).distinct().sorted()
        val high = FloatArray(maxOf(0, edges.size - 1)) { i -> val m = edges[i + 1] - edges[i]; if (squeezed(edges[i], edges[i + 1])) hour * .9f * m / items.first { it.fixed && it.from <= edges[i] && edges[i + 1] <= it.to }.let { it.to - it.from } else hour * m / 60 }
        for (x in items) {
            // Things at the same time stand side by side.
            val same = items.filter { it.from < x.to && x.from < it.to }
            val wide = (w - side) / same.size
            x.x = side + wide * same.indexOf(x)
            x.view.measure(MeasureSpec.makeMeasureSpec(wide - (3 * d).toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val mine = high.indices.filter { edges[it] >= x.from && edges[it + 1] <= x.to }
            val has = mine.sumOf { high[it].toDouble() }.toFloat(); val needs = x.view.measuredHeight + 4 * d
            if (needs > has) for (i in mine) high[i] *= needs / has
        }
        tops = FloatArray(edges.size); for (i in high.indices) tops[i + 1] = tops[i] + high[i]
        for (x in items) {
            x.y = y(x.from).toInt()
            x.view.measure(MeasureSpec.makeMeasureSpec(x.view.measuredWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec((y(x.to) - y(x.from) - 3 * d).toInt(), MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(w, (tops.last() + 14 * d).toInt())
    }

    private fun y(min: Int): Float {
        val i = (edges.indexOfLast { it <= min }).coerceIn(0, maxOf(0, edges.size - 2))
        return if (edges.size < 2) 0f else tops[i] + (tops[i + 1] - tops[i]) * (min - edges[i]).toFloat() / (edges[i + 1] - edges[i])
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (x in items) { val top = x.y + (7 * d).toInt(); x.view.layout(x.x, top, x.x + x.view.measuredWidth, top + x.view.measuredHeight) }
    }

    override fun onDraw(c: Canvas) {
        paint.color = Colors.LINE; paint.strokeWidth = d
        var last = -100f
        for (h in (start + 59) / 60..end / 60) {
            val m = h * 60
            if (items.any { it.fixed && it.to - it.from >= 120 && it.from < m && m < it.to }) continue
            val y = y(m) + 7 * d
            c.drawLine(side.toFloat(), y, width.toFloat(), y, paint)
            if (y - last >= words.textSize * 1.2f && (now == null || kotlin.math.abs(y - y(now) - 7 * d) > words.textSize)) { c.drawText(Words.time(m), 0f, y + words.textSize * .36f, words); last = y }
        }
    }

    override fun dispatchDraw(c: Canvas) {
        super.dispatchDraw(c)
        if (now == null || now < start || now > end) return
        val y = y(now) + 7 * d
        paint.color = Colors.RED; paint.strokeWidth = 2 * d
        c.drawLine(side.toFloat(), y, width.toFloat(), y, paint); c.drawCircle(side.toFloat(), y, 4 * d, paint)
        val p = Paint(words).apply { color = Colors.RED }
        c.drawText(Words.time(now), 0f, y + words.textSize * .36f, p)
    }
}

/** A small drawing of a layout, for the person who chooses one. */
class Sketch(c: Context, private val style: DayStyle) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tones = Colors.palette.tones
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onDraw(c: Canvas) {
        val u = width / 24f; val round = 1.4f * u
        fun box(x: Float, y: Float, w: Float, h: Float, color: Int) { p.style = Paint.Style.FILL; p.color = color; c.drawRoundRect(x * u, y * u, (x + w) * u, (y + h) * u, round, round, p) }
        fun dot(i: Int) = Colors.full(tones[i % tones.size].dot)
        fun line(x: Float, y: Float, w: Float) = box(x, y, w, 1.8f, Colors.MUTED)
        when (style) {
            DayStyle.FULL -> { box(0f, 0f, 24f, 3f, Colors.LINE); for (i in 0..2) { box(0f, 6f + i * 9, 4f, 2f, Colors.LINE); box(6f, 5f + i * 9, 18f, 7.4f, dot(i)) } }
            DayStyle.SHORT -> for (i in 0..5) { box(0f, 1.5f + i * 5, 4f, 2f, Colors.LINE); box(6f, .6f + i * 5, 1.4f, 3.8f, dot(i)); box(9f, 1.5f + i * 5, 11f - i % 3 * 2, 2f, Colors.MUTED) }
            DayStyle.FOCUS -> { box(0f, 0f, 24f, 16f, dot(1)); p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * u; p.color = Colors.PAPER; c.drawCircle(17f * u, 8f * u, 4.2f * u, p); for (i in 0..1) { box(0f, 20f + i * 5, 2.4f, 2.4f, dot(i + 2)); box(5f, 20.2f + i * 5, 13f, 2f, Colors.MUTED) } }
            DayStyle.GRID -> { for (i in 0..5) box(5f, 1f + i * 5.6f, 19f, .5f, Colors.LINE); box(6f, 1.5f, 17f, 4f, dot(0)); box(6f, 9f, 17f, 8f, dot(1)); box(6f, 21f, 17f, 5f, dot(3)) }
            DayStyle.CLOCK -> { p.style = Paint.Style.STROKE; p.strokeWidth = 4f * u; val r = RectF(3f * u, 4f * u, 21f * u, 22f * u); p.color = Colors.LINE; c.drawArc(r, 0f, 360f, false, p); for (i in 0..2) { p.color = dot(i); c.drawArc(r, -80f + i * 95, 55f, false, p) }; box(4f, 26f, 16f, 2f, Colors.MUTED) }
            DayStyle.CALM -> { box(0f, .5f, 24f, 1.6f, dot(0)); box(6f, 5f, 18f, 3f, Colors.LINE); box(6f, 9.5f, 18f, 9f, dot(1)); box(6f, 20f, 18f, 5f, dot(2)); box(6f, 26.5f, 18f, 3f, Colors.LINE); for (y in listOf(5.5f, 10.5f, 21f, 27f)) box(0f, y, 4f, 1.8f, Colors.LINE) }
            DayStyle.LINE -> { box(3.2f, 2f, .8f, 27f, Colors.LINE); for ((i, y) in listOf(1f, 8f, 20f, 27f).withIndex()) box(1.6f, y, 4f, 4f, dot(i)); line(9f, 2f, 10f); box(9f, 7f, 15f, 9f, dot(1)); line(9f, 21f, 12f); line(9f, 28f, 9f) }
            DayStyle.PARTS -> for (i in 0..2) { box(0f, i * 10.4f, 9f, 2f, Colors.INK); box(0f, 3.4f + i * 10.4f, 24f, 5.4f, Colors.LINE); box(1.6f, 4.8f + i * 10.4f, 2.6f, 2.6f, dot(i)); line(6.5f, 5.2f + i * 10.4f, 12f) }
            DayStyle.STRIP -> { for (i in 0..6) box(i * 3.5f, 0f, 2.8f, 5f, if (i == 2) Colors.INK else Colors.LINE); for (i in 0..3) { box(0f, 9f + i * 6, 4f, 2f, Colors.LINE); box(6f, 8f + i * 6, 1.2f, 4.2f, dot(i)); line(9f, 9f + i * 6, 11f - i % 2 * 3) } }
            DayStyle.NOW -> { box(0f, 0f, 24f, 12f, dot(1)); box(2f, 8f, 20f, 1.6f, Colors.PAPER); box(0f, 15f, 24f, 6f, Colors.LINE); box(1.6f, 16f, 1f, 4f, dot(2)); line(4.5f, 17.2f, 12f); line(0f, 24f, 15f); line(0f, 28f, 12f) }
            DayStyle.CARDS -> { box(0f, 0f, 24f, 12f, dot(1)); box(0f, 13.4f, 11.4f, 8f, dot(0)); box(12.6f, 13.4f, 11.4f, 8f, dot(2)); box(0f, 22.8f, 11.4f, 8f, dot(3)); box(12.6f, 22.8f, 11.4f, 8f, dot(4)) }
        }
    }
}
