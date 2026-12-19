package dev.marliere.proofreader.bubble

import dev.marliere.proofreader.check.Issue
import dev.marliere.proofreader.check.Kind
import dev.marliere.proofreader.check.apart
import java.util.Locale

private val marks = setOf(CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK, CharCategory.ENCLOSING_MARK)
private val wordsIn = Regex("[\\p{L}\\p{M}]+")
private val severalWords = Regex("[\\p{L}\\p{M}][^\\p{L}\\p{M}]+[\\p{L}\\p{M}]")

private fun isLetter(char: Char): Boolean = char.isLetter() || char.category in marks

private fun bareOf(word: String): String = word.lowercase(Locale.ROOT).trim { !isLetter(it) }

// A word swapped on its own, where it now sits, kept to mark it and to take it back.
data class Fix(val id: Int, val at: Int, val original: String, val suggestion: String) {
    val until: Int get() = at + suggestion.length
}

// A word or stretch that is settled: quiet hides a spelling error in it, ignored is what the person ignored there.
private data class Settled(val at: Int, val until: Int, val quiet: Boolean = false, val ignored: String? = null)

private data class Stretch(val at: Int, val until: Int)

private data class Erased(val at: Int, val original: String)

// Whether a change put several words in at once, which no one types.
fun brings(before: String, after: String, caret: Int?): Boolean =
    before != after && changeOf(before, after, caret).let { severalWords.containsMatchIn(after.substring(it.from, it.added)) }

// The one stretch a change replaced: from where, until where in the old text and until where in the new one.
class Change(val from: Int, val removed: Int, val added: Int, val cut: String = "") {
    val shift: Int get() = added - removed

    // Where a stretch of the old text starts in the new one, or null when the change went through it.
    fun moved(at: Int, until: Int): Int? = when {
        until <= from -> at
        at >= removed -> at + shift
        else -> null
    }
}

// Finds the one change between two texts; where equal letters leave its place in doubt, it ends at the cursor.
fun changeOf(before: String, after: String, caret: Int? = null): Change {
    val most = minOf(before.length, after.length)
    var from = 0
    while (from < most && before[from] == after[from]) from++
    var same = 0
    while (same < most - from && before[before.length - 1 - same] == after[after.length - 1 - same]) same++
    var removed = before.length - same
    var added = after.length - same
    while (added > (caret ?: after.length) && from > 0 && removed > 0 && before[removed - 1] == after[added - 1]) {
        from--
        removed--
        added--
    }
    return Change(from, removed, added, before.substring(from, removed))
}

// The lowercase words and the suggestions a person turned down in a text.
class TurnedDown(private val words: Set<String> = emptySet(), private val suggestions: Set<Pair<String, String>> = emptySet()) {
    fun holds(issue: Issue): Boolean {
        if (issue.original to issue.suggestion in suggestions || bareOf(issue.original) in words) return true
        return issue.kind == Kind.SPELLING && wordsIn.findAll(issue.original).any { it.value.lowercase(Locale.ROOT) in words }
    }
}

// What one field was told about its text: the words fixed on their own, what the person decided about each and what they did not write. The extension keeps the same in memory.ts.
class FixMemory(text: String = "") {
    var text: String = text
        private set
    private var made = emptyList<Fix>()
    private var settled = emptyList<Settled>()
    private var foreign = if (text.isBlank()) emptyList() else listOf(Stretch(0, text.length))
    private var erased = emptyList<Erased>()
    private val undone = mutableSetOf<String>()
    private val ignored = mutableSetOf<Pair<String, String>>()
    private var last = 0

    // The words fixed on their own that can be taken back.
    val fixes: List<Fix> get() = made.filter { whole(it.at, it.until) }

    // What is left alone everywhere in this text, as it is now.
    val turnedDown: TurnedDown get() = TurnedDown(undone.toSet(), ignored.toSet())

    private fun whole(at: Int, until: Int): Boolean =
        !(at > 0 && isLetter(text[at - 1])) && !(until < text.length && isLetter(text[until]))

    // Follows a change that is not one of its own; a field emptied at once starts a new text.
    fun follow(after: String, caret: Int? = null, brought: Boolean = false) {
        val before = text
        if (before == after) return
        text = after
        if (after.isBlank() && before.trim().length > 1) return forget()
        val change = changeOf(before, after, caret)
        made = made.filter { it.at > change.removed || it.until < change.from || !takenBack(it, change) }
        move(change)
        erased = erased.filter { stillErased(it, caret ?: after.trimEnd().length) }
        if (brought && change.added > change.from) foreign = foreign + Stretch(change.from, change.added)
    }

    private fun forget() {
        made = emptyList()
        settled = emptyList()
        foreign = emptyList()
        erased = emptyList()
        undone.clear()
        ignored.clear()
    }

    // Moves every stretch along with a change, dropping the words it went through.
    private fun move(change: Change, own: Boolean = false) {
        fun place(at: Int, until: Int): Int? =
            change.moved(at, until)?.takeIf { own || whole(it, it + until - at) || beside(it, it + until - at, change) }
        made = made.mapNotNull { fix -> place(fix.at, fix.until)?.let { fix.copy(at = it) } }
        settled = settled.mapNotNull { one -> place(one.at, one.until)?.let { one.copy(at = it, until = it + one.until - one.at) } }
        foreign = foreign
            .flatMap { listOf(Stretch(it.at, minOf(it.until, change.from)), Stretch(maxOf(it.at, change.removed) + change.shift, it.until + change.shift)) }
            .filter { it.until > it.at }
        erased = erased.mapNotNull { gone ->
            when {
                gone.at < change.from -> gone
                gone.at > change.removed -> gone.copy(at = gone.at + change.shift)
                change.cut.take(gone.at - change.from).any(::isLetter) -> null
                else -> gone.copy(at = change.from + text.substring(change.from, change.added).takeWhile { !isLetter(it) }.length)
            }
        }
    }

