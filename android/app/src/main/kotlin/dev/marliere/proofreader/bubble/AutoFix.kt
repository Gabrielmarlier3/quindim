package dev.marliere.proofreader.bubble

import dev.marliere.proofreader.check.Issue
import dev.marliere.proofreader.check.Kind
import dev.marliere.proofreader.check.apart
import dev.marliere.proofreader.check.holds
import dev.marliere.proofreader.check.splitSentences

private const val REACH = 120
private val triggers = setOf(',', ';', '?', '!')

data class Chunk(val from: Int, val text: String)

// A word swapped on its own, where it now sits, kept to mark it and to take it back.
data class Fix(val at: Int, val original: String, val suggestion: String) {
    val until: Int get() = at + suggestion.length
}

private fun endsWord(char: Char): Boolean = char.isWhitespace() || char in triggers

// Whether the cursor sits where no word is being written, so the keyboard holds nothing a typed change could land on.
fun betweenWords(text: String, caret: Int?): Boolean = caret == null || caret == 0 || caret > text.length || !text[caret - 1].isLetter()

// The finished words to look up: the end of the line up to the last separator before the cursor, or null.
fun finishedChunk(text: String, caret: Int?): Chunk? {
    var end = (caret ?: text.length).coerceIn(0, text.length)
    while (end > 0 && !endsWord(text[end - 1])) end--
    if (end < 2) return null
    val lineStart = text.lastIndexOf('\n', end - 2) + 1
    var from = maxOf(lineStart, end - REACH)
    while (from > lineStart && from < end && !text[from - 1].isWhitespace()) from++
    val chunk = text.substring(from, end)
    return if (chunk.any { it.isLetter() }) Chunk(from, chunk) else null
}

// The one stretch a change replaced, told apart from what stayed before and after it.
private class Change(before: String, after: String) {
    private val head: Int
    private val tail: Int
    private val length = before.length
    private val shift = after.length - before.length

    init {
        val most = minOf(before.length, after.length)
        var head = 0
        while (head < most && before[head] == after[head]) head++
        var tail = 0
        while (tail < most - head && before[before.length - 1 - tail] == after[after.length - 1 - tail]) tail++
        this.head = head
        this.tail = tail
    }

    // Where a stretch of the old text starts in the new one, or null when the change went through it.
    fun moved(at: Int, until: Int): Int? = when {
        until <= head -> at
        at >= length - tail -> at + shift
        else -> null
    }
}

// Moves the issues found in a text along with a change to it, keeping those whose words were left alone.
fun carry(before: String, after: String, issues: List<Issue>): List<Issue> {
    if (before == after) return issues
    val change = Change(before, after)
    return issues.mapNotNull { issue ->
        val at = change.moved(issue.start, issue.end) ?: return@mapNotNull null
        val placed = issue.copy(start = at, end = at + issue.end - issue.start)
        val checked = if (issue.end >= before.length) at + issue.end - issue.start else after.length
        placed.takeIf { holds(it, after, checked) }
    }
}

// What one field was told about automatic fixes: the sentences it already had, the swaps turned down and the ones made.
class FixMemory(initial: String = "") {
    private val old = splitSentences(initial).map { it.text }.toSet()
    private val declined = mutableSetOf<Pair<String, String>>()
    var fixes: List<Fix> = emptyList()
        private set

    private fun allowed(text: String, issue: Issue, caret: Int?): Boolean {
        if (issue.kind != Kind.SPELLING || issue.ask || issue.suggestion.isEmpty()) return false
        if (issue.start < 0 || issue.end > text.length || text.substring(issue.start, issue.end) != issue.original) return false
        if (issue.start > 0 && text[issue.start - 1].isLetter()) return false
        if (issue.end < text.length && text[issue.end].isLetter()) return false
        if (caret != null && caret >= issue.start && caret <= issue.end) return false
        if ((issue.original to issue.suggestion) in declined) return false
        val sentence = splitSentences(text).firstOrNull { issue.start >= it.start && issue.end <= it.start + it.text.length }
        return sentence != null && sentence.text !in old
    }

    // The quick answers about a chunk that still hold in the text as it is now, placed in the whole text.
    fun pickQuick(text: String, from: Int, issues: List<Issue>, caret: Int?): List<Issue> =
        apart(issues.map { it.copy(start = it.start + from, end = it.end + from) }.filter { it.end < text.length && allowed(text, it, caret) })

    // The spelling fixes of the check of the sentences that go in on their own.
    fun pick(text: String, issues: List<Issue>, caret: Int?): List<Issue> = apart(issues.filter { allowed(text, it, caret) })

    // Keeps the swaps just written, with their places in the new text.
    fun made(applied: List<Issue>) {
        var shift = 0
        val fresh = apart(applied).map { issue ->
            Fix(issue.start + shift, issue.original, issue.suggestion).also { shift += issue.suggestion.length - (issue.end - issue.start) }
        }
        fixes = fixes.map { fix -> fix.copy(at = fix.at + apart(applied).filter { it.end <= fix.at }.sumOf { it.suggestion.length - (it.end - it.start) }) } + fresh
    }

    // Follows a change to the text: marks move with it, and one typed back to the old word is turned down.
    fun track(before: String, after: String) {
        val change = Change(before, after)
        fixes = fixes.mapNotNull { fix ->
            val at = change.moved(fix.at, fix.until) ?: fix.at
            if (after.startsWith(fix.suggestion, at)) return@mapNotNull fix.copy(at = at)
            if (after.startsWith(fix.original, at)) declined += fix.original to fix.suggestion
            null
        }
    }

    // Takes one swap back: the text with the old word, never swapped again in this field, or null when it is no longer there.
    fun undo(text: String, fix: Fix): String? {
        if (fix !in fixes || !text.startsWith(fix.suggestion, fix.at)) return null
        declined += fix.original to fix.suggestion
        val shift = fix.original.length - fix.suggestion.length
        fixes = fixes.filter { it != fix }.map { if (it.at > fix.at) it.copy(at = it.at + shift) else it }
        return text.substring(0, fix.at) + fix.original + text.substring(fix.until)
    }
}

// Where the cursor goes after issues are applied: moved by the change in length of those before it.
fun caretAfter(caret: Int, applied: List<Issue>): Int =
    caret + apart(applied).filter { it.end <= caret }.sumOf { it.suggestion.length - (it.end - it.start) }
