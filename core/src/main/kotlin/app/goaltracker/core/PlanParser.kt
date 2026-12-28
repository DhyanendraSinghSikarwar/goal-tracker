package app.goaltracker.core

import java.time.DayOfWeek
import java.time.LocalDate

/** Fixed hours read from the "My day" part of a plan file. Null means the file doesn't say. */
data class ParsedDay(
    val sleep: Range? = null,
    val fixed: List<FixedBlock> = emptyList(),
    val daysOff: List<LocalDate> = emptyList(),
    val freeMinutes: Int? = null,
    val alertMinutes: Int? = null,
    /** Public holidays: a list by its name, and single days with theirs. */
    val calendar: HolidayCalendar? = null,
    val holidays: Map<LocalDate, String> = emptyMap(),
    val holidayAs: DayOfWeek? = null,
)

data class Problem(val line: Int, val message: String)

data class ParsedPlan(
    val title: String,
    val goals: List<GoalSpec>,
    val day: ParsedDay?,
    val problems: List<Problem>,
)

/**
 * Reads a plan file (Markdown) into goals and fixed hours. It never guesses: a line it can't read
 * becomes a [Problem], and a goal without sessions, length or days says so in [GoalSpec.missing].
 *
 * The format is described in docs/plan-file/PLAN_FORMAT.md. Keep the two in step.
 */
class PlanParser(private val today: LocalDate) {

    private class Section(val name: String, val line: Int, var kind: GoalKind = GoalKind.COURSE) {
        val titles = mutableListOf<String>()
        val ticked = mutableListOf<Int>()
        val seen = mutableSetOf<Key>()
        val sources = mutableMapOf<Int, List<Source>>()
        val places = mutableMapOf<Int, List<Source>>()
        var total: Int? = null
        var length: Int? = null
        var days: Set<DayOfWeek>? = null
        var perWeek: Int? = null
        var time: Times? = null
        var start: LocalDate? = null
        var deadline: LocalDate? = null
        var done: Int? = null
        var milestone: String? = null
        var backup: Backup? = null
        var extra: ExtraTimes? = null
    }

    private enum class Mode { NONE, GOAL, LIST, DAY }

    private enum class Key(val names: Set<String>, val hint: String) {
        TOTAL(setOf("sessions", "classes", "lessons", "total", "total sessions", "number of sessions", "parts", "chapters"), "a number, like 24"),
        LENGTH(setOf("length", "duration", "session length", "each", "each session", "time per session"), "a length, like 45 min"),
        DAYS(setOf("days", "day", "on", "which days"), "days, like Mon, Wed, Fri"),
        PER_WEEK(setOf("per week", "times a week", "sessions a week", "sessions per week", "classes a week", "a week"), "a number from 1 to 7"),
        TIME(setOf("time", "at", "time of day", "when"), "a time, like 6:15 PM, or morning, afternoon or evening"),
        START(setOf("start", "starts", "start date", "from", "begin", "begins"), "a date, like 4 Jan 2027"),
        DEADLINE(setOf("finish by", "deadline", "due", "due date", "end by", "target", "target date"), "a date, like 4 Jan 2027"),
        DONE(setOf("done", "done already", "already done", "completed", "finished"), "a number, like 5"),
        MILESTONE(setOf("needed for", "milestone", "counts for", "leads to"), "a name, like Ready to apply"),
        KIND(setOf("type", "kind"), "goal or habit"),
        BACKUP(setOf("backup", "backup plan", "on a bad day", "if i miss it", "short version"), "a short plan, like 15 min at 9 PM"),
        EXTRA(setOf("extra sessions", "extra classes", "extra"), "days with their times and a last day, like Sat 11 AM, Sun 10 AM until 12 Jan 2027"),
    }

    private val problems = mutableListOf<Problem>()

