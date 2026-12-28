package app.goaltracker.core

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/** Three quick answers at the end of a day. [slept] is about the night before it, and [energy] goes from 1, low, to 3, good. */
data class Evening(val date: LocalDate, val slept: Boolean? = null, val moved: Boolean? = null, val energy: Int? = null) {
    val any: Boolean get() = slept != null || moved != null || energy != null
}

/** Time that the timer counted, for one goal on one day. */
data class Studied(val goalId: Int, val date: LocalDate, val minutes: Int)

/** What the answers say after some weeks. It compares days and never claims a cause. */
object Evenings {
    val ENERGY = listOf("Low", "Okay", "Good")
    /** Fewer days than this say nothing. */
    const val ENOUGH = 4
    private const val CLEAR = 0.1
    private const val BACK = 120L
    private val SPORT = Regex("""\b(gym|work ?outs?|exercise|yoga|run|running|jog|jogging|swim|swimming|walk|walking|cycling|sports?|badminton|tennis|football|cricket|fitness|training)\b""", RegexOption.IGNORE_CASE)

    fun of(state: AppState, date: LocalDate): Evening = state.evenings.firstOrNull { it.date == date } ?: Evening(date)

    /** The person's own workout on this day, when a habit is named like one. */
    fun workout(planner: Planner, date: LocalDate): Session? = planner.sessionsOn(date).filter { it.goal.isHabit && SPORT.containsMatchIn(it.goal.spec.name) }.let { l -> l.firstOrNull { it.status == null } ?: l.firstOrNull() }

    /** Saves the answers. The one about the workout also answers the habit, when that is still open. */
    fun save(planner: Planner, e: Evening): AppState {
        val s = planner.state
        val with = s.copy(evenings = (s.evenings.filter { it.date != e.date } + listOfNotNull(e.takeIf { it.any })).sortedBy { it.date })
        val w = workout(planner, e.date)?.takeIf { it.status == null } ?: return with
        return when (e.moved) { true -> Actions.mark(with, w, Status.DONE); false -> if (planner.today > e.date || w.at != null) Actions.mark(with, w, Status.MISSED) else with; null -> with }
    }

    /** [yes] and [no] are shares of the plan that were done, from 0 to 1. */
    data class Pattern(val yes: Double, val no: Double, val yesDays: Int, val noDays: Int) { val clear: Boolean get() = abs(yes - no) >= CLEAR }
    data class Look(val days: Int, val slept: Pattern?, val moved: Pattern?, val best: DayOfWeek?, val bestShare: Double)

    fun look(planner: Planner): Look {
        val days = planner.state.evenings.filter { it.any && it.date <= planner.today && it.date >= planner.today.minusDays(BACK) }.mapNotNull { e -> planner.share(e.date)?.let { e to it } }
        fun split(f: (Evening) -> Boolean?): Pattern? {
            val y = days.filter { f(it.first) == true }.map { it.second }; val n = days.filter { f(it.first) == false }.map { it.second }
            return if (y.size < ENOUGH || n.size < ENOUGH) null else Pattern(y.average(), n.average(), y.size, n.size)
        }
        val week = days.groupBy({ it.first.date.dayOfWeek }, { it.second }).filterValues { it.size >= 3 }.mapValues { it.value.average() }
        val best = week.maxByOrNull { it.value }?.takeIf { b -> week.size >= 3 && b.value - week.filterKeys { it != b.key }.values.average() >= CLEAR }
        return Look(days.size, split { it.slept }, split { it.moved }, best?.key, best?.value ?: 0.0)
    }

    fun percent(share: Double): String = "${(share * 100).roundToInt()}%"

    // ---- the timer ----

    /** Adds what the timer counted. Less than a minute is nothing. */
    fun studied(state: AppState, goalId: Int, date: LocalDate, minutes: Int): AppState {
        if (minutes < 1 || state.goal(goalId) == null) return state
        val old = state.studied.firstOrNull { it.goalId == goalId && it.date == date }
        return state.copy(studied = state.studied.filter { it !== old } + Studied(goalId, date, (old?.minutes ?: 0) + minutes))
    }

    /** Minutes with the timer for each goal, from [from] to [to]. */
    fun studied(state: AppState, from: LocalDate, to: LocalDate): Map<Int, Int> = state.studied.filter { it.date in from..to }.groupBy { it.goalId }.mapValues { (_, l) -> l.sumOf { it.minutes } }
}
