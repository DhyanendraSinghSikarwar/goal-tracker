package app.goaltracker.core

import java.time.DayOfWeek
import java.time.LocalDate

enum class GoalKind { COURSE, HABIT }

enum class DayPart { MORNING, AFTERNOON, EVENING, ANY }

/** What to do on a bad day. A backup keeps the habit going but never counts as the full session. */
data class Backup(val text: String, val length: Int, val at: Int?)

/** Where to practise or learn from: words, and a web address when there is one to open. */
data class Source(val name: String, val url: String? = null)

/** More sessions a week for a while, on top of the usual days: "Sat 11 AM, Sun 10 AM until 12 Jan 2027". */
data class ExtraTimes(val at: Map<DayOfWeek, Int>, val until: LocalDate)

/** One goal as a plan file (or the person) describes it. */
data class GoalSpec(
    val name: String,
    val kind: GoalKind = GoalKind.COURSE,
    /** Number of sessions. Null for a habit, or when the file didn't say. */
    val total: Int? = null,
    /** Minutes per session. */
    val length: Int? = null,
    val days: Set<DayOfWeek>? = null,
    val perWeek: Int? = null,
    val at: Int? = null,
    val atByDay: Map<DayOfWeek, Int> = emptyMap(),
    val part: DayPart = DayPart.ANY,
    /** Null when the plan doesn't say. The goal then starts on the day it was added. */
    val start: LocalDate? = null,
    val deadline: LocalDate? = null,
    val milestone: String? = null,
    val backup: Backup? = null,
    val titles: List<String> = emptyList(),
    val doneAlready: Set<Int> = emptySet(),
    /** Where to practise from, by session number. Under 0 is what holds for every session. */
    val sources: Map<Int, List<Source>> = emptyMap(),
    /** Where a session is done: a repo and its file, a tutor, a room. By session number, and under 0 for all that have none of their own. */
    val places: Map<Int, List<Source>> = emptyMap(),
    val extra: ExtraTimes? = null,
) {
    fun placesOf(number: Int?): List<Source> = (number?.let { places[it] } ?: places[0]).orEmpty()

    fun sourcesOf(number: Int?): List<Source> = (number?.let { sources[it] }.orEmpty() + sources[0].orEmpty()).distinct()

    val key: String get() = PlanParser.keyFor(name)

    /** What still has to be asked before the goal can be scheduled. */
    val missing: List<Need>
        get() = buildList {
            if (kind == GoalKind.COURSE && total == null) add(Need.SESSIONS)
            if (length == null) add(Need.LENGTH)
            if (days == null && perWeek == null) add(Need.DAYS)
        }
}

enum class Need { SESSIONS, LENGTH, DAYS }

/** Hours that repeat every week and that study never goes into, such as office or travel. */
data class FixedBlock(val name: String, val days: Set<DayOfWeek>, val from: Int, val to: Int)

/** Something that came up on one date, such as a doctor's visit. Sessions make room for it. */
data class Event(val id: Int, val name: String, val date: LocalDate, val from: Int, val to: Int)

/** Something small to do once. It has no time, and it stays on the list of today until it is done. */
data class Todo(val id: Int, val text: String, val date: LocalDate, val done: LocalDate? = null)

