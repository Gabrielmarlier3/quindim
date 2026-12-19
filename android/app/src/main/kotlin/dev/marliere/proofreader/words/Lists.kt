package dev.marliere.proofreader.words

import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlin.math.log10
import kotlin.math.pow

internal const val ONE = 1_000_000_000L

// How often a word is used, from the quarters of a power of two the word list keeps.
internal fun uses(quarters: Int): Int = Math.round(2.0.pow(quarters / 4.0)).toInt()

// The logarithm of how often a word is used, in billionths, so that every copy of the algorithm compares the same whole numbers.
internal fun scoreOf(count: Int): Long = Math.round(log10(count.toDouble()) * ONE)

private const val ACCENTED = "áàâãéêíóôõúüç"
private const val PLAIN = "aaaaeeiooouuc"

// The word without its Portuguese accents.
internal fun bare(word: String): String {
    if (word.none { it in ACCENTED }) return word
    return String(CharArray(word.length) { i -> ACCENTED.indexOf(word[i]).let { if (it < 0) word[i] else PLAIN[it] } })
}

// Many short texts in order, in one array of letters, so that thousands of them take little memory.
internal class Texts(private val letters: CharArray, private val ends: IntArray) {
    val size: Int get() = ends.size

    private fun start(at: Int) = if (at == 0) 0 else ends[at - 1]

    operator fun get(at: Int): String = String(letters, start(at), ends[at] - start(at))

    // Where a text is, or -1.
    fun find(text: String): Int {
        var low = 0
        var high = ends.size - 1
        while (low <= high) {
            val middle = (low + high) ushr 1
            val order = compare(middle, text)
            if (order == 0) return middle
            if (order < 0) low = middle + 1 else high = middle - 1
        }
        return -1
    }

    private fun compare(at: Int, text: String): Int {
        val from = start(at)
        val length = ends[at] - from
        for (i in 0 until minOf(length, text.length)) {
            val order = letters[from + i].compareTo(text[i])
            if (order != 0) return order
        }
        return length - text.length
    }

    class Builder {
        private var letters = CharArray(1 shl 20)
        private var used = 0
        private var ends = IntArray(1 shl 16)
        private var size = 0

        fun add(text: CharSequence) {
            while (used + text.length > letters.size) letters = letters.copyOf(letters.size * 3 / 2)
            for (letter in text) letters[used++] = letter
            if (size == ends.size) ends = ends.copyOf(size * 3 / 2)
            ends[size++] = used
        }

        fun build() = Texts(letters.copyOf(used), ends.copyOf(size))
    }
}

// The frequent words of a language and the others to leave alone, in order, with how often each frequent one is used, in quarters of a power of two, or -1.
internal class Listed(val words: Texts, val quarters: ByteArray) {
    fun quartersOf(word: String): Int = words.find(word).let { if (it < 0) -1 else quarters[it].toInt() }

    // Whether a lowercase word is one of the frequent ones.
    fun common(word: String): Boolean = quartersOf(word) >= 0

    // Whether a lowercase word is listed only to be left alone.
    fun protects(word: String): Boolean = words.find(word).let { it >= 0 && quarters[it] < 0 }
}

// The dictionary of misspellings with a single fix, the frequent words of each language, and the words that only the person may write.
class Lists internal constructor(private val misspelled: Texts, private val fixes: Texts, internal val portuguese: Fixer, internal val english: Fixer, internal val never: Set<String>) {
    // What the dictionary has for a word: its fix, "" when it has none to be sure of, or null when the word is not there.
    internal fun entry(word: String): String? = misspelled.find(word).let { if (it < 0) null else fixes[it] }

    companion object {
        // Reads the lists gendict wrote.
        fun read(never: Set<String>, open: (String) -> InputStream): Lists {
            val misspelled = Texts.Builder()
            val fixes = Texts.Builder()
            GZIPInputStream(open("dictionary.pack")).bufferedReader().useLines { lines ->
                for (line in lines) {
                    val cut = line.indexOf('\t')
                    if (cut <= 0) continue
                    misspelled.add(line.subSequence(0, cut))
                    fixes.add(line.subSequence(cut + 1, line.length))
                }
            }
            return Lists(
                misspelled.build(),
                fixes.build(),
                Fixer(dev.marliere.proofreader.words.portuguese, listed(open("words.pack")), never),
                Fixer(dev.marliere.proofreader.words.english, listed(open("english.pack")), never),
                never,
            )
        }

        // Each word is how many bytes it shares with the one before, as a letter from A on, the rest of it and, for a frequent one, how often it is used.
        private fun listed(packed: InputStream): Listed {
            val words = Texts.Builder()
            var quarters = ByteArray(1 shl 16)
            var size = 0
            val bytes = GZIPInputStream(packed).use { it.readBytes() }
            val word = ByteArray(256)
            var at = 0
            while (at < bytes.size) {
                var length = bytes[at++] - 'A'.code
                var often = -1
                while (bytes[at] != '\n'.code.toByte()) {
                    val byte = bytes[at++]
                    when {
                        often >= 0 -> often = often * 10 + byte - '0'.code
                        byte == '\t'.code.toByte() -> often = 0
                        else -> word[length++] = byte
                    }
                }
                at++
                words.add(String(word, 0, length, Charsets.UTF_8))
                if (size == quarters.size) quarters = quarters.copyOf(size * 2)
                quarters[size++] = often.toByte()
            }
            return Listed(words.build(), quarters.copyOf(size))
        }
    }
}

// The words nothing automatic may write, one per line.
fun readNever(list: InputStream): Set<String> = list.bufferedReader().useLines { lines -> lines.map(String::trim).filter(String::isNotEmpty).toHashSet() }

// Whether putting a suggestion in place of a text would write a word that only the person may write: one of the list that the text does not have.
fun writesNever(never: Set<String>, original: String, suggestion: String): Boolean {
    val had = tokensOf(original).mapTo(HashSet()) { it.word }
    return tokensOf(suggestion).any { it.word in never && it.word !in had }
}
