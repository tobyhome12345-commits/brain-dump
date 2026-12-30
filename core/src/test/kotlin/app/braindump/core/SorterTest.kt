package app.braindump.core

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SorterTest {
    private class ScriptedAi(vararg val replies: String) : TextAi {
        val prompts = mutableListOf<String>()
        override suspend fun generate(userPrompt: String, attempt: Int): String {
            prompts += userPrompt
            return replies[prompts.size - 1]
        }
    }

    private val good = """{"todos":["Buy milk"],"ideas":[],"reminders":[]}"""

    @Test
    fun `a broken reply is retried once and then used`() = runTest {
        val ai = ScriptedAi("{oops", good)
        assertEquals(listOf(SortedItem(Category.TODO, "Buy milk")), Sorter(ai).sort("buy milk").items)
        assertTrue("not valid JSON" in ai.prompts[1])
    }

    @Test
    fun `two broken replies end in an error, not a third try`() {
        val ai = ScriptedAi("oops", "oops again", good)
        assertThrows(BadReplyException::class.java) { runTest { Sorter(ai).sort("buy milk") } }
        assertEquals(2, ai.prompts.size)
    }

    @Test
    fun `phrases the AI skipped are reported`() = runTest {
        val result = Sorter(ScriptedAi(good)).sort("feeling tired. buy milk, need to charge my headphones")
        assertEquals(listOf("feeling tired", "need to charge my headphones"), result.leftOut)
    }

    @Test
    fun `a very long ramble is sorted in parts with nothing lost`() = runTest {
        val ramble = (1..600).joinToString(" ") { "buy thing$it." }
        val echo = object : TextAi {
            override suspend fun generate(userPrompt: String, attempt: Int): String {
                val todos = Regex("buy thing\\d+").findAll(userPrompt).joinToString(",") { "\"${it.value}\"" }
                return """{"todos":[$todos],"ideas":[],"reminders":[]}"""
            }
        }
        val progress = mutableListOf<Pair<Int, Int>>()
        val result = Sorter(echo).sort(ramble) { part, total -> progress += part to total }
        assertEquals(600, result.items.size)
        assertEquals(emptyList<String>(), result.leftOut)
        assertTrue(progress.size > 5)
        assertEquals(progress.size to progress.size, progress.last())
    }

    @Test
    fun `splitter keeps every character that is not a space`() {
        fun squash(text: String) = text.filterNot { it.isWhitespace() }
        for (text in listOf(
            "", "   ", "short", "a".repeat(5000), "word ".repeat(2000), "😀".repeat(3000),
            "One. Two!\nThree, four; five? ".repeat(200),
        )) {
            val parts = TextSplitter.split(text)
            assertEquals(squash(text), squash(parts.joinToString("")))
            assertTrue(parts.all { it.length in 1..TextSplitter.MAX_PART })
            assertTrue(parts.none { it.first().isLowSurrogate() })
        }
    }
}
