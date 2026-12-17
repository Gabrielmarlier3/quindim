package dev.marliere.proofreader.bubble

import dev.marliere.proofreader.check.Issue
import dev.marliere.proofreader.check.Kind
import dev.marliere.proofreader.check.applyIssues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private fun issue(start: Int, original: String, suggestion: String, kind: Kind = Kind.SPELLING) =
    Issue(start, start + original.length, original, suggestion, kind, "r")

class AutoFixTest {
    @Test
    fun `looks up only finished words`() {
        assertNull(finishedChunk("nao", 3))
        assertNull(finishedChunk("nao.", 4))
        assertEquals(Chunk(0, "nao "), finishedChunk("nao ", 4))
        assertEquals(Chunk(0, "nao "), finishedChunk("nao se", 6))
        assertEquals(Chunk(3, "nao,"), finishedChunk("um\nnao,", 7))
    }

    @Test
    fun `picks a quick answer although more was typed`() {
        val memory = FixMemory()
        val text = "eu nao sei o que"
        assertEquals(listOf(issue(3, "nao", "não")), memory.pickQuick(text, 0, listOf(issue(3, "nao", "não")), text.length))
        assertEquals(emptyList<Issue>(), memory.pickQuick("eu naovo ", 0, listOf(issue(3, "nao", "não")), 9))
    }

    @Test
    fun `leaves alone the sentences the field already had and the word at the cursor`() {
        assertEquals(emptyList<Issue>(), FixMemory("eu nao").pick("eu nao", listOf(issue(3, "nao", "não")), null))
        assertEquals(emptyList<Issue>(), FixMemory().pick("eu nao", listOf(issue(3, "nao", "não")), 6))
        assertEquals(emptyList<Issue>(), FixMemory().pick("fomos la", listOf(issue(0, "fomos", "foi", Kind.GRAMMAR)), null))
        assertEquals(emptyList<Issue>(), FixMemory().pick("a pcia ", listOf(issue(2, "pcia", "pica").copy(ask = true)), null))
    }

    @Test
    fun `any swap can be taken back, and is not made again`() {
        val memory = FixMemory()
        val text = "voce nao "
        val picked = memory.pick(text, listOf(issue(0, "voce", "você"), issue(5, "nao", "não")), text.length)
        val fixed = applyIssues(text, picked)
        memory.made(picked)
        val first = memory.fixes.first()
        assertEquals("voce não ", memory.undo(fixed, first))
        assertEquals(listOf(Fix(5, "nao", "não")), memory.fixes)
        assertNull(memory.undo("voce não ", first))
        assertEquals("voce nao ", memory.undo("voce não ", memory.fixes.first()))
        assertEquals(emptyList<Issue>(), memory.pick(text, listOf(issue(5, "nao", "não")), text.length))
    }

    @Test
    fun `issues found go along with what is typed after and before them`() {
        val found = listOf(issue(3, "nao", "não"))
        assertEquals(found, carry("eu nao", "eu nao sei", found))
        assertEquals(listOf(issue(7, "nao", "não")), carry("eu nao", "ai, eu nao", found))
        assertEquals(emptyList<Issue>(), carry("eu nao", "eu naov", found))
        assertEquals(emptyList<Issue>(), carry("eu nao", "eu na", found))
    }

    @Test
    fun `punctuation for the end of the text is dropped once the text goes on, a word is kept`() {
        val period = listOf(issue(3, "vou", "vou.", Kind.PUNCTUATION))
        assertEquals(period, carry("eu vou", "eu vou", period))
        assertEquals(emptyList<Issue>(), carry("eu vou", "eu vou lá", period))
        val word = listOf(issue(5, "agente", "a gente", Kind.GRAMMAR))
        assertEquals(word, carry("vi a agente", "vi a agente ali", word))
    }

    @Test
    fun `marks move with the text and typing the old word back turns the fix down`() {
        val memory = FixMemory()
        memory.made(listOf(issue(3, "nao", "não")))
        memory.track("eu não", "ai, eu não")
        assertEquals(listOf(Fix(7, "nao", "não")), memory.fixes)
        memory.track("ai, eu não", "ai, eu nao")
        assertEquals(emptyList<Fix>(), memory.fixes)
        assertEquals(emptyList<Issue>(), memory.pick("ai, eu nao ", listOf(issue(7, "nao", "não")), null))
    }

    @Test
    fun `the cursor moves with what was applied before it`() {
        assertEquals(9, caretAfter(8, listOf(issue(0, "oque", "o que"))))
    }
}
