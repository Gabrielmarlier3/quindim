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

private enum class Freedom { NOTHING, ACCENTS, ANYTHING }

// How much of a token may be fixed: nothing of what reads as a name, an acronym, a tag or a piece of code, and only the missing accents of the first word of a
// sentence, which may be a name too.
private fun freedomOf(text: String, token: Token): Freedom {
    val first = token.text.codePointAt(0)
    val rest = token.text.substring(Character.charCount(first))
    if (rest.isEmpty() || rest != rest.replace('İ', 'i').lowercase(Locale.ROOT) || inAddress(text, token)) return Freedom.NOTHING
    if (token.start > 0) {
        val left = text.codePointBefore(token.start)
        if (isDigit(left) || "'’@#-_$\\\u00ad".indexOf(left.toChar()).let { it >= 0 && left <= 0xFFFF }) return Freedom.NOTHING
    }
    if (token.end < text.length) {
        val right = text.codePointAt(token.end)
        if (isDigit(right) || "'’-_(\u00ad".indexOf(right.toChar()).let { it >= 0 && right <= 0xFFFF }) return Freedom.NOTHING
    }
    if (Character.getType(first) != Character.UPPERCASE_LETTER.toInt()) return Freedom.ANYTHING
    return if (startsSentence(text, token.start)) Freedom.ACCENTS else Freedom.NOTHING
}

// A word to put in place of another; typo tells a slip undone from an entry of the dictionary.
data class Fix(val start: Int, val end: Int, val original: String, val suggestion: String, val typo: Boolean)

// Whether a fix only adds accents or an apostrophe to a token without any.
private fun sameLetters(token: String, fix: String): Boolean =
    token.lowercase(Locale.ROOT) == bare(fix.filter { it != '\'' && it != '’' }.lowercase(Locale.ROOT))

// The words of a text that were all but surely meant to be another, but those the person turned down. A word is only fixed in the language of the text:
// Portuguese when two in five of the other words are.
fun sure(lists: Lists, text: String, locale: String, declined: Set<String>): List<Fix> {
    class Found(val token: Token) {
        val listed = if (token.word in declined) "" else lists.listed(token.word)
        val fix = if (listed == null) lists.fixer.fix(token.word) else if (writesNever(lists.never, token.word, listed)) "" else listed
        val portuguese = lists.common(token.word) || lists.common(fix.lowercase(Locale.ROOT))
    }
    val all = tokensOf(text).map(::Found)
    val portuguese = all.count { it.portuguese }
    return all.mapNotNull { found ->
        val token = found.token
        if (found.fix.isEmpty()) return@mapNotNull null
        val freedom = freedomOf(text, token)
        if (freedom == Freedom.NOTHING) return@mapNotNull null
        if (freedom == Freedom.ACCENTS && (lists.protects(token.word) || !sameLetters(token.text, found.fix))) return@mapNotNull null
        val others = all.size - 1
        val inPortuguese = if (others > 0) 5 * (portuguese - if (found.portuguese) 1 else 0) >= 2 * others else locale == "pt-BR"
        if (lists.common(found.fix.lowercase(Locale.ROOT)) != inPortuguese) return@mapNotNull null
        val suggestion = if (freedom == Freedom.ACCENTS) found.fix.replaceFirstChar { it.uppercase(Locale.ROOT) } else found.fix
        Fix(token.start, token.end, token.text, suggestion, typo = found.listed == null)
    }
}
