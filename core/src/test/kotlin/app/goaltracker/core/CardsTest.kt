package app.goaltracker.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

class CardsTest {
    private val day = LocalDate.of(2027, 3, 1)
    private val file = """
        # Flashcards: Biology

        ## Cells
        Q: What does a cell wall do?
        A: It keeps the shape of the cell.
        Animal cells have none.

        - **Q:** Where is the DNA?
          **A:** In the nucleus.

        ## Code
        Q: How do you print?
        A: Like this:
        ```
        # a comment
        Q: not a question
        print("hi")
        ```
        Question: No answer here
        ## Cells
        Q: where is  the dna?
        A: Twice
        A: and a second line
    """.trimIndent()

    @Test fun `a file is read card by card`() {
        assertTrue(Cards.isCards(file)); assertFalse(Cards.isCards("# Plan: Flashcards\n## Goal: Chess")); assertFalse(Cards.isCards("Q: a\nA: b"))
        val p = Cards.parse(file)
        assertEquals("Biology", p.title)
        assertEquals(listOf("Cells" to "What does a cell wall do?", "Cells" to "Where is the DNA?", "Code" to "How do you print?"), p.cards.map { it.topic to it.front })
        assertEquals("It keeps the shape of the cell.\nAnimal cells have none.", p.cards[0].back); assertEquals("In the nucleus.", p.cards[1].back)
        assertEquals("Like this:\n```\n# a comment\nQ: not a question\nprint(\"hi\")\n```", p.cards[2].back)
        assertEquals(listOf(true, true), listOf("no answer", "twice").mapIndexed { i, w -> w in p.problems[i].message }); assertEquals(2, p.problems.size)
        assertEquals(1, Cards.parse("# Flashcards\nA: lost").problems.size)
    }

    @Test fun `a known card comes back later each time, and a missed one starts again`() {
        var s = Cards.use(AppState(nextId = 7), "bio.md", Cards.parse(file)); assertEquals(listOf(7, 8, 9), s.cards.map { it.id }); assertEquals(10, s.nextId)
        assertEquals(3, Cards.due(s, day).size); assertEquals(1, Cards.due(s, day, "Code").size)
        var d = day; val gaps = ArrayList<Int>()
        repeat(8) { s = Cards.answer(s, 7, true, d); val next = s.cards.first().due!!; gaps += (next.toEpochDay() - d.toEpochDay()).toInt(); d = next }
        assertEquals(listOf(1, 3, 7, 16, 35, 90, 90, 90), gaps); assertEquals(6, s.cards.first().box)
        s = Cards.answer(s, 7, false, d); assertEquals(0, s.cards.first().box); assertTrue(s.cards.first().dueOn(d))
        s = Cards.answer(s, 7, true, d); assertEquals(d.plusDays(1), s.cards.first().due)
        // What comes back is asked before what is new.
        assertEquals(listOf(7, 8, 9), Cards.due(s, d.plusDays(1)).map { it.id })
    }

    @Test fun `a new version of the file keeps what is known`() {
        val s = Cards.answer(Cards.save(Cards.use(AppState(), "bio.md", Cards.parse(file)), null, " ", " Mine? ", "Yes"), 1, true, day)
        assertEquals("Other" to "Mine?", s.cards.last().let { it.topic to it.front })
        val next = Cards.parse("# Flashcards\n## Life\nQ: What does a cell wall do?\nA: Holds the cell together.\n## Cells\nQ: What is a tissue?\nA: Many cells.")
        assertEquals(Cards.Change(added = 1, changed = 1, gone = 2), Cards.change(s, "bio (2).md", next))
        val n = Cards.use(s, "bio (2).md", next)
        assertEquals(Card(1, "Life", "What does a cell wall do?", "Holds the cell together.", "bio.md", 1, day.plusDays(1)), n.cards.first { it.id == 1 })
        assertEquals(3, n.cards.size); assertTrue(n.cards.any { it.front == "Mine?" }) // typed ones stay, whatever the file says
        assertEquals(n, StateJson.read(StateJson.write(n))); assertEquals(Cards.Change(0, 0, 0), Cards.change(n, "bio.md", next)); assertEquals(n, Cards.use(n, "bio.md", next))
        assertEquals(listOf("Cells", "Life", "Other"), Cards.topics(n)); assertEquals(2, Cards.removeTopic(n, "Life").cards.size); assertEquals(2, Cards.remove(n, 1).cards.size)
        val more = Cards.parse("Q: mine?\nA: No\nQ: Next\nA: One"); assertEquals(Cards.Change(1, 1, 0), Cards.change(n, null, more)); assertEquals(4, Cards.use(n, null, more).cards.size); assertEquals(4, Cards.use(Cards.use(n, null, more), null, Cards.parse("Q: Next\nA: One")).cards.size)
        assertEquals("No!", Cards.save(n, 1, "Life", "Q", "No!").cards.first { it.id == 1 }.back)
    }
}
