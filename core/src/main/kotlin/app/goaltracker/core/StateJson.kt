package app.goaltracker.core

import java.time.DayOfWeek
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/**
 * Saves and loads everything the app remembers, on the phone and in backup files.
 * People's progress lives in this format: only ever add fields, give new ones a default when they
 * are missing, and raise [VERSION] with a step in [upgrade] if the meaning of an old one changes.
 */
object StateJson {
    const val VERSION = 2 // 2: sessions can be marked as not finished, and a plan remembers its hours
    private const val APP = "goal-tracker"

    fun write(s: AppState): String = JSONObject().apply {
        put("app", APP); put("version", VERSION); put("setUp", s.setUp); put("nextId", s.nextId)
        put("plans", arr(s.plans) { p -> obj("id" to p.id, "name" to p.name, "source" to p.source.name, "url" to p.url, "readOn" to p.readOn.toString(), "day" to p.day?.let(::day)) })
        put("goals", arr(s.goals) { g ->
            obj("id" to g.id, "planId" to g.planId, "since" to g.since.toString(), "target" to g.target?.toString(), "added" to g.added,
                "byHand" to JSONArray(g.changedByHand.map { it.name }), "gone" to g.gone, "paused" to g.paused, "spec" to spec(g.spec))
        })
        put("marks", arr(s.marks.values) { m ->
            obj("slot" to m.slot, "goal" to m.goalId, "date" to m.date.toString(), "status" to m.status.name, "number" to m.number, "title" to m.title, "at" to m.at, "length" to m.length, "extra" to m.extra,
                "more" to if (m.more.isEmpty()) null else arr(m.more) { c -> obj("number" to c.number, "title" to c.title) })
        })
        put("skips", arr(s.skips.values) { k -> obj("slot" to k.slot, "date" to k.date.toString()) })
        put("joins", arr(s.joins.values) { j -> obj("slot" to j.slot, "add" to j.add) })
        put("again", arr(s.again) { a -> obj("goal" to a.goalId, "number" to a.number, "title" to a.title, "rounds" to a.rounds) })
        put("moves", arr(s.moves.values) { m -> obj("slot" to m.slot, "date" to m.date.toString(), "at" to m.at, "length" to m.length, "exact" to if (m.exact) true else null) })
        put("extras", arr(s.extras) { x -> obj("id" to x.id, "goal" to x.goalId, "date" to x.date.toString(), "at" to x.at) })
        put("events", arr(s.events) { e -> obj("id" to e.id, "name" to e.name, "date" to e.date.toString(), "from" to e.from, "to" to e.to) })
        put("tests", arr(s.tests) { t -> obj("goal" to t.goalId, "number" to t.number, "title" to t.title, "date" to t.date.toString(), "done" to t.done) })
        put("notes", arr(s.notes) { n -> obj("goal" to n.goalId, "number" to n.number, "title" to n.title, "date" to n.date.toString(), "text" to n.text) })
        put("todos", arr(s.todos) { t -> obj("id" to t.id, "text" to t.text, "date" to t.date.toString(), "done" to t.done?.toString()) })
        if (s.cards.isNotEmpty()) put("cards", arr(s.cards) { c -> obj("id" to c.id, "topic" to c.topic, "front" to c.front, "back" to c.back, "source" to c.source, "box" to c.box, "due" to c.due?.toString()) })
        if (s.evenings.isNotEmpty()) put("evenings", arr(s.evenings) { e -> obj("date" to e.date.toString(), "slept" to e.slept, "moved" to e.moved, "energy" to e.energy) })
        if (s.studied.isNotEmpty()) put("studied", arr(s.studied) { x -> obj("goal" to x.goalId, "date" to x.date.toString(), "minutes" to x.minutes) })
        if (s.jobs.isNotEmpty()) put("jobs", arr(s.jobs) { j -> obj("id" to j.id, "company" to j.company, "role" to j.role, "stage" to j.stage.name, "date" to j.date.toString(), "note" to j.note,
            "rounds" to arr(j.rounds) { x -> obj("name" to x.name, "date" to x.date?.toString(), "asked" to x.asked, "note" to x.note) }) })
        put("profile", obj("name" to s.profile.name, "goal" to s.profile.goal, "date" to s.profile.date?.toString(), "picture" to s.profile.picture))
        put("look", obj("theme" to s.look.theme.name, "accent" to s.look.accent.name, "text" to s.look.text.name, "day" to s.look.day.name))
        put("settings", s.settings.let { x ->
            obj("sleepFrom" to x.sleep.from, "sleepTo" to x.sleep.to, "free" to x.freeMinutes, "alert" to x.alertMinutes, "askAfter" to x.askAfter, "tests" to x.shortTests,
                "quietFrom" to x.quiet?.from, "quietTo" to x.quiet?.to, "weekStart" to x.weekStart.name, "clock24" to x.clock24, "morning" to x.morning, "evening" to x.evening,
                "calendar" to x.calendar?.name, "ownHolidays" to arr(x.ownHolidays.toSortedMap().entries, ::holiday), "notHolidays" to JSONArray(x.notHolidays.sorted().map { it.toString() }), "holidayAs" to x.holidayAs.name,
                "daysOff" to JSONArray(x.daysOff.map { it.toString() }),
                "fixed" to arr(x.fixed, ::block))
        })
    }.toString()

