package dev.marliere.proofreader.check

import org.junit.Assert.assertEquals
import org.junit.Test

class WordsTest {
    @Test
    fun `keeps the pause inside the limits`() {
        assertEquals(300, pauseOf(10))
        assertEquals(1_200, pauseOf(1_230))
        assertEquals(3_000, pauseOf(9_000))
    }

    @Test
    fun `leaves out only the spelling of kept words`() {
        val spelled = Issue(0, 5, "Quind", "Quindim", Kind.SPELLING, "r")
        val grammar = Issue(0, 5, "Quind", "Quindim", Kind.GRAMMAR, "r")
        assertEquals(listOf(grammar), without(listOf(spelled, grammar), setOf("quind")))
    }
}
