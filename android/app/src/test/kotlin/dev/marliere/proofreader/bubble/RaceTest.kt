package dev.marliere.proofreader.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RaceTest {
    private fun race(before: String, written: String, caret: Int, vararg reported: String): Race {
        val race = Race(before, written, caret)
        var was = before
        for (now in reported) {
            assertTrue("$was -> $now", race.follow(was, now))
            was = now
        }
        return race
    }

    @Test
    fun `has nothing to mend when nothing was typed`() {
        val race = race("voce ", "você ", 5, "você ")
        assertFalse(race.broken)
        assertEquals("você " to 5, race.text to race.caret)
    }

    @Test
    fun `is over once keys land in their place again`() {
        assertFalse(race("voce ", "você ", 5, "você ", "você v").over)
        assertTrue(race("voce ", "você ", 5, "você ", "você v", "você ve").over)
    }

    @Test
    fun `keeps the letters written over`() {
        assertTrue(race("voce ", "você ", 5, "voce v", "você ").broken)
        val race = race("voce ", "você ", 5, "voce v", "você ", "você e")
        assertTrue(race.broken)
        assertEquals("você ve" to 7, race.text to race.caret)
    }

    @Test
    fun `keeps the order when the cursor stayed behind a letter`() {
        val race = race("voce ", "você ", 5, "você ", "você v", "você ev", "você emv")
        assertTrue(race.broken)
        assertEquals("você vem" to 8, race.text to race.caret)
    }

    @Test
    fun `tells a key reported together with the text written`() {
        val race = race("voce ", "você ", 5, "você v", "você ev")
        assertEquals("você ve", race.text)
        assertTrue(race.broken)
    }

    @Test
    fun `follows a letter erased and a word the keyboard writes again`() {
        assertEquals("você ", race("voce ", "você ", 5, "voce v", "você ", "você").text)
        assertEquals("você vem", race("voce ", "você ", 5, "voce v", "voce ven", "voce vem", "você ").text)
    }

    @Test
    fun `knows a text that got there without a report`() {
        val typed = race("voce ", "você ", 5, "voce v")
        assertTrue(typed.follow("você ", "você e"))
        assertEquals("você ve", typed.text)
        assertTrue(typed.broken)
        val shown = race("voce ", "você ", 5, "voce v")
        shown.shows("você ")
        assertTrue(shown.broken)
        assertEquals("você v", shown.text)
    }

    @Test
    fun `leaves the field empty when the message was sent`() {
        val race = race("voce ", "você ", 5, "", "você ")
        assertTrue(race.broken)
        assertEquals("" to 0, race.text to race.caret)
    }

    @Test
    fun `gives up on a change that does not follow from the last`() {
        assertFalse(Race("voce ", "você ", 5).follow("outra coisa", "outra coisas"))
    }

    @Test
    fun `goes on from the middle of a text`() {
        val race = race("voce  depois", "você  depois", 5, "voce v depois", "você  depois")
        assertEquals("você v depois" to 6, race.text to race.caret)
    }

    @Test
    fun `knows what was meant wherever the keys fell`() {
        val broken = (1..5_000).mapNotNull { seed ->
            val random = Random(seed)
            val before = listOf("voce ", "eu nao sei ", "voce nao ").random(random)
            val written = before.replace("voce", "você").replace("nao", "não")
            val race = Race(before, written, written.length)
            val keys = "vem aqui, vo".take(random.nextInt(0, 9))
            val landsAt = random.nextInt(0, 4)
            val lags = random.nextInt(0, 3)
            var field = before
            var caret = before.length
            fun report(now: String) = race.follow(field, now).also { field = now }
            var sound = true
            keys.forEachIndexed { i, key ->
                if (i == landsAt) {
                    sound = sound && report(written)
                    caret = written.length
                }
                sound = sound && report(field.substring(0, caret) + key + field.substring(caret))
                if (i < landsAt || i >= landsAt + lags) caret++
            }
            if (landsAt >= keys.length) sound = sound && report(written)
            if (!sound || (race.landed && race.text != written + keys)) "$seed: $before$keys -> ${race.text}" else null
        }
        assertEquals("", broken.take(5).joinToString("\n"))
    }
}
