package app.braindump.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** What some date and time words mean. [rest] is the text with those words taken out. */
data class FoundWhen(
    val date: LocalDate? = null,
    val time: ClockTime? = null,
    /** The "10am" of "5am to 10am". */
    val end: ClockTime? = null,
    val part: String? = null,
    val lead: String? = null,
    /** "an hour later", "back a week": only makes sense compared to a saved time. */
    val shiftMinutes: Long? = null,
    val repeat: Repeat? = null,
    val rest: String,
) {
    val isEmpty get() = date == null && time == null && shiftMinutes == null && repeat == null
}

/** Turns words like "tmrw at half 5" into a real date and time. Plain code, no AI. */
class WhenParser(private val now: LocalDateTime, private val dayFirst: Boolean = true) {
    private val today: LocalDate = now.toLocalDate()

    /**
     * [onlyWhenWords] is for text the AI already picked out as date and time words, where a lonely "7" is a time.
     * In ordinary sentences "7" needs an "at" or similar.
     */
    fun find(text: String, onlyWhenWords: Boolean = false): FoundWhen {
        val left = StringBuilder(NEGATED.replace(text) { " ".repeat(it.value.length) })
        val used = BooleanArray(text.length)
        var lead: String? = null

        fun take(match: MatchResult) {
            match.groupValues.getOrNull(1)?.lowercase()?.let { LEADS[it] }?.let { lead = lead ?: it }
            for (i in match.range) {
                left[i] = ' '
                used[i] = true
            }
        }

        fun <T : Any> first(pattern: Regex, read: (MatchResult) -> T?): T? {
            for (match in pattern.findAll(left)) {
                if (REPEATS_OR_PAST.containsMatchIn(left.substring(0, match.range.first))) continue
                val value = read(match) ?: continue
                take(match)
                return value
            }
            return null
        }

        val shift = first(SHIFT_AFTER) { shiftMinutes(it.groupValues[2], it.groupValues[3], it.groupValues[4]) }
            ?: first(SHIFT_BEFORE) { shiftMinutes(it.groupValues[3], it.groupValues[4], it.groupValues[2]) }

        var time: ClockTime? = null
        var end: ClockTime? = null
        var part: String? = null
        var start: LocalDate? = null
        var repeat = first(EVERY_DAYS) { match ->
            val days = Regex("(?:$DAY)", ignore).findAll(match.groupValues[3]).map { dayOfWeek(it.value) }.toSet()
            start = (0L..6L).map(today::plusDays).first { it.dayOfWeek in days }
            Repeat(Every.WEEK, interval(match.groupValues[2]), days.map { it.value }.toSet())
        } ?: first(EVERY_UNIT) { match ->
            val unit = match.groupValues[3].lowercase()
            val every = when (unit) {
                "week" -> Every.WEEK
                "month" -> Every.MONTH
                "year" -> Every.YEAR
                else -> Every.DAY.also { if (unit != "day") part = unit }
            }
            Repeat(every, interval(match.groupValues[2]))
        } ?: first(YEARLY) { Repeat(Every.YEAR) }
        if (repeat != null) {
            first(FOR_THE_NEXT) { match ->
                val unit = Every.entries.first { match.groupValues[3].uppercase().startsWith(it.name) }
                number(match.groupValues[2])?.let { repeat = repeat?.copy(until = Repeat.plus(today, unit, it)) }
            }
        }

        var date = first(THIS_DAY) { today } ?: first(FROM_NOW) { match ->
            val amount = number(match.groupValues[2]) ?: return@first null
            val from = match.groupValues[4].lowercase()
            val start = when {
                from.isEmpty() || from == "now" || from.startsWith("tod") || from == "tonight" -> today
                from.startsWith("tom") -> today.plusDays(1)
                else -> weekday("", from) ?: return@first null
            }
            Repeat.plus(start, Every.entries.first { match.groupValues[3].uppercase().startsWith(it.name) }, amount)
        } ?: first(IN_A_WHILE) { match ->
            val amount = number(match.groupValues[2]) ?: return@first null
            val unit = match.groupValues[3].lowercase()
            when {
                unit.startsWith("d") -> today.plusDays(amount)
                unit.startsWith("w") -> today.plusWeeks(amount)
                unit.startsWith("mo") -> today.plusMonths(amount)
                else -> {
                    val at = if (unit.startsWith("h")) now.plusHours(amount) else now.plusMinutes(amount)
                    time = ClockTime(at.hour, at.minute, sure = true)
                    at.toLocalDate()
                }
            }
        }
        date = date
            ?: (first(DAY_MONTH) { monthDay(it.groupValues[2], it.groupValues[3], it.groupValues[4]) }
                ?: first(MONTH_DAY) { monthDay(it.groupValues[3], it.groupValues[2], it.groupValues[4]) }
                ?: first(SLASHES) { slashes(it.groupValues[2].toInt(), it.groupValues[3].toInt(), it.groupValues[4]) }
                ?: first(WEEKDAY_NTH) { nth(it.groupValues[2].toInt()) }
                )?.also { exact -> first(WEEKDAY) { exact } } // "Friday 22nd January": the Friday adds nothing.
            ?: first(DAY_AFTER_TOMORROW) { today.plusDays(2) }
            ?: first(TOMORROW) { today.plusDays(1) }
            ?: first(TONIGHT) { part = "night"; today }
            ?: first(TODAY) { today }
            ?: first(THIS_PART) { part = it.groupValues[2].lowercase(); today }
            ?: first(if (onlyWhenWords) WEEKDAY_LOOSE else WEEKDAY) { weekday(it.groupValues[2], it.groupValues[3]) }
            ?: first(THE_NTH) { nth(it.groupValues[2].toInt()) }
        if (repeat != null && date != null && lead == "until") {
            // "every Friday until the 5th of March"
            repeat = repeat?.copy(until = date)
            date = null
            lead = null
        }
        date = date ?: start

        time = time
            ?: first(RANGE) { match ->
                val (from, to) = range(match, left, onlyWhenWords) ?: return@first null
                // "Moved from 5pm to 7pm" is one new time, not a start and an end.
                if (match.groupValues[2].equals("from", ignoreCase = true) && MOVED.containsMatchIn(left.substring(0, match.range.first))) return@first to
                end = to
                from
            }
            ?: first(NOON) { ClockTime(12, 0, true) }
            ?: first(MIDNIGHT) { ClockTime(0, 0, true) }
            ?: first(PAST_TO) { pastTo(it.groupValues[2], it.groupValues[3], it.groupValues[4], it.groupValues[5]) }
            ?: first(HALF) { clock(it.groupValues[2], "30", it.groupValues[3]) }
            ?: first(COLON) { clock(it.groupValues[2], it.groupValues[3], it.groupValues[4]) }
            ?: first(AM_PM) { match ->
                val digits = match.groupValues[2]
                if (digits.length <= 2) clock(digits, "", match.groupValues[3])
                else clock(digits.dropLast(2), digits.takeLast(2), match.groupValues[3])
            }
            ?: first(O_CLOCK) { clock(it.groupValues[2], "", "") }
            ?: first(if (onlyWhenWords) AT_HOUR_LOOSE else AT_HOUR) { match ->
                val digits = match.groupValues[2]
                if (digits.length <= 2 || !digits[0].isDigit()) clock(digits, "", "") else clock(digits.dropLast(2), digits.takeLast(2), "")
            }

        if (part == null && (date != null || time != null || repeat != null)) {
            part = PART.findAll(left).firstOrNull { match ->
                // "tomorrow night" and "in the evening" are times. "movie night" is not.
                match.groupValues[1].isNotBlank() || (match.range.first > 0 && used.getOrElse(match.range.first - 1) { false }) ||
                    left.substring(0, match.range.first).isBlank() || usedJustBefore(used, text, match.range.first)
            }?.let { match -> match.groupValues[2].lowercase().also { take(match) } }
        }
        time = time?.let { settle(it, part) }
        end = time?.let { end?.after(it) }
        return FoundWhen(date, time, end, part?.takeIf { time == null }, lead?.takeIf { date != null || time != null }, shift, repeat, tidy(left.toString(), text, used))
    }

