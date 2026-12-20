package dev.marliere.proofreader.words

// The same algorithm as server/internal/words/fix.go; lists/cases.json.gz holds every copy of it to the same answers.

private const val COMMON_ENOUGH = 200
private const val SURE_COST = 13
private const val RIVAL_COST = 32
private const val PART_OF = 50
private const val GLUED_WORDS = 500
private const val LONG_MIX_UP = 8
private const val PER_COST = ONE / 5
private const val SHORT_PIECE = 3
private const val MOST_OPTIONS = 3
private const val COMMON_OPTION = 50
private const val OPTIONS_WITHIN = ONE * 5 / 2

// How unlikely each slip is, in tenths.
private const val ACCENT_ONLY = 2
private const val SWAP_COST = 5
private const val MIX_UP_COST = 6
private const val DOUBLE_COST = 7
private const val MISS_HALF = 8
private const val NEAR_COST = 10
private const val BRUSH_COST = 12
private const val MISS_COST = 13
private const val MISS_END_COST = 20
private const val STRAY_COST = 20
private const val OTHER_COST = 30

// What kinds of slip lead from a typed word to a listed one.
private const val SWAPPED = 1
private const val DOUBLED = 2
private const val HALVED = 4
private const val MIXED_UP = 8
private const val MISSED = 16
private const val UNSURE = 32
private const val KINDS = 63

// A path is a whole number: the kinds of slip in its lowest bits, how many above them and their cost above those, so that the cheaper one is the smaller.
private const val ONE_SLIP = KINDS + 1
private const val ONE_TENTH = ONE_SLIP shl 8

private fun step(cost: Int, kind: Int): Int = (cost * ONE_TENTH + ONE_SLIP) or kind

private fun plus(a: Int, b: Int): Int = ((a and KINDS.inv()) + (b and KINDS.inv())) or (a and KINDS) or (b and KINDS)

private fun costOf(path: Int): Int = path / ONE_TENTH

private fun slipsOf(path: Int): Int = path % ONE_TENTH / ONE_SLIP

private fun holds(word: IntArray, at: Int, piece: IntArray): Boolean {
    if (at < 0 || at + piece.size > word.size) return false
    for (i in piece.indices) if (word[at + i] != piece[i]) return false
    return true
}

private val neighbors = BooleanArray(128 * 128).also { near ->
    val rows = listOf("qwertyuiop" to 0.0, "asdfghjkl" to 0.25, "zxcvbnm" to 0.75)
    rows.forEachIndexed { rowA, (keysA, shiftA) ->
        rows.forEachIndexed { rowB, (keysB, shiftB) ->
            if (Math.abs(rowA - rowB) <= 1) {
                keysA.forEachIndexed { a, keyA -> keysB.forEachIndexed { b, keyB -> if (Math.abs(a + shiftA - b - shiftB) <= 1.3) near[keyA.code * 128 + keyB.code] = true } }
            }
        }
    }
}

private fun nearKeys(a: Int, b: Int): Boolean = a < 128 && b < 128 && neighbors[a * 128 + b]

private val counts = IntArray(Byte.MAX_VALUE + 1) { minOf(uses(it), Int.MAX_VALUE) }
private val scores = LongArray(counts.size) { scoreOf(counts[it]) }

// How far ahead of the others a word must be for a slip of some kind in a word of some length, or 0 when that slip may not be undone there at all.
private fun lead(path: Int, length: Int): Long {
    if (path and UNSURE != 0) return 0
    val slips = slipsOf(path)
    if (slips == 0) return if (length >= 3) ONE else 0
    val shortest = when {
        slips > 1 -> 7
        path and (SWAPPED or DOUBLED) != 0 -> 4
        path and (HALVED or MIXED_UP) != 0 -> 5
        else -> 6
    }
    return if (length < shortest) 0 else if (length < 6) 2 * ONE else ONE * 3 / 2
}

// The frequent words of a language without their accents as a tree, each letter with its first child and its next sibling, 0 for none.
private class Tree(listed: Listed) {
    var letter = CharArray(1 shl 16)
    var child = IntArray(1 shl 16)
    var next = IntArray(1 shl 16)
    var first = IntArray(1 shl 16)
    var longer = ByteArray(1 shl 16) { -1 }
    val other = IntArray(listed.words.size + 1)
    private var size = 1
    var longest = 0

