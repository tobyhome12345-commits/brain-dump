package app.braindump.core

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Checks everything around the AI with scripted replies. The real AI is tested by ci/ai-tests.sh. */
class SorterTest {
    private val now = LocalDateTime.of(2027, 1, 13, 10, 0)
    private val today = now.toLocalDate()

    private class ScriptedAi(vararg val replies: String) : TextAi {
        val requests = mutableListOf<AiRequest>()
        override suspend fun generate(request: AiRequest, attempt: Int): String {
            requests += request
            return replies[requests.size - 1]
        }
    }

    private fun add(says: String, text: String = says, time: String = "") =
        """{"says":"$says","do":"ADD","text":"$text","when":"$time"}"""
    private fun update(id: Int, says: String, text: String, time: String = "") =
        """{"says":"$says","do":"UPDATE","id":$id,"text":"$text","when":"$time"}"""
    private fun remove(id: Int, says: String) = """{"says":"$says","do":"REMOVE","id":$id}"""
    private fun reply(vararg actions: String) = """{"actions":[${actions.joinToString(",")}]}"""

    private fun sort(note: String, saved: List<Item>, vararg replies: String): DumpResult {
        lateinit var result: DumpResult
        runTest { result = Sorter(ScriptedAi(*replies)) { now }.sort(note, saved, 99) }
        return result
    }

    private fun show(items: List<Item>) = items.map(AiCaseRunner::show)

    private val mia = Item("Dentist for Mia", id = "mia", date = today.plusDays(1), time = ClockTime(10, 0, true), changedAt = 1)
    private val leo = Item("Dentist for Leo", id = "leo", date = today.plusDays(2), time = ClockTime(15, 0, true), changedAt = 2)
    private val milk = Item("Buy milk", id = "milk", changedAt = 3)

    @Test
    fun `an update changes only what was mentioned`() {
        val result = sort("mias dentist moved to friday", listOf(mia, milk), reply(update(2, "mias dentist moved to friday", "Dentist", "friday")))
        assertEquals(listOf(mia.copy(date = today.plusDays(2), changedAt = 99), milk), result.items)
        assertEquals(listOf(ChangeKind.UPDATED), result.changes.map { it.kind })
    }

    @Test
    fun `when the AI picks the wrong saved item, only the one that was named can change`() {
        val note = "leos dentist is now monday"
        val wrong = reply(update(1, note, "Dentist for Leo", "monday"))
        // Newest first, so 1 is milk. The words name all of "Dentist for Leo", so that one moves.
        assertEquals(listOf(mia, leo.copy(date = today.plusDays(5), changedAt = 99), milk), sort(note, listOf(mia, leo, milk), wrong).items)
        // They don't name all of this one, so it's refused, and twice means an error.
        val clinic = leo.copy(text = "Dentist for Leo at Smile Clinic")
        assertThrows(BadReplyException::class.java) { sort(note, listOf(mia, clinic, milk), wrong, wrong) }
    }

    @Test
    fun `when it isn't clear which one, nothing saved changes`() {
        val note = "the dentist moved to monday"
        for (action in listOf(update(1, note, "Dentist", "monday"), add(note, "Dentist", "monday"))) {
            val items = sort(note, listOf(mia, leo), reply(action)).items
            assertEquals(listOf(mia, leo), items.take(2))
            assertEquals(3, items.size)
            assertEquals(today.plusDays(5), items.last().date)
        }
        val gone = sort("dentist cancelled", listOf(mia, leo), reply(remove(1, "dentist cancelled"))).items
        assertEquals(listOf(mia, leo), gone.take(2))
    }

    @Test
    fun `sharing one word isn't enough to change something`() {
        val english = Item("English homework", id = "e", changedAt = 1)
        val note = "maths homework is due monday now"
        for (action in listOf(update(1, note, "English homework", "monday"), add(note, "Maths homework", "monday"))) {
            val items = sort(note, listOf(english), reply(action)).items
            assertEquals(english, items.first())
            assertEquals(2, items.size)
        }
        val kept = sort("piano cancelled", listOf(english), reply(remove(1, "piano cancelled"))).items
        assertEquals(english, kept.first())
    }