data class Settings(
    val sleep: Range = Range(23 * 60, 6 * 60 + 30),
    val fixed: List<FixedBlock> = emptyList(),
    val daysOff: Set<LocalDate> = emptySet(),
    /** Minutes a day that stay free when the app picks the times itself. */
    val freeMinutes: Int = 120,
    val alertMinutes: Int = 10,
    val askAfter: Boolean = true,
    val shortTests: Boolean = true,
    /** Alerts in these hours come without a sound. */
    val quiet: Range? = null,
    val weekStart: DayOfWeek = DayOfWeek.MONDAY,
    val clock24: Boolean = false,
    /** When the plan of the day comes as an alert. Null when it doesn't. */
    val morning: Int? = null,
    /** When the questions of the evening come. Null when they don't. */
    val evening: Int? = null,
    /** The list of public holidays in use. Null in a save from before the app knew holidays, see [Actions.adoptHolidays]. */
    val calendar: HolidayCalendar? = HolidayCalendar.TELANGANA,
    /** Holidays the person or a plan file added, with their names. */
    val ownHolidays: Map<LocalDate, String> = emptyMap(),
    /** Days of the list on which the person works. */
    val notHolidays: Set<LocalDate> = emptySet(),
    /** The day of the weekend whose sessions and hours a holiday takes over. */
    val holidayAs: DayOfWeek = DayOfWeek.SATURDAY,
) {
    fun quietAt(minute: Int): Boolean = quiet?.let { if (it.from <= it.to) minute in it.from until it.to else minute >= it.from || minute < it.to } == true

    fun holiday(date: LocalDate): Holiday? = ownHolidays[date]?.let { Holiday(date, it) } ?: if (date in notHolidays) null else Holidays.on(calendar, date)

    /** The day whose plan [date] follows: its own weekday, or a day of the weekend when it is a holiday. */
    fun weekday(date: LocalDate): DayOfWeek = date.dayOfWeek.let { d -> if (d < DayOfWeek.SATURDAY && holiday(date) != null) holidayAs else d }

    /** Holidays from [from] up to and including [to], in order. */
    fun holidays(from: LocalDate, to: LocalDate): List<Holiday> = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.mapNotNull(::holiday).toList()

    /** The first day of the week that [date] is in. */
    fun weekOf(date: LocalDate): LocalDate = date.minusDays(Math.floorMod(date.dayOfWeek.value - weekStart.value, 7).toLong())
}

/** Who uses the app. All of it is optional and stays on the phone. [picture] is a small JPEG as Base64. */
data class Profile(val name: String = "", val goal: String = "", val date: LocalDate? = null, val picture: String? = null)

enum class SourceKind { FILE, PASTED, GITHUB, BY_HAND }

data class Plan(
    val id: Int, val name: String, val source: SourceKind, val url: String? = null, val readOn: LocalDate,
    /** The hours the file gave when it was last read. What differs from them was changed in the app. */
    val day: ParsedDay? = null,
)

/** The parts of a goal a person changed in the app. Reading the plan again leaves these alone. */
enum class Field { TOTAL, LENGTH, DAYS, TIME, START, MILESTONE, BACKUP }

data class Goal(
    val id: Int,
    val planId: Int,
    val spec: GoalSpec,
    /** First day the app schedules from. Earlier days are never shown as missed. */
    val since: LocalDate,
    /** The finish date the person is working towards. "Days later" is measured from here. */
    val target: LocalDate? = null,
    /** Sessions added in the app on top of the plan, such as extra classes. */
    val added: Int = 0,
    val changedByHand: Set<Field> = emptySet(),
    /** True when the goal is no longer in its plan. Its marks are kept in case it returns. */
    val gone: Boolean = false,
    val paused: Boolean = false,
) {
    val isHabit: Boolean get() = spec.kind == GoalKind.HABIT
    val total: Int get() = if (isHabit) 0 else (spec.total ?: 0) + added
    val length: Int get() = spec.length ?: 60
    val days: Set<DayOfWeek> get() = spec.days ?: emptySet()
    val active: Boolean get() = !gone && !paused

    fun timeOn(day: DayOfWeek): Int? = spec.atByDay[day] ?: spec.at

    fun title(number: Int): String? = spec.titles.getOrNull(number - 1)
}

/**
 * PART is a session that was started and not finished. It goes on in the next place of the goal, so
 * the sessions after it move by one and the finish date moves too.
 */
enum class Status { DONE, SHORT, MISSED, PART }

/** One class of a goal: its number and its name in the plan. */
data class Numbered(val number: Int, val title: String?)

/** What happened to one session. [slot] says which place in the schedule it was. */
data class Mark(
    val slot: String,
    val goalId: Int,
    val date: LocalDate,
    val status: Status,
    val number: Int?,
    val title: String?,
    val at: Int?,
    val length: Int,
    /** True for a session that was added to catch up, so it doesn't count as planned. */
    val extra: Boolean = false,
    /** The classes after [number], when more than one was done in this session. */
    val more: List<Numbered> = emptyList(),
) {
    val classes: List<Numbered> get() = listOfNotNull(number?.let { Numbered(it, title) }) + more
}

/** A place the person can't use. Its class goes into the next place of the goal, and every later one moves by one. */
data class Skip(val slot: String, val date: LocalDate)

/** A class that needs [rounds] more sessions. Each one takes the next place of the goal, and the later classes move by one. */
data class Again(val goalId: Int, val number: Int, val title: String?, val rounds: Int)

/** [add] more classes in one session. */
data class Join(val slot: String, val add: Int)

