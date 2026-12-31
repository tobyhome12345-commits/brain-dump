package app.braindump.core

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate

@Serializable
enum class Every { DAY, WEEK, MONTH, YEAR }

/** "Every 2 weeks", "every Monday and Thursday", "every year until 2031". */
@Serializable
data class Repeat(
    val every: Every,
    val interval: Int = 1,
    /** Only for weekly things: 1 is Monday, 7 is Sunday. */
    val days: Set<Int> = emptySet(),
    @Serializable(DateAsText::class) val until: LocalDate? = null,
) {
    /** The next time after [date], or null when it has ended. */
    fun after(date: LocalDate): LocalDate? {
        val next = when {
            days.size > 1 -> {
                val later = (1L..7L).map(date::plusDays).first { it.dayOfWeek.value in days }
                // "Every 2 weeks on Monday and Thursday" skips a week when it wraps round.
                if (later.dayOfWeek.value <= date.dayOfWeek.value) later.plusWeeks(interval - 1L) else later
            }
            else -> plus(date, every, interval.toLong())
        }
        return next.takeIf { until == null || it <= until }
    }

    companion object {
        fun plus(date: LocalDate, every: Every, amount: Long): LocalDate = when (every) {
            Every.DAY -> date.plusDays(amount)
            Every.WEEK -> date.plusWeeks(amount)
            Every.MONTH -> date.plusMonths(amount)
            Every.YEAR -> date.plusYears(amount)
        }

        fun dayName(day: Int): String = DayOfWeek.of(day).name.lowercase().replaceFirstChar(Char::uppercase)
    }
}

/** Ticks something off, or unticks it. A repeating thing moves on to its next time instead, until it has ended. */
fun Item.ticked(today: LocalDate): Item {
    val next = repeat?.takeIf { !done }?.after(on(today).date ?: today) ?: return copy(done = !done)
    return copy(date = next)
}

/** A repeating thing with its date moved on to the next time it happens. Anything else stays as it is. */
fun Item.on(today: LocalDate): Item {
    var next = date ?: return this
    if (repeat == null) return this
    var steps = 0L
    while (next < today) {
        steps++
        // Counting from the first date, so the 31st doesn't turn into the 28th for good after February.
        next = (if (repeat.days.size > 1) repeat.after(next)
        else Repeat.plus(date, repeat.every, steps * repeat.interval).takeIf { repeat.until == null || it <= repeat.until }) ?: break
    }
    return copy(date = next)
}
