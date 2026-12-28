package app.goaltracker.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The most time a person wants to spend in one app, in minutes. */
data class UseLimit(val day: Int? = null, val week: Int? = null) {
    val any: Boolean get() = day != null || week != null
}

/** One thing Android wrote down: a screen of an app came to the front or left it, or the phone's screen went dark. */
data class UseEvent(val at: Long, val kind: Kind, val app: String = "", val screen: String = "") { enum class Kind { OPEN, CLOSE, DARK } }

/** A warning that is due. [key] and [step] say which ones came already. */
data class UseWarning(val app: String, val weekly: Boolean, val used: Int, val limit: Int, val key: String, val step: Int)

/**
 * The time spent in each app. It is kept apart from the plans, so it can't get into a backup by mistake.
 * Times are in milliseconds, and limits in minutes.
 */
data class Usage(val limits: Map<String, UseLimit> = emptyMap(), val days: Map<LocalDate, Map<String, Long>> = emptyMap(), val warned: Map<String, Int> = emptyMap()) {

    fun on(date: LocalDate): Map<String, Long> = days[date].orEmpty()

    /** All the days from [from] to [to] together. */
    fun total(from: LocalDate, to: LocalDate): Map<String, Long> {
        val sum = HashMap<String, Long>()
        for ((d, apps) in days) if (d in from..to) for ((a, t) in apps) sum[a] = (sum[a] ?: 0) + t
        return sum
    }

    /** Puts in newly counted days, and lets go of what is older than [KEEP] days. A day that is known doesn't shrink, because Android forgets after a while. */
    fun add(counted: Map<LocalDate, Map<String, Long>>, today: LocalDate): Usage {
        val all = days.toMutableMap()
        for ((d, apps) in counted) if (d == today || apps.values.sum() >= (all[d]?.values?.sum() ?: 0)) all[d] = apps
        val first = today.minusDays(KEEP)
        return copy(days = all.filterKeys { it in first..today }.toSortedMap(), warned = warned.filterKeys { k -> runCatching { LocalDate.parse(k.substringAfterLast(' ')) >= today.minusDays(7) }.getOrDefault(false) })
    }

    private class Count(val weekly: Boolean, val used: Long, val limit: Int, val key: String)

    private fun counts(app: String, today: LocalDate, weekFrom: LocalDate): List<Count> {
        val l = limits[app] ?: return emptyList()
        return listOfNotNull(l.day?.let { Count(false, on(today)[app] ?: 0, it, "$app day $today") }, l.week?.let { Count(true, total(weekFrom, today)[app] ?: 0, it, "$app week $weekFrom") })
    }

    /** What to say now. The first warning comes at the limit. While the app stays open, another comes after every [AGAIN] minutes more. */
    fun due(today: LocalDate, weekFrom: LocalDate, open: Set<String>): List<UseWarning> = limits.keys.sorted().mapNotNull { app ->
        counts(app, today, weekFrom).mapNotNull { c ->
            val over = c.used - c.limit * MINUTE
            val step = (over / (AGAIN * MINUTE)).toInt()
            if (over < 0 || (warned[c.key] ?: -1) >= step || (step > 0 && app !in open && c.key in warned)) null
            else UseWarning(app, c.weekly, (c.used / MINUTE).toInt(), c.limit, c.key, step)
        }.maxByOrNull { it.weekly }
    }

    /** Remembers which warnings came. Both limits of an app count as told, so that one evening doesn't bring two messages at once. */
    fun told(today: LocalDate, weekFrom: LocalDate, apps: Collection<String>): Usage = copy(warned = warned + apps.flatMap { a -> counts(a, today, weekFrom) }.filter { it.used >= it.limit * MINUTE }.associate { it.key to ((it.used - it.limit * MINUTE) / (AGAIN * MINUTE)).toInt() })

    /**
     * How long until a limit can be passed at the earliest, so that is when to look again. Nobody can use an app faster
     * than the clock runs, so no look comes too late. An app that isn't open is looked at once a minute at most, and less often once its limit is passed.
     */
    fun nextLook(today: LocalDate, weekFrom: LocalDate, open: Set<String>): Long? = limits.keys.flatMap { app ->
        counts(app, today, weekFrom).map { c ->
            val limit = c.limit * MINUTE
            val next = if (c.used < limit) limit - c.used else AGAIN * MINUTE - (c.used - limit) % (AGAIN * MINUTE)
            maxOf(next, if (app in open) 1000L else if (c.used < limit) MINUTE else 5 * MINUTE)
        }
    }.minOrNull()

