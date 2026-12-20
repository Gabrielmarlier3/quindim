package dev.marliere.proofreader.bubble

import dev.marliere.proofreader.check.Issue
import dev.marliere.proofreader.check.Kind
import dev.marliere.proofreader.check.applyIssues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

private const val PAUSE = 800L
private const val ASK_AFTER = 1_000L

// A field with a clock of its own, where the phone is sure of some words and a made-up server knows others.
private class Desk(var server: Boolean = true, private val delay: Long = 600, private val lookTime: Long = 5) : TurnsHost {
    private val sure = mapOf("voce" to "você", "nao" to "não")
    private val ofServer = mapOf("sitema" to "sistema")
    private var clock = 0L
    private var order = 0
    private val queue = mutableListOf<Triple<Long, Int, () -> Unit>>()
    private val waiting = mutableMapOf<Turn, Any>()
    private var known = emptyList<Issue>()
    private var typedAt = 0L
    val turns = Turns(this, PAUSE)
    val log = mutableListOf<String>()
    var refuses = false
    var blurred = false
    override var text = ""
    override var fixing = true
    override val askAfter get() = if (server) ASK_AFTER else PAUSE

    override fun now() = clock

    private fun at(time: Long, run: () -> Unit): Any = Triple(time, order++, run).also(queue::add)

    override fun later(turn: Turn, delay: Long) {
        queue.remove(waiting[turn])
        waiting[turn] = at(clock + delay) { turns.take(turn) }
    }

    override fun steady() = !blurred

    private fun found(words: Map<String, String>, upTo: Int) = Regex("\\p{L}+").findAll(text.take(upTo)).filter { it.value in words && it.range.last + 1 < upTo }
        .map { Issue(it.range.first, it.range.last + 1, it.value, words.getValue(it.value), Kind.SPELLING, "") }.toList()

    override fun lookUp(text: String, found: (List<Issue>) -> Unit) {
        val fixes = found(sure, text.length)
        at(clock + lookTime) { if (this.text == text) found(fixes) }
    }

    override fun known(found: List<Issue>) = known

    override fun write(fixes: List<Issue>): Boolean {
        if (refuses) return false
        log += "${clock - typedAt} escreve ${fixes.joinToString { it.suggestion }}"
        if (clock - typedAt < PAUSE) log += "CEDO"
        text = applyIssues(text, fixes)
        known = emptyList()
        return true
    }

    override fun ask() {
        queue.remove(waiting[Turn.ASK])
        log += "${clock - typedAt} pergunta $text"
        if (fixing && !refuses && !blurred && found(sure, text.length).isNotEmpty()) log += "SUJA"
        if (!server) return
        val asked = text
        at(clock + delay) {
            if (text == asked) known = found(ofServer, text.length)
            turns.answered()
        }
    }

    fun type(letters: String, pace: Long = 100) = letters.forEach {
        rest(pace)
        text += it
        typedAt = clock
        turns.typed()
        turns.changed()
    }

    fun rest(time: Long) {
        val until = clock + time
        while (true) {
            val next = queue.filter { it.first <= until }.minWithOrNull(compareBy({ it.first }, { it.second })) ?: break
            queue.remove(next)
            clock = maxOf(clock, next.first)
            next.third()
        }
        clock = until
    }
}

class TurnsTest {
    @Test
    fun `fixes what the phone is sure of at the pause, and only then asks, with the words already right`() {
        val desk = Desk()
        desk.type("voce vem ")
        desk.rest(5_000)
        assertEquals(listOf("805 escreve você", "1000 pergunta você vem "), desk.log)
    }

    @Test
    fun `keeps the pause counted from the last key when an answer comes`() {
        val desk = Desk(delay = 300)
        desk.type("foi. ")
        desk.rest(900)
        desk.type("voce ")
        desk.rest(5_000)
        assertTrue(desk.log.toString(), "805 escreve você" in desk.log)
    }

    @Test
    fun `puts in at once what an answer fixes when the person already stopped`() {
        val desk = Desk(delay = 2_000)
        desk.type("o sitema caiu ")
        desk.rest(6_000)
        assertEquals(listOf("1000 pergunta o sitema caiu ", "3005 escreve sistema", "3005 pergunta o sistema caiu "), desk.log)
    }

    @Test
    fun `waits for the next pause when the person went on typing before the answer`() {
        val desk = Desk(delay = 400)
        desk.type("o sitema ")
        desk.rest(1_390)
        desk.type("x")
        desk.rest(5_000)
        assertTrue(desk.log.none { it == "CEDO" })
    }

    @Test
    fun `asks without fixing when the fixes are off`() {
        val desk = Desk().apply { fixing = false }
        desk.type("voce vem ")
        desk.rest(5_000)
        assertEquals(listOf("1000 pergunta voce vem "), desk.log)
    }

    @Test
    fun `asks anyway when the field turns the fix down, and no longer waits for it there`() {
        val desk = Desk().apply { refuses = true }
        desk.type("voce vem ")
        desk.rest(5_000)
        assertEquals(listOf("1315 pergunta voce vem "), desk.log)
        desk.type("hoje ")
        desk.rest(5_000)
        assertEquals("1000 pergunta voce vem hoje ", desk.log.last())
    }

    @Test
    fun `asks anyway when the field never shows the text as expected`() {
        val desk = Desk().apply { blurred = true }
        desk.type("voce vem ")
        desk.rest(5_000)
        assertEquals(1, desk.log.size)
    }

    @Test
    fun `without a server, looks for the words in doubt right after the fixes`() {
        val desk = Desk(server = false)
        desk.type("voce viu o sitema ")
        desk.rest(5_000)
        assertEquals(listOf("805 escreve você", "805 pergunta você viu o sitema "), desk.log)
    }

    @Test
    fun `keeps to the order whatever the person does`() {
        val broken = (1..3_000).mapNotNull { seed ->
            val random = Random(seed)
            val desk = Desk(server = random.nextInt(4) > 0, delay = random.nextLong(20, 4_000), lookTime = random.nextLong(1, 60))
            repeat(random.nextInt(1, 8)) {
                desk.type(listOf("voce ", "nao ", "o sitema ", "vem, ", "casa. ", "vo").random(random), random.nextLong(40, 400))
                desk.rest(listOf(0L, 300L, 790L, 800L, 805L, 1_000L, 2_500L).random(random) + random.nextLong(0, 20))
            }
            desk.rest(20_000)
            val left = Regex("\\b(voce|nao)[ ,.]").containsMatchIn(desk.text) || (desk.server && "sitema " in desk.text)
            val last = desk.log.last { "pergunta" in it }.substringAfter("pergunta ")
            val wrong = desk.log.any { it == "CEDO" || it == "SUJA" } || left || last != desk.text
            if (wrong) "$seed: ${desk.log} | ${desk.text}" else null
        }
        assertEquals("", broken.take(5).joinToString("\n"))
    }
}
