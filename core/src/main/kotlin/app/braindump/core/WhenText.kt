package app.braindump.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How dates and times are shown to people. */
object WhenText {
    fun date(date: LocalDate, today: LocalDate): String = when (date) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "EEE d MMM" else "EEE d MMM yyyy", Locale.UK))
    }

    /** "6:30" when nobody said am or pm, "6:30 pm" when they did. */
    fun time(time: ClockTime): String {
        val minutes = "%02d".format(time.minute)
        if (!time.sure) return "${time.hour}:$minutes"
        val hour = if (time.hour % 12 == 0) 12 else time.hour % 12
        return "$hour:$minutes ${if (time.hour < 12) "am" else "pm"}"
    }

    /** "5:00 am to 10:00 am", or just the start when nobody said an end. */
    fun times(item: Item): String? = item.time?.let { start -> listOfNotNull(start, item.end).joinToString(" to ", transform = ::time) }

    /** "Tomorrow 6:30", "By Fri 15 Jan", "Tonight", "Today, every year until 2031", or null if the item has no date or time. */
    fun full(saved: Item, today: LocalDate): String? {
        if (!saved.hasWhen) return null
        val item = saved.on(today)
        val repeat = item.repeat?.let { repeats(it, item.part.takeIf { item.date == null }) }
        if (item.date == null && repeat != null) {
            return listOfNotNull(repeat, times(item)).joinToString(" ").replaceFirstChar(Char::uppercase)
        }
        return listOfNotNull(once(item, today), repeat).joinToString(", ")
    }

    /** "every 2 weeks", "every Monday and Thursday", "every year until 2031" */
    fun repeats(repeat: Repeat, part: String? = null): String {
        val unit = if (repeat.every == Every.DAY && part != null) part else repeat.every.name.lowercase()
        val days = repeat.days.sorted().map(Repeat::dayName)
        val what = when {
            days.isNotEmpty() -> days.dropLast(1).joinToString(", ").let { if (it.isEmpty()) days.last() else "$it and ${days.last()}" }
            repeat.interval > 1 -> "${unit}s"
            else -> unit
        }
        val gap = when {
            repeat.interval == 1 -> ""
            days.isNotEmpty() && repeat.interval == 2 -> "other "
            else -> "${repeat.interval} "
        }
        val until = repeat.until?.let { if (repeat.every == Every.YEAR) " until ${it.year}" else " until ${it.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK))}" }
        return "every $gap$what${until.orEmpty()}"
    }

    private fun once(item: Item, today: LocalDate): String {
        val day = item.date?.let { date(it, today) }
        val words = when {
            day == "Today" && item.time == null && item.part == "night" -> "Tonight"
            day == "Today" && item.time == null && item.part != null -> "This ${item.part}"
            else -> listOfNotNull(day, times(item) ?: item.part).joinToString(" ")
        }
        return item.lead?.let { "$it $words".replaceFirstChar(Char::uppercase) } ?: words
    }

    /** For the middle of a sentence: "tomorrow 6:30", but still "Fri 15 Jan". */
    fun inSentence(item: Item, today: LocalDate): String? = full(item, today)?.let {
        if (Regex("(Today|Tomorrow|Yesterday|Tonight|This|By|Before|Until|After|Around|Every)\\b.*").matches(it)) it.replaceFirstChar(Char::lowercase) else it
    }

    /** Soonest first. Things with a time but no day come after the dated ones, and undated things last. */
    fun soonestFirst(today: LocalDate): Comparator<Item> = Comparator { a, b -> SOONEST_FIRST.compare(a.on(today), b.on(today)) }

    val SOONEST_FIRST: Comparator<Item> = compareBy(
        { it.date ?: LocalDate.MAX },
        { if (it.time == null) 1 else 0 },
        { item -> item.time?.let { guessForOrder(it) * 60 + it.minute } ?: partOrder(item.part) },
    )

    /** Only for ordering: an unclear 1 to 6 is probably the afternoon. It is never shown or saved. */
    private fun guessForOrder(time: ClockTime) = if (!time.sure && time.hour in 1..6) time.hour + 12 else time.hour

    private fun partOrder(part: String?) = when (part) {
        "morning" -> 0
        "afternoon" -> 1
        "evening" -> 2
        "night" -> 3
        else -> -1
    }
}
