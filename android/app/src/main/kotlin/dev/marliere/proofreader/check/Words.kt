package dev.marliere.proofreader.check

import java.util.Locale

const val SHORTEST_PAUSE = 300
const val LONGEST_PAUSE = 3_000
const val PAUSE_STEP = 100
const val DEFAULT_PAUSE = 1_000

// Keeps the typing pause inside what the settings offer.
fun pauseOf(value: Int): Int = (Math.round(value.toFloat() / PAUSE_STEP) * PAUSE_STEP).coerceIn(SHORTEST_PAUSE, LONGEST_PAUSE)

// The word "ignore always" keeps for a spelling issue of one word, or null for any other issue.
fun wordOf(issue: Issue): String? {
    if (issue.kind != Kind.SPELLING) return null
    val word = issue.original.trim { !it.isLetterOrDigit() }
    return word.takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) }?.lowercase(Locale.ROOT)
}

// The issues left after the words the person asked to leave alone.
fun without(issues: List<Issue>, words: Set<String>): List<Issue> = issues.filter { wordOf(it)?.let(words::contains) != true }