    @Test
    fun `remove needs the person to say it is cancelled`() {
        assertThrows(BadReplyException::class.java) { sort("milk is so nice", listOf(milk), reply(remove(1, "milk is so nice")), reply(remove(1, "milk is so nice"))) }
        assertEquals(emptyList<Item>(), sort("dont need milk anymore", listOf(milk), reply(remove(1, "dont need milk anymore"))).items)
    }

    @Test
    fun `only real cancelling counts as cancelling`() {
        for (yes in listOf(
            "dentist cancelled", "partys off", "the party is off", "forget the dentist", "no dentist", "party not happening", "dont need milk",
            "scrap the lego idea", "never mind about the vet", "not going to the party anymore", "theyve called off the match",
        )) assertTrue(yes, Matcher.saysCancelled(yes))
        for (no in listOf(
            "dont forget the dentist", "don't forget milk", "never forget the dentist", "get off the bus at 5", "turn the lights off", "take the day off friday",
            "no milk left", "no wait saturday", "dont cancel the dentist", "drop the form off", "dentist done", "no dentist today, moved to tomorrow",
        )) assertFalse(no, Matcher.saysCancelled(no))
        val answer = reply(remove(1, "dont forget the milk"))
        assertThrows(BadReplyException::class.java) { sort("dont forget the milk", listOf(milk), answer, answer) }
    }

    @Test
    fun `a second task can't disappear inside an update`() {
        val lesson = Item("Drum lesson", id = "d", date = today, time = ClockTime(16, 0, true), changedAt = 5)
        val note = "drum lesson is friday now and need to find my sticks"
        val glued = reply(update(1, note, "Drum lesson", "friday now and need to find my sticks"))
        val split = reply(update(1, "drum lesson is friday now", "Drum lesson", "friday"), add("need to find my sticks", "Find my sticks"))
        assertEquals(listOf("Drum lesson|Fri 15 Jan 4:00 pm", "Find my sticks"), show(sort(note, listOf(lesson), split).items))
        assertEquals(listOf("Drum lesson|Fri 15 Jan 4:00 pm", "Find my sticks"), show(sort(note, listOf(lesson), glued).items))
        assertEquals(emptyList<String>(), Matcher.separateThings("cant do drum lesson today, and its moved to friday", lesson))
    }

    @Test
    fun `a new amount is copied even if the AI forgets it`() {
        assertEquals("Buy 3 pens", Matcher.withAmounts("Buy pens", "make that 3 pens"))
        assertEquals("Buy 3 pens and 2 rulers", Matcher.withAmounts("Buy 5 pens and 2 rulers", "3 pens not 5"))
        assertEquals("Buy pens", Matcher.withAmounts("Buy pens", "in 3 days"))
        val pens = Item("Buy pens", id = "p", changedAt = 1)
        assertEquals(listOf("Buy 3 pens"), show(sort("make that 3 pens", listOf(pens), reply(update(1, "make that 3 pens", "Buy pens", "3 pens"))).items))
    }

    @Test
    fun `one thing on two days becomes two, and a different thing stays separate`() {
        fun lines(note: String, vararg actions: String) = show(sort(note, emptyList(), reply(*actions)).items)
        val bins = "i should take out the bins tomorrow and tonight but the bin truck comes in 3 days at 6am"
        val expected = listOf("Take out the bins|Tomorrow", "Take out the bins|Tonight", "The bin truck comes|Sat 16 Jan 6:00 am")
        assertEquals(expected, lines(bins, add(bins, "Take out the bins", time = "tomorrow")))
        // The AI split it itself, but quoted the whole thing twice.
        assertEquals(3, lines(bins, add(bins, "Take out the bins", time = "tomorrow and tonight"), add(bins, "Bin truck comes", time = "in 3 days at 6am")).size)
        // The AI wrongly called it a change to something saved.
        val dentist = Item("Dentist", id = "d", date = today.plusDays(1), changedAt = 1)
        assertEquals(listOf("Dentist|Tomorrow") + expected, show(sort(bins, listOf(dentist), reply(update(1, bins, "Take out the bins", "in 3 days at 6am"))).items))
        val football = "football on saturday and sunday at 10am"
        assertEquals(listOf("Football|Sat 16 Jan 10:00 am", "Football|Sun 17 Jan 10:00 am"), lines(football, add(football, "Football", time = "saturday")))
        for (one in listOf("fair starts friday and ends sunday", "mum and dads party is friday", "wash the car and hoover it on friday", "party not friday but saturday")) {
            assertEquals(one, 1, lines(one, add(one)).size)
        }
    }

