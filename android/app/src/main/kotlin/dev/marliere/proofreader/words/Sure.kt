package dev.marliere.proofreader.words

import java.util.Locale

internal class Token(val start: Int, val end: Int, val text: String) {
    val word = text.replace('İ', 'i').lowercase(Locale.ROOT)
}

private fun isLetter(code: Int) = Character.isLetter(code)

private fun inWord(code: Int) = isLetter(code) || Character.getType(code) == Character.NON_SPACING_MARK.toInt()

// Each run of letters of a text, where it is, and lowercase as the lists have it.
internal fun tokensOf(text: String): List<Token> {
    val tokens = mutableListOf<Token>()
    var start = -1
    var at = 0
    while (at < text.length) {
        val code = text.codePointAt(at)
        if (inWord(code)) {
            if (start < 0) start = at
        } else if (start >= 0) {
            tokens += Token(start, at, text.substring(start, at))
            start = -1
        }
        at += Character.charCount(code)
    }
    if (start >= 0) tokens += Token(start, text.length, text.substring(start))
    return tokens
}

private fun isSpace(letter: Char): Boolean = when (letter) {
    in '\t'..'\r', ' ', '\u0085', '\u00a0', '\u1680', in '\u2000'..'\u200a', '\u2028', '\u2029', '\u202f', '\u205f', '\u3000' -> true
    else -> false
}

private fun isDigit(code: Int) = Character.getType(code) == Character.DECIMAL_DIGIT_NUMBER.toInt()

// Whether a word is part of a link, e-mail, user name or code: a chunk without spaces holding digits, @, /, :, _ or a dot inside it.
private fun inAddress(text: String, token: Token): Boolean {
    var start = token.start
    var end = token.end
    while (start > 0 && !isSpace(text[start - 1])) start--
    while (end < text.length && !isSpace(text[end])) end++
    var at = start
    while (at < end) {
        val code = text.codePointAt(at)
        at += Character.charCount(code)
        if (isDigit(code) || code == '@'.code || code == '/'.code || code == ':'.code || code == '_'.code) return true
        if (code == '.'.code && at < end && isLetter(text.codePointAt(at))) return true
    }
    return false
}

private fun startsSentence(text: String, at: Int): Boolean {
    var end = at
    var newline = false
    while (end > 0 && isSpace(text[end - 1])) if (text[--end] == '\n') newline = true
    return end == 0 || newline || text[end - 1] in ".!?…"
}

internal enum class Freedom { NOTHING, ACCENTS, ANYTHING }

// How much of a token may be fixed: nothing of a name, acronym, tag or code, and only the accents of the first word of a sentence.
internal fun freedomOf(text: String, token: Token): Freedom {
    val first = token.text.codePointAt(0)
    val rest = token.text.substring(Character.charCount(first))
    if (rest.isEmpty() || rest != rest.replace('İ', 'i').lowercase(Locale.ROOT) || inAddress(text, token)) return Freedom.NOTHING
    if (token.start > 0) {
        val left = text.codePointBefore(token.start)
        if (isDigit(left) || "'’@#-_$\\\u00ad\u200b\ufeff".indexOf(left.toChar()).let { it >= 0 && left <= 0xFFFF }) return Freedom.NOTHING
    }
    if (token.end < text.length) {
        val right = text.codePointAt(token.end)
        if (isDigit(right) || "'’-_(\u00ad\u200b\ufeff".indexOf(right.toChar()).let { it >= 0 && right <= 0xFFFF }) return Freedom.NOTHING
    }
    if (Character.getType(first) != Character.UPPERCASE_LETTER.toInt()) return Freedom.ANYTHING
    return if (startsSentence(text, token.start)) Freedom.ACCENTS else Freedom.NOTHING
}

// A word to put in place of another; typo tells a slip undone from an entry of the dictionary.
data class Fix(val start: Int, val end: Int, val original: String, val suggestion: String, val typo: Boolean)

// Whether a fix only adds accents or an apostrophe to a token without any.
private fun sameLetters(token: String, fix: String): Boolean =
    token.lowercase(Locale.ROOT) == bare(fix.filter { it != '\'' && it != '’' }.lowercase(Locale.ROOT))

