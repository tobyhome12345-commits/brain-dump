package app.braindump.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class ListTalkTest {
    private val now = LocalDateTime.of(2027, 1, 13, 10, 0)
    private fun thing(text: String, list: String?, at: Long = 1, day: Long? = null) =
        Item(text, id = text, list = list, changedAt = at, date = day?.let { now.toLocalDate().plusDays(it) })

    private val saved = listOf(
        thing("Dinner with Nan", "Family"), thing("Captain Noodle visits my house", "Family", day = 1), thing("Buy milk", "Food"),
        thing("Boil eggs", "Food"), thing("Judo", "School"), thing("Fish and chips night", "Food"), thing("Meet Josh", "School"),
        thing("Wash the car", "House jobs"), thing("Swim", "School", at = 5),
    )

    private fun read(note: String, items: List<Item> = saved) = ListTalk(99, now.toLocalDate(), WhenParser(now)).read(note, items)

    /** What moved, as "thing: old > new", and what's left for the AI. */
    private fun moves(note: String, items: List<Item> = saved): String {
        val result = read(note, items)
        for ((old, new) in items.zip(result.items)) assertEquals(old, new.copy(list = old.list, notLists = old.notLists, changedAt = old.changedAt))
        val moved = items.zip(result.items).filter { (a, b) -> a != b }.map { (a, b) -> "${a.text}: ${a.list} > ${b.list ?: "?"}" }
        return (moved + listOfNotNull(result.rest.ifEmpty { null }?.let { "[$it]" })).joinToString("; ")
    }

    @Test
    fun `saying what something isn't takes it out of that list`() {
        val out = "Captain Noodle visits my house: Family > ?"
        for (note in listOf(
            "Captain Noodle isnt my family", "captain noodle isn't family", "Captain noodle is not my family!!", "captain noodle isn’t in my family list",
            "captain noodle isnt my fsmily lol", "no captain noodle isnt family", "captain noodle shouldnt be in family", "captain noodle doesn't belong in family",
            "dont put captain noodle in family", "take captain noodle out of family", "captain noodle has nothing to do with family",
            "captain noodle is in the wrong list", "change captain noodles list", "change the list of captain noodle to something else",
            "change captain noodle from family to something else", "captain noodle isnt family put it in another list",
        )) assertEquals(note, out, moves(note))
        assertEquals(setOf("Family"), read("captain noodle isnt family").items[1].notLists)
        assertEquals("Wash the car: House jobs > ?", moves("washing the car isnt a house job"))
        assertEquals("Fish and chips night: Food > ?", moves("fish and chips night isnt food"))
    }

    @Test
    fun `saying where it goes moves it there`() {
        for (note in listOf(
            "captain noodle isnt family, hes a friend", "captain noodle isnt family hes a friend", "Captain Noodle isn't family. Put it in friend",
            "move captain noodle to the friend list", "captain noodle should be in the friend list", "move captain noodle from family to friend",
            "captain noodle isnt family but put it in friend", "put captain noodle in the friend list",
        )) assertEquals(note, "Captain Noodle visits my house: Family > Friend", moves(note))
        assertEquals("Judo: School > House jobs", moves("move judo to house jobs"))
        assertEquals("Judo: School > Family", moves("judo belongs in family"))
    }

    @Test
    fun `it means the newest thing`() {
        assertEquals("Swim: School > ?", moves("its not school"))
        assertEquals("[its not family]", moves("its not family"))
        assertEquals("[Pick up Ella. its not school]", moves("Pick up Ella. its not school"))
    }

    @Test
    fun `the rest of the dump still goes to the AI`() {
        assertEquals("Captain Noodle visits my house: Family > ?; [buy bread]", moves("buy bread and captain noodle isnt family"))
        assertEquals("Judo: School > ?; [its friday and call Nan]", moves("Judo isnt school, its friday and call Nan"))
        assertEquals("Captain Noodle visits my house: Family > Friend; [buy bread, feed the cat]", moves("captain noodle isnt family, hes a friend, buy bread, feed the cat"))
        val why = read("Captain Noodle isnt family because hes a cartoon")
        assertEquals("", why.rest)
        assertEquals(listOf("hes a cartoon"), why.reasons)
        for (note in listOf("captain noodle isnt family, hes annoying", "captain noodle isnt family hes just some guy off the internet")) {
            assertEquals(note, "Captain Noodle visits my house: Family > ?", moves(note))
            assertEquals(1, read(note).reasons.size)
        }
        assertEquals("Captain Noodle visits my house: Family > ?; [hes coming friday]", moves("captain noodle isnt family, hes coming friday"))
        assertEquals("Captain Noodle visits my house: Family > School", moves("captain noodle isnt family hes school"))
    }

    @Test
    fun `saying it twice doesn't save it as a new thing`() {
        val once = read("captain noodle isnt family").items
        val filed = once.map { if (it.list == null) it.copy(list = "Fun") else it }
        for (items in listOf(once, filed)) {
            val twice = read("captain noodle isnt family", items)
            assertEquals(items, twice.items)
            assertEquals(listOf(ChangeKind.ALREADY_SAVED), twice.changes.map { it.kind })
            assertEquals("", twice.rest)
        }
        assertEquals(emptySet<String>(), read("move captain noodle to family", filed).items[1].notLists)
    }

    @Test
    fun `normal dumps are left exactly as they were`() {
        for (note in listOf(
            "Ella isnt my family", "captain noodle isnt school", "Judo isnt on friday", "judo isnt happening", "Josh isnt in school", "josh should be in school",
            "im not at school tomorrow", "judo moved to friday", "move judo to friday", "put eggs on the food list", "put milk in the fridge", "Dinner with Nan is cancelled",
            "dont need milk", "remove milk from food", "take milk off the food list", "Buy food,  milk; and\nbread. ", "not milk get juice instead", "school isnt on tomorrow",
            "change judo to 5pm", "swim isnt till 6", "No school on friday", "captain noodle visits my family tomorrow", "move the car to the garage",
        )) assertEquals(note, "[$note]", moves(note))
        // Nothing has a list, so there's nothing to say about lists.
        assertEquals("[Captain Noodle isnt family]", moves("Captain Noodle isnt family", saved.map { it.copy(list = null) }))
    }

    @Test
    fun `two things that fit are only moved when both are meant`() {
        val two = saved + thing("Buy a gift for Captain Noodle", "Family")
        assertEquals("Captain Noodle visits my house: Family > ?; Buy a gift for Captain Noodle: Family > ?", moves("captain noodle isnt family", two))
        assertEquals("[move captain noodle to food]", moves("move captain noodle to food", two))
    }
}