    /** Every different day mentioned. */
    fun dates(text: String): Set<LocalDate> {
        val all = mutableSetOf<LocalDate>()
        var rest = text
        while (true) {
            val found = find(rest)
            all += found.date ?: return all
            if (found.rest == rest) return all
            rest = found.rest
        }
    }

    /**
     * "No dentist tomorrow, its now 1 week from now": tomorrow is the old day. This reads only the new one.
     * Null when nothing like that is said, or when the other day is about something else.
     */
    fun corrected(text: String): FoundWhen? {
        val clauses = text.split(CLAUSES).filter { it.isNotBlank() }
        val old = clauses.filter { DENIED.containsMatchIn(it) && find(it).date != null }
        if (old.isEmpty()) return null
        val new = find((clauses - old.toSet()).joinToString(", "))
        return new.takeIf { it.date != null && Matcher.naming(it.rest).isEmpty() }
    }

    private fun usedJustBefore(used: BooleanArray, text: String, at: Int): Boolean {
        var i = at - 1
        while (i >= 0 && text[i].isWhitespace()) i--
        return i >= 0 && used[i]
    }

    private fun settle(time: ClockTime, part: String?): ClockTime {
        if (time.sure || part == null || time.hour == 12) return time
        return when {
            part == "morning" -> time.copy(sure = true)
            part == "night" && time.hour < 5 -> time
            else -> time.copy(hour = time.hour + 12, sure = true)
        }
    }

