package dev.marliere.proofreader.words

internal class MixUp(val typed: IntArray, val meant: IntArray)

internal fun codes(text: String): IntArray = text.codePoints().toArray()

// What the search for a fix must know of a language; a strict one undoes a mix-up only alone, in a long word and not at its end.
internal class Language(pairs: String, val alone: String, growths: String, val closings: List<String>, val strict: Boolean, beginnings: String = "", endings: String = "") {
    val mixUps = pairs.split(' ').map { pair -> MixUp(codes(pair.substringBefore('>')), codes(pair.substringAfter('>'))) }
    val growths = growths.split(' ')

    // What a language that makes words from others puts before and after them.
    val beginnings = beginnings.split(' ').filter(String::isNotEmpty)
    val endings = endings.split(' ').filter(String::isNotEmpty)
}

internal val portuguese = Language(
    "ch>x x>ch ss>c c>ss sc>c c>sc xc>c c>xc ss>sc sc>ss s>ss ss>s s>c c>s lh>li li>lh nh>ni ni>nh ph>f am>ao ao>am on>ao " +
        "o>ou ou>o e>ei ei>e k>qu k>c qu>k w>u u>l l>u g>gu gu>g j>g g>j z>s s>z x>z z>x m>n n>m hu>u u>hu i>e e>i o>u u>o x>s s>x y>i",
    alone = "aeoé",
    growths = "zinho zinha zinhos zinhas inho inha inhos inhas ao oes ona onas issimo issima issimos issimas mente",
    closings = listOf("", "a", "o", "e", "as", "os"),
    strict = false,
)

internal val english = Language(
    "ie>ei ei>ie a>e e>a e>i i>e a>i i>a o>a a>o o>e e>o o>u u>o ea>ee ee>ea ou>o o>ou c>s s>c k>c c>k ck>k k>ck c>ck s>z z>s f>ph ph>f sh>ch ch>sh " +
        "t>s s>t y>i i>y ey>y y>ey w>wh wh>w j>g g>j ks>x cs>x x>cs er>or or>er er>re re>er sc>c c>sc gh>f f>gh qu>kw kw>qu",
    alone = "ai",
    growths = "ish ness less like wise proof free",
    closings = listOf(""),
    strict = true,
    beginnings = "re de un non over out pre anti multi co sub super mis",
    endings = "s es ed er ers ing y able ly",
)