    @Test
    fun `the item named most exactly wins over a plainer one the AI picked`() {
        val mine = Item("Flu jab", id = "a", date = today.plusDays(2), changedAt = 1)
        val dads = Item("Flu jab for Dad", id = "b", date = today.plusDays(5), changedAt = 1)
        val number = Matcher.candidates("dads flu jab is at 2:15pm", listOf(mine, dads)).indexOf(mine) + 1
        val items = sort("dads flu jab is at 2:15pm", listOf(mine, dads), reply(update(number, "dads flu jab is at 2:15pm", "Flu jab", "2:15pm"))).items
        assertEquals(listOf("Flu jab|Fri 15 Jan", "Flu jab for Dad|Mon 18 Jan 2:15 pm"), show(items))
    }

    @Test
    fun `a repeat survives the AI leaving out the word every`() {
        val note = "judo every mon and thurs 6pm"
        assertEquals(listOf("Judo|Tomorrow 6:00 pm, every Monday and Thursday"), show(sort(note, emptyList(), reply(add(note, "Judo", time = "mon thurs 6pm"))).items))
    }

    @Test
    fun `a job now for something later is two things`() {
        fun lines(note: String, vararg actions: String) = show(sort(note, emptyList(), reply(*actions)).items)
        val note = "I should research about the plants today for my project in 3 weeks"
        val both = listOf("Research plants|Today", "Project due|Wed 3 Feb")
        // However the AI cuts it up, it ends the same.
        assertEquals(both, lines(note, add(note, "Research plants for project in 3 weeks")))
        assertEquals(both, lines(note, add(note, "Research plants today for my project in 3 weeks", time = "today")))
        assertEquals(both, lines(note, add(note, "Research plants", time = "today"), add(note, "Project", time = "in 3 weeks")))
        assertEquals(both, lines(note, add("I should research about the plants today", "Research plants", time = "today"), add("for my project in 3 weeks", "Project", time = "in 3 weeks")))
        val dentist = Item("Dentist", id = "d", date = today.plusDays(1), changedAt = 1)
        assertEquals(listOf("Dentist|Tomorrow") + both, show(sort(note, listOf(dentist), reply(update(1, note, "Research plants", "today"))).items))

        fun words(text: String) = lines(text, add(text))
        assertEquals(listOf("Research about the plants|Today", "Project due|Wed 3 Feb"), words(note))
        assertEquals(listOf("Finish my essay|Tonight", "Essay due|Fri 15 Jan"), words("finish my essay tonight, its due friday"))
        assertEquals(listOf("Buy a card|Today", "Mums birthday|Sat 16 Jan"), words("buy a card today for mums birthday on saturday"))
        // The AI called it a change to the job. The job keeps its own day.
        val poster = Item("Start the poster", id = "p", date = today.plusDays(3), changedAt = 1)
        val change = "start the poster on saturday for my science project due in 2 weeks"
        assertEquals(
            listOf("Start the poster|Sat 16 Jan", "Science project due|Wed 27 Jan"),
            show(sort(change, listOf(poster), reply(update(1, change, "Start the poster", "saturday for my science project due in 2 weeks"))).items),
        )
        // Nothing gets lost off the end.
        assertEquals(listOf("Revise|Today", "Maths test|Fri 15 Jan", "Buy glue"), words("revise today for the maths test on friday and buy glue"))
        // These are one thing.
        for (one in listOf("pack bag tonight for school tomorrow", "buy milk for mum tomorrow", "revise for the maths test on friday", "swim every friday for the next 5 weeks", "book the hall for saturday")) {
            assertEquals(one, 1, words(one).size)
        }
    }

