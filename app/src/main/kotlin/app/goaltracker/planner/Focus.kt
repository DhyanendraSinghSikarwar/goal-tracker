package app.goaltracker.planner

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.goaltracker.core.Alerts
import app.goaltracker.core.Evenings
import app.goaltracker.core.Session

/**
 * The timer of one session. It lives in a small file of its own, so it goes on when the app is closed,
 * and an alarm ends it. At the end the app asks whether the topic is finished.
 */
object Focus {
    /** [left] is set while the timer is paused. */
    data class Run(val slot: String, val name: String, val total: Long, val end: Long, val left: Long?) {
        fun left(now: Long): Long = maxOf(0, left ?: (end - now))
        val paused: Boolean get() = left != null
    }

    private const val ALARM = 900
    private const val MINUTE = 60_000L

    private fun prefs(c: Context) = c.getSharedPreferences("focus", Context.MODE_PRIVATE)

    fun current(c: Context): Run? = prefs(c).run {
        val slot = getString("slot", null) ?: return null
        Run(slot, getString("name", "") ?: "", getLong("total", 0), getLong("end", 0), getLong("left", -1).takeIf { it >= 0 })
    }

    fun start(c: Context, s: Session) {
        current(c)?.let { if (it.slot == s.slot) return; log(c, it) }
        val total = s.length * MINUTE
        save(c, Run(s.slot, Alerts.label(s), total, System.currentTimeMillis() + total, null))
    }

    fun pause(c: Context) { current(c)?.takeIf { !it.paused }?.let { save(c, it.copy(left = it.left(System.currentTimeMillis()))) } }

    fun resume(c: Context) { current(c)?.let { r -> r.left?.let { save(c, r.copy(end = System.currentTimeMillis() + it, left = null)) } } }

    fun more(c: Context) { current(c)?.let { r -> save(c, r.copy(total = r.total + 5 * MINUTE, end = r.end + 5 * MINUTE, left = r.left?.plus(5 * MINUTE))) } }

    /** The time that really ran, without the pauses, goes to its goal. */
    private fun log(c: Context, r: Run) {
        val goal = r.slot.substringBefore('|').toIntOrNull() ?: return; val minutes = ((r.total - r.left(System.currentTimeMillis())) / MINUTE).toInt()
        if (minutes > 0) Store.update(c) { Evenings.studied(it, goal, java.time.LocalDate.now(), minutes) }
    }

    fun stop(c: Context, keep: Boolean = true) { if (keep) current(c)?.let { log(c, it) }; prefs(c).edit().clear().commit(); alarm(c, null); Alarms.showTimer(c, null) }

    private fun save(c: Context, r: Run) {
        prefs(c).edit().putString("slot", r.slot).putString("name", r.name).putLong("total", r.total).putLong("end", r.end).putLong("left", r.left ?: -1).commit()
        alarm(c, r); Alarms.showTimer(c, r)
    }

    private fun alarm(c: Context, r: Run?) {
        val m = c.getSystemService(AlarmManager::class.java)
        val p = PendingIntent.getBroadcast(c, ALARM, Intent(c, AlertReceiver::class.java).setAction("timer"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (r == null || r.paused) m.cancel(p)
        else if (Alarms.exactAllowed(c)) m.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.end, p) else m.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.end, p)
    }

    /** The alarm rang. */
    fun over(c: Context) {
        val r = current(c) ?: return
        if (r.paused || r.left(System.currentTimeMillis()) > 1500) return
        stop(c)
        Alarms.ask(c, r.slot)
    }

    /** After a restart or an update. */
    fun restore(c: Context) { current(c)?.let { if (it.left(System.currentTimeMillis()) == 0L) over(c) else save(c, it) } }
}

/** The timer over the whole screen, with what to practise under it. */
class FocusScreen(app: MainActivity, private val slot: String) : Screen(app) {
    private var all = false

    private fun session(): Session? = (0L..1L).firstNotNullOfOrNull { n -> planner.sessionsOn(today.minusDays(n)).firstOrNull { it.slot == slot } }

    override fun build(): View = ui.run {
        val r = Focus.current(app)?.takeIf { it.slot == slot }
        val s = session()
        val body = column().apply {
            if (r == null) {
                add(text("The time is over", 34f, Weight.HEAVY)); add(text("Did you finish the topic, or should it come again next time?"), 6)
            } else {
                add(column(Clock(app, r).apply { textSize = 64f * textScale; typeface = font(Weight.HEAVY); setTextColor(Colors.INK); gravity = Gravity.CENTER; fontFeatureSettings = "tnum" },
                    text(if (r.paused) "paused" else "left", 16f, Weight.SEMI, center = true)).box(Colors.ACCENT, 24).pad(18, 28))
                add(row(second(if (r.paused) "Go on" else "Pause") { if (r.paused) Focus.resume(app) else Focus.pause(app); app.refresh() }.grow(), second("5 min more") { Focus.more(app); app.refresh() }.grow(), gap = 8), 12)
            }
            if (s != null) {
                s.topics.forEachIndexed { i, t -> add(heading(t), if (i == 0) 22 else 6) }
                state.note(s.goal.id, s.number)?.let { add(text(it.text).box(Colors.CREAM, 16).pad(16, 12), 10) }
                Sheets.run { sources(app, s, all) { all = true; app.refresh() } }?.let { add(it, 14) }
            }
        }
        frame(r?.name ?: s?.let(Alerts::label) ?: "Timer", null, body, main(if (r == null) "Answer" else "I’m done") { Focus.stop(app); app.back(); s?.let { Sheets.session(app, it, ended = true) } }, app::back)
    }

    /** Counts down while it is on the screen. */
    private class Clock(val app: MainActivity, val run: Focus.Run) : TextView(app) {
        private val tick = object : Runnable {
            override fun run() {
                val left = show()
                if (left == 0L) { Focus.over(app); app.refresh() } else if (!run.paused) postDelayed(this, left % 1000 + 10)
            }
        }
        init { show() }
        private fun show(): Long {
            val left = run.left(System.currentTimeMillis())
            val sec = (left + 999) / 1000
            text = if (sec >= 3600) "%d:%02d:%02d".format(java.util.Locale.US, sec / 3600, sec / 60 % 60, sec % 60) else "%d:%02d".format(java.util.Locale.US, sec / 60, sec % 60)
            return left
        }
        override fun onAttachedToWindow() { super.onAttachedToWindow(); post(tick) }
        override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
    }
}
