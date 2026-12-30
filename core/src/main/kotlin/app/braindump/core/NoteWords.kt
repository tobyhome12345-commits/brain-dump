package app.braindump.core

import kotlin.math.abs

/**
 * The words of a ramble, used to catch the AI making things up.
 * Tidying is fine (fixed typos, "calling" -> "call"); new numbers, dates, names or details are not.
 */
class NoteWords(notes: String) {
    private val words = tokens(notes).toSet()
    private val numbers = words.mapNotNull { numberValue(it) }.toSet()

    fun notFrom(item: String): List<String> = tokens(item).filterNot { isKnown(it) }.distinct()

    private fun isKnown(word: String): Boolean {
        if (word in words) return true
        numberValue(word)?.let { return it in numbers }
        if (word.any { it.isDigit() }) return false
        if (word in glue) return true
        shorthand[word]?.let { short -> if (short.any { it in words }) return true }
        // Days, months and "today"-style words change the meaning, so typos must be very close.
        if (word in timeWords) return words.any { it !in timeWords && it.length >= 4 && editDistance(it, word) <= 2 }
        return words.any { similar(it, word) }
    }

    private fun similar(a: String, b: String): Boolean {
        if (numberValue(a) != null || a in timeWords) return false
        val shorter = minOf(a.length, b.length)
        if (shorter < 3) return false
        val shared = a.commonPrefixWith(b).length
        // Same word with a different ending: call/calling, paint/painted, idea/ideas.
        if (shared >= 3 && shared >= shorter - 1 && abs(a.length - b.length) <= 4) return true
        val allowed = if (shorter >= 7) 2 else if (shorter >= 4) 1 else 0
        return abs(a.length - b.length) <= allowed && editDistance(a, b) <= allowed
    }

    companion object {
        private val splitter = Regex("[^\\p{L}\\p{N}]+")

        fun tokens(text: String): List<String> =
            text.lowercase()
                .replace(Regex("(?<=\\p{L})['’](?=\\p{L})"), "")
                // "3pm" and "3 pm" are the same thing.
                .replace(Regex("(?<=\\d)(?=\\p{L})"), " ")
                .split(splitter)
                .filter { it.isNotEmpty() }

        /** Grammar words that carry no facts, so the AI may use them to tidy a sentence. */
        private val glue = (
            "a an the to of for and or in on at by with from about into is are was be been it its " +
                "this that my me i im you your do get have has need should"
            ).split(" ").toSet()

        private val timeWords = (
            "monday tuesday wednesday thursday friday saturday sunday january february march april may june july " +
                "august september october november december today tomorrow tonight yesterday morning afternoon " +
                "evening night noon midday midnight week weekend month year daily weekly monthly am pm oclock"
            ).split(" ").toSet()

        private val shorthand = mapOf(
            "monday" to listOf("mon"), "tuesday" to listOf("tue", "tues"), "wednesday" to listOf("wed", "weds"),
            "thursday" to listOf("thu", "thur", "thurs"), "friday" to listOf("fri"), "saturday" to listOf("sat"),
            "sunday" to listOf("sun"), "january" to listOf("jan"), "february" to listOf("feb"),
            "august" to listOf("aug"), "september" to listOf("sep", "sept"), "october" to listOf("oct"),
            "november" to listOf("nov"), "december" to listOf("dec"),
            "tomorrow" to listOf("tmrw", "tmr", "tmro", "tomoz", "2moro", "2morrow"), "tonight" to listOf("tonite"),
            "because" to listOf("cos", "cuz", "bc"), "homework" to listOf("hw"), "birthday" to listOf("bday"),
            "please" to listOf("pls", "plz"), "people" to listOf("ppl"), "with" to listOf("w"),
            "something" to listOf("smth", "sth"), "before" to listOf("b4"), "though" to listOf("tho"),
            "going" to listOf("gonna"), "want" to listOf("wanna"), "message" to listOf("msg"),
            "text" to listOf("txt"), "minutes" to listOf("mins", "min"), "hours" to listOf("hrs", "hr"),
        )

        private val numberWords = (
            "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen " +
                "sixteen seventeen eighteen nineteen twenty"
            ).split(" ").withIndex().associate { (value, word) -> word to value.toLong() } +
            mapOf("thirty" to 30L, "forty" to 40L, "fifty" to 50L, "sixty" to 60L, "ninety" to 90L, "hundred" to 100L)

        fun isTimeWord(word: String) = word in timeWords || shorthand.any { (full, short) -> full in timeWords && word in short } ||
            word in dayTypos

        private val dayTypos = "tomorow tommorow tommorrow tomorro tmro 2morrow 2day 2nite wednsday wensday saterday half quarter past".split(" ").toSet()

        private fun numberValue(word: String): Long? = word.toLongOrNull() ?: numberWords[word]

        internal fun editDistance(a: String, b: String): Int {
            var previous = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val current = IntArray(b.length + 1)
                current[0] = i
                for (j in 1..b.length) {
                    val swap = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
                    current[j] = minOf(swap, previous[j] + 1, current[j - 1] + 1)
                }
                previous = current
            }
            return previous[b.length]
        }
    }
}
