package dev.marliere.proofreader.bubble

import dev.marliere.proofreader.check.Issue
import dev.marliere.proofreader.check.Kind
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import kotlin.random.Random

private val word = Regex("[a-zéôãíú]+")

private fun bare(text: String): String = text.filter { it !in "éôãíú" }

// A field with what is typed in it, as the person leaves it and as the memory follows it.
private class Field(before: String) {
    val memory = FixMemory(before)
    var caret = before.length
    val text: String get() = memory.text

    fun change(after: String, at: Int, brought: Boolean = false) {
        caret = at
        memory.follow(after, at, brought)
    }

    fun put(added: String, brought: Boolean = false) = change(text.take(caret) + added + text.drop(caret), caret + added.length, brought)

    fun erase() {
        if (caret > 0) change(text.take(caret - 1) + text.drop(caret), caret - 1)
    }

    // Finds the last place of a word, whole.
    fun find(pair: String, kind: Kind): Issue {
        val (original, suggestion) = pair.split(">")
        val places = Regex(Regex.escape(original)).findAll(text).map { it.range.first }
        fun whole(at: Int) = text.getOrNull(at - 1)?.isLetter() != true && text.getOrNull(at + original.length)?.isLetter() != true
        val at = places.lastOrNull(::whole) ?: places.last()
        return Issue(at, at + original.length, original, suggestion, kind, "")
    }

    fun write(issue: Issue, note: () -> Unit) {
        caret = caretAfter(caret, listOf(issue))
        note()
    }
}

class FixMemoryTest {
    // Plays the scenes of testdata/behavior.json, which the extension plays too.
    @Test
    fun `does what the extension does`() {
        val scenes = JSONArray(File("../../testdata/behavior.json").readText())
        for (i in 0 until scenes.length()) play(scenes.getJSONObject(i))
    }

    private fun play(scene: JSONObject) {
        val field = Field(scene.optString("text"))
        val steps = scene.getJSONArray("steps")
        for (i in 0 until steps.length()) {
            val step = steps.getJSONObject(i)
            val why = "${scene.getString("name")}: step ${i + 1}, $step, in \"${field.text}\""
            val kind = Kind.of(step.optString("kind"))
            val memory = field.memory
            fun issue(key: String) = field.find(step.getString(key), kind)
            when {
                step.has("type") -> step.getString("type").forEach { field.put(it.toString()) }
                step.has("back") -> repeat(step.getInt("back")) { field.erase() }
                step.has("caret") -> field.caret = step.getInt("caret")
                step.has("paste") -> field.put(step.getString("paste"), brought = true)
                step.has("becomes") -> field.change(step.getString("becomes"), step.getString("becomes").length)
                step.has("offer") -> {
                    val issue = issue("offer")
                    assertEquals(why, step.getBoolean("fixed"), memory.mayFix(issue, field.caret))
                    if (step.getBoolean("fixed")) field.write(issue) { memory.fixed(listOf(issue)) }
                }
                step.has("show") -> assertEquals(why, step.getBoolean("shown"), memory.shows(issue("show")))
                step.has("ignore") -> memory.ignore(issue("ignore"))
                step.has("choose") -> issue("choose").let { field.write(it) { memory.chose(listOf(it)) } }
                step.has("undo") -> {
                    val fix = memory.fixes.last { it.suggestion == step.getString("undo") }
                    field.write(Issue(fix.at, fix.until, fix.suggestion, fix.original, Kind.SPELLING, "")) { memory.undo(fix) }
                }
                step.has("text") -> assertEquals(why, step.getString("text"), field.text)
                step.has("marks") -> assertEquals(why, step.getJSONArray("marks").let { all -> List(all.length(), all::getString) }, memory.fixes.map { "${it.original}>${it.suggestion}" })
            }
        }
    }

    @Test
    fun `what was turned down is told to the spell checker the same way`() {
        val memory = FixMemory().apply { follow("foi lonje, e a gente fomos la ") }
        memory.ignore(Issue(4, 10, "lonje,", "longe,", Kind.SPELLING, ""))
        memory.ignore(Issue(21, 26, "fomos", "foi", Kind.GRAMMAR, ""))
        val down = memory.turnedDown
        assertEquals(true, down.holds(Issue(0, 5, "lonje", "longe", Kind.GRAMMAR, "")))
        assertEquals(true, down.holds(Issue(0, 5, "Lonje", "Longe", Kind.SPELLING, "")))
        assertEquals(true, down.holds(Issue(0, 5, "fomos", "foi", Kind.GRAMMAR, "")))
        assertEquals(false, down.holds(Issue(0, 3, "nao", "não", Kind.SPELLING, "")))
    }

    // Plays at random, with answers about texts already changed, and checks the rules; every word is new and a correction only adds an accent, so what was typed can always be told.
    @Test
    fun `keeps to the rules whatever happens`() {
        val (first, many) = (System.getenv("QUINDIM_FUZZ") ?: "1,2000").split(",").map(String::toInt)
        val broken = (first until first + many).asSequence().mapNotNull(::wander).take(3).toList()
        assertEquals(emptyList<String>(), broken)
    }