    init {
        for (index in 0 until listed.words.size) {
            val quarters = listed.quarters[index]
            if (quarters < 0) continue
            val path = bare(listed.words[index])
            var at = 0
            for (code in path) {
                if (quarters > longer[at]) longer[at] = quarters
                var below = childOf(at, code.code)
                if (below == 0) {
                    if (size == letter.size) grow()
                    below = size++
                    letter[below] = code
                    next[below] = child[at]
                    child[at] = below
                }
                at = below
            }
            other[index + 1] = first[at]
            first[at] = index + 1
            longest = maxOf(longest, path.length)
        }
        resize(size)
    }

    private fun grow() = resize(size * 3 / 2)

    private fun resize(to: Int) {
        val from = longer.size
        letter = letter.copyOf(to)
        child = child.copyOf(to)
        next = next.copyOf(to)
        first = first.copyOf(to)
        longer = longer.copyOf(to)
        for (i in from until to) longer[i] = -1
    }

    private fun childOf(at: Int, code: Int): Int {
        var below = child[at]
        while (below != 0 && letter[below].code != code) below = next[below]
        return below
    }

    fun find(path: IntArray): Int {
        var at = 0
        for (code in path) {
            at = childOf(at, code)
            if (at == 0) return 0
        }
        return at
    }
}

private class Option(val word: String, val score: Long)

// Undoes a slip in a word, only when it is all but sure of what was meant. The tree is only made once a word has to be looked up.
internal class Fixer(private val language: Language, val listed: Listed, private val never: Set<String>) {
    private val tree by lazy { Tree(listed) }

    // The word a lowercase unknown one was all but surely meant to be, or "".
    fun fix(word: String): String {
        if (listed.words.find(word) >= 0 || glued(word)) return ""
        val without = bare(word)
        val typed = codes(without)
        var best = ""
        var how = 0
        var top = Long.MIN_VALUE
        val search = Search(typed)
        search.run(SURE_COST, top) { candidate, path, score ->
            if (candidate != word && (score > top || (score == top && candidate < best))) {
                best = candidate
                how = path
                top = score
            }
            true
        }
        if (best.isEmpty()) return ""
        val length = word.codePointCount(0, word.length)
        if (language.strict && (word.any { it.code > 127 } || (how and MIXED_UP != 0 && (slipsOf(how) > 1 || length < LONG_MIX_UP)))) return ""
        val ahead = lead(how, length)
        if (ahead == 0L || usesOf(best) < COMMON_ENOUGH || best in never || begins(typed) || grown(without)) return ""
        if (how and (if (language.strict) MISSED or MIXED_UP else MISSED) != 0 && bare(best).let { it.codePointBefore(it.length) } != typed.last()) return ""
        var alone = true
        search.run(RIVAL_COST, top - ahead) { candidate, _, _ ->
            alone = candidate == best || candidate == word
            alone
        }
        return if (alone) best else ""
    }

    private fun usesOf(word: String): Int = listed.quartersOf(word).let { if (it < 0) 0 else counts[it] }

    // Whether a word is the beginning of a listed one, and so may just not be finished.
    private fun begins(typed: IntArray): Boolean {
        if (typed.size <= 3) return false
        val at = tree.find(typed)
        return at != 0 && tree.longer[at] >= 0 && counts[tree.longer[at].toInt()] >= PART_OF
    }

    // Whether a word is two listed ones without the space between them.
    private fun glued(word: String): Boolean {
        fun part(piece: String) = if (piece.codePointCount(0, piece.length) == 1) piece in language.alone else usesOf(piece) >= GLUED_WORDS
        var at = 0
        while (at < word.length) {
            at += Character.charCount(word.codePointAt(at))
            if (at < word.length && part(word.substring(0, at)) && part(word.substring(at))) return true
        }
        return false
    }