    /** The start and end of "5am to 10am". Null when it's something else, like "10 to 6" (5:50) or "6 to 8 people". */
    private fun range(match: MatchResult, text: CharSequence, onlyWhenWords: Boolean): Pair<ClockTime, ClockTime>? {
        val (_, openerText, first, joiner, second) = match.destructured
        val opener = openerText.lowercase()
        if (joiner.equals("and", ignoreCase = true) && opener != "between") return null
        val certain = CLEARLY_TIME.containsMatchIn(second)
        if (!certain && (!NO_COUNT_AFTER.matchesAt(text, match.range.last + 1) || (opener != "from" && OTHER_WORD.matchesAt(text, match.range.last + 1)))) return null
        if (!certain && !CLEARLY_TIME.containsMatchIn(first) && opener !in setOf("from", "between", "at", "@") && !onlyWhenWords) return null
        val minutesTo = joiner.equals("to", ignoreCase = true) && first.lowercase() in setOf("5", "10", "20", "five", "ten") && opener !in setOf("from", "between")
        if (minutesTo && (!certain || opener in setOf("at", "@") || first == "20")) return null
        var start = point(first) ?: return null
        val end = point(second) ?: return null
        // "7-9pm" starts at 7 pm, but "11-2pm" doesn't say which 11.
        if (!start.sure && end.sure && start.minutes % HALF_DAY < end.minutes % HALF_DAY) start = start.copy(hour = start.hour % 12 + end.hour / 12 * 12, sure = true)
        return (start to end).takeIf { start != end }
    }

    /** One end of a range: "5am", "7:30", "half 5", "noon". */
    private fun point(text: String): ClockTime? {
        val words = text.lowercase()
        if (words == "noon" || words == "midday") return ClockTime(12, 0, true)
        if (words == "midnight") return ClockTime(0, 0, true)
        val (half, hour, joined, minutes, amPm) = POINT_PARTS.matchEntire(words)?.destructured ?: return null
        return clock(hour, if (half.isNotEmpty()) "30" else joined + minutes, amPm)
    }

    private fun clock(hourText: String, minuteText: String, amPm: String): ClockTime? {
        val hour = number(hourText)?.toInt() ?: return null
        val minute = minuteText.ifEmpty { "0" }.toInt()
        if (minute > 59) return null
        val half = amPm.lowercase().firstOrNull()
        return when {
            half != null -> if (hour in 1..12) ClockTime(hour % 12 + if (half == 'p') 12 else 0, minute, true) else null
            hour in 13..23 || hour == 0 || (hourText.length == 2 && hourText[0] == '0') -> ClockTime(hour, minute, true)
            hour in 1..12 -> ClockTime(hour, minute, false)
            else -> null
        }
    }

    private fun pastTo(amount: String, direction: String, hourText: String, amPm: String): ClockTime? {
        val minutes = when (amount.lowercase()) {
            "quarter", "a quarter" -> 15
            else -> number(amount.lowercase().removeSuffix("minutes").removeSuffix("mins").trim())?.toInt() ?: return null
        }
        if (minutes !in 1..59 || (number(hourText) ?: 0) > 12) return null
        val on = clock(hourText, "", amPm) ?: return null
        if (direction.lowercase() == "past") return on.copy(minute = minutes)
        val hour = if (on.sure) (on.hour + 23) % 24 else if (on.hour == 1) 12 else on.hour - 1
        return ClockTime(hour, 60 - minutes, on.sure)
    }

    private fun dayOfWeek(name: String) =
        DayOfWeek.entries.first { it.name.lowercase().startsWith(name.lowercase().take(3).replace("wen", "wed").replace("tus", "tue")) }