    /** Throws [IllegalArgumentException] with words for the person when the text isn't a backup of this app. */
    fun read(text: String): AppState {
        val o = try { JSONObject(text) } catch (_: Exception) { throw IllegalArgumentException("This file isn’t a Goal Tracker backup.") }
        require(o.optString("app") == APP) { "This file isn’t a Goal Tracker backup." }
        require(o.optInt("version", 1) <= VERSION) { "This backup is from a newer version of the app. Update the app first." }
        try { return state(upgrade(o)) } catch (e: Exception) { throw IllegalArgumentException("This backup is damaged and can’t be read.", e) }
    }

    private fun upgrade(o: JSONObject): JSONObject = o

    private fun state(o: JSONObject) = AppState(
        plans = o.list("plans") { Plan(it.getInt("id"), it.getString("name"), SourceKind.valueOf(it.getString("source")), it.str("url"), it.date("readOn")!!, it.optJSONObject("day")?.let(::readDay)) },
        goals = o.list("goals") {
            Goal(it.getInt("id"), it.getInt("planId"), readSpec(it.getJSONObject("spec")), it.date("since")!!, it.date("target"), it.optInt("added", 0),
                it.strings("byHand").map(Field::valueOf).toSet(), it.optBoolean("gone", false), it.optBoolean("paused", false))
        },
        marks = o.list("marks") {
            Mark(it.getString("slot"), it.getInt("goal"), it.date("date")!!, Status.valueOf(it.getString("status")), it.int("number"), it.str("title"), it.int("at"), it.getInt("length"), it.optBoolean("extra", false),
                it.list("more") { c -> Numbered(c.getInt("number"), c.str("title")) })
        }.associateBy { it.slot },
        moves = o.list("moves") { Move(it.getString("slot"), it.date("date")!!, it.int("at"), it.int("length"), it.optBoolean("exact")) }.associateBy { it.slot },
        skips = o.list("skips") { Skip(it.getString("slot"), it.date("date")!!) }.associateBy { it.slot },
        joins = o.list("joins") { Join(it.getString("slot"), it.optInt("add", 0)) }.associateBy { it.slot },
        again = o.list("again") { Again(it.getInt("goal"), it.getInt("number"), it.str("title"), it.optInt("rounds", 1)) },
        extras = o.list("extras") { Extra(it.getInt("id"), it.getInt("goal"), it.date("date")!!, it.int("at")) },
        events = o.list("events") { Event(it.getInt("id"), it.getString("name"), it.date("date")!!, it.getInt("from"), it.getInt("to")) },
        tests = o.list("tests") { ShortTest(it.getInt("goal"), it.getInt("number"), it.str("title"), it.date("date")!!, it.optBoolean("done", false)) },
        notes = o.list("notes") { Note(it.getInt("goal"), it.getInt("number"), it.str("title"), it.date("date")!!, it.getString("text")) },
        todos = o.list("todos") { Todo(it.getInt("id"), it.getString("text"), it.date("date")!!, it.date("done")) },
        cards = o.list("cards") { Card(it.getInt("id"), it.getString("topic"), it.getString("front"), it.getString("back"), it.str("source"), it.optInt("box", 0), it.date("due")) },
        evenings = o.list("evenings") { Evening(it.date("date")!!, it.bool("slept"), it.bool("moved"), it.int("energy")) },
        studied = o.list("studied") { Studied(it.getInt("goal"), it.date("date")!!, it.getInt("minutes")) },
        jobs = o.list("jobs") { Job(it.getInt("id"), it.getString("company"), it.optString("role"), pick(it.str("stage"), JobStage.APPLIED), it.date("date")!!, it.optString("note"),
            it.list("rounds") { x -> JobRound(x.optString("name"), x.date("date"), x.optString("asked"), x.optString("note")) }) },
        settings = o.optJSONObject("settings")?.let { x ->
            val d = Settings()
            Settings(Range(x.optInt("sleepFrom", d.sleep.from), x.optInt("sleepTo", d.sleep.to)),
                x.list("fixed", ::readBlock),
                x.strings("daysOff").map(LocalDate::parse).toSet(), x.optInt("free", d.freeMinutes), x.optInt("alert", d.alertMinutes), x.optBoolean("askAfter", true), x.optBoolean("tests", true),
                x.int("quietFrom")?.let { f -> x.int("quietTo")?.let { Range(f, it) } }, x.str("weekStart")?.let(DayOfWeek::valueOf) ?: d.weekStart, x.optBoolean("clock24", false), x.int("morning"), x.int("evening"),
                x.str("calendar")?.let { pick(it, HolidayCalendar.NONE) }, readHolidays(x, "ownHolidays"), x.strings("notHolidays").map(LocalDate::parse).toSet(), pick(x.str("holidayAs"), d.holidayAs))
        } ?: Settings(),
        profile = o.optJSONObject("profile")?.let { Profile(it.optString("name"), it.optString("goal"), it.date("date"), it.str("picture")) } ?: Profile(),
        look = o.optJSONObject("look")?.let { x -> Look(pick(x.str("theme"), Theme.PHONE), pick(x.str("accent"), Accent.YELLOW), pick(x.str("text"), TextSize.NORMAL), pick(x.str("day"), DayStyle.FULL)) } ?: Look(),
        setUp = o.optBoolean("setUp", false),
        nextId = o.optInt("nextId", 1),
    )