    // Whether a word without accents is a listed one with an ending that any word can take, such as a diminutive.
    fun grown(without: String): Boolean = language.growths.any { growth ->
        val stem = without.removeSuffix(growth)
        stem.length < without.length && stem.codePointCount(0, stem.length) >= 3 && language.closings.any { closing ->
            var word = tree.find(codes(stem + closing)).let { if (it == 0) 0 else tree.first[it] }
            while (word != 0 && counts[listed.quarters[word - 1].toInt()] < COMMON_ENOUGH) word = tree.other[word]
            word != 0
        }
    }

    // The frequent words an unknown one is closest to, and the two it may be without the space between them, the likeliest first.
    fun options(word: String): List<String> {
        val apart = apart(word)
        val search = Search(codes(bare(word)))
        fun look(cost: Int, floor: Long): List<Option> {
            val close = mutableListOf<Option>()
            search.run(cost, floor) { candidate, _, score ->
                if (usesOf(candidate) >= COMMON_OPTION && candidate !in never) close += Option(candidate, score)
                true
            }
            if (apart != null) close += apart
            return close.sortedWith(compareByDescending(Option::score).thenBy(Option::word))
        }
        fun least(close: List<Option>): Long = close.first().score - OPTIONS_WITHIN
        val near = look(SURE_COST, 0)
        val close = look(RIVAL_COST, if (near.isEmpty()) 0 else least(near))
        if (close.isEmpty()) return emptyList()
        return close.take(MOST_OPTIONS).filter { it.score >= least(close) }.map(Option::word)
    }

    // Whether a word is put together from listed ones, in a language that makes words so: two of them, or one with a beginning or an ending of those it adds to any.
    fun made(word: String): Boolean {
        if (language.beginnings.isEmpty()) return false
        fun listed(piece: String) = piece.length >= SHORT_PIECE && usesOf(piece) >= COMMON_OPTION
        if ((SHORT_PIECE..word.length - SHORT_PIECE).any { listed(word.substring(0, it)) && listed(word.substring(it)) }) return true
        if (language.beginnings.any { word.startsWith(it) && listed(word.substring(it.length)) }) return true
        return language.endings.any { word.endsWith(it) && (listed(word.dropLast(it.length)) || listed(word.dropLast(it.length) + "e")) }
    }

    // A word as two listed ones with the space it lacks, the split whose rarer word is the most used, or null.
    private fun apart(word: String): Option? {
        val letters = codes(word)
        var best = ""
        var most = 0
        for (i in 1 until letters.size) {
            val left = String(letters, 0, i)
            val right = String(letters, i, letters.size - i)
            val least = minOf(usesOfPart(left, i), usesOfPart(right, letters.size - i))
            if (least >= GLUED_WORDS && least > most) {
                best = "$left $right"
                most = least
            }
        }
        return if (most == 0) null else Option(best, scoreOf(most) - PER_COST * MISS_COST)
    }

    private fun usesOfPart(piece: String, length: Int): Int =
        if (piece in never || (length == 1 && piece !in language.alone) || (length == 2 && language.strict)) 0 else usesOf(piece)

