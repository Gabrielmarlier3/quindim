package dev.marliere.proofreader.words

private const val SHORTEST_DOUBT = 4
private const val FEW_UNKNOWN = 2
private const val UNKNOWN_SHARE = 4

// A word that no list knows, with what it may have been meant to be, the likeliest first.
data class Doubt(val start: Int, val end: Int, val original: String, val options: List<String>)

// Whether a word is not one to look up: an abbreviation without vowels, a laugh or a cry.
private fun noise(word: String): Boolean {
    val letters = codes(bare(word))
    for (i in 2 until letters.size) if (letters[i] == letters[i - 1] && letters[i] == letters[i - 2]) return true
    return letters.none { it < 128 && it.toChar() in "aeiouy" } || (letters.size > 4 && letters.distinct().size < 3)
}

// The words of a text that are in no list and look like listed ones; none when too many are unknown, for it is in another language.
fun doubts(lists: Lists, everything: Everything, text: String, locale: String, declined: Set<String>): List<Doubt> {
    val all = tokensOf(text).map { Read(lists, declined, it) }
    val tongues = tonguesOf(lists, text, all, locale)
    val unknown = all.indices.filter { i ->
        val word = all[i].token.word
        val known = (all[i].listed && all[i].fix.isEmpty()) || everything.portuguese.has(word) || everything.english.has(word)
        !known && !(tongues[i] == lists.english && bare(word) != word)
    }
    if (unknown.size > FEW_UNKNOWN && unknown.size * UNKNOWN_SHARE > all.size) return emptyList()
    return unknown.mapNotNull { i ->
        val token = all[i].token
        val word = token.word
        val tongue = tongues[i] ?: return@mapNotNull null
        if (freedomOf(text, token) != Freedom.ANYTHING || codes(word).size < SHORTEST_DOUBT || noise(word)) return@mapNotNull null
        if (fixIn(lists, tongue, all[i]).isNotEmpty()) return@mapNotNull null
        val every = if (tongue == lists.english) everything.english else everything.portuguese
        if ((token.end == text.length && every.begins(word)) || tongue.grown(bare(word)) || tongue.made(word)) return@mapNotNull null
        tongue.options(word).takeIf { it.isNotEmpty() }?.let { Doubt(token.start, token.end, token.text, it) }
    }
}
