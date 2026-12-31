package app.braindump.core

import java.time.LocalDateTime

/**
 * Turns a dump into changes to the saved items: pick related items, ask the AI, check, retry once, give up with a clear error.
 * It only works on copies. Nothing is saved here.
 */
class Sorter(
    private val ai: TextAi,
    private val dayFirst: Boolean = true,
    private val clock: () -> LocalDateTime = LocalDateTime::now,
) {
    /** [dumpNumber] marks which items this dump touched, so "actually make it 7" can find the newest one. */
    suspend fun sort(
        note: String,
        saved: List<Item>,
        dumpNumber: Long,
        onPart: (part: Int, total: Int) -> Unit = { _, _ -> },
    ): DumpResult {
        val now = clock()
        val lists = ListTalk(dumpNumber, now.toLocalDate(), WhenParser(now, dayFirst)).read(note, saved)
        val parts = TextSplitter.split(lists.rest)
        var items = lists.items
        val touched = lists.changes.toMutableList()
        val covered = mutableListOf<String>()
        parts.forEachIndexed { index, part ->
            onPart(index + 1, parts.size)
            val done = sortOrSplit(part, items, dumpNumber, now)
            items = done.items
            touched += done.changes
            covered += done.covered
            // Small models skip things. Ask once more about only the bits that were skipped.
            val skipped = LeftOut.find(part, done.covered)
            if (skipped.isEmpty()) return@forEachIndexed
            val again = try {
                sortPart(skipped.joinToString(". "), items, dumpNumber, now)
            } catch (_: BadReplyException) {
                return@forEachIndexed // Still skipped, so the person is told about it.
            }
            items = again.items
            touched += again.changes
            covered += again.covered
        }
        return DumpResult(items, summary(saved, items, touched), lists.reasons + LeftOut.find(lists.rest, covered))
    }

    /** If the AI can't answer for the whole part, it gets one sentence at a time, so one hard bit doesn't block the others. */
    private suspend fun sortOrSplit(part: String, saved: List<Item>, dumpNumber: Long, now: LocalDateTime): PartDone {
        val problem = try {
            return sortPart(part, saved, dumpNumber, now)
        } catch (e: BadReplyException) {
            e
        }
        val sentences = part.split(SENTENCES).filter { it.isNotBlank() }
        if (sentences.size < 2) throw problem
        var items = saved
        val done = sentences.mapNotNull { sentence ->
            try {
                sortPart(sentence.trim(), items, dumpNumber, now).also { items = it.items }
            } catch (_: BadReplyException) {
                null // Not covered, so the person is told about it.
            }
        }
        if (done.isEmpty()) throw problem
        return PartDone(items, done.flatMap { it.changes }, done.flatMap { it.covered })
    }

    private companion object {
        val SENTENCES = Regex("(?<=[.!?])\\s+|\\n+")
    }

    private class PartDone(val items: List<Item>, val changes: List<Change>, val covered: List<String>)

    private suspend fun sortPart(note: String, saved: List<Item>, dumpNumber: Long, now: LocalDateTime): PartDone {
        val candidates = Matcher.candidates(note, saved)
        val today = now.toLocalDate()
        fun use(reply: String): PartDone {
            val parser = WhenParser(now, dayFirst)
            val read = ReplyReader.read(reply, note, candidates)
            val actions = read.flatMap { action ->
                if (action is Action.Add) {
                    // The AI may give two things but quote the whole sentence for both. Then it only needs taking apart once.
                    val same = read.filterIsInstance<Action.Add>().filter { it.says.equals(action.says, ignoreCase = true) }
                    val several = Matcher.severalDays(action, parser, same.map { it.text })
                    return@flatMap if (several.size > 1 && same.first() !== action) emptyList() else several
                }
                val item = action.savedItem ?: return@flatMap listOf(action)
                if (action is Action.Update) {
                    // The event's day must never end up on the job.
                    val (job, event) = Matcher.changeAndEvent(action.says, item, parser) ?: (null to "")
                    if (job != null) return@flatMap listOf(Action.Update(job, item, "", "")) + Matcher.severalDays(Action.Add(event, "", ""), parser)
                }
                val extras = Matcher.separateThings(action.says, item)
                if (extras.isEmpty()) return@flatMap listOf(action)
                // Two things glued together. The second one becomes its own action, in the person's own words.
                val rest = action.without(extras)
                // "dentist and optician are tomorrow": tomorrow is about both.
                val shared = parser.find(rest.says).isEmpty && !Matcher.saysCancelled(rest.says) && extras.any { !parser.find(it).isEmpty }
                listOf(if (shared) action else rest) + extras.mapNotNull { extra ->
                    val known = candidates.find { Matcher.sameThing(it.text, parser.find(extra).rest) }
                    when {
                        known == null -> Action.Add(extra, "", "")
                        read.any { it.savedItem?.id == known.id } -> null
                        else -> Action.Update(extra, known, "", "")
                    }
                }
            }
            val applier = Applier(saved, dumpNumber, now, dayFirst, reply)
            actions.forEach(applier::apply)
            return PartDone(applier.items, applier.changes, read.flatMap { listOf(it.says, (it as? Action.Add)?.text.orEmpty()) })
        }
        val problem = try {
            return use(ai.generate(Prompt.request(note, candidates, today), attempt = 0))
        } catch (e: BadReplyException) {
            e.problem
        }
        return use(ai.generate(Prompt.request(note, candidates, today, problem), attempt = 1))
    }

    /** One line per item for the whole dump, even if two parts of a long ramble touched the same thing. */
    private fun summary(before: List<Item>, after: List<Item>, touched: List<Change>): List<Change> {
        val old = before.associateBy { it.id }
        val new = after.associateBy { it.id }
        return touched.map { (it.before ?: it.after)!!.id }.distinct().mapNotNull { id ->
            val was = old[id]
            val now = new[id]
            when {
                was == null && now == null -> null
                was == null -> Change(ChangeKind.ADDED, null, now)
                now == null -> Change(ChangeKind.REMOVED, was, null)
                was == now -> Change(ChangeKind.ALREADY_SAVED, was, now)
                else -> Change(ChangeKind.UPDATED, was, now)
            }
        }
    }
}