    @Test
    fun `no dentist tomorrow, its now a week from now`() {
        val says = "Wait no dentist tomorrow, its now 1 week from now 4pm"
        val moved = listOf("Dentist|Wed 20 Jan 4:00 pm", "Buy milk")
        val number = Matcher.candidates(says, listOf(milk)).indexOf(milk) + 1
        for (day in listOf(1L, 7L)) {
            val dentist = Item("Dentist", id = "d", date = today.plusDays(day), time = ClockTime(if (day == 7L) 16 else 20, 0, true), changedAt = 1)
            val both = listOf(dentist, milk)
            fun id(item: Item) = Matcher.candidates(says, both).indexOf(item) + 1
            assertEquals(moved, show(sort(says, both, reply(update(id(dentist), says, "Dentist", "now 4pm"))).items))
            assertEquals(moved, show(sort(says, both, reply(remove(id(dentist), says))).items))
            // The wrong saved thing, and cut in two with two different ones.
            assertEquals(moved, show(sort(says, both, reply(remove(id(milk), says))).items))
            assertEquals(moved, show(sort(says, both, reply(remove(id(dentist), "Wait no dentist tomorrow"), update(id(milk), "its now 1 week from now 4pm", "Buy milk", "4pm"))).items))
        }
        assertEquals(moved.reversed(), show(sort(says, listOf(milk), reply(remove(number, says))).items))
        assertEquals(moved.reversed(), show(sort(says, listOf(milk), reply(add(says, "Dentist", time = "4pm"))).items))
    }

    @Test
    fun `a move cut up into new things is still a move`() {
        val note = "Wait no dentist tomorrow, its now 1 week from now 4pm. Soccer tryouts tomorrow at 2am"
        val dentist = Item("Dentist", id = "d", date = today.plusDays(1), time = ClockTime(20, 0, true), changedAt = 1)
        val pieces = reply(add("Wait no dentist tomorrow"), add("its now 1 week from now 4pm"), add("Soccer tryouts tomorrow at 2am"))
        assertEquals(listOf("Dentist|Wed 20 Jan 4:00 pm", "Soccer tryouts|Tomorrow 2:00 am"), show(sort(note, listOf(dentist), pieces).items))
    }

    @Test
    fun `a start and an end are both kept`() {
        val says = "I want to learn a new skill tomorrow 5am to 10am"
        val both = "Learn a new skill|Tomorrow 5:00 am to 10:00 am"
        // The AI copies all of it, or only one half, or none.
        for (time in listOf("tomorrow 5am to 10am", "tomorrow 5am", "10am", "")) {
            assertEquals(time, listOf(both), show(sort(says, emptyList(), reply(add(says, "Learn a new skill", time = time))).items))
        }
        val skill = Item("Learn a new skill", id = "s", date = today.plusDays(1), time = ClockTime(5, 0, true), changedAt = 1)
        // Saved before ends were kept: dumping it again adds the end instead of a second one.
        assertEquals(listOf(both), show(sort(says, listOf(skill), reply(add(says, "Learn a new skill", time = "tomorrow 5am"))).items))
        fun change(says: String, time: String) =
            show(sort(says, listOf(skill.copy(end = ClockTime(10, 0, true))), reply(update(1, says, "Learn a new skill", time))).items).joinToString().substringAfter('|')
        assertEquals("Tomorrow 6:00 am to 11:00 am", change("new skill moved to 6am", "6am"))
        assertEquals("Tomorrow 7:00 am to 9:00 am", change("new skill is 7 to 9am now", "7 to 9am"))
        assertEquals("Tomorrow 5:00 am to 11:00 am", change("new skill goes on until 11am", "until 11am"))
        assertEquals("Fri 15 Jan 5:00 am to 10:00 am", change("new skill moved to friday", "friday"))
        assertEquals("Tomorrow 8:00 am to 1:00 pm", change("new skill moved from 5am to 8am", "from 5am to 8am"))
    }

    @Test
    fun `one bad sentence does not block the others`() {
        val note = "Buy bread. Swim friday. Call nan"
        val result = sort(note, emptyList(), "oops", "oops", reply(add("Buy bread")), "oops", "oops", reply(add("Call nan")), "oops", "oops")
        assertEquals(listOf("Buy bread", "Call nan"), show(result.items))
        assertEquals(listOf("Swim friday"), result.skipped)
        // Nothing at all worked: that's still an error, with the text kept.
        assertThrows(BadReplyException::class.java) { sort(note, emptyList(), *Array(8) { "oops" }) }
    }

