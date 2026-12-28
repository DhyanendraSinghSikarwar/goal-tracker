package app.goaltracker.planner

import android.view.Gravity
import android.view.View
import app.goaltracker.core.Card
import app.goaltracker.core.Cards
import app.goaltracker.core.Words

/** Flashcards: what is due today, the topics, and the ways to bring cards in. */
class CardsScreen(app: MainActivity) : Screen(app) {
    override fun build(): View = ui.run {
        val due = Cards.due(state, today); val again = due.count { it.due != null }; val fresh = due.size - again
        val body = column().apply {
            if (state.cards.isEmpty()) {
                add(text("A question on the front, the answer on the back. A card you know comes back later and later, and one you missed comes back soon."))
                add(second("Bring cards in") { bring(app) }, 16); add(second("Write a card") { edit(app, null, "") }, 8)
                add(heading("How a file looks"), 24); add(sample(), 8); add(second("Copy this example") { app.copy("The example", EXAMPLE) }, 8)
            } else {
                add(column(text("${due.size}", 34f, Weight.HEAVY), text(when { due.isEmpty() -> "Nothing to repeat today. " + next(); again == 0 -> if (fresh == 1) "new card" else "new cards"; fresh == 0 -> "to repeat today"; else -> "for today: $again to repeat, $fresh new" })).box(Colors.ACCENT, 20).pad(18, 14))
                // Not at the foot, where the bar with "Undo" would cover it after new cards came in.
                if (due.isNotEmpty()) add(main(if (Cards.ROUND < due.size) "Start with ${Cards.ROUND}" else "Start") { app.show(StudyScreen(app, null)) }, 10)
                add(heading("Topics"), 22)
                for (t in Cards.topics(state)) {
                    val all = state.cards.count { it.topic == t }; val n = Cards.due(state, today, t).size
                    add(row(column(text(t, 17f, Weight.BOLD), note(Words.count(all, "card"))).grow(), if (n > 0) pill("$n today", Colors.ACCENT).fit() else note("later").fit()).box(Colors.PALE, 16).pad(14, 12).tap("$t, ${Words.count(all, "card")}, $n today") { app.show(TopicScreen(app, t)) }, 8)
                }
                add(second("Bring cards in") { bring(app) }, 20); add(second("Write a card") { edit(app, null, "") }, 8)
            }
        }
        frame("Flashcards", null, body, back = app::back)
    }

    private fun next(): String = state.cards.mapNotNull { it.due }.minOrNull()?.let { d -> "The next ones come on ${Words.date(d)}." }.orEmpty()

    private fun sample() = ui.text(EXAMPLE, 15f, Weight.SEMI, Colors.ON_INK).box(Colors.INK, 16).pad(16, 14)

    private fun <T : View> T.box(fill: Int, radius: Int): T = apply { background = ui.shape(fill, radius) }
    private fun <T : View> T.pad(h: Int, v: Int): T = apply { setPadding(ui.dp(h), ui.dp(v), ui.dp(h), ui.dp(v)) }

    companion object {
        const val EXAMPLE = "# Flashcards\n\n## Biology\nQ: What does a cell wall do?\nA: It keeps the shape of a plant cell.\n\nQ: Where is the DNA?\nA: In the nucleus."

        /** How cards get in: a file, a share from another app, pasted text or a public repo. */
        fun bring(app: MainActivity) = app.openSheet(app.ui.run {
            column(title("Bring cards in"), text("Use a text file with “# Flashcards” on top, a topic after “##”, and “Q:” and “A:” for each card. The same file again brings its changes, and what you know stays."),
                main("Upload a file") { app.closeSheet(); app.pickCards() }.top(12), second("Paste the text") { app.show(PasteScreen(app, "# Flashcards\n\n## ", true)) }, second("Read a public GitHub link") { app.show(GitHubScreen(app)) }, second("Copy an example") { app.copy("The example", EXAMPLE) },
                note("Are your cards in a private place? Download the file there, then upload it here, or share it with Goal Tracker. The app never asks for your login."), gap = 8).pad(20, 22)
        })

        fun edit(app: MainActivity, card: Card?, topic: String): Unit = app.openSheet(app.ui.run {
            val t = field("Topic", card?.topic ?: topic); val q = field("The question", card?.front ?: "", 2); val a = field("The answer", card?.back ?: "", 3)
            column(title(if (card == null) "Write a card" else "Change this card"), t.top(12), q.top(8), a.top(8),
                main("Save") { if (q.text.isBlank() || a.text.isBlank()) app.toast("A card needs a question and an answer.") else app.change("Card saved") { Cards.save(it, card?.id, "${t.text}", "${q.text}", "${a.text}") } }.top(14),
                if (card == null) null else second("Delete it") { app.change("Card deleted") { Cards.remove(it, card.id) } }.top(8),
                if (card?.source != null) note("It came from ${card.source}. When you bring that file in again, the words in the file count.").top(10) else null,
                second("Cancel") { app.closeSheet() }.top(8)).pad(20, 22)
        })
    }
}

