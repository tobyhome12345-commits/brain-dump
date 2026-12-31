package app.braindump.core

import java.time.LocalDate

/** Works out which saved items a dump could be about. Plain code, no AI. */
object Matcher {
    const val MAX_CANDIDATES = 8
    private const val MAX_RELATED = 5

    private val filler = (
        "a an the to of for and or in on at by with from about into is are was were be been it its this that these those my me i im ive " +
            "you your we were our us he she they them his her their do does did done have has had need needs want wants gotta got get gets " +
            "getting go goes going until till til gonna um uh er ok okay so oh yeah yep lol haha hmm like just really kinda maybe perhaps also but then if what " +
            "how please pls thanks remember forget dont don't remind reminder idea thing stuff every each yearly annually will would could should can there as up out " +
            "there's theres bit some any all too both w hey right well yes"
        ).split(" ").toSet()

    /** Words that only say something changed. "Moved to tomorrow" is made of nothing else. */
    private val changing = (
        "moved move moves moving changed change changes changing switch switched switching swap swapped instead actually now reschedule " +
            "rescheduled rearranged rearrange postponed postpone delayed delay pushed push pushing back forward cancelled canceled cancel " +
            "cancelling off called no not nope nah never nvm mind cant cannot wont isnt aint wait sorry make making same " +
            "earlier later sooner anymore longer happening bother scrap skip drop dropped delete remove ditch doing keep correction " +
            "meant mean update updated new date time day hour hours minutes mins days weeks months years half"
        ).split(" ").toSet()

    /** Too common to tell two things apart: "vet" and "vet appointment" are the same thing. */
    private val common = (
        "appointment appt appointments visit meeting meet session class lesson trip event booking plan plans party practice club " +
            "buy get take make call ring do finish start book go pick bring see send collect order clean sort tidy bit one"
        ).split(" ").toSet()

    private val swapWords = Regex("\\b(?:not|instead|rather)\\b", RegexOption.IGNORE_CASE)

    private val moveWords = Regex(
        "\\b(?:moved?|moving|resched\\w*|rearrang\\w*|postpon\\w*|delay\\w*|push(?:ed|ing)?|chang(?:ed?|ing)|switch(?:ed)?|swap(?:ped)?|instead|" +
            "now|earlier|later(?!\\s+(?:today|tonight|on|this))|actually|make\\s+(?:it|that)|not\\s+\\d)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val movesOnly = Regex(
        "\\b(?:moved?|moving|resched\\w*|rearrang\\w*|postpon\\w*|delay\\w*|push(?:ed|ing)?|chang(?:ed?|ing)|switch(?:ed)?|swap(?:ped)?|instead)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val cancelWords = Regex(
        "\\bcancel\\w*|\\bcall(?:ed|ing)?\\s+(?:it\\s+)?off\\b|\\bscrap\\w*|\\bnever\\s?mind\\b|\\bnvm\\b|\\bditch\\w*" +
            "|\\bdelete\\w*|\\bremove\\w*|(?<!\\bdont\\s)(?<!\\bdon['’]t\\s)(?<!\\bnot\\s)(?<!\\bnever\\s)\\bforget\\s+(?!to\\b)|\\bno\\s+longer\\b|\\banymore\\b|\\bany\\s+more\\b|\\bdrop\\s+the\\b(?!.*\\boff\\b)" +
            "|\\b(?:isn['’]?t|aint|ain't|not|aren['’]?t|wont|won['’]?t\\s+be)\\s+(?:happening|going\\s+ahead|on\\b(?!\\s+\\w))" +
            "|\\b(?:don['’]?t|do\\s+not|doesn['’]?t|no)\\s+(?:need|have\\s+to|bother|want)\\b|\\bnot\\s+(?:doing|going\\s+to|bothering|needed)\\b|^\\s*no\\s+(?!.*\\b(?:left|more)\\b)(?!wait|its|it|not|we|im|i|the|make|actually|sorry)\\w",
        RegexOption.IGNORE_CASE,
    )