    @Test
    fun `dumping a job and what it is for again changes nothing`() {
        val job = Item("Research plants", id = "j", date = today, changedAt = 1)
        val due = Item("Project due", id = "p", date = today.plusDays(21), changedAt = 1)
        val old = Item("Research plants today for project", id = "o", date = today, changedAt = 1)
        val note = "research plants today for my project in 3 weeks"
        for (id in 1..2) assertEquals(listOf(job, due), sort(note, listOf(job, due), reply(update(id, note, "Research plants", "in 3 weeks"))).items)
        assertEquals(listOf("Research plants today for project|Today", "Project due|Wed 3 Feb"), show(sort(note, listOf(old), reply(update(1, note, "Research plants", "in 3 weeks"))).items))
    }

    @Test
    fun `moving something that repeats moves all of them`() {
        val club = Item("Drama club", id = "c", date = today.plusDays(2), repeat = Repeat(Every.WEEK, days = setOf(5)), changedAt = 1)
        assertEquals(
            listOf("Drama club|Tomorrow, every Thursday"),
            show(sort("drama club moved to thursday", listOf(club), reply(update(1, "drama club moved to thursday", "Drama club", "thursday"))).items),
        )
    }

    @Test
    fun `an hour later moves the last thing`() {
        val party = Item("Party", id = "p", date = today, time = ClockTime(18, 0, true), changedAt = 5)
        assertEquals("Party|Today 7:00 pm", show(sort("make it an hour later", listOf(party), reply(update(1, "make it an hour later", "Party", "an hour later"))).items).single())
    }

    @Test
    fun `not today, moved to tomorrow is a move even if the AI says remove`() {
        val dentist = mia.copy(text = "Dentist", date = today)
        val note = "no dentist today, moved to tomorrow"
        for (answer in listOf(
            reply(remove(1, note)),
            reply(remove(1, "no dentist today"), update(1, "moved to tomorrow", "Dentist", "tomorrow")),
        )) assertEquals(listOf(dentist.copy(date = today.plusDays(1), changedAt = 99)), sort(note, listOf(dentist), answer).items)
    }

    @Test
    fun `an item must make sense by itself`() {
        val alone = reply(add("moved to tomorrow", "Moved to tomorrow", "tomorrow"))
        assertThrows(BadReplyException::class.java) { sort("moved to tomorrow", emptyList(), alone, alone) }
    }

    @Test
    fun `duplicates are skipped and a new time is added to the saved one`() {
        val same = sort("buy milk", listOf(milk), reply(add("buy milk")))
        assertEquals(listOf(milk), same.items)
        assertEquals(listOf(ChangeKind.ALREADY_SAVED), same.changes.map { it.kind })
        assertEquals(listOf("Buy milk|5:00 pm"), show(sort("buy milk at 5pm", listOf(milk), reply(add("buy milk at 5pm", "Buy milk", time = "5pm"))).items))
        // Ticked off things are finished, so the same thing can be added again.
        assertEquals(2, sort("buy milk", listOf(milk.copy(done = true)), reply(add("buy milk"))).items.size)
    }

    @Test
    fun `made up words never get saved`() {
        val result = sort("call nan", listOf(milk), reply(add("call nan", "Call nan about the urgent party", time = "friday")))
        assertEquals(listOf("Buy milk", "Call nan"), show(result.items))
        // The AI going through the saved list as well is ignored.
        assertEquals(listOf(milk), sort("call nan", listOf(milk), reply(add("call nan"), remove(1, "buy milk"))).items.take(1))
    }

    @Test
    fun `details the AI drops are kept`() {
        assertEquals(listOf("Text maya the new song list"), show(sort("text maya the new song list", emptyList(), reply(add("text maya the new song list", "Song list"))).items))
    }

    @Test
    fun `broken replies are retried once, then an error`() {
        val good = reply(add("buy bread"))
        val ai = ScriptedAi("{oops", good)
        runTest { assertEquals(1, Sorter(ai) { now }.sort("buy bread", emptyList(), 1).items.size) }
        assertTrue("not valid JSON" in ai.requests[1].user)
        for (broken in listOf(
            "", "Sure!", "[]", "null", "{\"actions\":[", """{"actions":[]}""", """{"actions":[{}]}""", """{"actions":["buy bread"]}""",
            """{"actions":[${add("buy bread")}],"extra":1}""", "$good Hope that helps!",
            reply(add("buy bread").replace("\"when\"", "\"list\"")), reply(add("buy bread").replace("ADD", "DELETE")),
            reply(update(1, "buy bread", "Buy bread")), reply(remove(0, "buy bread")), reply(add("buy bread").replace("\"when\":\"\"", "\"when\":5")),
        )) assertThrows(broken, BadReplyException::class.java) { sort("buy bread", emptyList(), broken, broken) }
    }