    fun parse(text: String): ParsedPlan {
        problems.clear()
        var title = ""
        var mode = Mode.NONE
        var section: Section? = null
        val sections = mutableListOf<Section>()
        var day: ParsedDay? = null

        val body = COMMENT.replace(text.removePrefix("\uFEFF")) { m -> m.value.filter { it == '\n' } }
        body.lines().forEachIndexed { i, raw ->
            val no = i + 1
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("```") || line.startsWith("~~~") || RULE.matches(line)) return@forEachIndexed

            HEADING.matchEntire(line)?.let { h ->
                val name = clean(h.groupValues[2]).removeSuffix(":")
                val low = name.lowercase()
                when {
                    low in LIST_NAMES && section != null -> mode = Mode.LIST
                    low in DAY_NAMES -> { mode = Mode.DAY; section = null; day = day ?: ParsedDay() }
                    low.startsWith("plan:") -> { title = name.substringAfter(':').trim(); section = null; mode = Mode.NONE }
                    else -> {
                        val s = Section(PREFIX.replace(name, ""), no, if (low.startsWith("habit:")) GoalKind.HABIT else GoalKind.COURSE)
                        if (title.isEmpty() && h.groupValues[1].length == 1) title = s.name
                        sections += s
                        section = s
                        mode = Mode.GOAL
                    }
                }
                return@forEachIndexed
            }

            // Under a session it belongs to that session, above the list to every one.
            SOURCES.matchEntire(line)?.takeIf { section != null && mode != Mode.DAY }?.let { m ->
                val s = section!!
                s.sources.merge(s.titles.size, sources(m.groupValues[1], no)) { a, b -> a + b }
                return@forEachIndexed
            }
            PLACE.matchEntire(line)?.takeIf { section != null && mode != Mode.DAY }?.let { m ->
                val s = section!!
                s.places.merge(s.titles.size, sources(m.groupValues[1], no)) { a, b -> a + b }
                return@forEachIndexed
            }

            val pair = KEY_VALUE.matchEntire(clean(BULLET.replace(line, "")))
            when (mode) {
                Mode.LIST -> LIST_ITEM.matchEntire(line)?.let { addTitle(section!!, it.groupValues[1], it.groupValues[2]) }
                Mode.DAY -> if (pair != null) day = dayLine(day!!, pair.groupValues[1], pair.groupValues[2], no)
                Mode.GOAL -> {
                    val s = section!!
                    val key = pair?.let { keyOf(it.groupValues[1]) }
                    if (key != null) set(s, key, pair.groupValues[2], no)
                    else NUMBERED.matchEntire(line)?.let { addTitle(s, it.groupValues[1], it.groupValues[2]) }
                }
                Mode.NONE -> Unit
            }
        }

