package dev.marliere.proofreader.words

import java.io.InputStream
import java.util.zip.GZIPInputStream

private const val EDGE_ENDS = 1
private const val EDGE_LAST = 2
private const val LETTER_SHIFT = 2
private const val LETTER_MASK = 63
private const val NEXT_SHIFT = 8

// Every word of a language, as a graph: an edge has the place of those that follow it, its letter, if it is the last of its node and if a word ends there.
internal class Known(packed: InputStream) {
    private val codes = HashMap<Int, Int>()
    private val edges: IntArray
    private val root: Int

    // Reads what gendict wrote: the alphabet in a line, then each edge as a byte with its letter and marks and how far back the edges that go on from it are.
    init {
        val bytes = GZIPInputStream(packed).use { it.readBytes() }
        var at = bytes.indexOf('\n'.code.toByte()) + 1
        for (letter in codes(String(bytes, 0, at - 1, Charsets.UTF_8))) codes[letter] = codes.size
        val read = IntArray((bytes.size - at) / 2 + 1)
        var size = 1
        var start = 1
        var last = 0
        while (at < bytes.size) {
            val head = bytes[at++].toInt() and 255
            var back = 0
            var shift = 0
            do {
                val byte = bytes[at++].toInt() and 255
                back += (byte and 127) shl shift
                shift += 7
            } while (byte >= 128)
            read[size++] = ((if (back > 0) start - back else 0) shl NEXT_SHIFT) or head
            if (head and EDGE_LAST != 0) {
                last = start
                start = size
            }
        }
        edges = read.copyOf(size)
        root = last
    }

    // Walks a word down the graph and returns its last edge, or 0.
    private fun follow(word: String): Int {
        var at = root
        var edge = 0
        for (letter in codes(word)) {
            val code = codes[letter]
            if (code == null || at == 0) return 0
            while ((edges[at] shr LETTER_SHIFT) and LETTER_MASK != code) {
                if (edges[at] and EDGE_LAST != 0) return 0
                at++
            }
            edge = edges[at]
            at = edge ushr NEXT_SHIFT
        }
        return edge
    }

    fun has(word: String): Boolean = follow(word) and EDGE_ENDS != 0

    // Whether some word of the language begins so.
    fun begins(word: String): Boolean = follow(word) != 0
}

// Every word of each language, which only the words in doubt need.
class Everything(open: (String) -> InputStream) {
    internal val portuguese = Known(open("portuguese.pack"))
    internal val english = Known(open("english.pack"))
}
