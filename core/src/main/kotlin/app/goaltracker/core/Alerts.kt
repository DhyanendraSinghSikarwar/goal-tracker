package app.goaltracker.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/** One notification. [key] stays the same when the schedule is worked out again. */
data class Alert(
    val key: String,
    val kind: Kind,
    val time: LocalDateTime,
    val title: String,
    val text: String,
    val slot: String? = null,
    val shortMinutes: Int? = null,
) {
    enum class Kind { START, ASK, BACKUP, REVIEW, REOPEN, DAY, EVENING }
}

object Alerts {
    /** Alerts for the next [days] days, soonest first. The app sets them again whenever something changes. */
    fun upcoming(planner: Planner, now: LocalDateTime, days: Int = 14, max: Int = 120): List<Alert> {
        val set = planner.state.settings
        val out = mutableListOf<Alert>()
        for (n in 0L until days) {
            val date = now.toLocalDate().plusDays(n)
            val all = planner.sessionsOn(date)
            set.morning?.let { at -> day(planner, date, all)?.let { (title, text) -> out += Alert("day|$date", Alert.Kind.DAY, date.atStartOfDay().plusMinutes(at.toLong()), title, text) } }
            set.evening?.let { at -> if (!Evenings.of(planner.state, date).any) out += Alert("evening|$date", Alert.Kind.EVENING, date.atStartOfDay().plusMinutes(at.toLong()), "How was your day?", "Sleep, workout and energy. Three taps.") }
            for (s in all) {
                val at = s.at ?: continue
                val name = label(s)
                val start = date.atStartOfDay().plusMinutes(at.toLong())
                val backup = s.goal.spec.backup
                if (s.status == Status.MISSED && backup?.at != null) {
                    out += Alert("backup|${s.slot}", Alert.Kind.BACKUP, date.atStartOfDay().plusMinutes(backup.at.toLong()), "Your backup plan for ${s.goal.spec.name}", backup.text, s.slot, backup.length)
                }
                if (s.status != null) continue
                out += Alert(
                    "start|${s.slot}", Alert.Kind.START, start.minusMinutes(set.alertMinutes.toLong()),
                    if (set.alertMinutes == 0) "$name starts now" else "$name starts in ${set.alertMinutes} minutes",
                    listOfNotNull("${Words.time(at)} to ${Words.time(at + s.length)}", if (s.continued) "Goes on from last time" else if (s.again) "Once more" else null, s.topic, where(s)?.let { "Where: $it" }).joinToString(". "),
                    s.slot, backup?.length,
                )
                if (set.askAfter) out += Alert(
                    "ask|${s.slot}", Alert.Kind.ASK, start.plusMinutes(s.length.toLong()), question(s),
                    listOfNotNull(name, s.topic).joinToString(". "), s.slot,
                )
            }
            if (date.dayOfWeek == DayOfWeek.SUNDAY && planner.state.goals.any { it.active }) {
                out += Alert("review|$date", Alert.Kind.REVIEW, date.atTime(20, 0), "Look back at your week", "It takes 5 minutes.")
            }
        }
        val soon = out.filter { it.time > now }.sortedBy { it.time }.take(max)
        // Alerts are only planned for two weeks. Say so before they run out.
        val last = soon.lastOrNull()?.time ?: return soon
        return soon + Alert("reopen", Alert.Kind.REOPEN, last, "Open the app to keep your alerts", "Alerts are planned two weeks ahead.")
    }

    /** The plan of one day in two lines, or null when nothing is planned. */
    private fun day(planner: Planner, date: LocalDate, all: List<Session>): Pair<String, String>? {
        val open = all.filter { it.status == null && it.at != null }
        val todos = planner.state.todosOn(date, planner.today).filter { it.done == null }
        if (open.isEmpty() && todos.isEmpty()) return null
        val count = listOfNotNull(if (open.isEmpty()) null else Words.count(open.size, "session"), if (todos.isEmpty()) null else Words.count(todos.size, "thing") + " to do")
        return "Today: ${count.joinToString(" and ")}" to (open.map { "${Words.time(it.at!!)} ${label(it)}" } + todos.map { it.text }).joinToString("\n")
    }

    /** Where to do it. When the plan names no place, what to practise from: "Two Sum, and 2 more". Null when it says neither. */
    fun where(s: Session): String? = s.places.takeIf { it.isNotEmpty() }?.joinToString("; ") { it.name } ?: s.sources.takeIf { it.isNotEmpty() }?.let { it.first().name + if (it.size > 1) ", and ${it.size - 1} more" else "" }

    /** Asked when the time of a session is over, and again in the app until there is an answer. */
    fun question(s: Session): String = if (s.goal.isHabit) "Did you do ${s.goal.spec.name}?" else if (s.classes > 1) "Did you finish these topics?" else "Did you finish this topic?"

    fun label(s: Session): String = if (s.number == null) s.goal.spec.name else "${s.goal.spec.name} ${Words.list(s.numbers.distinct().map { it.toString() })}"
}
