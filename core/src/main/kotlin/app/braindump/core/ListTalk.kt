package app.braindump.core

import java.time.LocalDate

/**
 * Notices when the person is talking about which list something is in, not about the thing itself: "Ella isn't family",
 * "move judo to Clubs". Plain code, no AI. It needs a saved thing and a list to be named, so normal dumps pass straight through.
 */
class ListTalk(private val dumpNumber: Long, private val today: LocalDate, private val parser: WhenParser) {
    /** [rest] is what's left for the AI. [covered] was dealt with here. [reasons] ("because he's a cartoon") weren't saved. */
    class Result(val items: List<Item>, val changes: List<Change>, val rest: String, val covered: List<String>, val reasons: List<String>)

    private var items = emptyList<Item>()
    private val changes = mutableListOf<Change>()

    fun read(note: String, saved: List<Item>): Result {
        items = saved
        val marks = breaks.findAll(note).toList()
        val clauses = (listOf(0) + marks.map { it.range.last + 1 }).zip(marks.map { it.range.first } + note.length) { from, to -> from until to }
        fun words(range: IntRange) = note.substring(range).trim()

        val covered = mutableListOf<String>()
        val reasons = mutableListOf<String>()
        val left = mutableListOf<IntRange>()
        var i = 0
        var justRead = false
        while (i < clauses.size) {
            val clause = words(clauses[i])
            if (clause.isEmpty()) {
                i++
                continue
            }
            // As much as possible goes together: "Ella isn't family, she's a friend".
            val last = (minOf(i + MAX_CLAUSES, clauses.size) - 1 downTo i).firstOrNull { last ->
                val whole = plain(note.substring(clauses[i].first, clauses[last].last + 1))
                val apart = (i..last).map { plain(words(clauses[it])) }.filter { it.isNotEmpty() }.joinToString(" , ")
                // "Because he's a cartoon" is a reason, not a list called Cartoon.
                val gives = marks.subList(i, last).any { it.value.trim().matches(because) }
                // "It" could be something from earlier in this dump, unless nothing else was said yet.
                understand(whole, left.isEmpty()) || (last > i && !gives && understand(apart, left.isEmpty()))
            }
            if (last != null) {
                covered += note.substring(clauses[i].first, clauses[last].last + 1)
                i = last + 1
                justRead = true
                continue
            }
            val explains = marks.getOrNull(i - 1)?.value?.trim().orEmpty().matches(because) || startsWithIt.containsMatchIn(plain(clause))
            if (justRead && explains && parser.find(clause).isEmpty) {
                reasons += clause
            } else {
                // Neighbours stay together, exactly as written.
                if (left.isEmpty() || justRead) left += clauses[i] else left[left.lastIndex] = left.last().first..clauses[i].last
                justRead = false
            }
            i++
        }
        if (covered.isEmpty()) return Result(saved, emptyList(), note, emptyList(), emptyList())
        return Result(items, changes, left.joinToString(". ") { words(it) }, covered, reasons)
    }

    /** Does what [text] says about lists. False if it doesn't say anything about lists, and then nothing changes. */
    private fun understand(text: String, itIsLatest: Boolean): Boolean {
        for (pattern in notHere) {
            val match = pattern.matchEntire(text) ?: continue
            val from = match.group("from")
            if (match.group("place") != null && match.group("word") == null) continue
            val to = match.group("to")?.takeUnless { it.matches(somewhereElse) }?.let { newName(it) ?: return false }
            // "He's a friend" names a list. "He's annoying" doesn't, unless there is one.
            if (to != null && match.group("who") != null && match.group("art") == null && items.none { it.list == to }) return false
            val about = about(match.group("x").orEmpty(), itIsLatest)
            val inIt = about.filter { from == null || sameList(it.list, from) }.filter { it.list != null }
            if (inIt.isNotEmpty() && (from != null || inIt.size == 1)) {
                inIt.forEach { move(it, to) }
                return true
            }
            // Said twice. It has already been taken out.
            val out = about.filter { item -> from != null && item.notLists.any { sameList(it, from) } }
            if (out.isNotEmpty()) {
                out.forEach { if (to == null) changes += Change(ChangeKind.ALREADY_SAVED, it, it) else move(it, to) }
                return true
            }
        }
        for (pattern in goesThere) {
            val match = pattern.matchEntire(text) ?: continue
            val typed = match.group("to")!!
            val saysList = match.group("word") != null
            val known = items.mapNotNull { it.list }.find { sameList(it, typed) }
            val to = known ?: if (saysList) newName(typed) ?: continue else continue
            val x = match.group("x").orEmpty()
            val about = about(x, itIsLatest)
            val exact = about.filter { covers(naming(x), naming(it.text)) }
            // "Put eggs on the shopping list" isn't about "Boil eggs".
            // "Josh should be in school" is about the real school.
            if (match.group("should") != null && !saysList) continue
            if (match.group("put") != null && exact.isEmpty() && !(saysList && match.group("on") == null)) continue
            val item = exact.singleOrNull() ?: about.singleOrNull() ?: continue
            if (item.list == to) changes += Change(ChangeKind.ALREADY_SAVED, item, item) else move(item, to)
            return true
        }
        return false
    }

