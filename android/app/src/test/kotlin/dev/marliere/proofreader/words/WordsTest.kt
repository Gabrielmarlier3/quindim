package dev.marliere.proofreader.words

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

class WordsTest {
    private val folder = File("../../lists")
    private val never = readNever(File(folder, "data/never.txt").inputStream())
    private val lists = Lists.read(never) { File(folder, "data/$it").inputStream() }
    private val everything = Everything { File(folder, "full/$it").inputStream() }

    @Test
    fun `answers every case as the Go copy does`() {
        val file = System.getenv("QUINDIM_CASES")?.let(::File) ?: File(folder, "cases.json.gz")
        val written = JSONObject(GZIPInputStream(file.inputStream()).bufferedReader().readText())
        val scores = written.getJSONArray("scores")
        assertEquals((0 until scores.length()).map(scores::getLong), (0 until scores.length()).map { scoreOf(uses(it)) })
        val cases = written.getJSONArray("cases")
        val wrong = mutableListOf<String>()
        for (i in 0 until cases.length()) {
            val case = cases.getJSONArray(i)
            val text = case.getString(1)
            val locale = case.getString(0)
            val want = listOf(
                case.getJSONArray(2).rows().map { "${it.getInt(0)}-${it.getInt(1)} ${it.getString(2)} ${it.getBoolean(3)}" },
                case.getJSONArray(3).rows().map { row -> "${row.getInt(0)}-${row.getInt(1)} ${row.getJSONArray(2).let { options -> (0 until options.length()).map(options::getString) }}" },
            )
            val got = listOf(
                sure(lists, text, locale, emptySet()).map { "${it.start}-${it.end} ${it.suggestion} ${it.typo}" },
                doubts(lists, everything, text, locale, emptySet()).map { "${it.start}-${it.end} ${it.options}" },
            )
            if (got != want) wrong += "$locale \"$text\": got $got, want $want"
        }
        assertEquals("", wrong.take(20).joinToString("\n"))
        assertTrue(cases.length() > 1000)
    }

    @Test
    fun `leaves alone a word the person turned down`() {
        assertEquals(listOf("não"), sure(lists, "eu vou aogra e nao volto ", "pt-BR", setOf("aogra")).map { it.suggestion })
    }

    @Test
    fun `tells a word only the person may write from one the text already had`() {
        assertTrue(writesNever(never, "ipca", "pica"))
        assertFalse(writesNever(never, "a pica", "à pica"))
        assertFalse(writesNever(never, "porblema", "problema"))
    }

    @Test
    fun `offers what a word in doubt may be, the likeliest first, and never for a word turned down`() {
        val text = "porque o sitema caiu de novo "
        assertEquals("sistema", doubts(lists, everything, text, "pt-BR", emptySet()).single().options.first())
        assertEquals(emptyList<Doubt>(), doubts(lists, everything, text, "pt-BR", setOf("sitema")))
    }

    private fun JSONArray.rows(): List<JSONArray> = (0 until length()).map(::getJSONArray)
}