class TopicScreen(app: MainActivity, private val topic: String) : Screen(app) {
    override fun build(): View = ui.run {
        val cards = state.cards.filter { it.topic == topic }; val n = Cards.due(state, today, topic).size
        val body = column().apply {
            for (c in cards) add(column(text(c.front, 16f, Weight.BOLD), note(when { c.due == null -> "New"; c.dueOn(today) -> "Today"; else -> "Comes back ${Words.date(c.due!!)}" }), gap = 2).box(Colors.PALE, 16).pad(14, 12).tap("Change ${c.front}") { CardsScreen.edit(app, c, topic) }, 8)
            if (cards.isEmpty()) add(text("No cards here any more."))
            add(second("Write a card") { CardsScreen.edit(app, null, topic) }, 16)
            if (cards.isNotEmpty()) add(second("Delete this topic") { app.back(); app.change("Topic deleted") { Cards.removeTopic(it, topic) } }, 8)
        }
        frame(topic, Words.count(cards.size, "card"), body, when { cards.isEmpty() -> null; n > 0 -> main(if (n > Cards.ROUND) "Start with ${Cards.ROUND}" else "Start, ${Words.count(n, "card")}") { app.show(StudyScreen(app, topic)) }; else -> second("Go through all of them now") { app.show(StudyScreen(app, topic, all = true)) } }, app::back)
    }
}

/** One card at a time. A card that wasn't known comes again at the end of the round. */
class StudyScreen(app: MainActivity, private val topic: String?, private val all: Boolean = false) : Screen(app) {
    private val queue = ArrayDeque((if (all) app.state.cards.filter { it.topic == topic } else Cards.due(app.state, app.planner.today, topic)).take(if (all) Int.MAX_VALUE else Cards.ROUND).map { it.id })
    private val total = queue.size
    private val missed = HashSet<Int>()
    private var known = 0
    private var open = false

    override fun build(): View = ui.run {
        while (queue.isNotEmpty() && state.cards.none { it.id == queue.first() }) queue.removeFirst()
        val card = queue.firstOrNull()?.let { id -> state.cards.first { it.id == id } } ?: return@run done()
        val body = column().apply {
            add(bar(listOf(Colors.VIVID to known.toFloat()), total.toFloat(), 10).apply { contentDescription = "$known of $total" })
            add(column(note(card.topic).apply { setTextColor(Colors.INK) }, text(card.front, 24f, Weight.HEAVY), gap = 8).box(Colors.ACCENT, 22).pad(20, 24).also { v -> if (!open) v.tap("${card.front}. Show the answer") { flip() } }, 16)
            if (open) add(text(card.back, 18f).apply { setTextIsSelectable(true) }.box(Colors.PALE, 22).pad(20, 20), 10)
        }
        val foot = if (!open) main("Show the answer") { flip() } else row(second("Not yet") { answer(card, false) }.grow(), main("I knew it") { answer(card, true) }.grow(), gap = 10)
        frame("${known + 1} of $total", if (card.id in missed) "Once more" else null, body, foot, app::back)
    }

    private fun flip() { open = true; app.refresh(); }

    private fun answer(c: Card, knew: Boolean) {
        queue.removeFirst(); open = false
        // In a round of cards that weren't due, a known one keeps its date. Only a miss counts.
        val counts = !knew || !all || c.dueOn(today)
        // A card that was missed in this round comes back tomorrow, however well it was known before.
        if (knew) known++ else { missed += c.id; queue.addLast(c.id) }
        if (counts) app.change(null) { Cards.answer(it, c.id, knew, today) }
        app.refresh(true)
    }

    private fun done(): View = ui.run {
        val more = if (all) 0 else Cards.due(state, today, topic).size
        val body = column(text(if (total == 0) "Nothing to repeat now." else if (missed.isEmpty()) "You knew ${if (total == 1) "it" else "all $total"} at once." else "You knew ${total - missed.size} of $total at once. The others come back tomorrow.", 18f, Weight.SEMI)).box(Colors.ACCENT, 20).pad(18, 18).apply { gravity = Gravity.START }
        frame("Round done", null, body, column(main("Good") { app.back() }, if (more > 0) second("${Words.count(more, "card")} left for today") { app.back(); app.show(StudyScreen(app, topic)) } else null, gap = 8), app::back)
    }
}

/** What a file of cards would bring, before it is used. */
class CardsCheckScreen(app: MainActivity, private val name: String?, private val text: String) : Screen(app) {
    private val parsed = Cards.parse(text)

    override fun build(): View = ui.run {
        if (parsed.cards.isEmpty()) return@run frame("No cards found", name, column(text("The app looks for cards written like this:"), text(CardsScreen.EXAMPLE, 15f, Weight.SEMI, Colors.ON_INK).box(Colors.INK, 16).pad(16, 14), gap = 14), second("Back") { app.back() }, app::back)
        val c = Cards.change(state, name, parsed); val known = if (name == null) c.added < parsed.cards.size else state.cards.any { it.source == Cards.plain(name) }
        val body = column().apply {
            if (known) add(column(text(if (c == Cards.Change(0, 0, 0)) if (name == null) "You have these already." else "Nothing changed in this file." else listOfNotNull(if (c.added > 0) "${c.added} new" else null, if (c.changed > 0) "${c.changed} changed" else null, if (c.gone > 0) "${c.gone} no longer in the file" else null).joinToString(", "), 18f, Weight.BOLD), text("What you know stays."), gap = 4).box(Colors.ACCENT, 20).pad(16, 14))
            for ((t, l) in parsed.cards.groupBy { it.topic }) add(row(text(t, 17f, Weight.BOLD).grow(), note(Words.count(l.size, "card")).fit()).box(Colors.PALE, 16).pad(14, 12), 8)
            if (parsed.problems.isNotEmpty()) add(column(text("Lines I couldn’t use", 15f, Weight.BOLD), *parsed.problems.map { note("Line ${it.line}: ${it.message}") }.toTypedArray(), gap = 4).box(Colors.CREAM, 16, Colors.ACCENT).pad(14, 12), 14)
        }
        frame(Words.count(parsed.cards.size, "card"), name, body, main(if (known && name != null) "Use the new version" else "Use these cards") { app.backTo<CardsScreen>(); app.change("Cards are in") { Cards.use(it, name, parsed) } }, app::back)
    }
}