    // Whether a change was right at a word that letters now go on from, which may be another word about to be parted from it.
    private fun beside(at: Int, until: Int, change: Change): Boolean {
        var start = at
        var end = until
        while (start > 0 && isLetter(text[start - 1])) start--
        while (end < text.length && isLetter(text[end])) end++
        return change.from <= end && change.added >= start
    }

    // Follows a change at a fixed word: the old word put back at once turns the fix down, and one typed over waits to be told.
    private fun takenBack(fix: Fix, change: Change): Boolean {
        val at = minOf(fix.at, change.from)
        if (!text.startsWith(fix.original, at) || !whole(at, at + fix.original.length)) {
            if (fix.at < change.removed && fix.until > change.from) erased = erased + Erased(at, fix.original)
            return false
        }
        undone += bareOf(fix.original)
        settled = settled + Settled(at, at + fix.original.length, quiet = true)
        return true
    }

    // Settles an erased word typed again as it was, and gives up on it once another one was typed in its place.
    private fun stillErased(gone: Erased, caret: Int): Boolean {
        val until = gone.at + gone.original.length
        if (text.startsWith(gone.original, gone.at) && whole(gone.at, until)) {
            settled = settled + Settled(gone.at, until, quiet = true)
            return false
        }
        val end = gone.at + text.drop(gone.at).takeWhile(::isLetter).length
        return end == gone.at || (caret in gone.at..end && whole(gone.at, end))
    }

    // Writes a word into the text as its own change.
    private fun write(at: Int, until: Int, word: String) {
        val before = text
        text = before.substring(0, at) + word + before.substring(until)
        made = made.filter { it.until <= at || it.at >= until }
        settled = settled.filter { it.until <= at || it.at >= until }
        erased = erased.filter { it.at < at || it.at >= until }
        move(Change(at, until, at + word.length), own = true)
    }

    // Keeps fixes just made on their own.
    fun fixed(issues: List<Issue>) {
        for (issue in apart(issues).asReversed()) {
            write(issue.start, issue.end, issue.suggestion)
            made = (made + Fix(++last, issue.start, issue.original, issue.suggestion)).sortedBy { it.at }
        }
    }

    // Keeps the words the person chose, never to be changed without asking.
    fun chose(issues: List<Issue>) {
        for (issue in apart(issues).asReversed()) {
            write(issue.start, issue.end, issue.suggestion)
            if (issue.suggestion.isNotEmpty()) settled = settled + Settled(issue.start, issue.start + issue.suggestion.length)
        }
    }

    // Takes a fix back: the old word is left alone everywhere in this text.
    fun undo(fix: Fix) {
        write(fix.at, fix.until, fix.original)
        undone += bareOf(fix.original)
        settled = settled + Settled(fix.at, fix.at + fix.original.length, quiet = true)
    }

    // Leaves an issue alone in this text: a misspelled word everywhere, anything else at its place and wherever the same is suggested.
    fun ignore(issue: Issue) {
        ignored += issue.original to issue.suggestion
        if (issue.kind == Kind.SPELLING) undone += bareOf(issue.original)
        else settled = settled + Settled(issue.start, issue.end, ignored = issue.original)
    }

    private fun declined(issue: Issue): Boolean = TurnedDown(undone, ignored).holds(issue)

    // Whether an issue still holds and may be fixed without asking: never what was fixed or decided before, what the person did not write or is writing.
    fun mayFix(issue: Issue, caret: Int?): Boolean {
        if (issue.kind != Kind.SPELLING || issue.ask || issue.suggestion.isEmpty() || issue.suggestion == issue.original || declined(issue)) return false
        if (issue.start < 0 || issue.end > text.length || text.substring(issue.start, issue.end) != issue.original || !whole(issue.start, issue.end)) return false
        if (caret != null && caret >= issue.start && caret <= issue.end) return false
        return made.none { it.at < issue.end && issue.start < it.until } &&
            settled.none { it.at < issue.end && issue.start < it.until } &&
            foreign.none { it.at < issue.end && issue.start < it.until }
    }

    // Whether an issue is worth showing: not one the person turned down, nor a spelling one where they already decided.
    fun shows(issue: Issue): Boolean {
        if (declined(issue)) return false
        return settled.none {
            it.at < issue.end && issue.start < it.until &&
                if (issue.kind == Kind.SPELLING) it.quiet || it.ignored == issue.original else it.ignored != null
        }
    }

    // The fixes that may go in on their own, in the order of the text.
    fun pick(issues: List<Issue>, caret: Int?): List<Issue> = apart(issues.filter { mayFix(it, caret) })

    // The same for the words looked up, when the text may have gone on since: not one at its end, which may not be finished.
    fun pickQuick(issues: List<Issue>): List<Issue> = pick(issues.filter { it.end < text.length }, null)
}