    @Test
    fun `it means the thing from the last dump`() {
        val dinner = Item("Dinner", id = "d", date = today, time = ClockTime(18, 30, true), changedAt = 5)
        val saved = listOf(dinner, milk)
        assertEquals("Dinner|Today 7:00 pm", show(sort("make it 7", saved, reply(update(1, "make it 7", "Dinner", "7"))).items).first())
        // Two new things with times: it could be either, so neither changes.
        val two = listOf(dinner, leo.copy(changedAt = 5))
        assertEquals(two, sort("make it 7", two, reply(update(1, "make it 7", "Dinner", "7"))).items.take(2))
    }

    @Test
    fun `at most 8 saved items are sent, related ones first`() {
        val lots = (1..50).map { Item("Job number $it", id = "$it", changedAt = it.toLong()) }
        val old = listOf(Item("Swimming lesson", id = "swim")) + lots
        val picked = Matcher.candidates("swimmin moved to friday", old)
        assertEquals(8, picked.size)
        assertEquals("swim", picked.last().id)
        assertEquals("50", picked.first().id)
        assertFalse(Matcher.candidates("swimming", listOf(milk.copy(done = true))).any())
    }

    @Test
    fun `phrases the AI skipped are reported`() {
        val result = sort("feeling tired. buy bread, need to charge my headphones", emptyList(), reply(add("buy bread")), "{}", "{}")
        assertEquals(listOf("feeling tired", "need to charge my headphones"), result.skipped)
    }

    @Test
    fun `skipped phrases get a second look`() {
        val result = sort("buy bread, tidy desk", emptyList(), reply(add("buy bread")), reply(add("tidy desk")))
        assertEquals(listOf("Buy bread", "Tidy desk"), show(result.items))
        assertEquals(emptyList<String>(), result.skipped)
    }

    @Test
    fun `a very long ramble is sorted in parts with nothing lost`() = runTest {
        fun name(i: Int) = "buy ${"abcdefghij"[i / 100]}x${"abcdefghij"[i / 10 % 10]}q${"abcdefghij"[i % 10]}"
        val ramble = (0 until 600).joinToString(" ") { "${name(it)}." }
        val echo = object : TextAi {
            override suspend fun generate(request: AiRequest, attempt: Int) =
                reply(*Regex("buy \\w+(?=\\.)").findAll(request.user.substringAfter("Note:")).map { add(it.value) }.toList().toTypedArray())
        }
        val progress = mutableListOf<Pair<Int, Int>>()
        val result = Sorter(echo) { now }.sort(ramble, emptyList(), 1) { part, total -> progress += part to total }
        assertEquals(600, result.items.size)
        assertEquals(emptyList<String>(), result.skipped)
        assertTrue(progress.size > 5)
        assertEquals(progress.size to progress.size, progress.last())
    }

    @Test
    fun `splitter keeps every character that is not a space`() {
        fun squash(text: String) = text.filterNot { it.isWhitespace() }
        for (text in listOf("", "   ", "short", "a".repeat(5000), "word ".repeat(2000), "😀".repeat(3000), "One. Two!\nThree, four; five? ".repeat(200))) {
            val parts = TextSplitter.split(text)
            assertEquals(squash(text), squash(parts.joinToString("")))
            assertTrue(parts.all { it.length in 1..TextSplitter.MAX_PART })
            assertTrue(parts.none { it.first().isLowSurrogate() })
        }
    }

    @Test
    fun `the tests themselves are well formed`() {
        assertEquals(88, PRACTICE.size)
        assertEquals(42, SECRET.size)
        assertEquals(130, (PRACTICE + SECRET).map { it.name + it.saved }.distinct().size)
        // No test sentence is in the AI's instructions.
        val prompt = Prompt.SYSTEM.lowercase() + Prompt.EXAMPLES.joinToString(" ").lowercase()
        for (case in PRACTICE + SECRET) for (dump in case.dumps) assertFalse(dump, dump.lowercase() in prompt)
    }
}
