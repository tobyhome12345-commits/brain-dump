package app.braindump.core

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FilerTest {
    private fun thing(text: String, list: String? = null) = Item(text, id = text, list = list)

    private fun names(vararg lists: Pair<String, String>) = lists.withIndex().joinToString(",", "{", "}") { (i, it) ->
        """"${i + 1}":{"thing":"${it.first}","list":"${it.second}"}"""
    }

    private fun file(items: List<Item>, vararg replies: String): Pair<List<String?>, List<AiRequest>> {
        val requests = mutableListOf<AiRequest>()
        val ai = object : TextAi {
            override suspend fun generate(request: AiRequest, attempt: Int) = replies[requests.size].also { requests += request }
        }
        lateinit var filed: List<Item>
        runTest { filed = Filer(ai).file(items) }
        assertEquals(items, filed.map { item -> item.copy(list = items.first { it.id == item.id }.list) })
        return filed.map { it.list } to requests
    }

    @Test
    fun `gives each thing a list and never moves the others`() {
        val (lists, requests) = file(
            listOf(thing("Buy eggs", "Shopping"), thing("Buy milk"), thing("Feed the cat"), thing("Wash the cat")),
            names("Buy milk" to "shopping list", "Feed the cat" to "Cat care", "Wash the cat" to "cat care"),
        )
        assertEquals(listOf<String?>("Shopping", "Shopping", "Cat care", "Cat care"), lists)
        assertTrue("- Shopping: Buy eggs" in requests.single().user)
    }

    @Test
    fun `nothing to file means no question`() {
        assertEquals(0, file(listOf(thing("Buy eggs", "Shopping"))).second.size)
    }

    @Test
    fun `the old built-in lists and junk drawers are refused`() {
        for (name in listOf("To-dos", "Reminders", "ideas", "Tasks", "Other", "", "...", "A very long name for one list", "Supercalifragilisticexpialidocious")) {
            assertEquals(name, listOf<String?>("Food"), file(listOf(thing("Buy milk")), names("Buy milk" to name), names("Buy milk" to "Food")).first)
        }
        for (broken in listOf("", "[]", "{}", """{"1":"Food"}""", """{"1":{"thing":"Buy milk","list":5}}""", names("Buy milk" to "Food", "Buy eggs" to "Food"))) {
            assertEquals(broken, listOf<String?>(null), file(listOf(thing("Buy milk")), broken, broken).first)
        }
    }

    @Test
    fun `answers in the wrong order are refused`() {
        val swapped = names("Feed the cat" to "Pets", "Buy milk" to "Food")
        val right = names("Buy milk" to "Food", "Feed the cat" to "Pets")
        assertEquals(listOf<String?>("Food", "Pets"), file(listOf(thing("Buy milk"), thing("Feed the cat")), swapped, right).first)
    }

    @Test
    fun `one bad answer does not stop the others, and a broken AI is not asked forever`() {
        val two = listOf(thing("Buy milk"), thing("Feed the cat"))
        assertEquals(listOf("Food", null), file(two, "", "", names("Buy milk" to "Food"), "", "").first)
        assertEquals(10, file((1..40).map { thing("Buy thing $it") }, *Array(50) { "" }).second.size)
    }

    @Test
    fun `lots of things are filed in batches`() {
        val replies = List(3) { batch -> names(*Array(if (batch < 2) 10 else 5) { "Buy thing ${batch * 10 + it + 1}" to "Food" }) }
        val (lists, requests) = file((1..25).map { thing("Buy thing $it") }, *replies.toTypedArray())
        assertEquals(listOf<String?>("Food"), lists.distinct())
        assertEquals(3, requests.size)
    }
}
