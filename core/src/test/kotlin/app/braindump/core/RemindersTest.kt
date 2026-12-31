package app.braindump.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class RemindersTest {
    /** Wednesday 13 January 2027, 10 in the morning. */
    private var now: LocalDateTime = AiCase.NOW
    private val today: LocalDate = now.toLocalDate()
    private var items = emptyList<Item>()
    private var settings = ReminderSettings()
    private var state = ReminderState()
    private val dentist = Item("Dentist", id = "d", date = today, time = ClockTime(16, 0, true))

    private fun run(): List<String> = Reminders.plan(items, settings, state, now).also { state = it.state }.send.map { it.item }
    private fun at(hour: Int, minute: Int = 0, day: Long = 0): LocalDateTime = today.plusDays(day).atTime(hour, minute)
    private fun waiting() = state.waiting.map { it.at }

    /** Lives through some time like a phone does: wakes up for each reminder, and notes what was sent when. */
    private fun live(until: LocalDateTime): List<Pair<String, LocalDateTime>> = buildList {
        run()
        while (true) {
            now = state.waiting.firstOrNull()?.at?.takeIf { it <= until } ?: break
            val sent = run()
            assertTrue("stuck at $now", sent.isNotEmpty())
            sent.forEach { add(it to now) }
        }
        now = until
        assertEquals(emptyList<String>(), run())
    }

    @Test
    fun `each choice reminds at the right minute, once`() {
        for ((minutes, expected) in mapOf(0 to at(16), 10 to at(15, 50), 30 to at(15, 30), 60 to at(15))) {
            now = AiCase.NOW; state = ReminderState(); items = listOf(dentist); settings = ReminderSettings(minutes)
            assertEquals(listOf("d" to expected), live(at(23)))
        }
        now = AiCase.NOW; state = ReminderState(); settings = ReminderSettings(24 * 60)
        items = listOf(dentist.copy(date = today.plusDays(2)))
        assertEquals(listOf("d" to at(16, day = 1)), live(at(23, day = 5)))
    }

    @Test
    fun `one item can have its own time`() {
        items = listOf(dentist.copy(remind = 60), dentist.copy(id = "e"))
        assertEquals(listOf("d" to at(15), "e" to at(15, 30)), live(at(23)))
    }

    @Test
    fun `a day with no time reminds at 8, or whenever is picked`() {
        items = listOf(Item("Bins", id = "b", date = today.plusDays(1)), Item("Pack", id = "p", date = today.plusDays(1), part = "night", remind = 60))
        assertEquals(listOf("b" to at(8, day = 1), "p" to at(8, day = 1)), live(at(23, day = 1)))
        now = AiCase.NOW; state = ReminderState(); settings = ReminderSettings(dayHour = 19, dayMinute = 15)
        assertEquals(listOf("b" to at(19, 15, 1), "p" to at(19, 15, 1)), live(at(23, day = 1)))
    }

    @Test
    fun `an unclear am or pm is asked about, never guessed`() {
        items = listOf(Item("Swim", id = "s", date = today.plusDays(1), time = ClockTime(6, 30, false)))
        run()
        assertEquals(listOf(at(8, day = 1)), waiting())
        assertEquals("Today 6:30. Is that am or pm? Tap to fix it.", Reminders.message(items[0], state.waiting[0].event, at(8, day = 1)))
        items = items.map { it.sure(pm = true) }
        assertEquals(listOf("s" to at(18, 0, 1)), live(at(23, day = 1)))
    }

    @Test
    fun `things without a day get nothing`() {
        items = listOf(Item("Buy milk"), Item("Trash", time = ClockTime(5, 0, true)), Item("Clean", repeat = Repeat(Every.WEEK)), dentist.copy(done = true))
        assertEquals(emptyList<Any>(), live(at(23, day = 30)))
    }

    @Test
    fun `repeating things remind every time`() {
        items = listOf(
            Item("Swim", id = "s", date = today.plusDays(2), time = ClockTime(17, 0, true), repeat = Repeat(Every.WEEK, days = setOf(5))),
            Item("Pills", id = "p", time = ClockTime(9, 0, true), repeat = Repeat(Every.DAY)),
        )
        val sent = live(at(23, day = 16)).groupBy({ it.first }, { it.second })
        assertEquals(listOf(at(16, 30, 2), at(16, 30, 9), at(16, 30, 16)), sent["s"])
        assertEquals((1L..16L).map { at(8, 30, it) }, sent["p"])
        // A day before, every day: today's reminder is for tomorrow.
        now = AiCase.NOW; state = ReminderState(); settings = ReminderSettings(24 * 60); items = items.takeLast(1)
        assertEquals((1L..3L).map { "p" to at(9, day = it) }, live(at(23, day = 3)))
    }

    @Test
    fun `a repeat stops when it ends, and ticking skips only that time`() {
        val swim = Item("Swim", id = "s", date = today, time = ClockTime(17, 0, true), repeat = Repeat(Every.WEEK, days = setOf(3), until = today.plusDays(14)))
        items = listOf(swim.ticked(today))
        assertEquals(listOf("s" to at(16, 30, 7), "s" to at(16, 30, 14)), live(at(23, day = 60)))
    }

    @Test
    fun `edits, moves, ticks, deletes and undo change the reminder`() {
        items = listOf(dentist); run()
        assertEquals(listOf(at(15, 30)), waiting())
        items = listOf(dentist.copy(date = today.plusDays(1), time = ClockTime(9, 0, true))); run()
        assertEquals(listOf(at(8, 30, 1)), waiting())
        items = listOf(dentist.ticked(today)); run()
        assertEquals(emptyList<Any>(), waiting())
        items = listOf(dentist); run()
        assertEquals(listOf(at(15, 30)), waiting())
        items = emptyList(); run()
        assertEquals(emptyList<Any>(), waiting())
        // Undo after it was sent doesn't send it again.
        items = listOf(dentist); run(); now = at(15, 30)
        assertEquals(listOf("d"), run())
        items = emptyList(); run()
        items = listOf(dentist)
        assertEquals(emptyList<Any>(), live(at(23)))
    }

    @Test
    fun `nothing is sent twice`() {
        items = listOf(dentist); run(); now = at(15, 30)
        assertEquals(listOf("d"), run())
        assertEquals(emptyList<String>(), run())
        // The clock goes back an hour, or a new usual time is picked, or the day time changes.
        now = at(14, 30)
        assertEquals(emptyList<Any>(), live(at(15, 45)))
        settings = ReminderSettings(10)
        assertEquals(emptyList<Any>(), live(at(23)))
        // Asking for another time on the item itself is a new reminder.
        now = at(15, 31); items = listOf(dentist.copy(remind = 10))
        assertEquals(listOf("d" to at(15, 50)), live(at(23)))
    }

    @Test
    fun `added too late for the usual time means on time`() {
        now = at(15, 45); items = listOf(dentist)
        assertEquals(listOf("d" to at(16)), live(at(23)))
        // Already over, or a day whose 8 o'clock has gone: nothing, rather than a pointless buzz.
        now = at(17); state = ReminderState(); items = listOf(dentist, Item("Bins", date = today))
        assertEquals(emptyList<Any>(), live(at(23)))
    }

    @Test
    fun `one missed while the phone was off arrives once when it is back`() {
        items = listOf(dentist, Item("Pills", id = "p", time = ClockTime(9, 0, true), repeat = Repeat(Every.DAY)))
        run()
        now = at(12, day = 3)
        assertEquals(listOf("d", "p"), run().sorted())
        assertEquals("Wed 13 Jan 4:00 pm", Reminders.message(dentist, at(16), now))
        assertEquals(emptyList<String>(), run())
        assertEquals(listOf(at(8, 30, 4)), waiting())
    }

    @Test
    fun `snooze comes back 10 minutes later unless it is done or moved`() {
        items = listOf(dentist); run(); now = at(15, 30); run()
        now = at(15, 33); state = Reminders.snooze(state, "d", at(16), now)
        assertEquals(listOf("d" to at(15, 43)), live(at(23)))
        now = at(15, 43)
        for (change in listOf(dentist.ticked(today), dentist.copy(date = today.plusDays(40)))) {
            items = listOf(dentist); state = Reminders.snooze(ReminderState(), "d", at(16), now)
            items = listOf(change); run()
            assertTrue(state.waiting.none { it.snoozed })
        }
    }

    @Test
    fun `the test reminder comes in a minute and only once`() {
        state = Reminders.test(Reminders.test(state, now), now)
        assertEquals(listOf(Reminders.TEST to now.plusMinutes(1)), live(at(23)))
    }

    @Test
    fun `today shows late, today and tomorrow, soonest first`() {
        now = at(17)
        val all = listOf(
            Item("Next week", date = today.plusDays(7)), Item("Tomorrow late", date = today.plusDays(1), time = ClockTime(20, 0, true)),
            Item("Tomorrow early", date = today.plusDays(1), time = ClockTime(7, 0, true)), Item("Any time", date = today),
            Item("Tonight", date = today, time = ClockTime(19, 0, true)), dentist, Item("Homework", date = today.minusDays(2)),
            Item("Class", date = today, time = ClockTime(16, 0, true), end = ClockTime(18, 0, true)),
            Item("Unclear", date = today, time = ClockTime(4, 0, false)), Item("Done", date = today, done = true), Item("No day"),
            Item("Pills", repeat = Repeat(Every.DAY)), Item("Judo", date = today.minusDays(6), repeat = Repeat(Every.WEEK, days = setOf(4))),
        )
        val agenda = Agenda.of(all, now)
        assertEquals(listOf("Homework", "Dentist"), agenda.late.map { it.text })
        assertEquals(setOf("Any time", "Tonight", "Class", "Unclear", "Pills"), agenda.today.map { it.text }.toSet())
        assertTrue(agenda.today.indexOfFirst { it.text == "Class" } < agenda.today.indexOfFirst { it.text == "Tonight" })
        assertEquals(listOf("Tomorrow early", "Tomorrow late", "Judo"), agenda.tomorrow.map { it.text })
        assertNull(Reminders.next(Item("No day"), settings, emptyList(), now))
    }
}
