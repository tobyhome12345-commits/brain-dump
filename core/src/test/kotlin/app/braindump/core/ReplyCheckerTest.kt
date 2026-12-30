package app.braindump.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyCheckerTest {
    private val notes = "um finish my maths hw b4 tues, wat if i made a commic, dentist at 4:15 on the 3rd, call nan"

    private fun reply(todos: String = "", ideas: String = "", reminders: String = "") =
        """{"todos":[$todos],"ideas":[$ideas],"reminders":[$reminders]}"""

    private fun problem(reply: String, notes: String = this.notes) =
        assertThrows(BadReplyException::class.java) { ReplyChecker.check(reply, notes) }.problem

    @Test
    fun `sorts a good reply and allows tidying`() {
        val items = ReplyChecker.check(
            reply("\"finish my maths homework before Tuesday\"", "\"Make a comic\"", "\"Dentist at 4:15 on the 3rd\""),
            notes,
        )
        assertEquals(
            listOf(
                SortedItem(Category.TODO, "Finish my maths homework before Tuesday"),
                SortedItem(Category.IDEA, "Make a comic"),
                SortedItem(Category.REMINDER, "Dentist at 4:15 on the 3rd"),
            ),
            items,
        )
    }

    @Test
    fun `accepts a code fence and an empty think block`() {
        assertEquals(1, ReplyChecker.check("<think>\n\n</think>\n```json\n${reply("\"Call nan\"")}\n```", notes).size)
    }

    @Test
    fun `rejects broken structure`() {
        for (broken in listOf(
            "", "Sure! Here are your lists", "[]", "null", "{\"todos\":[\"Call nan\"",
            """{"todos":["Call nan"]}""",
            """{"todos":["Call nan"],"ideas":[],"reminders":[],"notes":[]}""",
            """{"todos":"Call nan","ideas":[],"reminders":[]}""",
            """{"todos":[{"text":"Call nan"}],"ideas":[],"reminders":[]}""",
            """{"todos":[5],"ideas":[],"reminders":[]}""",
            """{"todos":[null],"ideas":[],"reminders":[]}""",
            reply("\"  \""), reply("\", \""), reply(),
            reply("\"Call nan\"") + " Hope that helps!",
        )) problem(broken)
    }

    @Test
    fun `rejects things the person never wrote`() {
        assertTrue("milk" in problem(reply("\"Buy milk\"")))
        assertTrue("tomorrow" in problem(reply("\"Call nan tomorrow\"")))
        assertTrue("friday" in problem(reply("\"Finish my maths hw before Friday\"")))
        assertTrue("5" in problem(reply(reminders = "\"Dentist at 5\"")))
        assertTrue("urgent" in problem(reply("\"Urgent: call nan\"")))
        // Seen from the real model: an example from the prompt leaking into someone's notes.
        problem(reply("\"Call nan\"", reminders = "\"Grandad's party is Saturday at 3\""))
    }

    @Test
    fun `days that look alike are not mixed up`() {
        problem(reply("\"Bins on Sunday\""), "bins on monday")
        problem(reply("\"Trip in June\""), "trip in july")
        ReplyChecker.check(reply("\"Bins on Wednesday\""), "bins on wensday")
    }

    @Test
    fun `number words and digits match but new numbers do not`() {
        ReplyChecker.check(reply("\"Buy 2 pens at 3 pm\""), "buy two pens at 3pm")
        problem(reply("\"Buy 12 pens\""), "buy 2 pens")
    }

    @Test
    fun `works for notes that are not English`() {
        ReplyChecker.check(reply("\"Acheter du café\""), "acheter du café demain")
    }
}
