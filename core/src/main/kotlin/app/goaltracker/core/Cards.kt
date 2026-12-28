package app.goaltracker.core

import java.time.LocalDate

/**
 * A question with its answer. [source] is the file it came from, or null when the person typed it.
 * [box] counts how often it was known in a row, and [due] is the day it comes back. A card without [due] is new.
 */
data class Card(val id: Int, val topic: String, val front: String, val back: String, val source: String? = null, val box: Int = 0, val due: LocalDate? = null) {
    fun dueOn(today: LocalDate): Boolean = due == null || due <= today
}

/** Cards read from a file, before they are used. */
data class ParsedCards(val title: String, val cards: List<Card>, val problems: List<Problem>)

/**
 * Flashcards: reading them from a file, and when each one comes back.
 *
 *     # Flashcards
 *     ## Topic
 *     Q: The question
 *     A: The answer, on as many lines as it needs
 */
object Cards {
    /** Days until a card comes back after it was known once, twice and so on. */
    val STEPS = listOf(1, 3, 7, 16, 35, 90)
    /** One round stays short. The rest is there for the next round. */
    const val ROUND = 20
    private const val NO_TOPIC = "Other"

    private val HEAD = Regex("""^#\s+flash\s?cards\b[:\s]*(.*)$""", RegexOption.IGNORE_CASE)
    private val TOPIC = Regex("""^##+\s+(.+)$""")
    private val PART = Regex("""^(?:[-*]\s+)?\**(Q|Question|A|Answer)\**\s*:\**\s*(.*)$""", RegexOption.IGNORE_CASE)

    /** The first heading says it, so a plan is never taken for cards. */
    fun isCards(text: String): Boolean = text.removePrefix("\uFEFF").lineSequence().map { it.trim() }.firstOrNull { it.startsWith("#") }?.let { HEAD.matches(it) } == true

    fun parse(text: String): ParsedCards {
        val cards = ArrayList<Card>(); val problems = ArrayList<Problem>(); var title = ""; var topic = NO_TOPIC
        var front: StringBuilder? = null; var back: StringBuilder? = null; var line = 0; var began = 0; var code = false
        fun close() {
            val q = front?.toString()?.trim().orEmpty(); val a = back?.toString()?.trimIndentEnds().orEmpty()
            if (front != null) when {
                q.isEmpty() -> problems += Problem(began, "This question is empty.")
                a.isEmpty() -> problems += Problem(began, "“${q.take(40)}” has no answer.")
                cards.any { key(it) == key(topic, q) } -> problems += Problem(began, "“${q.take(40)}” is there twice in this topic.")
                else -> cards += Card(0, topic, q, a)
            }
            front = null; back = null
        }
        for (raw in text.removePrefix("\uFEFF").lines()) {
            line++
            val l = raw.trimEnd(); val t = l.trim()
            // Inside a block of code, a line that starts with # or A: is part of the answer.
            if (t.startsWith("```")) { code = !code; (back ?: front)?.appendLine(l); continue }
            if (code) { (back ?: front)?.appendLine(l); continue }
            val head = HEAD.matchEntire(t)
            if (head != null) { close(); title = head.groupValues[1].trim(); continue }
            val heading = TOPIC.matchEntire(t)
            if (heading != null) { close(); topic = heading.groupValues[1].trim().trimEnd('#').trim(); continue }
            val part = PART.matchEntire(t)
            if (part != null) {
                if (part.groupValues[1].startsWith("Q", true)) { close(); began = line; front = StringBuilder(part.groupValues[2]).append('\n') }
                else if (front == null) problems += Problem(line, "This answer has no question above it.")
                else if (back == null) back = StringBuilder(part.groupValues[2]).append('\n')
                else back!!.appendLine(l)
                continue
            }
            (back ?: front)?.appendLine(l)
        }
        close()
        return ParsedCards(title, cards, problems)
    }

    private fun String.trimIndentEnds() = lines().dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }.joinToString("\n").trim()

    private fun key(c: Card) = key(c.topic, c.front)
    private fun key(topic: String, front: String) = topic.lowercase().trim() to front.lowercase().replace(Regex("""\s+"""), " ").trim()

    /** What a file would change. */
    data class Change(val added: Int, val changed: Int, val gone: Int)

    /** The same file again: known cards keep their place in the round, new ones come in, and what left the file goes. Without a [name] the cards were pasted: they join the typed ones, and nothing goes. */
    fun use(state: AppState, name: String?, parsed: ParsedCards): AppState {
        val source = name?.let(::plain); val old = state.cards.filter { it.source == source }; var id = state.nextId
        // A card that moved to another topic is still the same card.
        val exact = old.associateBy { key(it) }; val byFront = old.groupBy { key(it).second }.filterValues { it.size == 1 }.mapValues { it.value.single() }
        val taken = HashSet<Int>()
        val now = parsed.cards.map { c ->
            val was = (exact[key(c)] ?: byFront[key(c).second])?.takeIf { taken.add(it.id) }
            if (was != null) c.copy(id = was.id, source = source, box = was.box, due = was.due) else c.copy(id = id++, source = source)
        }
        return state.copy(cards = state.cards.filter { it.source != source || source == null && it.id !in taken } + now, nextId = id)
    }

    fun change(state: AppState, name: String?, parsed: ParsedCards): Change {
        val source = name?.let(::plain)
        val old = state.cards.filter { it.source == source }.associateBy { it.id }; val now = use(state, name, parsed).cards.filter { it.source == source }
        return Change(now.count { it.id !in old }, now.count { c -> old[c.id]?.let { it.back != c.back || it.topic != c.topic } == true }, old.keys.count { i -> now.none { it.id == i } })
    }

    /** Phones name a second download "cards (1).md". It is still the same file. */
    fun plain(name: String): String = name.replace(Regex("""\s*\(\d+\)(?=\.[^.]*$|$)"""), "").trim()

    /** The cards for now. Those that come back are first, then the new ones, both in their order. */
    fun due(state: AppState, today: LocalDate, topic: String? = null): List<Card> = state.cards.filter { (topic == null || it.topic == topic) && it.dueOn(today) }.sortedWith(compareBy({ it.due == null }, { it.due ?: LocalDate.MIN }))

    fun topics(state: AppState): List<String> = state.cards.map { it.topic }.distinct().sortedBy { it.lowercase() }

    /** Known: it comes back later each time. Not known: it starts again, and stays due today. */
    fun answer(state: AppState, id: Int, knew: Boolean, today: LocalDate): AppState = state.copy(cards = state.cards.map { c ->
        if (c.id != id) c else if (knew) c.copy(box = minOf(c.box + 1, STEPS.size), due = today.plusDays(STEPS[minOf(c.box, STEPS.lastIndex)].toLong())) else c.copy(box = 0, due = today)
    })

    /** Adds a card, or changes the one with [id]. A changed answer keeps its place in the round. */
    fun save(state: AppState, id: Int?, topic: String, front: String, back: String): AppState {
        val t = topic.trim().ifEmpty { NO_TOPIC }
        return if (id == null) state.copy(cards = state.cards + Card(state.nextId, t, front.trim(), back.trim()), nextId = state.nextId + 1)
        else state.copy(cards = state.cards.map { if (it.id == id) it.copy(topic = t, front = front.trim(), back = back.trim()) else it })
    }

    fun remove(state: AppState, id: Int): AppState = state.copy(cards = state.cards.filter { it.id != id })
    fun removeTopic(state: AppState, topic: String): AppState = state.copy(cards = state.cards.filter { it.topic != topic })
}
