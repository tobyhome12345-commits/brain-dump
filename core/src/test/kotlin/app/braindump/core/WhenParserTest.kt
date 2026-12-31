package app.braindump.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class WhenParserTest {
    // A Wednesday.
    private val now = LocalDateTime.of(2027, 1, 13, 10, 0)
    private val today = now.toLocalDate()

    private fun found(text: String, loose: Boolean = false, at: LocalDateTime = now) = WhenParser(at).find(text, loose)
    private fun show(text: String, loose: Boolean = false): String = found(text, loose).run {
        listOfNotNull(date?.let { "+${it.toEpochDay() - today.toEpochDay()}" }, WhenText.times(Item("", time = time, end = end)), part, lead, "[$rest]").joinToString(" ")
    }

    @Test
    fun `reads days`() {
        for ((text, expected) in mapOf(
            "Dentist tomorrow" to "+1 [Dentist]",
            "dentist tmrw" to "+1 [dentist]",
            "swim the day after tomorrow" to "+2 [swim]",
            "swim friday" to "+2 [swim]",
            "swim on wednesday" to "+7 [swim]",
            "swim next friday" to "+9 [swim]",
            "swim in 3 days" to "+3 [swim]",
            "swim in two weeks" to "+14 [swim]",
            "mums birthday is on the 20th" to "+7 [mums birthday]",
            "trip on the 3rd" to "+21 [trip]",
            "trip 2nd of march" to "+48 [trip]",
            "trip feb 1" to "+19 [trip]",
            "trip 1/2" to "+19 [trip]",
            "trip january 5th" to "+357 [trip]",
            "trip friday 22nd" to "+9 [trip]",
            "trip friday 22nd january" to "+9 [trip]",
            "swim wed 3pm" to "+7 3:00 pm [swim]",
            "swim sat" to "+3 [swim]",
            "hand in form by friday" to "+2 by [hand in form]",
        )) assertEquals(text, expected, show(text))
    }

    @Test
    fun `reads how far away a day is`() {
        for ((text, date) in mapOf(
            "dentist 1 week from now 4pm" to today.plusDays(7), "dentist a week from today" to today.plusDays(7), "trip is 2 weeks away" to today.plusDays(14),
            "sale a week from friday" to LocalDate.of(2027, 1, 22), "exam 3 days from now" to today.plusDays(3), "camp 2 months from now" to today.plusMonths(2),
        )) assertEquals(text, date, found(text).date)
    }

    @Test
    fun `reads things that repeat`() {
        fun full(text: String) = found(text).let { f ->
            WhenText.full(Item("x", date = f.date, time = f.time, end = f.end, part = f.part, lead = f.lead, repeat = f.repeat), today) + " [${f.rest}]"
        }
        for ((text, expected) in mapOf(
            "Every year on this day for the next 5 years is my birthdays" to "Today, every year until 2032 [my birthdays]",
            "swim every friday" to "Fri 15 Jan, every Friday [swim]",
            "put bins out every wednesday night" to "Tonight, every Wednesday [put bins out]",
            "practise 20 mins every day" to "Every day [practise 20 mins]",
            "practise every day at 4pm" to "Every day 4:00 pm [practise]",
            "brush teeth every night" to "Every night [brush teeth]",
            "judo every mon and thurs 6pm" to "Tomorrow 6:00 pm, every Monday and Thursday [judo]",
            "change sheets every 2 weeks" to "Every 2 weeks [change sheets]",
            "swim every other friday" to "Fri 15 Jan, every other Friday [swim]",
            "nans birthday is 4th march every year" to "Thu 4 Mar, every year [nans birthday]",
            "swim every friday until the 5th of march" to "Fri 15 Jan, every Friday until 5 Mar 2027 [swim]",
        )) assertEquals(text, expected, full(text))
    }

    @Test
    fun `repeating things move on by themselves`() {
        fun date(text: String, on: LocalDate) = found(text).let { Item("x", date = it.date, repeat = it.repeat).on(on).date }
        assertEquals(LocalDate.of(2028, 1, 13), date("birthday every year on this day", LocalDate.of(2027, 1, 14)))
        assertEquals(LocalDate.of(2027, 1, 22), date("swim every friday", LocalDate.of(2027, 1, 16)))
        assertEquals(LocalDate.of(2027, 1, 18), date("judo every mon and thurs", LocalDate.of(2027, 1, 15)))
        assertEquals(LocalDate.of(2027, 1, 29), date("swim every other friday", LocalDate.of(2027, 1, 16)))
        // It ended, so it stays on the last one.
        assertEquals(LocalDate.of(2032, 1, 13), date("birthday every year on this day for the next 5 years", LocalDate.of(2040, 1, 1)))
        val monthEnd = Item("x", date = LocalDate.of(2027, 1, 31), repeat = Repeat(Every.MONTH))
        assertEquals(LocalDate.of(2027, 2, 28), monthEnd.on(LocalDate.of(2027, 2, 10)).date)
        assertEquals(LocalDate.of(2027, 3, 31), monthEnd.on(LocalDate.of(2027, 3, 10)).date)
    }

    @Test
    fun `reads times and never guesses am or pm`() {
        for ((text, expected) in mapOf(
            "Dentist 6:30 later today" to "+0 6:30 [Dentist]",
            "trash at 5am" to "5:00 am [trash]",
            "trash at 5 p.m." to "5:00 pm [trash]",
            "call at 7 tonight" to "+0 7:00 pm [call]",
            "call at 7 in the morning" to "7:00 am [call]",
            "train 17:45" to "5:45 pm [train]",
            "train at half 5" to "5:30 [train]",
            "train at quarter to 6" to "5:45 [train]",
            "train at ten past 1" to "1:10 [train]",
            "train at quarter to 1" to "12:45 [train]",
            "lunch at noon" to "12:00 pm [lunch]",
            "lunch at 12" to "12:00 [lunch]",
            "train at five" to "5:00 [train]",
            "train at 1830" to "6:30 pm [train]",
            "party 7-9pm" to "7:00 pm to 9:00 pm [party]",
            "party 11-2pm" to "11:00 to 2:00 pm [party]",
            "bus 745am" to "7:45 am [bus]",
        )) assertEquals(text, expected, show(text))
    }

    @Test
    fun `reads a start and an end`() {
        for ((text, expected) in mapOf(
            "I want to learn a new skill tomorrow 5am to 10am." to "+1 5:00 am to 10:00 am [I want to learn a new skill]",
            "swim from 5 to 7" to "5:00 to 7:00 [swim]",
            "swim from 5 to 7 tonight" to "+0 5:00 pm to 7:00 pm [swim]",
            "swim between 5 and 7pm" to "5:00 pm to 7:00 pm [swim]",
            "swim 5pm till 7" to "5:00 pm to 7:00 pm [swim]",
            "camp 10am-2" to "10:00 am to 2:00 pm [camp]",
            "party 8pm to midnight" to "8:00 pm to 12:00 am [party]",
            "class 9:30 - 11:15" to "9:30 to 11:15 [class]",
            "class half 5 to 7" to "5:30 to 7:00 [class]",
            "film 730pm to 9pm" to "7:30 pm to 9:00 pm [film]",
            "shift 17:00-22:30" to "5:00 pm to 10:30 pm [shift]",
            "judo every friday 5pm to 6pm" to "+2 5:00 pm to 6:00 pm [judo]",
            // These only look like a start and an end.
            "train at 10 to 6" to "5:50 [train]",
            "train at 10 to 6pm" to "5:50 pm [train]",
            "train at twenty to 8" to "7:40 [train]",
            "swim moved from 5pm to 7pm" to "7:00 pm [swim moved]",
            "swim is changed from 5 to 7" to "7:00 [swim is changed]",
        )) assertEquals(text, expected, show(text))
        for (text in listOf("book for 6 to 8 people", "chapter 4 to 6", "bring 3-5 pens", "between 5 and 10 quid", "read 10 to 15 pages")) {
            assertTrue(text, found(text).isEmpty)
        }
        assertEquals("+1 6:00 to 8:00 []", show("tomorrow 6 to 8", loose = true))
        assertEquals("5:50 []", show("10 to 6", loose = true))
        assertEquals("[6 to 8 eggs]", show("6 to 8 eggs", loose = true))
    }

    @Test
    fun `moving a start moves its end too`() {
        val swim = Item("Swim", date = today, time = ClockTime(17, 0, true), end = ClockTime(19, 0, true))
        assertEquals("Today 6:00 pm to 8:00 pm", WhenText.full(swim.shifted(60)!!, today))
        assertEquals("Today 10:00 to 12:00", WhenText.full(swim.startingAt(ClockTime(10, 0, false)), today))
        val unsure = swim.copy(time = ClockTime(11, 0, false), end = ClockTime(1, 30, false))
        assertEquals("Today 11:00 to 1:30", WhenText.full(unsure, today))
        assertEquals("Today 11:00 am to 1:30 pm", WhenText.full(unsure.sure(pm = false), today))
        assertEquals("Today 11:00 pm to 1:30 am", WhenText.full(unsure.sure(pm = true), today))
    }

    @Test
    fun `leaves other numbers and words alone`() {
        for (text in listOf(
            "buy 12 eggs", "run 5 miles", "bring 3 quid", "movie night", "bin night", 
            "library books were due last friday", "marathon may be fun", "sat down", "chapter 4 to 6", "call 07700 900123", "costs £4.50", "25% off",
            "look at 5 houses each", "meet at 4 or 5", "lie in the sun", "sun cream", "2nd floor window",
        )) {
            val result = found(text)
            assertTrue("$text -> $result", result.isEmpty)
            assertEquals(text, result.rest)
        }
    }

    @Test
    fun `ignores the time that is wrong`() {
        assertEquals("4:00 [piano, not 5]", show("piano at 4, not 5"))
        assertEquals("+2 [not thursday]", show("its friday, not thursday"))
        assertEquals("+5 [instead of friday]", show("monday instead of friday"))
    }

    @Test
    fun `reads short words the AI picked out`() {
        assertEquals("7:00 []", show("7", loose = true))
        assertEquals("+3 []", show("sat", loose = true))
        assertEquals("[12 eggs]", show("12 eggs", loose = true))
        assertEquals("+2 12:00 []", show("12 on friday", loose = true))
        assertEquals("4:00 [now not 5]", show("4 now not 5", loose = true))
        assertEquals("+3 1:00 []", show("saturday 1", loose = true))
    }

    @Test
    fun `hours ahead use the clock and can cross midnight`() {
        val late = found("ring back in 2 hours", at = LocalDateTime.of(2027, 1, 13, 23, 30))
        assertEquals(LocalDate.of(2027, 1, 14), late.date)
        assertEquals(ClockTime(1, 30, true), late.time)
    }

    @Test
    fun `later and earlier move a saved time`() {
        val item = Item("Swim", date = today, time = ClockTime(23, 30, true))
        assertEquals(60L, found("an hour later").shiftMinutes)
        assertEquals(today.plusDays(1), item.shifted(60)!!.date)
        assertEquals(ClockTime(23, 0, true), item.shifted(found("half an hour earlier").shiftMinutes!!)!!.time)
        assertEquals(today.plusDays(7), item.shifted(found("pushed back a week").shiftMinutes!!)!!.date)
        assertNull(Item("Swim").shifted(60))
    }

    @Test
    fun `a new time keeps the am or pm that was already known`() {
        assertEquals(ClockTime(19, 0, true), ClockTime(7, 0, false).following(ClockTime(18, 30, true)))
        assertEquals(ClockTime(7, 0, false), ClockTime(7, 0, false).following(ClockTime(6, 30, false)))
        assertEquals(ClockTime(7, 0, false), ClockTime(7, 0, false).following(null))
    }

    @Test
    fun `month first dates for phones set up that way`() {
        assertEquals(LocalDate.of(2027, 2, 1), WhenParser(now, dayFirst = false).find("trip 2/1").date)
        assertEquals(LocalDate.of(2027, 1, 20), WhenParser(now, dayFirst = false).find("trip 20/1").date)
        assertNull(found("trip 31/2").date)
    }

    @Test
    fun `shown as today and tomorrow, and changes as days pass`() {
        val item = Item("Dentist", date = today.plusDays(1), time = ClockTime(6, 30, false))
        assertEquals("Tomorrow 6:30", WhenText.full(item, today))
        assertEquals("Today 6:30", WhenText.full(item, today.plusDays(1)))
        assertEquals("Yesterday 6:30", WhenText.full(item, today.plusDays(2)))
        assertEquals("Thu 14 Jan 6:30", WhenText.full(item, today.plusDays(5)))
        assertEquals("By Thu 14 Jan 6:30", WhenText.full(item.copy(lead = "by"), today.minusDays(1)))
        assertEquals("Tonight", WhenText.full(Item("Bins", date = today, part = "night"), today))
        assertNull(WhenText.full(Item("Bins"), today))
    }

    @Test
    fun `soonest first`() {
        fun at(days: Long?, time: ClockTime?) = Item("$days $time", date = days?.let(today::plusDays), time = time)
        val order = listOf(
            at(0, ClockTime(9, 0, false)), at(0, ClockTime(4, 0, false)), at(0, ClockTime(18, 0, true)), at(0, null),
            at(1, ClockTime(8, 0, true)), at(3, null), at(null, ClockTime(5, 0, true)), at(null, null),
        )
        assertEquals(order, order.reversed().sortedWith(WhenText.SOONEST_FIRST))
    }
}
