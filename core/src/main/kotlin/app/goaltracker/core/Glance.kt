package app.goaltracker.core

import java.time.LocalDateTime

/** What the home screen widget says: the session that is on or comes next. */
data class Glance(val top: String, val name: String, val sub: String, val slot: String?) {
    companion object {
        fun of(state: AppState, now: LocalDateTime): Glance {
            if (!state.setUp) return Glance("Goal Tracker", "Add a plan", "Tap to begin", null)
            val today = now.toLocalDate()
            val minute = now.hour * 60 + now.minute
            val p = Planner(state, today)
            for (n in 0L..6L) {
                val d = today.plusDays(n)
                val s = p.sessionsOn(d).firstOrNull { it.status == null && it.at != null && (n > 0 || it.end!! > minute) } ?: continue
                val on = n == 0L && s.at!! <= minute
                val day = when (n) { 0L -> ""; 1L -> "Tomorrow, "; else -> "${Words.day(d.dayOfWeek)}, " }
                return Glance(if (on) "Now, until ${Words.time(s.end!!)}" else "$day${Words.time(s.at!!)}", Alerts.label(s), s.title ?: Words.length(s.length), s.slot)
            }
            return Glance("Goal Tracker", "Nothing planned", "The next 7 days are free", null)
        }
    }
}