    /** A look that this version doesn't know is no reason to refuse a save. */
    private inline fun <reified T : Enum<T>> pick(name: String?, other: T): T = enumValues<T>().firstOrNull { it.name == name } ?: other

    private fun spec(s: GoalSpec) = obj(
        "name" to s.name, "kind" to s.kind.name, "total" to s.total, "length" to s.length, "days" to s.days?.let(::days), "perWeek" to s.perWeek, "at" to s.at,
        "atByDay" to JSONObject().apply { s.atByDay.forEach { (d, t) -> put(d.name, t) } }, "part" to s.part.name, "start" to s.start?.toString(), "deadline" to s.deadline?.toString(),
        "milestone" to s.milestone, "backup" to s.backup?.let { obj("text" to it.text, "length" to it.length, "at" to it.at) },
        "titles" to JSONArray(s.titles), "done" to JSONArray(s.doneAlready.sorted()),
        "sources" to sources(s.sources), "places" to sources(s.places),
        "extra" to s.extra?.let { x -> obj("until" to x.until.toString(), "at" to JSONObject().apply { x.at.forEach { (d, t) -> put(d.name, t) } }) },
    )

    private fun sources(m: Map<Int, List<Source>>) = if (m.isEmpty()) null else JSONObject().apply { m.forEach { (n, l) -> put("$n", arr(l) { obj("name" to it.name, "url" to it.url) }) } }
    private fun readSources(o: JSONObject?): Map<Int, List<Source>> = o?.let { x -> x.keys().asSequence().associate { n -> n.toInt() to x.list(n) { Source(it.getString("name"), it.str("url")) } } }.orEmpty()