    /** "party is off", but not "get off the bus" or "turn the lights off". */
    private val isOff = Regex("\\w+['’]?s\\s+(?:now\\s+)?off\\b|\\b(?:are|been|all)\\s+off\\b", RegexOption.IGNORE_CASE)
    private val otherOff = Regex("\\b(?:turn|switch|drop|take|get|set|pay|send|cut|wash|wipe|show|finish|day|hand|clean)\\w*\\b", RegexOption.IGNORE_CASE)
    private val keepIt = Regex("\\b(?:dont|don['’]t|do\\s+not|not|never)\\s+(?:cancel|delete|remove|scrap|ditch|drop)", RegexOption.IGNORE_CASE)

    fun saysCancelled(words: String): Boolean {
        if (movesOnly.containsMatchIn(words) || keepIt.containsMatchIn(words)) return false
        return cancelWords.containsMatchIn(words) || (isOff.containsMatchIn(words) && !otherOff.containsMatchIn(words))
    }
    fun saysMoved(words: String) = movesOnly.containsMatchIn(words)
    fun saysChanged(words: String) = moveWords.containsMatchIn(words)

    /** The words that name a thing, without grammar, dates, or words that only say something changed. */
    fun naming(text: String): List<String> =
        NoteWords.tokens(text).filter { it !in filler && it !in changing && !NoteWords.isTimeWord(it) && it.none(Char::isDigit) }.distinct()

    /** True when two words are the same word: endings and small typos don't matter. */
    fun sameWord(a: String, b: String): Boolean {
        if (a == b) return true
        val x = stem(a)
        val y = stem(b)
        if (x == y) return true
        if (a.any(Char::isDigit) || b.any(Char::isDigit) || a[0] != b[0]) return false
        val shorter = minOf(x.length, y.length)
        val typos = if (shorter >= 8) 2 else if (shorter >= 5) 1 else 0
        return (typos > 0 && NoteWords.editDistance(x, y) <= typos) || (minOf(a.length, b.length) >= 6 && NoteWords.editDistance(a, b) <= 1)
    }

    private fun stem(word: String): String {
        for (ending in listOf("ing", "ies", "ed", "es", "s")) {
            if (word.endsWith(ending) && word.length - ending.length >= 3) return word.removeSuffix(ending)
        }
        return word
    }

    /** True when both name exactly the same thing. Word order and endings don't matter, but a different word does. */
    fun sameThing(a: String, b: String): Boolean {
        val x = exact(a)
        val y = exact(b)
        return x.isNotEmpty() && x == y
    }

    private val articles = setOf("a", "an", "the", "my", "some", "i", "need", "to", "gotta", "got", "is")
    private fun exact(text: String) = NoteWords.tokens(text).filter { it !in articles }.map(::stem).toSet()

    private val leadIn = Regex(
        "^(?:(?:um+|oh|ok|so|and|also|plus)\\s+)*(?:i\\s+)?(?:(?:really\\s+)?(?:need|have|got|want)\\s+to|gotta|should|must|remember\\s+to|(?:dont|don['’]t)\\s+forget\\s+to)\\s+(?=\\w)",
        RegexOption.IGNORE_CASE,
    )
    private val amount = Regex("(?<![\\d:.£$])\\b(\\d{1,4})\\s+(\\p{L}+)")

    /** "i need to find my sticks" -> "find my sticks" */
    fun withoutLeadIn(words: String) = words.replace(leadIn, "")

    private val waitNo = Regex("^(?:(?:um+|oh|ok|wait|no|not|nah|nope|actually|sorry|so|theres|there['’]s)\\b[\\s,]*)+", RegexOption.IGNORE_CASE)

    /** "Wait no dentist" is about "dentist". */
    fun withoutWaitNo(words: String) = words.trim().replace(waitNo, "")

    /** Copies "12 eggs" from [says] into "Buy eggs" or "Buy 6 eggs". Only for words the item already has. */
    fun withAmounts(text: String, says: String): String = amount.findAll(says).fold(text) { left, match ->
        val (number, thing) = match.destructured
        val word = Regex("(?:\\b\\d{1,4}\\s+)?\\b(\\p{L}+)").findAll(left).firstOrNull { sameWord(it.groupValues[1].lowercase(), thing.lowercase()) }
        if (word == null) left else left.replaceRange(word.range, "$number ${word.groupValues[1]}")
    }