    /** Every saved thing [words] could be about. They must name nothing that isn't in it. */
    private fun about(words: String, itIsLatest: Boolean): List<Item> {
        val open = items.filterNot { it.done }
        val names = naming(words)
        if (names.isEmpty()) {
            if (!itIsLatest || !words.matches(it)) return emptyList()
            val newest = open.maxOfOrNull { it.changedAt }
            return open.filter { it.changedAt == newest }
        }
        val days = parser.dates(words)
        return open.filter { item -> covers(naming(item.text), names) && (days.isEmpty() || item.date in days) }
    }

    /** Without a [to], the AI picks a new list afterwards. */
    private fun move(item: Item, to: String?) {
        val after = item.copy(
            list = to, changedAt = dumpNumber,
            notLists = if (to == null) item.notLists + item.list!! else item.notLists.filterNot { sameList(it, to) }.toSet(),
        )
        items = items.map { if (it.id == item.id) after else it }
        changes += Change(ChangeKind.UPDATED, item, after)
    }

    /** The list the person named, spelled like the one that's already there. Null if it can't be a list's name. */
    private fun newName(typed: String): String? {
        items.mapNotNull { it.list }.find { sameList(it, typed) }?.let { return it }
        val fits = typed.length <= Filer.MAX_NAME && typed.split(" ").size <= 3 && ',' !in typed && typed.any(Char::isLetter)
        return typed.takeIf { fits && parser.find(it).isEmpty && !Matcher.saysCancelled(it) && !Matcher.saysChanged(it) }?.replaceFirstChar(Char::uppercase)
    }

    private fun naming(words: String) = Matcher.naming(words)
    private fun covers(all: List<String>, some: List<String>) = some.isNotEmpty() && some.all { word -> all.any { Matcher.sameWord(it, word) } }
    private fun MatchResult.group(name: String) = try {
        groups[name]?.value?.trim()?.ifEmpty { null }
    } catch (_: IllegalArgumentException) {
        null // This pattern doesn't have it.
    }