/** Checks each action against the person's own words, then applies it to a copy of the list. */
private class Applier(
    private val saved: List<Item>,
    private val dumpNumber: Long,
    private val now: LocalDateTime,
    dayFirst: Boolean,
    private val reply: String,
) {
    var items = saved
        private set
    val changes = mutableListOf<Change>()
    private val parser = WhenParser(now, dayFirst)
    private val changedIds = mutableSetOf<String>()

    private fun bad(problem: String): Nothing = throw BadReplyException(problem, reply)

    fun apply(action: Action) {
        val found = whenIn(action)
        val meant = Matcher.meant(action.says, saved, now.toLocalDate(), found)
        when (action) {
            is Action.Add -> add(action, found, meant)
            is Action.Update -> when (meant) {
                is Matcher.Meant.Clear -> {
                    val item = agreed(action.says, action.item, meant)
                    update(item, if (item == action.item) action.text else "", newest(found, action.says, item), action.says)
                }
                Matcher.Meant.Unclear -> addWords(action.says, found, action.text)
                Matcher.Meant.NothingSaved -> addWords(action.says, found, action.text)
            }
            is Action.Remove -> when (meant) {
                is Matcher.Meant.Clear -> {
                    val item = agreed(action.says, action.item, meant)
                    if (!Matcher.saysCancelled(action.says) || parser.dates(action.says).size > 1) {
                        // "Not today, doing it tomorrow" is a move, never a cancellation.
                        val moved = newest(found, action.says, item)
                        if (moved.isEmpty) bad("\"${action.says}\" does not say it is cancelled, so it must be an UPDATE")
                        return update(item, "", moved, action.says)
                    }
                    changeOnce(item)
                    items = items.filterNot { it.id == item.id }
                    changes += Change(ChangeKind.REMOVED, item, null)
                }
                else -> addWords(action.says, found)
            }
        }
    }

    /** The AI and the code must both think it's the same saved item, or nothing is touched. */
    private fun agreed(says: String, picked: Item, meant: Matcher.Meant.Clear): Item {
        // "dads flu jab" names all of "Flu jab for Dad". A small model may still pick plain "Flu jab", which fits less well.
        val exact = covers(Matcher.naming(says).toList(), wordsOf(meant.item).toList()) && covers(wordsOf(meant.item).toList(), wordsOf(picked).toList())
        if (exact && wordsOf(meant.item).size > wordsOf(picked).size) return meant.item
        // The AI picked something the words don't mention at all, and they do name all of this one.
        val picksNothing = wordsOf(picked).none { word -> Matcher.naming(says).any { Matcher.sameWord(it, word) } }
        if (picksNothing && covers(Matcher.naming(says), wordsOf(meant.item))) return meant.item
        // "make it 7" names nothing, so there is nothing to disagree about: "it" is whatever was dumped last.
        if (meant.item.id != picked.id && Matcher.naming(says).isNotEmpty()) bad("\"$says\" is not about \"${picked.text}\"")
        return meant.item
    }

    private fun wordsOf(item: Item) = Matcher.naming(item.text)
    private fun covers(all: List<String>, some: List<String>) = some.isNotEmpty() && some.all { word -> all.any { Matcher.sameWord(it, word) } }

    /** "Can't do Monday, doing Friday" mentions two days. The new one is the one that isn't saved already. */
    private fun newest(found: FoundWhen, says: String, item: Item): FoundWhen {
        val dates = parser.dates(says)
        if (found.repeat != null || parser.corrected(says) != null) return found
        if (dates.size < 2 || (found.date != null && found.date != item.date)) return found
        return found.copy(date = (dates - setOfNotNull(item.date)).singleOrNull() ?: found.date)
    }

    /** The AI picks out the words. Code reads them, and looks at the whole phrase for anything the AI missed. */
    private fun whenIn(action: Action): FoundWhen {
        (action as? Action.Add)?.known?.let { return it }
        parser.corrected(action.says)?.let { return it }
        val picked = when (action) {
            is Action.Add -> action.whenWords
            is Action.Update -> action.whenWords
            is Action.Remove -> ""
        }
        val fromAi = if (picked.isBlank()) FoundWhen(rest = "") else parser.find(picked, onlyWhenWords = true)
        val fromPhrase = parser.find(action.says)
        if (fromAi.isEmpty) return fromPhrase
        val clock = clockOf(fromAi, fromPhrase)
        // The AI sometimes drops the "every", and then "mon and thurs" looks like one Monday.
        if (fromPhrase.repeat != null && fromAi.repeat == null) return fromPhrase.withClockOf(clock)
        return fromAi.copy(
            // The AI sometimes drops a word: "5 days" instead of "in 5 days".
            date = fromAi.date ?: fromPhrase.date,
            time = clock.time,
            end = clock.end,
            lead = fromAi.lead ?: fromPhrase.lead,
            part = fromAi.part ?: fromPhrase.part,
            repeat = fromAi.repeat ?: fromPhrase.repeat,
        )
    }

    private fun FoundWhen.withClockOf(other: FoundWhen) = copy(time = other.time, end = other.end)

    /** Which of the two to believe about the time. The AI sometimes copies only one half of "5am to 10am". */
    private fun clockOf(fromAi: FoundWhen, fromPhrase: FoundWhen): FoundWhen {
        fun same(a: ClockTime?, b: ClockTime?) = a != null && b != null && a.hour % 12 == b.hour % 12 && a.minute == b.minute
        val half = fromAi.end == null && fromPhrase.end != null && (same(fromAi.time, fromPhrase.time) || same(fromAi.time, fromPhrase.end))
        // "Moved from 5pm to 7pm" only looks like a start and an end when "moved" is missing.
        val notARange = fromAi.end != null && fromPhrase.end == null && fromPhrase.time != null
        return if (fromAi.time == null || half || notARange) fromPhrase else fromAi
    }

    private fun add(action: Action.Add, found: FoundWhen, meant: Matcher.Meant) {
        // If the AI's name for it loses a detail or adds one, the person's own words are better.
        val lost = Matcher.naming(parser.find(action.says).rest).any { word -> Matcher.naming(action.text).none { Matcher.sameWord(it, word) } }
        val text = clean(Matcher.withoutLeadIn(if (action.text.isBlank() || lost) action.says else action.text))
        if (Matcher.naming(text).isEmpty()) bad("\"${action.text}\" does not make sense by itself")
        val clear = (meant as? Matcher.Meant.Clear)?.item
        if (clear != null && Matcher.saysChanged(action.says) && !found.isEmpty) {
            // The words name all of the saved thing and give it a new time, so it can only be a move.
            if (covers(Matcher.naming(action.says), wordsOf(clear)) && !Matcher.saysCancelled(action.says)) {
                return update(clear, "", newest(found, action.says, clear), action.says)
            }
            bad("\"${action.says}\" changes the saved thing \"${clear.text}\", so it must be an UPDATE")
        }
        if (clear != null && Matcher.saysCancelled(action.says)) {
            bad("\"${action.says}\" is about the saved thing \"${clear.text}\", so it must be a REMOVE")
        }
        val same = items.firstOrNull { !it.done && Matcher.sameThing(it.text, text) }
        if (same != null) {
            val adds = (found.date != null && same.date == null) || (found.time != null && same.time == null) ||
                (found.end != null && same.end == null) || (found.repeat != null && same.repeat == null)
            val clashes = (found.date != null && same.date != null && found.date != same.date) ||
                (found.time != null && same.time != null && found.time.following(same.time) != same.time) ||
                (found.end != null && same.end != null && found.end.following(same.end) != same.end) ||
                (found.repeat != null && same.repeat != null && found.repeat != same.repeat)
            if (!clashes) {
                if (adds) update(same, same.text, found, action.says) else changes += Change(ChangeKind.ALREADY_SAVED, same, same)
                return
            }
        }
        insert(text, found)
    }

    /** It isn't clear which saved item was meant, so nothing is changed and the person's own words are kept. */
    private fun addWords(words: String, found: FoundWhen, name: String = "") {
        if (parser.corrected(words) != null) {
            // "Wait no dentist tomorrow, its now Friday", with no dentist saved: that's a dentist on Friday.
            val thing = parser.find(Matcher.withoutWaitNo(words).substringBefore(',')).rest
            if (Matcher.naming(thing).isNotEmpty()) return insert(clean(thing), found)
        }
        // "Dentist moved to Friday" only makes sense whole. "Bin night tomorrow" is just a normal new item.
        val whole = Matcher.saysChanged(words) || Matcher.saysCancelled(words)
        if (whole) return insert(words.trim().trim(',', '.', ';').replaceFirstChar(Char::uppercase), found)
        for (add in Matcher.severalDays(Action.Add(words, name, ""), parser)) {
            insert(clean(add.text.takeIf { add.known != null && it.isNotBlank() } ?: Matcher.withoutLeadIn(add.says)), add.known ?: found)
        }
    }

    private fun insert(text: String, found: FoundWhen) {
        val item = Item(
            text = text, date = found.date, time = found.time, end = found.end,
            part = found.part, lead = found.lead, repeat = found.repeat, changedAt = dumpNumber,
        )
        if (items.any { !it.done && it.date == item.date && it.time == item.time && it.end == item.end && Matcher.sameThing(it.text, text) }) return
        items = items + item
        changes += Change(ChangeKind.ADDED, null, item)
    }

    /** Changes only what was mentioned. */
    private fun update(item: Item, newText: String, found: FoundWhen, says: String) {
        changeOnce(item)
        var after = item
        if (found.shiftMinutes != null) after = after.shifted(found.shiftMinutes) ?: after
        found.date?.let { after = after.copy(date = it) }
        if (found.repeat != null) {
            after = after.copy(repeat = found.repeat)
        } else if (found.date != null && item.repeat?.days?.size == 1) {
            // Something that is every Friday, moved to Thursday, is now every Thursday.
            after = after.copy(repeat = item.repeat.copy(days = setOf(found.date.dayOfWeek.value)))
        }
        // "Swim goes on until 8": only the end is new.
        val newEnd = found.time.takeIf { found.lead == "until" && found.date == null && item.time != null && !Matcher.saysMoved(says) }
        if (newEnd != null) {
            after = after.copy(end = newEnd.after(item.time!!))
        } else if (found.time != null) {
            val start = found.time.following(item.time)
            after = if (found.end == null) after.startingAt(start) else after.copy(time = start, end = found.end.after(start), part = null)
        }
        if (found.part != null && item.time == null) after = after.copy(part = found.part)
        if (!found.isEmpty && newEnd == null) after = after.copy(lead = found.lead)

        val aiText = clean(newText)
        // "make that 12 eggs": the amount is a detail the AI often forgets to copy.
        val text = if (found.isEmpty && Matcher.sameThing(item.text, aiText)) Matcher.withAmounts(item.text, says) else aiText
        val oldWords = Matcher.naming(item.text)
        val newWords = Matcher.naming(text)
        val keepsOld = oldWords.all { old -> newWords.any { Matcher.sameWord(old, it) } }
        // A new time isn't a reason to rename something, unless the new name only adds to the old one.
        val rename = newWords.isNotEmpty() && !Matcher.sameThing(item.text, text) && (found.isEmpty || keepsOld)
        if (rename) after = after.copy(text = text)
        if (after == item) {
            if (Matcher.saysChanged(says) && found.isEmpty) bad("the UPDATE of \"${item.text}\" did not change anything. Put the new detail from \"$says\" in \"text\"")
            changes += Change(ChangeKind.ALREADY_SAVED, item, item)
            return
        }
        after = after.copy(changedAt = dumpNumber)
        items = items.map { if (it.id == item.id) after else it }
        changes += Change(ChangeKind.UPDATED, item, after)
    }

    private fun changeOnce(item: Item) {
        if (!changedIds.add(item.id)) bad("two actions changed \"${item.text}\". Use one action for one thing")
    }

    /** The date and time are stored separately, so they don't belong in the text as well. */
    private fun clean(text: String): String {
        val rest = parser.find(text).rest
        return (if (Matcher.naming(rest).isEmpty()) text else rest).trim().trimEnd('.', ',', ';').replaceFirstChar(Char::uppercase)
    }
}