    private fun wander(seed: Int): String? {
        val random = Random(seed)
        val trail = mutableListOf<String>()
        var made = 0
        fun fresh() = "k" + (++made).toString(5).map { "bcdfg"[it.digitToInt()] }.joinToString("") + "x"
        fun suggest(now: String): String {
            val base = bare(now)
            val other = if (random.nextInt(5) == 0) base else base.dropLast(1) + "éôãíú".random(random) + base.takeLast(1)
            return if (other == now) base + "é" else other
        }
        val field = Field(if (random.nextInt(4) == 0) "${fresh()} ${fresh()} " else "")
        val memory = field.memory
        val settled = mutableMapOf<String, String>()
        val twice = mutableSetOf<String>()
        word.findAll(field.text).forEach { settled[it.value] = "there before" }
        val late = ArrayDeque<List<Issue>>()
        fun split() {
            val inside = word.findAll(field.text).find { field.caret > it.range.first && field.caret <= it.range.last } ?: return
            val at = field.caret - inside.range.first
            listOf(inside.value, inside.value.take(at), inside.value.drop(at)).forEach { settled.remove(bare(it)) }
        }
        fun recount() = word.findAll(field.text).groupingBy { bare(it.value) }.eachCount().filterValues { it > 1 }.keys.let(twice::addAll)
        fun answer(): String? {
            recount()
            val found = word.findAll(field.text).filter { random.nextInt(3) == 0 }.map {
                Issue(it.range.first, it.range.last + 1, it.value, suggest(it.value), if (random.nextInt(6) == 0) Kind.GRAMMAR else Kind.SPELLING, "")
            }.toList()
            late += found
            val issues = if (random.nextBoolean()) late.removeFirst() else return null
            val before = field.text
            val picked = memory.pick(issues, field.caret)
            for (issue in picked) {
                val why = settled[bare(issue.original)]
                if (why != null && bare(issue.original) !in twice) return "${issue.original}, $why, changed"
                if (field.caret in issue.start..issue.end) return "${issue.original} changed at the cursor"
            }
            val typed = bare(before.take(field.caret))
            field.caret = caretAfter(field.caret, picked)
            memory.fixed(picked)
            picked.forEach { settled[bare(it.original)] = "fixed once" }
            if (bare(field.text) != bare(before)) return "something typed was lost"
            return if (bare(field.text.take(field.caret)) != typed) "the cursor moved" else null
        }
        repeat(60) {
            when (val choice = random.nextInt(100)) {
                in 0..49 -> {
                    val gap = if (field.text.take(field.caret).lastOrNull()?.isLetter() == true) " " else ""
                    val typed = gap + fresh() + listOf(" ", " ", ", ", ". ", "\n").random(random)
                    trail += "type \"$typed\" at ${field.caret}"
                    split()
                    for (key in typed) {
                        field.put(key.toString())
                        if (random.nextInt(4) == 0) answer()?.let { return "seed $seed: $it: \"${field.text}\" (${field.caret}) after ${trail.takeLast(if (System.getenv("QUINDIM_FUZZ") == null) 12 else 99)}" }
                    }
                }
                in 50..59 -> repeat(1 + random.nextInt(9)) {
                    trail += "erase at ${field.caret}"
                    field.erase()
                    recount()
                    word.findAll(field.text).find { field.caret in it.range.first..it.range.last + 1 }?.let { settled.remove(bare(it.value)) }
                }
                in 60..67 -> {
                    field.caret = random.nextInt(field.text.length + 1)
                    trail += "move to ${field.caret}"
                    val there = word.findAll(field.text).map { bare(it.value) }.toSet()
                    settled.keys.retainAll(there)
                }
                in 68..73 -> {
                    val (one, two) = fresh() to fresh()
                    trail += "paste \"$one $two\" at ${field.caret}"
                    val gap = if (field.text.take(field.caret).lastOrNull()?.isWhitespace() == false) " " else ""
                    split()
                    field.put("$gap$one $two ", brought = true)
                    settled[one] = "pasted"
                    settled[two] = "pasted"
                }
                in 74..77 -> memory.fixes.randomOrNull(random)?.let { fix ->
                    trail += "type ${fix.original} again over ${fix.suggestion}"
                    field.caret = fix.until
                    repeat(fix.suggestion.length) { field.erase() }
                    fix.original.forEach { field.put(it.toString()) }
                    settled[bare(fix.original)] = "typed again"
                }
                in 78..85 -> memory.fixes.randomOrNull(random)?.let { fix ->
                    trail += "take back ${fix.suggestion}"
                    val back = Issue(fix.at, fix.until, fix.suggestion, fix.original, Kind.SPELLING, "")
                    if (choice % 2 == 0) field.write(back) { memory.undo(fix) }
                    else field.change(field.text.replaceRange(fix.at, fix.until, fix.original), maxOf(0, caretAfter(field.caret, listOf(back))))
                    settled[bare(fix.original)] = "taken back"
                    if (!field.text.contains(fix.original)) return "seed $seed: ${fix.original} did not come back after $trail"
                }
                in 86..91 -> word.findAll(field.text).toList().randomOrNull(random)?.let { at ->
                    val issue = Issue(at.range.first, at.range.last + 1, at.value, suggest(at.value), Kind.SPELLING, "")
                    if (random.nextBoolean()) {
                        trail += "ignore ${at.value}"
                        memory.ignore(issue)
                        settled[bare(at.value)] = "ignored"
                        if (memory.shows(issue.copy(suggestion = suggest(at.value)))) return "seed $seed: ${at.value} still shows after it was ignored"
                    } else {
                        trail += "choose ${issue.suggestion}"
                        field.write(issue) { memory.chose(listOf(issue)) }
                        settled[bare(at.value)] = "chosen"
                    }
                }
                92 -> {
                    trail += "send"
                    if (field.text.trim().length > 1) settled.clear()
                    field.change("", 0)
                    late.clear()
                }
                else -> repeat(3) { answer()?.let { return "seed $seed: $it: \"${field.text}\" (${field.caret}) after ${trail.takeLast(if (System.getenv("QUINDIM_FUZZ") == null) 12 else 99)}" } }
            }
        }
        return null
    }
}