    companion object {
        private const val MAX_CLAUSES = 3
        private val breaks = Regex(
            "[.!?;,\\n]+(?!\\d)|\\b(?:and|but|also|plus|then|because|cos|coz|cuz)\\b|(?<=\\s)(?=(?:it|he|she|they)['’]?(?:s|re)\\s)",
            RegexOption.IGNORE_CASE,
        )
        private val because = Regex("because|cos|coz|cuz", RegexOption.IGNORE_CASE)
        private val startsWithIt = Regex("^(?:its|hes|shes|theyre)\\b", RegexOption.IGNORE_CASE)
        private val it = Regex("(?:(?:no|nah|wait|oh|actually|and|but)\\s+)*(?:it|its|that|thats|this|they|theyre|he|hes|she|shes|(?:that|this)\\s+one)", RegexOption.IGNORE_CASE)
        private val somewhereElse = Regex("(?:something|somewhere|anything)(?:\\s+else)?|another(?:\\s+one)?|(?:different|new|other|better)(?:\\s+one)?", RegexOption.IGNORE_CASE)

        private const val ART = "(?:(?:my|our|the|a|an|any)\\s+)?"
        private const val WORD = "(?:\\s+(?<word>list|section|category|group))?"
        private const val END = "(?:\\s+(?:any\\s?more|tho|though|lol|haha|btw|pls|please|thanks|instead|now))*"
        private const val TO = "(?<to>[^,]+?)"
        /** "..., she's a friend", "..., put it in Clubs" */
        private const val THEN = "(?:(?:\\s+,)?\\s+(?:(?:and|but|so)\\s+)?(?:(?:its|it\\s+is|(?<who>hes|shes|theyre))(?:\\s+(?:more\\s+like|in|for))?|(?:it\\s+)?should\\s+be(?:\\s+(?:in|under))?|(?:put|move|change|make|call)\\s+(?:it|that|them)(?:\\s+(?:in|into|to|under))?)\\s+(?:(?<art>my|our|the|a|an|any)\\s+)?$TO(?:\\s+list)?$END)?"
        private const val NOT = "(?:isnt|is\\s+not|aint|arent|are\\s+not|wasnt|not)(?:\\s+(?:really|actually|even|part\\s+of|one\\s+of|about|like|anything\\s+to\\s+do\\s+with|to\\s+do\\s+with|(?<place>in|on|under)))*"
        private const val SHOULDNT = "(?:shouldnt|should\\s+not|doesnt|does\\s+not|dont|do\\s+not)\\s+(?:be|go|belong|count|fit|have\\s+anything\\s+to\\s+do)(?:\\s+(?:in|on|under|with|as))?|has\\s+nothing\\s+to\\s+do\\s+with"

        private fun pattern(text: String) = Regex("(?:(?:pls|please|hey|ok|no|also)\\s+)*$text", RegexOption.IGNORE_CASE)

        /** Something is in the wrong list. "from" is that list, and "to" is where it should go, if they said. */
        private val notHere = listOf(
            pattern("(?<x>.+?)\\s+(?:$NOT|$SHOULDNT)\\s+$ART(?<from>[^,]+?)$WORD$END$THEN"),
            pattern("(?:dont|do\\s+not|stop)\\s+(?:put(?:ting)?|have|having)\\s+(?<x>.+?)\\s+(?:in|on|under|as|with)\\s+$ART(?<from>[^,]+?)$WORD$END$THEN"),
            pattern("(?:take|get|move|pull)\\s+(?<x>.+?)\\s+out\\s+of\\s+$ART(?<from>[^,]+?)$WORD(?:(?:\\s+and\\s+put\\s+it)?\\s+(?:in|into|to|under)\\s+$ART$TO(?:\\s+list)?)?$END"),
            pattern("(?:move|change|switch|swap)\\s+(?:the\\s+list\\s+(?:of|for)\\s+)?(?<x>.+?)\\s+(?:list\\s+)?from\\s+$ART(?<from>[^,]+?)$WORD\\s+(?:to|into)\\s+$ART$TO(?:\\s+list)?$END"),
            pattern("change\\s+the\\s+list\\s+(?:of|for)\\s+(?<x>[^,]+?)(?:\\s+to\\s+$ART$TO(?:\\s+list)?)?$END"),
            pattern("change\\s+(?<x>[^,]+?)\\s+list(?:\\s+to\\s+$ART$TO(?:\\s+list)?)?$END"),
            pattern("(?<x>[^,]+?)(?:\\s+(?:is|are))?\\s+in\\s+the\\s+wrong\\s+(?:list|one|place|section)$END$THEN"),
            pattern("wrong\\s+list\\s+for\\s+(?<x>[^,]+?)$END$THEN"),
        )

        /** Something should go in a list. Without the word "list", the list must already be there. */
        private val goesThere = listOf(
            pattern("(?:move|change|switch|swap)\\s+(?<x>[^,]+?)\\s+(?:to|into|in|under)\\s+$ART$TO$WORD$END"),
            pattern("(?<put>put)\\s+(?<x>[^,]+?)\\s+(?:in|into|under|(?<on>on))\\s+$ART$TO$WORD$END"),
            pattern("(?<x>[^,]+?)\\s+(?:belongs?|(?<should>should|needs\\s+to|is\\s+meant\\s+to|is\\s+supposed\\s+to)\\s+(?:be|go))\\s+(?:in|on|under|with)\\s+$ART$TO$WORD$END"),
        )

        /** "Isn't" becomes "isnt", so the patterns only need one spelling. */
        private fun plain(text: String) = text.replace(Regex("(?<=\\p{L})['’`](?=\\p{L})"), "").replace(Regex("[.!?;:\"“”(),]+(?!\\d)|\\s+"), " ").replace(Regex("\\s+"), " ").trim()

        /** Small typos and endings don't matter: "fsmily" is Family. */
        fun sameList(a: String?, b: String): Boolean {
            if (a == null) return false
            if (a.equals(b, ignoreCase = true) || Matcher.sameThing(a, b)) return true
            val x = NoteWords.tokens(a)
            val y = NoteWords.tokens(b)
            return x.isNotEmpty() && x.size == y.size && x.indices.all { Matcher.sameWord(x[it], y[it]) }
        }
    }
}