    /** Sets the limits of one app. When it is over already, the next warning comes after some more time, not at once. */
    fun limit(app: String, l: UseLimit, today: LocalDate, weekFrom: LocalDate): Usage {
        val gone = warned.filterKeys { !it.startsWith("$app day ") && !it.startsWith("$app week ") }
        return if (!l.any) copy(limits = limits - app, warned = gone) else copy(limits = limits + (app to l), warned = gone).told(today, weekFrom, listOf(app))
    }

    /** One line for each fact. */
    fun write(): String = buildString {
        for ((a, l) in limits) appendLine("limit $a ${l.day ?: "-"} ${l.week ?: "-"}")
        for ((d, apps) in days) { appendLine("day $d"); for ((a, t) in apps) appendLine("app $d $a $t") }
        for ((k, n) in warned) appendLine("told $n $k")
    }

    companion object {
        const val MINUTE = 60_000L
        const val AGAIN = 15
        const val KEEP = 35L

        /** Lines that can't be read are left out, because these numbers are only a help. */
        fun read(text: String): Usage {
            val limits = LinkedHashMap<String, UseLimit>(); val days = HashMap<LocalDate, MutableMap<String, Long>>(); val told = HashMap<String, Int>()
            for (line in text.lines()) runCatching {
                val p = line.split(' ')
                when (p[0]) {
                    "limit" -> limits[p[1]] = UseLimit(p[2].toIntOrNull(), p[3].toIntOrNull())
                    "day" -> days.getOrPut(LocalDate.parse(p[1])) { HashMap() }
                    "app" -> { val t = p[3].toLong(); days.getOrPut(LocalDate.parse(p[1])) { HashMap() }[p[2]] = t }
                    "told" -> told[line.substringAfter(' ').substringAfter(' ')] = p[1].toInt()
                }
            }
            return Usage(limits.filterValues { it.any }, days.toSortedMap(), told)
        }

        /**
         * The time in each app for each day from [from] to the day of [now]. The events may begin earlier, which helps when an app was
         * open at midnight. [several] is true where Android tells for each screen when it closes, so two apps side by side both count.
         */
        fun count(events: List<UseEvent>, from: LocalDate, now: Long, zone: ZoneId, several: Boolean): Map<LocalDate, Map<String, Long>> {
            val last = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            val result = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= last }.associateWith { HashMap<String, Long>() }
            for ((app, a, b) in spans(events, now, several)) for ((d, sum) in result) {
                val start = maxOf(a, d.atStartOfDay(zone).toInstant().toEpochMilli()); val end = minOf(b, d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
                if (end > start) sum[app] = (sum[app] ?: 0) + end - start
            }
            return result
        }

        /** The apps in front at the end of these events. */
        fun open(events: List<UseEvent>, now: Long, several: Boolean): Set<String> = spans(events, now, several).filter { it.open }.map { it.app }.toSet()

        private data class Span(val app: String, val from: Long, val to: Long, val open: Boolean = false)

        private fun spans(events: List<UseEvent>, now: Long, several: Boolean): List<Span> {
            val since = HashMap<String, Long>(); val screens = HashMap<String, MutableSet<String>>(); val out = ArrayList<Span>()
            fun close(app: String, at: Long) { since.remove(app)?.let { if (at > it) out += Span(app, it, at) }; screens.remove(app) }
            for (e in events.sortedBy { it.at }) {
                if (e.at > now) break
                when (e.kind) {
                    UseEvent.Kind.OPEN -> {
                        if (!several) for (other in since.keys.filter { it != e.app }) close(other, e.at)
                        since.putIfAbsent(e.app, e.at); screens.getOrPut(e.app) { HashSet() } += e.screen
                    }
                    UseEvent.Kind.CLOSE -> screens[e.app]?.let { it -= e.screen; if (it.isEmpty()) close(e.app, e.at) }
                    UseEvent.Kind.DARK -> for (a in since.keys.toList()) close(a, e.at)
                }
            }
            return out + since.map { (a, from) -> Span(a, from, now, open = true) }
        }
    }
}
