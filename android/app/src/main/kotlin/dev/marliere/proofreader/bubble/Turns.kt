package dev.marliere.proofreader.bubble

import dev.marliere.proofreader.check.Issue

private const val TRIES = 3
private const val TRY_AGAIN = 300L

enum class Turn { WORDS, ASK }

// What the turns need from the field being typed in.
interface TurnsHost {
    val text: String
    val fixing: Boolean
    val askAfter: Long

    fun now(): Long

    // Calls the turn after a delay, in place of the same one still waiting.
    fun later(turn: Turn, delay: Long)

    // Whether the field shows the text as it is known.
    fun steady(): Boolean

    // Finds the words finished in the text that the phone is sure how to fix.
    fun lookUp(text: String, found: (List<Issue>) -> Unit)

    // The fixes already known from a check that may go in with those found.
    fun known(found: List<Issue>): List<Issue>

    fun write(fixes: List<Issue>): Boolean

    fun ask()
}

// Whose turn it is on a text: the words the phone is sure of, once the person stops, and only then the check of its sentences.
class Turns(private val host: TurnsHost, private val pause: Long) {
    private var typedAt = 0L
    private var passed: String? = null
    private var owed = false
    private var stubborn = false
    private var tries = 0

    private fun until(delay: Long): Long = (typedAt + delay - host.now()).coerceAtLeast(0)

    // Starts over in another field.
    fun enter() {
        passed = null
        owed = false
        stubborn = false
        tries = 0
    }

    fun typed() {
        typedAt = host.now()
        tries = 0
        if (host.fixing) host.later(Turn.WORDS, pause)
    }

    // Another text is in the field: its check waits for the pause, counted from the last key.
    fun changed() {
        owed = false
        if (host.fixing) host.later(Turn.WORDS, until(pause))
        host.later(Turn.ASK, until(host.askAfter))
    }

    // An answer came: what it fixes goes in at once if the person already stopped.
    fun answered() {
        if (host.fixing) host.later(Turn.WORDS, until(pause))
    }

    fun take(turn: Turn) = if (turn == Turn.WORDS) words() else ask()

    // Asks about the text as it is, unless the phone still has words to fix in it.
    fun ask() {
        val text = host.text
        if (!host.fixing || stubborn || passed == text) return host.ask()
        host.lookUp(text) { found ->
            if (host.text != text) return@lookUp
            if (found.isEmpty() || !host.fixing) {
                passed = text
                host.ask()
            } else {
                owed = true
                host.later(Turn.WORDS, until(pause))
            }
        }
    }

    private fun words() {
        val text = host.text
        if (!host.fixing) return
        if (!host.steady()) return again()
        host.lookUp(text) { found ->
            if (host.text != text || !host.fixing) return@lookUp
            val fixes = found + host.known(found)
            when {
                fixes.isEmpty() -> settle()
                host.write(fixes) -> {
                    passed = host.text
                    owed = false
                    stubborn = false
                    tries = 0
                    host.later(Turn.ASK, until(host.askAfter))
                }
                else -> again()
            }
        }
    }

    // Waits a moment when the field was not as expected, and after a few times asks about the text as it is.
    private fun again() {
        if (++tries < TRIES) return host.later(Turn.WORDS, TRY_AGAIN)
        stubborn = true
        settle()
    }

    private fun settle() {
        passed = host.text
        if (!owed) return
        owed = false
        host.ask()
    }
}