        val goals = mutableListOf<GoalSpec>()
        for (s in sections) {
            val isGoal = s.kind == GoalKind.HABIT || s.seen.any { it == Key.TOTAL || it == Key.LENGTH || it == Key.DAYS || it == Key.PER_WEEK || it == Key.KIND } ||
                (Key.TIME in s.seen && s.titles.isNotEmpty())
            if (!isGoal) continue
            if (goals.any { it.key == keyFor(s.name) }) {
                problems += Problem(s.line, "${s.name} is in the file twice. I used the first one.")
                continue
            }
            goals += toSpec(s)
        }
        val d = day?.takeIf { it != ParsedDay() }
        return ParsedPlan(title, goals, d, problems.toList())
    }

    private fun addTitle(s: Section, tick: String, text: String) {
        s.titles += clean(text)
        if (tick.equals("x", ignoreCase = true)) s.ticked += s.titles.size
    }

    private fun toSpec(s: Section): GoalSpec {
        val habit = s.kind == GoalKind.HABIT
        val listed = s.titles.size
        val given = s.total
        if (!habit && given != null && listed > given) {
            problems += Problem(s.line, "${s.name}: $given sessions, but $listed are listed. I used $listed.")
        }
        val total = if (habit) null else maxOf(given ?: 0, listed).takeIf { it > 0 }
        val done = if (habit) emptySet() else buildSet {
            addAll(s.ticked)
            s.done?.let { n -> for (i in 1..(if (total == null) n else minOf(n, total))) add(i) }
        }
        return GoalSpec(
            name = s.name,
            kind = s.kind,
            total = total,
            length = s.length,
            days = s.days ?: s.time?.byDay?.keys?.takeIf { it.isNotEmpty() },
            perWeek = s.perWeek,
            at = s.time?.at,
            atByDay = s.time?.byDay.orEmpty(),
            part = s.time?.part ?: DayPart.ANY,
            start = s.start,
            deadline = s.deadline,
            milestone = s.milestone,
            backup = s.backup,
            titles = if (habit) emptyList() else s.titles.toList(),
            doneAlready = done,
            sources = s.sources.filterValues { it.isNotEmpty() },
            places = s.places.filterValues { it.isNotEmpty() },
            extra = s.extra,
        )
    }

    /** "[Two Sum](https://…); my notebook". Only web addresses become links. */
    private fun sources(value: String, line: Int): List<Source> = value.split(Regex(";\\s+")).mapNotNull { part ->
        val link = LINK.find(part)
        val bare = if (link == null) BARE.find(part) else null
        val address = (link?.groupValues?.get(2) ?: bare?.value)?.trim()?.replace(" ", "%20")
        val name = clean(if (link != null) part.replaceRange(link.range, link.groupValues[1]) else part)
        if (address != null && !WEB.matches(address)) {
            problems += Problem(line, "“$address” isn’t a web address. Write the whole link, with https:// in front.")
            Source(name)
        } else if (name.isEmpty()) null else Source(name, address)
    }

    private fun set(s: Section, key: Key, value: String, line: Int) {
        val low = value.lowercase()
        var used = key
        val ok = when (key) {
            Key.TOTAL -> leadingInt(low)?.takeIf { it > 0 }?.also { s.total = it } != null
            Key.LENGTH -> Times.length(value)?.also { s.length = it } != null
            Key.DAYS -> {
                val d = Times.days(value)
                if (d != null) { s.days = d; true } else {
                    used = Key.PER_WEEK
                    Times.perWeek(value)?.also { s.perWeek = it } != null
                }
            }
            Key.PER_WEEK -> Times.perWeek(value)?.also { s.perWeek = it } != null
            Key.TIME -> Times.parse(value)?.also { s.time = it } != null
            Key.START -> Times.date(value, today)?.also { s.start = it } != null
            Key.DEADLINE -> Times.date(value, today)?.also { s.deadline = it } != null
            Key.DONE -> leadingInt(low)?.also { s.done = it } != null
            Key.MILESTONE -> { s.milestone = value; true }
            Key.KIND -> { s.kind = if ("habit" in low) GoalKind.HABIT else GoalKind.COURSE; true }
            Key.EXTRA -> UNTIL.find(value)?.let { m ->
                val at = Times.parse(value.take(m.range.first))?.byDay.orEmpty()
                Times.date(m.groupValues[1], today)?.takeIf { at.isNotEmpty() }?.let { s.extra = ExtraTimes(at, it); true }
            } ?: false
            Key.BACKUP -> { s.backup = Times.backup(value); true }
        }
        if (ok) s.seen += used else problems += Problem(line, "“$value” isn’t clear. Write ${key.hint}.")
    }

    private fun dayLine(day: ParsedDay, name: String, value: String, line: Int): ParsedDay {
        val k = name.lowercase()
        fun bad(message: String): ParsedDay { problems += Problem(line, message); return day }
        return when {
            k.startsWith("sleep") -> Times.range(value)?.let { day.copy(sleep = it) } ?: bad("Write sleep like 11 PM to 6:30 AM.")
            k in setOf("holidays", "holiday", "public holidays") -> {
                var out = day
                var last: LocalDate? = null
                for (part in value.split(Regex(";|,(?!\\s*\\d{4})")).map { it.trim() }.filter { it.isNotEmpty() }) {
                    val list = Holidays.named(part)
                    val date = if (list == null) Times.date(part, today) else null
                    if (list != null) out = out.copy(calendar = list)
                    else if (date != null) { last = date; out = out.copy(holidays = out.holidays + (date to (HOLIDAY_NAME.find(part)?.groupValues?.get(1)?.trim(' ', '(', ')', ':', '-').orEmpty().ifEmpty { "Holiday" }))) }
                    else if (Times.days(part) != null) Unit // The weekday in front of a date.
                    else if (last != null && part.none { it.isDigit() }) out = out.copy(holidays = out.holidays + (last to "${out.holidays[last]}, $part")) // A name with a comma in it.
                    else bad("“$part” isn’t a clear date. Write it like 26 Jan 2027, or the name of a list: Telangana, India or none.")
                }
                out
            }
            k in setOf("holidays follow", "a holiday follows", "holidays like") -> Times.days(value)?.singleOrNull()?.takeIf { it >= DayOfWeek.SATURDAY }?.let { day.copy(holidayAs = it) } ?: bad("Write Saturday or Sunday.")
            k in setOf("days off", "day off") -> {
                if (Regex("^(none|no)\\b.*").matches(value.lowercase())) return day
                val dates = value.split(Regex(";|,(?!\\s*\\d{4})")).mapNotNull { part ->
                    Times.date(part, today) ?: run { bad("“${part.trim()}” isn’t a clear date. Write it like 26 Jan 2027."); null }
                }
                day.copy(daysOff = day.daysOff + dates)
            }
            k == "free time" -> Times.length(value.lowercase().removePrefix("at least").trim())?.let { day.copy(freeMinutes = it) } ?: bad("Write free time like 2 hours.")
            k.startsWith("alert") -> leadingInt(value)?.takeIf { it <= 120 }?.let { day.copy(alertMinutes = it) } ?: bad("Write the alert like 10 min.")
            else -> {
                val r = Times.range(value) ?: return bad("Write $name like Mon to Fri, 9 AM to 5 PM.")
                day.copy(fixed = day.fixed + FixedBlock(name, Times.days(Times.withoutRange(value)) ?: ALL_DAYS, r.from, r.to))
            }
        }
    }

    private fun keyOf(name: String): Key? = name.lowercase().replace(SPACES, " ").trim().let { n -> Key.entries.firstOrNull { n in it.names } }

    private fun leadingInt(s: String): Int? = Regex("^(\\d{1,4})\\b").find(s.trim())?.groupValues?.get(1)?.toInt()

    companion object {
        /** What stands behind the date of a holiday. */
        private val HOLIDAY_NAME = Regex("^.*?\\d{4}\\s*(\\D.*)$")
        private val SPACES = Regex("\\s+")
        private val COMMENT = Regex("<!--[\\s\\S]*?-->")
        private val RULE = Regex("-{3,}|\\*{3,}|_{3,}")
        private val HEADING = Regex("(#{1,6})\\s+(.+?)\\s*#*")
        private val BULLET = Regex("^[-*+]\\s+")
        private val KEY_VALUE = Regex("([A-Za-z][A-Za-z0-9 &/'’()-]{0,40}?)\\s*:\\s*(.+)")
        private val LIST_ITEM = Regex("(?:\\d+[.)]|[-*+])\\s+(?:\\[([ xX])]\\s*)?(.+)")
        private val NUMBERED = Regex("\\d+[.)]\\s+(?:\\[([ xX])]\\s*)?(.+)")
        private val PREFIX = Regex("^(goal|habit|course)\\s*:\\s*", RegexOption.IGNORE_CASE)
        private val SOURCES = Regex("(?:[-*+]\\s+)?(?:practi[sc]e|learn|study) from\\s*:\\s*(.+)", RegexOption.IGNORE_CASE)
        private val PLACE = Regex("(?:[-*+]\\s+)?(?:where|place)\\s*:\\s*(.+)", RegexOption.IGNORE_CASE)
        private val UNTIL = Regex("\\b(?:until|till|up to)\\s+(.+)$", RegexOption.IGNORE_CASE)
        private val LINK = Regex("\\[((?:[^\\[\\]]|\\[[^\\]]*])+)]\\(<?((?:[^()]|\\([^()]*\\))+?)>?\\)")
        private val BARE = Regex("https?://\\S+")
        private val WEB = Regex("https?://[^\\s/]+\\.[^\\s/]+(/\\S*)?", RegexOption.IGNORE_CASE)
        private val LIST_NAMES = setOf("sessions", "classes", "lessons", "topics", "steps", "list", "session list", "syllabus", "chapters")
        private val DAY_NAMES = setOf("my day", "my hours", "fixed hours", "my fixed hours", "daily hours", "my week")
        val ALL_DAYS: Set<DayOfWeek> = DayOfWeek.entries.toSet()

        private fun clean(s: String) = s.replace(Regex("\\*\\*|__|`"), "").replace(Regex("\\[([^]]+)]\\([^)]*\\)"), "$1").replace(SPACES, " ").trim()

        /** Goals are matched by this when a plan is read again, so marks survive changes in spacing or capitals. */
        fun keyFor(name: String): String = name.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    }
}
