package dev.marliere.proofreader.bubble

import dev.marliere.proofreader.check.applyIssues
import dev.marliere.proofreader.check.Issue
import dev.marliere.proofreader.check.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private fun issue(start: Int, original: String, suggestion: String, kind: Kind = Kind.SPELLING) =
    Issue(start, start + original.length, original, suggestion, kind, "r")

private fun typed(text: String) = FixMemory().apply { follow(text) }

class AutoFixTest {
    @Test
    fun `looks up only finished words`() {
        assertEquals(emptyList<Chunk>(), finishedChunks("nao", 3))
        assertEquals(emptyList<Chunk>(), finishedChunks("nao.", 4))
        assertEquals(listOf(Chunk(0, "nao ")), finishedChunks("nao ", 4))
        assertEquals(listOf(Chunk(0, "nao ")), finishedChunks("nao se", 6))
        assertEquals(listOf(Chunk(0, "um\n"), Chunk(3, "nao,")), finishedChunks("um\nnao,", 7))
    }

    @Test
    fun `looks some way back, line by line`() {
        val long = "palavra ".repeat(30)
        assertEquals(listOf(Chunk(0, long)), finishedChunks(long + "fim", long.length + 3))
        assertEquals(listOf(Chunk(0, "nao\n"), Chunk(5, "voce, ")), finishedChunks("nao\n\nvoce, a", 11))
        assertEquals(emptyList<Chunk>(), finishedChunks("nao", 3))
        assertEquals(listOf(Chunk(0, "voce nao\n")), finishedChunks("voce nao\n\n", 10))
        assertEquals(listOf(Chunk(0, "voce nao\n")), finishedChunks("voce nao\n- ", 11))
        val longer = finishedChunks("palavra ".repeat(300), 2400).single()
        assertEquals(true, longer.text.startsWith("palavra ") && longer.text.length in 990..1000)
    }

    @Test
    fun `picks a quick answer although more was typed`() {
        val nao = listOf(issue(3, "nao", "não"))
        assertEquals(nao, typed("eu nao sei o que").pickQuick(nao))
        assertEquals(emptyList<Issue>(), typed("eu naovo ").pickQuick(nao))
        assertEquals(emptyList<Issue>(), typed("eu nao").pickQuick(nao))
    }

    @Test
    fun `leaves alone what is not a sure spelling fix`() {
        assertEquals(emptyList<Issue>(), typed("fomos la").pick(listOf(issue(0, "fomos", "foi", Kind.GRAMMAR)), null))
        assertEquals(emptyList<Issue>(), typed("a pcia ").pick(listOf(issue(2, "pcia", "pica").copy(ask = true)), null))
    }

    @Test
    fun `several fixes at once can each be taken back`() {
        val memory = typed("voce nao ")
        memory.fixed(memory.pick(listOf(issue(0, "voce", "você"), issue(5, "nao", "não")), 9))
        assertEquals("você não ", memory.text)
        memory.undo(memory.fixes.first())
        assertEquals("voce não ", memory.text)
        memory.undo(memory.fixes.single())
        assertEquals("voce nao ", memory.text)
    }

    @Test
    fun `reads a change only when its report adds up`() {
        assertEquals("oi tudo", changed("oi tud", 3, 3, 4, "oi tudo"))
        assertEquals("", changed("oi", 0, 2, 0, "Message"))
        assertNull(changed("oi", 0, -1, 0, "oi"))
        assertNull(changed("ele mora lo", 11, -1, 2, "ele mora lonj"))
        assertNull(changed("oi", -1, 0, 1, "oi"))
        assertNull(changed("oi", 1, 5, 0, "oi"))
        assertNull(changed("oi", 2, 0, 9, "oi"))
        assertNull(changed("oi", 1, Int.MAX_VALUE, 0, "oi"))
        assertNull(changed("oi", 2, 0, Int.MAX_VALUE, "oi"))
        assertNull(changed("oi", 2, 0, 1, "o"))
    }

    @Test
    fun `tells a paste from typing`() {
        assertEquals(true, brings("oi ", "oi tudo bem", 11))
        assertEquals(false, brings("oi ", "oi tudo ", 8))
        assertEquals(false, brings("oi tud", "oi tudo", 7))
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
    fun `the cursor moves with what was applied before it`() {
        assertEquals(9, caretAfter(8, listOf(issue(0, "oque", "o que"))))
    }

    @Test
    fun `does not offer a comma again once it went in, while the answer about the new sentence is on its way`() {
        val comma = Issue(8, 14, "banana", "banana,", Kind.PUNCTUATION, "r")
        val before = Issue(15, 18, "mas", ", mas", Kind.PUNCTUATION, "r")
        val text = "comprei banana mas nao comi"
        assertEquals(emptyList<Issue>(), carry(text, applyIssues(text, listOf(comma)), listOf(comma)))
        assertEquals(emptyList<Issue>(), carry(text, applyIssues(text, listOf(before)), listOf(before)))
        assertEquals(emptyList<Issue>(), carry(text, applyIssues(text, listOf(comma)), listOf(comma, before)))
        val accent = Issue(19, 22, "nao", "não", Kind.SPELLING, "r")
        assertEquals(listOf(accent.copy(start = 20, end = 23)), carry(text, applyIssues(text, listOf(comma)), listOf(comma, accent)))
    }
}