    // Walks down the tree, with a row of the distance table for each letter on the way, to find the listed words close to a typed one without accents.
    private inner class Search(private val typed: IntArray) {
        private val n = typed.size
        private val width = n + 1
        private var limit = 0
        private var floor = 0L
        private var found: (word: String, path: Int, score: Long) -> Boolean = { _, _, _ -> true }
        private val extra = IntArray(n) { i ->
            val code = typed[i]
            when {
                (i > 0 && typed[i - 1] == code) || (i + 1 < n && typed[i + 1] == code) -> step(DOUBLE_COST, DOUBLED)
                (i > 0 && nearKeys(code, typed[i - 1])) || (i + 1 < n && nearKeys(code, typed[i + 1])) -> step(BRUSH_COST, UNSURE)
                else -> step(STRAY_COST, UNSURE)
            }
        }
        private val table = IntArray((tree.longest + 2) * width)

        // For each letter typed and each that could be meant, the mix-ups that end there and whether one starts there.
        private val ends = arrayOfNulls<Array<MixUp>>(n * 128)
        private val starts = BooleanArray(n * 128)
        private val letters = tree.letter
        private val children = tree.child
        private val siblings = tree.next
        private val reaches = tree.longer
        private val firsts = tree.first
        private val others = tree.other
        private val skipLast = step(MISS_END_COST, UNSURE)
        private val missedHalf = step(MISS_HALF, HALVED)
        private val missedOne = step(MISS_COST, MISSED)
        private val nearby = step(NEAR_COST, UNSURE)
        private val unlike = step(OTHER_COST, UNSURE)
        private val swap = step(SWAP_COST, SWAPPED)
        private val mix = step(MIX_UP_COST, MIXED_UP)

        init {
            for (m in language.mixUps) {
                for (i in typed.indices) {
                    if (!holds(typed, i, m.typed)) continue
                    val end = (i + m.typed.size - 1) * 128 + m.meant.last()
                    ends[end] = ends[end]?.let { it + m } ?: arrayOf(m)
                    if (m.meant.size > 1) starts[i * 128 + m.meant[0]] = true
                }
            }
            for (i in 0 until n) table[i + 1] = plus(table[i], extra[i])
        }

        // Calls found with each listed word no further than a limit and scored floor or more, until it answers false.
        fun run(cost: Int, floor: Long, found: (word: String, path: Int, score: Long) -> Boolean) {
            if (n == 0 || n > tree.longest + RIVAL_COST / MIX_UP_COST) return
            limit = (cost + 1) * ONE_TENTH
            this.floor = floor
            this.found = found
            visit(0, 1, 0)
        }

        // Fills the row of each letter after the one at a node and goes on where a word may still be close and common enough; false once found asked to stop.
        private fun visit(at: Int, depth: Int, previous: Int): Boolean {
            val typed = typed
            val extra = extra
            val table = table
            val letters = letters
            val siblings = siblings
            val ends = ends
            val starts = starts
            val near = neighbors
            val n = n
            val above = (depth - 1) * width
            val row = depth * width
            val before = above - width
            var k = children[at]
            while (k != 0) {
                val here = letters[k].code
                val skip = if (here == 'h'.code || here == previous) missedHalf else missedOne
                val plain = here < 128
                var least = plus(table[above], skip)
                var whole = plus(table[above], skipLast)
                var cell = least
                table[row] = cell
                var over = table[above]
                for (i in 0 until n) {
                    val code = typed[i]
                    val left = table[above + i + 1]
                    var best = over
                    if (code != here) {
                        best = plus(over, if (plain && code < 128 && near[code * 128 + here]) nearby else unlike)
                        if (i > 0 && code == previous && typed[i - 1] == here) best = minOf(best, plus(table[before + i - 1], swap))
                    }
                    val mixed = if (plain) ends[i * 128 + here] else null
                    if (mixed != null) {
                        for (m in mixed) {
                            val length = m.meant.size
                            if (length == 1 || (depth >= length && m.meant[0] == previous)) {
                                best = minOf(best, plus(table[(depth - length) * width + i + 1 - m.typed.size], mix))
                            }
                        }
                    }
                    whole = minOf(best, plus(whole, extra[i]), plus(left, skipLast))
                    cell = minOf(best, plus(cell, extra[i]), plus(left, skip))
                    table[row + i + 1] = cell
                    if (cell < least) least = cell
                    if (i + 1 < n && typed[i + 1] == here) least = minOf(least, plus(over, swap))
                    if (plain && starts[i * 128 + here]) least = minOf(least, plus(over, mix))
                    over = left
                }
                if (whole < limit) {
                    var word = firsts[k]
                    while (word != 0) {
                        val score = scores[listed.quarters[word - 1].toInt()] - PER_COST * maxOf(costOf(whole), ACCENT_ONLY)
                        if (score >= floor && !found(listed.words[word - 1], whole, score)) return false
                        word = others[word]
                    }
                }
                if (least < limit) {
                    val reach = reaches[k].toInt()
                    if (reach >= 0 && scores[reach] - PER_COST * costOf(least) >= floor && !visit(k, depth + 1, here)) return false
                }
                k = siblings[k]
            }
            return true
        }
    }
}
