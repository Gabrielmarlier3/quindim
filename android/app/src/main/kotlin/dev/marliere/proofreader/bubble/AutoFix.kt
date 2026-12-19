package dev.marliere.proofreader.bubble

import dev.marliere.proofreader.check.Issue
import dev.marliere.proofreader.check.apart
import dev.marliere.proofreader.check.holds

private const val REACH = 1000
private val triggers = setOf(',', ';', '?', '!')

data class Chunk(val from: Int, val text: String)

private fun endsWord(char: Char): Boolean = char.isWhitespace() || char in triggers

// The text after a change as the field reported it, or null when the report does not add up, as some keyboards and fields leave it.
fun changed(before: String, from: Int, removed: Int, added: Int, shown: String): String? {
    if (from !in 0..before.length || removed !in 0..before.length - from) return null
    if (added != 0 && (from > shown.length || added !in 0..shown.length - from)) return null
    return before.replaceRange(from, from + removed, if (added > 0) shown.substring(from, from + added) else "")
}

// The finished words to look up, line by line: up to the last separator before the cursor, some way back.
fun finishedChunks(text: String, caret: Int?): List<Chunk> {
    var end = (caret ?: text.length).coerceIn(0, text.length)
    while (end > 0 && !endsWord(text[end - 1])) end--
    var from = maxOf(0, end - REACH)
    while (from in 1 until end && !text[from - 1].isWhitespace()) from++
    val chunks = mutableListOf<Chunk>()
    for (line in text.substring(from, end).split('\n')) {
        if (line.any { it.isLetter() }) chunks += Chunk(from, text.substring(from, minOf(end, from + line.length + 1)))
        from += line.length + 1
    }
    return chunks
}

// Moves the issues found in a text along with a change to it, keeping those whose words were left alone.
fun carry(before: String, after: String, issues: List<Issue>): List<Issue> {
    if (before == after) return issues
    val change = changeOf(before, after)
    return issues.mapNotNull { issue ->
        val at = change.moved(issue.start, issue.end) ?: return@mapNotNull null
        val placed = issue.copy(start = at, end = at + issue.end - issue.start)
        val checked = if (issue.end >= before.length) at + issue.end - issue.start else after.length
        placed.takeIf { holds(it, after, checked) }
    }
}

// Where the cursor goes after issues are applied: moved by the change in length of those before it.
fun caretAfter(caret: Int, applied: List<Issue>): Int =
    caret + apart(applied).filter { it.end <= caret }.sumOf { it.suggestion.length - (it.end - it.start) }
