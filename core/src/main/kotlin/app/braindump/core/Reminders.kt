package app.braindump.core

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** When to remind, unless an item says something different. */
@Serializable
data class ReminderSettings(
    val minutesBefore: Int = 30,
    /** For things with a day but no time. */
    val dayHour: Int = 8,
    val dayMinute: Int = 0,
) {
    companion object {
        val CHOICES = listOf(0, 10, 30, 60, 24 * 60)

        fun name(minutesBefore: Int): String = when (minutesBefore) {
            0 -> "On time"
            60 -> "1 hour before"
            24 * 60 -> "1 day before"
            else -> "$minutesBefore minutes before"
        }
    }
}

/**
 * One reminder about one time something happens. All times are local, so 4 pm stays 4 pm in another time zone.
 * [event] is midnight for something with a day but no time.
 */
@Serializable
data class Reminder(
    val item: String,
    @Serializable(DateTimeAsText::class) val event: LocalDateTime,
    @Serializable(DateTimeAsText::class) val at: LocalDateTime,
    val snoozed: Boolean = false,
)

/** [waiting] is soonest first. [sent] is kept for a while so nothing is ever sent twice, even if the clock is turned back. */
@Serializable
data class ReminderState(val waiting: List<Reminder> = emptyList(), val sent: List<Reminder> = emptyList())

/** What to send right now, and what to remember afterwards. */
data class ReminderPlan(val send: List<Reminder>, val state: ReminderState)

/** Works out who gets reminded and when. Plain code with no Android in it, so every rule can be tested. */
object Reminders {
    /** Not an item: the reminder the person sends themselves to try it out. */
    const val TEST = "test"
    const val SNOOZE_MINUTES = 10L

    /**
     * Run this whenever a reminder might be due or anything might have changed: items, settings, the clock.
     * Running it twice in a row does nothing the second time.
     */
    fun plan(items: List<Item>, settings: ReminderSettings, state: ReminderState, now: LocalDateTime): ReminderPlan {
        val byId = items.associateBy { it.id }
        fun stillTrue(reminder: Reminder) = reminder.item == TEST || byId[reminder.item]?.let { isAbout(it, reminder.event) } == true

        val send = state.waiting.filter { it.at <= now && stillTrue(it) }.distinctBy { it.item }
        val sent = (state.sent + send.filter { it.item != TEST }).filter { it.event > now.minusDays(KEEP_DAYS) }
        val asked = state.waiting.filter { it.at > now && (it.snoozed || it.item == TEST) && stillTrue(it) }
        val waiting = asked + items.mapNotNull { next(it, settings, sent, now) }
        return ReminderPlan(send, ReminderState(waiting.sortedBy { it.at }, sent))
    }

    fun snooze(state: ReminderState, item: String, event: LocalDateTime, now: LocalDateTime): ReminderState {
        val others = state.waiting.filterNot { it.snoozed && it.item == item }
        return state.copy(waiting = others + Reminder(item, event, now.plusMinutes(SNOOZE_MINUTES), snoozed = true))
    }

    fun test(state: ReminderState, now: LocalDateTime): ReminderState =
        state.copy(waiting = state.waiting.filterNot { it.item == TEST } + Reminder(TEST, now, now.plusMinutes(1)))

    /** The next reminder for [item], or null when it won't get one. */
    fun next(item: Item, settings: ReminderSettings, sent: List<Reminder>, now: LocalDateTime): Reminder? {
        for (day in days(item, now.toLocalDate()).take(LOOK_AHEAD)) {
            val event = eventOn(item, day)
            val at = if (item.time?.sure == true) event.minusMinutes((item.remind ?: settings.minutesBefore).toLong())
            else day.atTime(settings.dayHour, settings.dayMinute)
            val already = sent.filter { it.item == item.id && it.event == event && !it.snoozed }
            // Picking a new time for just this item is asking for another reminder. Changing the usual time isn't.
            if (at > now && (already.isEmpty() || (item.remind != null && already.none { it.at == at }))) return Reminder(item.id, event, at)
            // "Dentist in 20 minutes" is too late for 30 minutes before, so it's on time instead.
            if (item.time?.sure == true && event > now && at <= now && already.isEmpty()) return Reminder(item.id, event, event)
        }
        return null
    }

    /** True when [event] is still a time this happens. False once it's done, moved or ticked on to the next time. */
    fun isAbout(item: Item, event: LocalDateTime): Boolean =
        days(item, event.toLocalDate()).firstOrNull()?.let { eventOn(item, it) } == event

    /** For the notification: "Today 4:00 pm". */
    fun message(item: Item, event: LocalDateTime, now: LocalDateTime): String {
        val once = item.copy(date = event.toLocalDate(), repeat = null)
        val whenever = WhenText.full(once, now.toLocalDate()).orEmpty()
        return if (item.time?.sure == false) "$whenever. Is that am or pm? Tap to fix it." else whenever
    }

    private fun eventOn(item: Item, day: LocalDate): LocalDateTime =
        item.time?.takeIf { it.sure }?.let { day.atTime(LocalTime.of(it.hour, it.minute)) } ?: day.atStartOfDay()

    /** The days it happens, starting from [from] for things that repeat. */
    private fun days(item: Item, from: LocalDate): Sequence<LocalDate> {
        val repeat = item.repeat
        return when {
            item.done -> emptySequence()
            // "Every day at 5" has no first day. "Every week" with no day could be any day, so there's nothing to go by.
            item.date == null -> if (repeat?.every == Every.DAY && repeat.interval == 1) {
                generateSequence(from) { it.plusDays(1) }.takeWhile { repeat.until == null || it <= repeat.until }
            } else emptySequence()
            repeat == null -> sequenceOf(item.date)
            else -> generateSequence(item.on(from).date) { day -> item.on(day.plusDays(1)).date?.takeIf { it > day } }
        }
    }

    private const val KEEP_DAYS = 30L
    private const val LOOK_AHEAD = 4
}

/** Everything that matters now, for the Today screen. Each part is soonest first. */
data class Agenda(val late: List<Item>, val today: List<Item>, val tomorrow: List<Item>) {
    val isEmpty get() = late.isEmpty() && today.isEmpty() && tomorrow.isEmpty()

    companion object {
        fun of(items: List<Item>, now: LocalDateTime): Agenda {
            val today = now.toLocalDate()
            fun day(item: Item) = item.on(today).date ?: today.takeIf { item.repeat?.every == Every.DAY && item.repeat.interval == 1 }
            fun isOver(item: Item): Boolean {
                val start = item.time?.takeIf { it.sure } ?: return false
                val end = item.end?.takeIf { it.sure } ?: start
                // "10 pm to 1 am" isn't over until tomorrow.
                if (end.hour * 60 + end.minute < start.hour * 60 + start.minute) return false
                return LocalTime.of(end.hour, end.minute) < now.toLocalTime()
            }
            val open = items.filterNot { it.done }.sortedWith(WhenText.soonestFirst(today))
            val (over, still) = open.filter { day(it) == today }.partition(::isOver)
            return Agenda(open.filter { item -> day(item)?.let { it < today } == true } + over, still, open.filter { day(it) == today.plusDays(1) })
        }
    }
}