    private val joiners = Regex("\\s*(?:[,.;](?!\\d)|\\b(?:and|also|plus)\\b)[\\s,]*(?:(?:also|and|then|plus)\\b\\s*)*", RegexOption.IGNORE_CASE)

    /**
     * Parts of a phrase about [item] that are really about something else, so they can't disappear inside its update:
     * "haircut is Friday now and buy gel" gives "buy gel".
     */
    fun separateThings(says: String, item: Item): List<String> {
        val own = naming(item.text)
        fun isAbout(part: String) = naming(part).any { word -> own.any { sameWord(it, word) } }
        val parts = says.split(joiners).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2 || parts.none(::isAbout)) return emptyList()
        // "no dentist today, moved to tomorrow": the second part names nothing, so it belongs to the first.
        return parts.filter { naming(it).isNotEmpty() && !isAbout(it) }
    }

    private val clauseEnd = Regex("\\s*(?:[,;.](?!\\d)|&|\\b(?:and|but|also|plus|then)\\b)[\\s,]*(?:(?:also|and|then|plus|but)\\b\\s*)*", RegexOption.IGNORE_CASE)

    /** Words that need a "what": "starts Friday and ends Sunday" is one thing. */
    private val needsMore = "start starts end ends finish finishes begin begins leave leaves back return returns arrive arrives open opens close closes".split(" ").toSet()

    /** "Research plants today FOR my project in 3 weeks" */
    private const val LINK = "(?:for|because|cos|coz|cuz|bc|since|before|as)"
    private const val IT = "(?:its|it['’]s|it\\s+is|which\\s+is|thats|that['’]s|that\\s+is)"
    private val link = Regex("\\s+$LINK\\s+|\\s+(?=$IT\\s+due\\b)", RegexOption.IGNORE_CASE)
    private val startsLinked = Regex("^$LINK\\s+", RegexOption.IGNORE_CASE)
    private val eventLeadIn = Regex(
        "^(?:(?:(?:i|we)\\s+(?:have|got|have\\s+got)|(?:ive|i['’]ve|weve|we['’]ve)\\s+got|im|i['’]m|i\\s+am|were|we['’]re|theres|there['’]s|there\\s+is|its|it['’]s|it\\s+is)\\s+)?" +
            "(?:going\\s+(?:to\\s+)?)?(?:(?:my|the|a|an|our|this|some)\\s+)?",
        RegexOption.IGNORE_CASE,
    )
    private val due = Regex("\\bdue\\b", RegexOption.IGNORE_CASE)

    /** Things that get handed in, so a date on one is when it's due. */
    private val handedIn = "project homework essay assignment report coursework worksheet poster".split(" ").toSet()

    /** "Pack a bag tonight for school tomorrow" is one job. School isn't a thing to save. */
    private val notThings = "school work mum mom dad nan gran grandma grandad grandpa sister brother sis bro him me us everyone someone".split(" ").toSet()

    /** "for my project" becomes "Project due", and "because the play is" becomes "Play". */
    private fun eventName(clause: String, rest: String): String {
        val name = rest.trim().replace(startsLinked, "").replace(eventLeadIn, "").trim()
        val handIn = due.containsMatchIn(clause) || NoteWords.tokens(name).lastOrNull() in handedIn
        return if (handIn && !due.containsMatchIn(name)) "$name due" else name
    }

    /** "Its due", with nothing to say what. [rest] is [clause] without its date. */
    private fun onlySaysDue(clause: String, rest: String) = due.containsMatchIn(clause) && naming(rest).all { it == "due" }

    /** "Finish my english essay" is about "english essay". */
    private fun whatIsDue(job: String): String? =
        withoutLeadIn(job.trim()).substringAfter(' ', "").trim().replace(eventLeadIn, "").takeIf { naming(it).isNotEmpty() }?.let { "$it due" }

    /** Cuts a job from the thing it's for, but only when each has its own day. */
    private fun cutAtLink(clause: String, parser: WhenParser): List<String> {
        for (cut in link.findAll(clause)) {
            val job = clause.substring(0, cut.range.first)
            val event = clause.substring(cut.range.last + 1)
            val now = parser.find(job)
            val later = parser.find(event)
            if (now.date == null || later.date == null || now.date == later.date || later.repeat != null || naming(now.rest).isEmpty()) continue
            val names = naming(later.rest)
            if (onlySaysDue(event, later.rest) || names.any { it !in needsMore && it !in notThings }) return listOf(job, "for $event")
        }
        return listOf(clause)
    }

    /**
     * A change to [item] that also says what it's for, on another day: "poster is saturday for my project in 2 weeks".
     * First the part about [item], then the other part.
     */
    fun changeAndEvent(says: String, item: Item, parser: WhenParser): Pair<String, String>? {
        val (job, event) = cutAtLink(says, parser).takeIf { it.size == 2 } ?: return null
        val own = naming(item.text) - "due"
        val (inJob, inEvent) = listOf(job, event).map { part -> naming(part).let { words -> own.filter { word -> words.any { sameWord(it, word) } } } }
        if (own.isEmpty() || own.any { it !in inJob && it !in inEvent }) return null
        return if (inJob.size >= inEvent.size) job to event else event to job
    }

    /**
     * Takes apart one new thing that is really several: "bins tomorrow and tonight but the truck comes in 3 days" is two
     * bin reminders and a truck, and "research plants today for my project in 3 weeks" is a job and a due date.
     * Only splits where the pieces have different days, so ordinary "and"s and "for"s are left alone.
     * [names] are what the AI called things in these words. They are used where they fit.
     */
    fun severalDays(add: Action.Add, parser: WhenParser, names: List<String> = listOf(add.text)): List<Action.Add> {
        val whole = parser.find(add.says)
        if ((whole.repeat?.days?.size ?: 0) > 1 || parser.corrected(add.says) != null) return listOf(add)
        // The AI already cut it: "for my project in 3 weeks" came as its own thing.
        if (startsLinked.containsMatchIn(add.says.trim()) && whole.date != null && naming(whole.rest).any { it !in needsMore && it !in notThings }) {
            val name = eventName(add.says, whole.rest)
            return listOf(Action.Add(name, name, "", whole))
        }
        class Piece(val words: String, val times: MutableList<FoundWhen>)
        val pieces = mutableListOf<Piece>()
        for (clause in add.says.split(clauseEnd).map { it.trim() }.filter { it.isNotEmpty() }.flatMap { cutAtLink(it, parser) }) {
            val found = parser.find(clause)
            val named = naming(found.rest).any { it !in needsMore }
            val before = pieces.lastOrNull()
            if (onlySaysDue(clause, found.rest) && found.date != null && before != null && before.times.isNotEmpty()) {
                pieces += Piece(whatIsDue(before.words) ?: return listOf(add), mutableListOf(found))
                continue
            }
            if (!named && naming(found.rest).isNotEmpty()) return listOf(add)
            val words = if (startsLinked.containsMatchIn(clause)) eventName(clause, found.rest) else found.rest
            when {
                // After something with a day, something without one is separate: "bins tomorrow and buy milk".
                found.date == null -> if (named) pieces += Piece(words, if (pieces.isEmpty()) mutableListOf() else mutableListOf(found))
                !named -> before?.times?.add(found) ?: return listOf(add)
                before?.times?.isEmpty() == true -> return listOf(add)
                else -> pieces += Piece(words, mutableListOf(found))
            }
        }
        if (pieces.sumOf { it.times.mapNotNull { time -> time.date }.distinct().size } < 2 || pieces.any { it.times.isEmpty() }) return listOf(add)
        // "Research plants for project in 3 weeks" is also a name for just "Research plants".
        val known = names.flatMap { name -> listOf(name) + link.findAll(name).map { name.substring(0, it.range.first) } }.map { withoutLeadIn(parser.find(it).rest) }
        return pieces.flatMap { piece ->
            val own = naming(piece.words)
            val name = known.find { name -> naming(name).let { it.size == own.size && it.all { w -> own.any { o -> sameWord(w, o) } } } }
            // "Saturday and Sunday at 10" is 10 on both days.
            val shared = piece.times.last()
            piece.times.map { time ->
                val at = if (time.time == null && time.part == null) time.copy(time = shared.time, end = shared.end, part = shared.part.takeIf { piece.times.size == 1 }) else time
                Action.Add(piece.words, name.orEmpty(), "", at)
            }
        }
    }

    /** True when each side names something the other doesn't. */
    private fun different(a: List<String>, b: List<String>): Boolean {
        fun missing(from: List<String>, other: List<String>) =
            from.any { word -> common.none { sameWord(it, word) } && other.none { sameWord(it, word) } }
        return missing(a, b) && missing(b, a)
    }

    private data class Score(val shared: Int, val coverage: Double) : Comparable<Score> {
        override fun compareTo(other: Score) = compareValuesBy(this, other, { it.shared }, { it.coverage })
    }

    private fun score(item: Item, words: List<String>): Score {
        val own = naming(item.text)
        val shared = own.count { mine -> words.any { sameWord(mine, it) } }
        return Score(shared, if (own.isEmpty()) 0.0 else shared.toDouble() / own.size)
    }

    /** Up to 8 saved items that might be meant: the ones that share words, then the newest. Newest first. */
    fun candidates(dump: String, saved: List<Item>): List<Item> {
        val open = saved.filterNot { it.done }
        val newest = open.withIndex().sortedWith(compareByDescending<IndexedValue<Item>> { it.value.changedAt }.thenByDescending { it.index }).map { it.value }
        val words = naming(dump)
        val related = newest.filter { score(it, words).shared > 0 }.sortedByDescending { score(it, words) }
        val picked = (related.take(MAX_RELATED) + newest + related).distinctBy { it.id }.take(MAX_CANDIDATES)
        return newest.filter { it in picked }
    }

    sealed interface Meant {
        data class Clear(val item: Item) : Meant
        /** Two or more items fit equally well. */
        data object Unclear : Meant
        /** The words name something, but nothing saved matches it. */
        data object NothingSaved : Meant
    }

    /** Which one saved item [words] are about, judged without the AI. */
    fun meant(words: String, saved: List<Item>, today: LocalDate, found: FoundWhen): Meant {
        val open = saved.filterNot { it.done }
        val named = naming(words)
        val scored = open.map { it to score(it, named) }.filter { it.second.shared > 0 }
        if (scored.isEmpty()) {
            if (named.isNotEmpty()) return Meant.NothingSaved
            // "actually make it 7": can only mean the thing from the latest dump.
            val newest = open.maxOfOrNull { it.changedAt } ?: return Meant.NothingSaved
            val latest = open.filter { it.changedAt == newest }
            val fitting = latest.filter { if (found.time != null || found.shiftMinutes != null) it.time != null else it.hasWhen }.ifEmpty { latest }
            return fitting.singleOrNull()?.let { Meant.Clear(it) } ?: Meant.Unclear
        }
        val best = scored.maxOf { it.second }
        val top = scored.filter { it.second.compareTo(best) == 0 }.map { it.first }
        if (top.size == 1) {
            // "maths homework is due Monday" isn't about the English homework, even if that's the only one saved.
            // Swapping a detail ("not red paint, blue") is allowed to differ, as long as it isn't also moving a date.
            val swapping = found.isEmpty && swapWords.containsMatchIn(words)
            return if (!swapping && different(named, naming(top.single().text))) Meant.NothingSaved else Meant.Clear(top.single())
        }
        // Same name twice: a mentioned day can still tell them apart ("tomorrow's dentist is cancelled").
        val sameDay = top.filter { it.date != null && it.date in WhenParser(today.atStartOfDay()).dates(words) }
        return sameDay.singleOrNull()?.let { Meant.Clear(it) } ?: Meant.Unclear
    }
}