// Whether a lowercase word, or every one of those a fix puts in its place, is one of the frequent Portuguese words.
private fun common(lists: Lists, word: String): Boolean {
    val listed = lists.portuguese.listed
    if (listed.common(word)) return true
    val pieces = word.split(' ', '-').filter(String::isNotEmpty)
    return pieces.size > 1 && pieces.all { listed.common(it) || (it.length == 1 && it in portuguese.alone) }
}

// A word of a text, with its fix as if the text were in Portuguese and the languages it reads as.
internal class Read(lists: Lists, declined: Set<String>, val token: Token) {
    private val entry = if (token.word in declined) "" else lists.entry(token.word)
    val listed = entry != null
    val ofEnglish = lists.english.listed.common(token.word)
    val fix = when {
        entry == null -> if (ofEnglish) "" else lists.portuguese.fix(token.word)
        writesNever(lists.never, token.word, entry) -> ""
        else -> entry
    }
    val portuguese = common(lists, token.word) || common(lists, fix.lowercase(Locale.ROOT))
    val english = ofEnglish || (listed && lists.english.listed.common(fix.lowercase(Locale.ROOT)))
}

// Common words of Spanish that neither Portuguese nor English has.
private val spanish = "el los las una unas y del con pero muy también usted ustedes ellos nosotros fue hasta según cuando aunque hoy".split(' ').toSet()

// For each word of a text, the search of the language most of the others are in, or null when it is neither or in Spanish.
internal fun tonguesOf(lists: Lists, text: String, all: List<Read>, locale: String): List<Fixer?> {
    val foreign = all.count { it.token.word in spanish && text.getOrNull(it.token.start - 1) != '-' }
    if (foreign > 0 && 20 * foreign >= all.size) return all.map { null }
    val portuguese = all.count { it.portuguese }
    val english = all.count { it.english }
    val others = all.size - 1
    return all.map { one ->
        val ofPortuguese = portuguese - if (one.portuguese) 1 else 0
        val ofEnglish = english - if (one.english) 1 else 0
        val surely = !one.ofEnglish || (5 * ofPortuguese >= 3 * others && ofPortuguese >= 2 * ofEnglish)
        when {
            if (others == 0) locale == "pt-BR" else 5 * ofPortuguese >= 2 * others && (ofPortuguese > ofEnglish || (ofPortuguese == ofEnglish && locale == "pt-BR")) && surely -> lists.portuguese
            5 * ofEnglish >= 3 * others -> lists.english
            else -> null
        }
    }
}

// The fix of a word for a text in a language, or "".
internal fun fixIn(lists: Lists, tongue: Fixer?, one: Read): String {
    val lower = one.fix.lowercase(Locale.ROOT)
    return when (tongue) {
        lists.portuguese -> if (common(lists, lower)) one.fix else ""
        lists.english -> when {
            one.ofEnglish -> ""
            !one.listed -> lists.english.fix(one.token.word)
            !common(lists, lower) || lists.english.listed.common(lower) -> one.fix
            else -> ""
        }
        else -> ""
    }
}

// The words of a text that were all but surely meant to be another, but those the person turned down. A word is only fixed in the language of the text.
fun sure(lists: Lists, text: String, locale: String, declined: Set<String>): List<Fix> {
    val all = tokensOf(text).map { Read(lists, declined, it) }
    val tongues = tonguesOf(lists, text, all, locale)
    return all.mapIndexedNotNull { i, one ->
        val token = one.token
        val freedom = freedomOf(text, token)
        if (freedom == Freedom.NOTHING) return@mapIndexedNotNull null
        val fix = fixIn(lists, tongues[i], one)
        if (fix.isEmpty()) return@mapIndexedNotNull null
        if (freedom == Freedom.ACCENTS && ((tongues[i] == lists.portuguese && lists.portuguese.listed.protects(token.word)) || !sameLetters(token.text, fix))) return@mapIndexedNotNull null
        val suggestion = if (freedom == Freedom.ACCENTS) fix.replaceFirstChar { it.uppercase(Locale.ROOT) } else fix
        Fix(token.start, token.end, token.text, suggestion, typo = !one.listed)
    }
}