    private fun interval(words: String): Int = when (val text = words.trim().lowercase()) {
        "" -> 1
        "other", "second" -> 2
        else -> number(text)?.toInt()?.coerceAtLeast(1) ?: 1
    }

    private fun weekday(modifier: String, name: String): LocalDate? {
        val day = dayOfWeek(name)
        if (modifier.lowercase().trim() == "next") {
            return today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).with(TemporalAdjusters.nextOrSame(day))
        }
        return today.with(TemporalAdjusters.next(day))
    }

    private fun monthDay(dayText: String, monthText: String, yearText: String): LocalDate? {
        val month = MONTHS.indexOf(monthText.lowercase().take(3)) + 1
        return futureDate(dayText.toInt(), month, yearText)
    }

    private fun slashes(a: Int, b: Int, yearText: String): LocalDate? {
        val (day, month) = if ((dayFirst && b <= 12) || a > 12) a to b else b to a
        return futureDate(day, month, yearText)
    }

    private fun futureDate(day: Int, month: Int, yearText: String): LocalDate? = runCatching {
        if (yearText.isNotEmpty()) return@runCatching LocalDate.of(yearText.toInt().let { if (it < 100) it + 2000 else it }, month, day)
        LocalDate.of(today.year, month, day).let { if (it < today) it.plusYears(1) else it }
    }.getOrNull()

    private fun nth(day: Int): LocalDate? = (0L..3L).firstNotNullOfOrNull { ahead ->
        val month = today.plusMonths(ahead)
        if (day in 1..month.lengthOfMonth()) month.withDayOfMonth(day).takeIf { it >= today } else null
    }

    private fun shiftMinutes(amountText: String, unitText: String, directionText: String): Long? {
        val half = amountText.lowercase().startsWith("half")
        val amount = if (half) 1 else number(amountText) ?: return null
        val unit = when {
            unitText.lowercase().startsWith("m") -> 1L
            unitText.lowercase().startsWith("h") -> 60L
            unitText.lowercase().startsWith("d") -> 24 * 60L
            else -> 7 * 24 * 60L
        }
        val sign = if (directionText.lowercase() in setOf("earlier", "forward", "sooner")) -1 else 1
        return sign * amount * unit / if (half) 2 else 1
    }

    private fun tidy(left: String, original: String, used: BooleanArray): String {
        if (used.none { it }) return original.trim()
        // Negated bits were blanked only to stop them being read as dates. Put them back.
        val kept = StringBuilder(left)
        for (i in original.indices) if (!used[i]) kept[i] = original[i]
        return kept.toString()
            .replace(Regex("\\(\\s*\\)"), " ")
            .replace(Regex("\\s+"), " ").replace(Regex("\\s+([,.!?;:)])"), "$1").trim()
            .replace(DANGLING_END, "").replace(DANGLING_START, "")
            .trim(' ', ',', '.', ';', ':', '-')
    }

    companion object {
        private val ignore = RegexOption.IGNORE_CASE
        private const val NUM = "\\d{1,2}|an?|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|twenty"
        private const val HOUR = "\\d{1,2}|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve"
        private const val LEAD = "\\b(?:(by|before|until|till|til|after|around|about|on|for|at|from|to|this|@)\\s+)?"
        private const val AMPM = "(?:\\s*(a\\.?m\\b\\.?|p\\.?m\\b\\.?))"
        private const val DAY = "mon(?:day)?|tues?(?:day)?|wed(?:s|nesday|nsday)?|wensday|wednesday|thur?s?(?:day)?|fri(?:day)?|sat(?:urday|erday)?|sun(?:day)?"
        private const val LONG_DAY = "monday|tues?(?:day)?|weds|wednesday|wednsday|wensday|thur?s?(?:day)?|fri(?:day)?|saturday|saterday|sunday"
        private const val MONTH = "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?"
        private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
        private const val TOMORROW_WORD = "tomm?orr?ow|tomm?orr?o|tmrw|tmr|tmro|tomoz|2moro|2morrow"
        private const val UNIT = "min(?:ute)?s?|hours?|hrs?|days?|weeks?"
        /** "at 5 miles", "at 12 High Street": numbers that aren't times. */
        private const val NOT_A_COUNT = "(?![\\d:./%]|st\\b|nd\\b|rd\\b|th\\b|\\s*(?:%|x\\b|mins?\\b|minutes?\\b|hours?\\b|hrs?\\b|days?\\b|weeks?\\b|people\\b|quid\\b|pounds?\\b|miles?\\b|km\\b|years?\\b)|\\s+or\\s+\\d|\\s+\\w+\\s+(?:street|st|road|rd|lane|avenue|close)\\b)"

        /** "12 eggs" isn't 12 o'clock, but "12 on friday" is. */
        private const val AFTER_HOUR = "(?:now|not|instead|on|at|in|this|today|tonight|tomorrow|tmrw|please|pls|or|and|but|then|next|sharp|$DAY)\\b"

        private val LEADS = mapOf(
            "by" to "by", "before" to "before", "until" to "until", "till" to "until", "til" to "until",
            "after" to "after", "around" to "around", "about" to "around",
        )

        private val SHIFT_AFTER = Regex("()\\b(half an|$NUM)\\s*($UNIT)\\s+(later|earlier|back|forward|sooner)\\b", ignore)
        private val SHIFT_BEFORE = Regex("()\\b(back|forward|later|earlier)\\s+(?:by\\s+)?(half an|$NUM)\\s*($UNIT)\\b", ignore)
        private val IN_A_WHILE = Regex("()\\bin\\s+($NUM)\\s*(min(?:ute)?s?|hours?|hrs?|days?|weeks?|months?)(?:\\s+time)?\\b", ignore)
        private val FROM_NOW = Regex("()\\b($NUM)\\s*(day|week|month|year)s?\\s+(?:from\\s+(now|today|tonight|tomorrow|tmrw|tmr|$DAY)|away|time)\\b", ignore)
        private val CLAUSES = Regex("[,;.]\\s+|\\s+(?=(?:but|its|it['’]s|it\\s+is|instead|doing|moved)\\b)", ignore)
        private val DENIED = Regex("\\b(?:no|not|isnt|isn['’]t|aint|ain['’]t|cant|can['’]t|cannot|wont|won['’]t)\\b", ignore)
        private val EVERY_DAYS = Regex("()\\b(?:every|each)\\s+((?:other|second|two|three|\\d)\\s+)?((?:$DAY)s?(?:(?:\\s*,\\s*|\\s*&\\s*|\\s+and\\s+)(?:$DAY)s?)*)\\b", ignore)
        private val EVERY_UNIT = Regex("()\\b(?:every|each)\\s+(?:single\\s+)?((?:other|second|two|three|four|five|six|\\d{1,2})\\s+)?(day|week|month|year|morning|afternoon|evening|night)s?\\b", ignore)
        private val YEARLY = Regex("()\\b(?:yearly|annually)\\b", ignore)
        private val FOR_THE_NEXT = Regex("()\\bfor\\s+(?:the\\s+)?(?:next\\s+)?($NUM)\\s+(day|week|month|year)s?\\b", ignore)
        private val THIS_DAY = Regex("()\\b(?:on\\s+)?this\\s+(?:day|date)\\b", ignore)
        private val DAY_AFTER_TOMORROW = Regex("$LEAD(?:the\\s+)?day\\s+after\\s+(?:$TOMORROW_WORD)\\b", ignore)
        private val TOMORROW = Regex("$LEAD(?:$TOMORROW_WORD)(?:['’]?s)?\\b", ignore)
        private val TONIGHT = Regex("$LEAD(?:later\\s+)?(?:tonight|tonite|2nite)(?:['’]?s)?\\b", ignore)
        private val TODAY = Regex("$LEAD(?:later\\s+)?(?:today|2day)(?:['’]?s)?\\b", ignore)
        private val THIS_PART = Regex("()\\bthis\\s+(morning|afternoon|evening)\\b", ignore)
        private val WEEKDAY = Regex("$LEAD((?:next|this|coming)\\s+)?($LONG_DAY|(?<=\\b(?:on|by|this|next|before|until|til|for|to)\\s)(?:mon|wed|sat|sun)|(?<!\\b(?:the|in)\\s)(?:mon|wed|sat|sun)(?=\\s*(?:$|[,.]|at\\b|\\d|morning\\b|afternoon\\b|evening\\b|night\\b)))(?:['’]?s)?\\b", ignore)
        private val WEEKDAY_LOOSE = Regex("$LEAD((?:next|this|coming)\\s+)?($DAY)(?:['’]?s)?\\b", ignore)
        private val DAY_MONTH = Regex("$LEAD(?:the\\s+)?(\\d{1,2})(?:st|nd|rd|th)?\\s+(?:of\\s+)?($MONTH)\\b(?:\\s+(20\\d\\d))?", ignore)
        private val MONTH_DAY = Regex("$LEAD\\b($MONTH)\\s+(?:the\\s+)?(\\d{1,2})(?:st|nd|rd|th)?\\b(?![:.]\\d)(?:,?\\s+(20\\d\\d))?", ignore)
        private val SLASHES = Regex("$LEAD(\\d{1,2})/(\\d{1,2})(?:/(\\d{2}|\\d{4}))?(?![/\\d])", ignore)
        private val THE_NTH = Regex("$LEAD(?:the\\s+)?(\\d{1,2})(?:st|nd|rd|th)\\b(?!\\s+(?:birthday|time|place|grade|year|floor|street|edition|period))", ignore)

        private val WEEKDAY_NTH = Regex("$LEAD(?:$DAY)\\s+(?:the\\s+)?(\\d{1,2})(?:st|nd|rd|th)\\b", ignore)
        private const val POINT = "noon|midday|midnight|(?:half\\s+(?:past\\s+)?)?(?:$HOUR)(?:[:.]\\d{2})?(?:\\s*(?:a\\.?m\\b\\.?|p\\.?m\\b\\.?))?|\\d{3,4}\\s*(?:a\\.?m\\b\\.?|p\\.?m\\b\\.?)"
        private val POINT_PARTS = Regex("(half\\s+(?:past\\s+)?)?($HOUR)(?:(\\d{2})(?=\\s*[ap])|[:.](\\d{2}))?$AMPM?", ignore)
        private val RANGE = Regex(
            "()(?:\\b(from|between|at|on|for|@)\\s+)?(?<![\\d:.£$/-])(?<!\\bpast\\s)(?<!\\bto\\s)\\b($POINT)\\s*(-|–|—|\\b(?:to|till|til|until|and)\\b)\\s*\\b($POINT)(?![\\w:%/-]|\\.\\d)",
            ignore,
        )
        private val CLEARLY_TIME = Regex("\\d\\s*[ap]\\.?m|[a-z]\\s+[ap]\\.?m\\b|[:.]\\d|noon|mid|half", ignore)
        private val NO_COUNT_AFTER = Regex(NOT_A_COUNT, ignore)
        private val OTHER_WORD = Regex("\\s+(?!$AFTER_HOUR)\\p{L}", ignore)
        private val MOVED = Regex("\\b(?:mov|chang|switch|swap|push|resched|postpon|delay|rearrang|gone|went)\\w*(?:\\s+(?:it|that|this|back|forward))*\\s*$", ignore)

        private val NOON = Regex("$LEAD(?:12\\s+)?(?:noon|midday)\\b", ignore)
        private val MIDNIGHT = Regex("$LEAD(?:12\\s+)?midnight\\b", ignore)
        private val PAST_TO = Regex("$LEAD(a quarter|quarter|(?:5|10|20|25|five|ten|twenty)|\\d{1,2}\\s*min(?:ute)?s)\\s+(past|to)\\s+($HOUR)(?:$AMPM|\\b)", ignore)
        private val HALF = Regex("$LEAD\\bhalf\\s+(?:past\\s+)?($HOUR)(?:$AMPM|\\b)(?!\\s*(?:hours?|days?|price))", ignore)
        private val COLON = Regex("$LEAD(?<![\\d:£$.])(\\d{1,2})[:.](\\d{2})(?![\\d%])$AMPM?", ignore)
        private val AM_PM = Regex("$LEAD(?<![\\d:.£$])(\\d{1,4})$AMPM", ignore)
        private val O_CLOCK = Regex("$LEAD($HOUR)\\s*(?:o['’]?\\s?clock|ish)\\b", ignore)
        private val AT_HOUR = Regex("(?<!\\blook\\s)(?<!\\blooking\\s)\\b(at|@|by|before|until|till|til|after|from|around)\\s+($HOUR|(?:[01]\\d|2[0-3])[0-5]\\d)\\b$NOT_A_COUNT", ignore)
        private val AT_HOUR_LOOSE = Regex("$LEAD(?<![\\d:.£$])(?<!\\bor\\s)\\b(\\d{3,4}|$HOUR)\\b$NOT_A_COUNT(?!\\s+(?!$AFTER_HOUR)\\p{L})", ignore)
        private val PART = Regex("\\b((?:in\\s+the|at|this)\\s+)?(morning|afternoon|evening|night)\\b", ignore)

        /** "last Friday" is over, so it isn't a date to be reminded of. */
        private val REPEATS_OR_PAST = Regex("\\b(?:every|each|last|past|most)\\s+$", ignore)
        /** "not 5", "instead of Friday": the time that is wrong. */
        private val NEGATED = Regex(
            "\\b(?:not|instead\\s+of|rather\\s+than)\\s+(?:at\\s+|on\\s+)?" +
                "(?:$TOMORROW_WORD|tonight|today|(?:$DAY)\\b|half\\s+(?:past\\s+)?(?:$HOUR)\\b|\\d{1,2}(?:[:.]\\d{2})?$AMPM?\\b)",
            ignore,
        )
        private val DANGLING_END = Regex("(?:[\\s,]+(?:is|are|was|at|on|for|by|and|to|due|its|it's|from|the|but|in))+$", ignore)
        private val DANGLING_START = Regex("^(?:(?:at|on|by|and|to|from|is|its|it's|but)[\\s,]+)+", ignore)

        private val WORDS = (
            "zero one two three four five six seven eight nine ten eleven twelve".split(" ").withIndex()
                .associate { (value, word) -> word to value.toLong() } + mapOf("a" to 1L, "an" to 1L, "twenty" to 20L)
            )

        private fun number(text: String): Long? = text.trim().lowercase().let { it.toLongOrNull() ?: WORDS[it] }
    }
}

