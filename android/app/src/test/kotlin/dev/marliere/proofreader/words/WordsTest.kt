package dev.marliere.proofreader.words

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
            val want = case.getJSONArray(2).let { fixes -> (0 until fixes.length()).map { fixes.getJSONArray(it) } }.map { "${it.getInt(0)}-${it.getInt(1)} ${it.getString(2)} ${it.getBoolean(3)}" }
            val got = sure(lists, case.getString(1), case.getString(0), emptySet()).map { "${it.start}-${it.end} ${it.suggestion} ${it.typo}" }
            if (got != want) wrong += "${case.getString(0)} \"${case.getString(1)}\": got $got, want $want"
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
}