    private fun readSpec(o: JSONObject) = GoalSpec(
        o.getString("name"), GoalKind.valueOf(o.getString("kind")), o.int("total"), o.int("length"), if (o.has("days")) readDays(o.strings("days")) else null, o.int("perWeek"), o.int("at"),
        o.optJSONObject("atByDay")?.let { t -> t.keys().asSequence().associate { DayOfWeek.valueOf(it) to t.getInt(it) } }.orEmpty(), DayPart.valueOf(o.optString("part", "ANY")),
        o.date("start"), o.date("deadline"), o.str("milestone"), o.optJSONObject("backup")?.let { Backup(it.getString("text"), it.getInt("length"), it.int("at")) },
        o.strings("titles"), o.optJSONArray("done")?.let { a -> (0 until a.length()).map(a::getInt).toSet() }.orEmpty(),
        readSources(o.optJSONObject("sources")), readSources(o.optJSONObject("places")),
        o.optJSONObject("extra")?.let { x -> ExtraTimes(x.getJSONObject("at").let { t -> t.keys().asSequence().associate { DayOfWeek.valueOf(it) to t.getInt(it) } }, x.date("until")!!) },
    )

    private fun day(d: ParsedDay) = obj("sleepFrom" to d.sleep?.from, "sleepTo" to d.sleep?.to, "free" to d.freeMinutes, "alert" to d.alertMinutes,
        "daysOff" to JSONArray(d.daysOff.map { it.toString() }), "fixed" to arr(d.fixed, ::block),
        "calendar" to d.calendar?.name, "holidays" to arr(d.holidays.toSortedMap().entries, ::holiday), "holidayAs" to d.holidayAs?.name)

    private fun holiday(e: Map.Entry<LocalDate, String>) = obj("date" to e.key.toString(), "name" to e.value)
    private fun readHolidays(o: JSONObject, k: String): Map<LocalDate, String> = o.list(k) { it.date("date")!! to it.optString("name", "Holiday") }.toMap()

    private fun readDay(o: JSONObject): ParsedDay {
        val from = o.int("sleepFrom")
        val to = o.int("sleepTo")
        return ParsedDay(if (from == null || to == null) null else Range(from, to), o.list("fixed", ::readBlock), o.strings("daysOff").map(LocalDate::parse), o.int("free"), o.int("alert"),
            o.str("calendar")?.let { pick(it, HolidayCalendar.NONE) }, readHolidays(o, "holidays"), o.str("holidayAs")?.let(DayOfWeek::valueOf))
    }

    private fun block(b: FixedBlock) = obj("name" to b.name, "days" to days(b.days), "from" to b.from, "to" to b.to)
    private fun readBlock(o: JSONObject) = FixedBlock(o.getString("name"), readDays(o.strings("days")), o.getInt("from"), o.getInt("to"))
    private fun days(d: Set<DayOfWeek>) = JSONArray(d.sorted().map { it.name })
    private fun readDays(l: List<String>): Set<DayOfWeek> = l.map(DayOfWeek::valueOf).toSortedSet()
    private fun obj(vararg p: Pair<String, Any?>) = JSONObject().apply { for ((k, v) in p) if (v != null) put(k, v) }
    private fun <T> arr(l: Collection<T>, f: (T) -> JSONObject) = JSONArray().apply { l.forEach { put(f(it)) } }
    private fun <T> JSONObject.list(k: String, f: (JSONObject) -> T): List<T> = optJSONArray(k)?.let { a -> (0 until a.length()).map { f(a.getJSONObject(it)) } }.orEmpty()
    private fun JSONObject.strings(k: String): List<String> = optJSONArray(k)?.let { a -> (0 until a.length()).map(a::getString) }.orEmpty()
    private fun JSONObject.str(k: String): String? = if (has(k) && !isNull(k)) getString(k) else null
    private fun JSONObject.bool(k: String): Boolean? = if (has(k) && !isNull(k)) getBoolean(k) else null
    private fun JSONObject.int(k: String): Int? = if (has(k) && !isNull(k)) getInt(k) else null
    private fun JSONObject.date(k: String): LocalDate? = str(k)?.let(LocalDate::parse)
}