private const val HALF_DAY = 12 * 60
private val ClockTime.minutes get() = hour * 60 + minute

private fun ClockTime.plus(more: Long): ClockTime {
    if (sure) return Math.floorMod(minutes + more, 2L * HALF_DAY).toInt().let { ClockTime(it / 60, it % 60, true) }
    return Math.floorMod(minutes + more, HALF_DAY.toLong()).toInt().let { ClockTime(if (it / 60 == 0) 12 else it / 60, it % 60, false) }
}

/** An end time nobody said am or pm for is the first one after the [start]. */
fun ClockTime.after(start: ClockTime): ClockTime {
    if (sure || !start.sure) return this
    val early = ClockTime(hour % 12, minute, true)
    return if (Math.floorMod(early.minutes - start.minutes, 2 * HALF_DAY).let { it in 1..HALF_DAY }) early else early.copy(hour = early.hour + 12)
}

/** Starts at [start] instead. Something from 5 to 7 that moves to 6 is still two hours long. */
fun Item.startingAt(start: ClockTime): Item {
    val old = time
    val finish = end
    if (old == null || finish == null || old.sure != finish.sure) return copy(time = start, end = finish?.after(start), part = null)
    val length = Math.floorMod(finish.minutes - old.minutes, if (old.sure) 2 * HALF_DAY else HALF_DAY)
    return copy(time = start, end = start.plus(length.toLong()), part = null)
}

