package app.braindump.core

import kotlinx.coroutines.CancellationException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

data class AiCaseResult(
    val case: AiCase,
    val passed: Boolean,
    /** What was saved at the end, in the same style as [AiCase.expect]. */
    val got: List<String>,
    /** The same, in plain words for people. */
    val saved: List<String>,
    val shouldBe: List<String>,
    val replies: List<String>,
    val error: String?,
    /** A saved item that should have been left alone was changed or removed. */
    val harmed: Boolean,
    val millis: Long,
)

/** Runs [AiCase]s through the same [Sorter] the app uses, on made-up items. It never sees the real ones. */
class AiCaseRunner(private val ai: TextAi) {
    suspend fun run(case: AiCase): AiCaseResult {
        val replies = mutableListOf<String>()
        val listening = object : TextAi {
            override suspend fun generate(request: AiRequest, attempt: Int) = ai.generate(request, attempt).also { replies += it }
        }
        val sorter = Sorter(listening) { AiCase.NOW }
        val saved = case.saved.mapIndexed { i, line -> item(line).copy(id = "s${i + 1}", changedAt = i + 1L) }
        var items = saved
        var error: String? = null
        val began = System.nanoTime()
        try {
            case.dumps.forEachIndexed { i, dump -> items = sorter.sort(dump, items, 100L + i).items }
            if (case.lists.isNotEmpty()) items = Filer(listening).file(items)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        }
        val millis = (System.nanoTime() - began) / 1_000_000

        val keeps = case.expect.filter { it.matches(Regex("\\d+=")) }.map { "s${it.dropLast(1)}" }
        val changes = case.expect.filter { Regex("^\\d+>").containsMatchIn(it) }.associate { "s${it.substringBefore('>')}" to it.substringAfter('>') }
        val adds = case.expect.filterNot { Regex("^\\d+[=>]").containsMatchIn(it) }
        val savedIds = saved.map { it.id }.toSet()
        val fresh = items.filter { it.id !in savedIds }.toMutableList()

        val kept = keeps.all { id ->
            val was = saved.first { it.id == id }
            // Being taken out of a list counts as touched, but not as changed.
            items.find { it.id == id }?.let { if (it.list != was.list && was.list != null) it.copy(changedAt = was.changedAt) else it }?.let(::plainly) == plainly(was)
        }
        val listed = case.lists.isEmpty() || listsFit(case.lists, items, saved)
        val changed = changes.all { (id, line) -> items.find { it.id == id }?.let { fits(it, line) } == true }
        val gone = savedIds.none { id -> id !in keeps && id !in changes && items.any { it.id == id } }
        val added = adds.all { line -> fresh.indexOfFirst { fits(it, line) }.let { at -> at >= 0 && fresh.removeAt(at) != null } } && fresh.isEmpty()
        return AiCaseResult(
            case = case,
            passed = error == null && listed && kept && changed && gone && added,
            got = items.map { (if (it.id in savedIds) it.id.drop(1) + if (plainly(it) == saved.find { s -> s.id == it.id }?.let(::plainly)) "= " else "> " else "") + show(it) },
            saved = items.map { describe(it) },
            shouldBe = case.expect.filterNot { it.endsWith("=") }.map { describe(item(it.substringAfter('>'))) } +
                listOfNotNull(case.lists.takeIf { it.isNotEmpty() }?.let { "Same list (+) or different lists (;): $it" }),
            replies = replies,
            error = error,
            harmed = !kept || changes.keys.any { id -> items.none { it.id == id } },
            millis = millis,
        )
    }

    private fun item(line: String): Item {
        val parts = line.split("|")
        val (_, text, day, time) = parts
        return Item(
            text.substringBefore(" ~ "), date = dayOf(day), time = timeOf(time), end = endOf(time), part = partOf(time),
            repeat = repeatOf(day), list = parts.getOrNull(4),
        )
    }

    private fun fits(item: Item, line: String): Boolean {
        val (_, texts, day, time) = line.split("|")
        return item.date == dayOf(day) && item.time == timeOf(time) && item.end == endOf(time) && item.part == partOf(time) &&
            item.repeat == repeatOf(day) &&
            texts.split(" ~ ").any { plain(it) == plain(item.text) }
    }

    /** Capitals, punctuation and "the" don't make an answer wrong. Any other word does. */
    private fun plain(text: String) = NoteWords.tokens(text).filter { it !in setOf("a", "an", "the", "my") }

    /** `*fri`, `*mon,thu`, `*day`, `*2week` or `*year/5` */
    private fun repeatOf(day: String): Repeat? {
        val words = day.substringAfter('*', "").ifEmpty { return null }
        val unit = words.substringBefore('/').trimStart { it.isDigit() }
        val interval = words.takeWhile(Char::isDigit).ifEmpty { "1" }.toInt()
        val every = Every.entries.find { it.name.equals(unit, ignoreCase = true) }
        val days = if (every != null) emptySet() else unit.split(",").map { d -> DayOfWeek.entries.first { it.name.lowercase().startsWith(d) }.value }.toSet()
        val until = words.substringAfter('/', "").toLongOrNull()?.let { Repeat.plus(AiCase.NOW.toLocalDate(), every!!, it) }
        return Repeat(every ?: Every.WEEK, interval, days, until)
    }

    /** A new list on a thing that had none isn't a change to the thing. */
    private fun plainly(item: Item) = item.copy(list = null, notLists = emptySet())

    private fun listsFit(rule: String, items: List<Item>, saved: List<Item>): Boolean {
        fun listOf(text: String) = items.single { Matcher.sameThing(it.text, text.trim()) || plain(it.text).containsAll(plain(text)) }.list
        val (single, together) = rule.split(";").map { it.trim() }.partition { '>' in it || '!' in it }
        val mayMove = single.map { it.substringBefore('>').substringBefore('!') }
        val moved = saved.any { old ->
            old.list != null && mayMove.none { Matcher.sameThing(it, old.text) } && items.find { it.id == old.id }?.list != old.list
        }
        if (moved || items.any { it.list == null }) return false
        val right = single.all { if ('>' in it) listOf(it.substringBefore('>')) == it.substringAfter('>') else listOf(it.substringBefore('!')) != it.substringAfter('!') }
        if (!right) return false
        val groups = together.map { group -> group.split("+").map(::listOf).distinct() }
        return groups.all { it.size == 1 } && groups.flatten().distinct().size == groups.size
    }

    private fun dayOf(day: String): LocalDate? = day.substringBefore('*').toLongOrNull()?.let { AiCase.NOW.toLocalDate().plusDays(it) }
    private fun partOf(time: String) = time.takeIf { it.length > 1 && it.none(Char::isDigit) }
    private fun endOf(time: String) = timeOf(time.substringAfter('-', ""))
    private fun timeOf(range: String): ClockTime? {
        val time = range.substringBefore('-')
        if (time.none(Char::isDigit)) return null
        val (hour, minute) = time.removeSuffix("?").split(":").map { it.toInt() }
        return if (time.endsWith("?")) ClockTime(hour, minute, false) else LocalTime.of(hour, minute).let { ClockTime(it.hour, it.minute, true) }
    }

    companion object {
        private fun describe(item: Item): String {
            val what = listOfNotNull(item.text, WhenText.inSentence(item, AiCase.NOW.toLocalDate())).joinToString(", ")
            return item.list?.let { "$it: $what" } ?: what
        }

        fun show(item: Item): String = item.text +
            (WhenText.full(item, AiCase.NOW.toLocalDate())?.let { "|$it" } ?: "") + (item.list?.let { "  [$it]" } ?: "")
    }
}