/** One session moved by hand to another date or time. [exact] means these are its real times: the day is built around them. */
data class Move(val slot: String, val date: LocalDate, val at: Int?, val length: Int? = null, val exact: Boolean = false)

/** One session added to catch up. It uses the next session of the goal and doesn't make the goal longer. */
data class Extra(val id: Int, val goalId: Int, val date: LocalDate, val at: Int?) {
    val slot: String get() = "$goalId|x$id"
}

/** A short test on something already done. */
data class ShortTest(val goalId: Int, val number: Int, val title: String?, val date: LocalDate, val done: Boolean = false)

/** A few words about one session of a goal: where it stopped, or what was hard. */
data class Note(val goalId: Int, val number: Int, val title: String?, val date: LocalDate, val text: String)

/** Everything the app remembers. It never changes in place: every action returns a new one. */
data class AppState(
    val plans: List<Plan> = emptyList(),
    val goals: List<Goal> = emptyList(),
    val marks: Map<String, Mark> = emptyMap(),
    val moves: Map<String, Move> = emptyMap(),
    val extras: List<Extra> = emptyList(),
    val skips: Map<String, Skip> = emptyMap(),
    val joins: Map<String, Join> = emptyMap(),
    val again: List<Again> = emptyList(),
    val events: List<Event> = emptyList(),
    val tests: List<ShortTest> = emptyList(),
    val notes: List<Note> = emptyList(),
    val todos: List<Todo> = emptyList(),
    val cards: List<Card> = emptyList(),
    val evenings: List<Evening> = emptyList(),
    val studied: List<Studied> = emptyList(),
    val jobs: List<Job> = emptyList(),
    val settings: Settings = Settings(),
    val profile: Profile = Profile(),
    val look: Look = Look(),
    val setUp: Boolean = false,
    val nextId: Int = 1,
) {
    fun note(goalId: Int, number: Int?): Note? = number?.let { n -> notes.firstOrNull { it.goalId == goalId && it.number == n } }

    /** What is on the list of a day. What wasn't done before moves to [today]. What is done stays on the day it was done. */
    fun todosOn(date: LocalDate, today: LocalDate): List<Todo> =
        todos.filter { if (it.done != null) it.done == date else it.date == date && date >= today || date == today && it.date < today }.sortedBy { it.done != null }

    fun goal(id: Int): Goal? = goals.firstOrNull { it.id == id }

    /** How many classes a place holds. */
    fun classesIn(slot: String): Int = 1 + (joins[slot]?.add ?: 0)

    /** How many sessions a class needs. */
    fun rounds(goalId: Int, number: Int): Int = 1 + (again.firstOrNull { it.goalId == goalId && it.number == number }?.rounds ?: 0)

    /** The classes still to do, in order. One that needs more sessions is in it more than once. */
    fun openNumbers(goal: Goal): List<Int> {
        if (goal.isHabit) return emptyList()
        val of = marks.values.filter { it.goalId == goal.id && (it.status == Status.DONE || it.status == Status.PART) }.sortedWith(compareBy({ it.date }, { it.at ?: 0 })).flatMap { m -> m.classes.map { it.number to m.status } }.groupBy({ it.first }, { it.second })
        return (1..goal.total).flatMap { n ->
            val said = of[n].orEmpty()
            val rounds = rounds(goal.id, n)
            val left = rounds - maxOf(said.count { it == Status.DONE }, if (n in goal.spec.doneAlready) 1 else 0)
            // "Not finished" goes on in the session that is planned for it already, when there is one.
            List(if (rounds == 1) maxOf(0, left) else maxOf(if (said.lastOrNull() == Status.PART) 1 else 0, left - minOf(rounds - 1, said.count { it == Status.PART }))) { n }
        }
    }

    /** Session numbers that are done, from the plan and from marks. */
    fun doneNumbers(goal: Goal): Set<Int> =
        goal.spec.doneAlready + marks.values.filter { it.goalId == goal.id && it.status == Status.DONE }.flatMap { m -> m.classes.map { it.number } }

    /** Session numbers that were started and still go on. */
    fun startedNumbers(goal: Goal): Set<Int> =
        marks.values.filter { it.goalId == goal.id && it.status == Status.PART }.flatMap { m -> m.classes.map { it.number } }.toSet() - doneNumbers(goal)

    companion object {
        /** More than this in one session is a plan nobody keeps. */
        const val MOST_CLASSES = 4
    }
}