/** Someone tapped am or pm. */
fun Item.sure(pm: Boolean): Item {
    val start = time?.let { ClockTime(it.hour % 12 + if (pm) 12 else 0, it.minute, true) } ?: return this
    return copy(time = start, end = end?.after(start))
}

/** Applies a "make it 7" style change to a saved time, keeping am or pm if the saved time had it. */
fun ClockTime.following(old: ClockTime?): ClockTime {
    if (sure || old == null || !old.sure) return this
    fun gap(hour: Int) = kotlin.math.abs((hour * 60 + minute) - (old.hour * 60 + old.minute))
    val closest = listOf(hour % 12, hour % 12 + 12).minBy(::gap)
    return if (gap(closest) <= 4 * 60) ClockTime(closest, minute, true) else this
}

/** "an hour later" for an item. Null when the item has nothing to move. */
fun Item.shifted(minutes: Long): Item? {
    val old = time
    if (minutes % (24 * 60) == 0L) return date?.let { copy(date = it.plusDays(minutes / (24 * 60))) }
    if (old == null) return null
    if (!old.sure) {
        return startingAt(old.plus(minutes))
    }
    val start = LocalDateTime.of(date ?: LocalDate.EPOCH, LocalTime.of(old.hour, old.minute))
    val moved = start.plus(minutes, ChronoUnit.MINUTES)
    return startingAt(ClockTime(moved.hour, moved.minute, true)).copy(date = date?.let { moved.toLocalDate() })
}
