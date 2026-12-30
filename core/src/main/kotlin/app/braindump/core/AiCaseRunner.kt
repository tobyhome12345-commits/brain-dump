package app.braindump.core

import kotlinx.coroutines.CancellationException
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

        val kept = keeps.all { id -> items.find { it.id == id } == saved.find { it.id == id } }
        val changed = changes.all { (id, line) -> items.find { it.id == id }?.let { fits(it, line) } == true }
        val gone = savedIds.none { id -> id !in keeps && id !in changes && items.any { it.id == id } }
        val added = adds.all { line -> fresh.indexOfFirst { fits(it, line) }.let { at -> at >= 0 && fresh.removeAt(at) != null } } && fresh.isEmpty()
        return AiCaseResult(
            case = case,
            passed = error == null && kept && changed && gone && added,
            got = items.map { (if (it.id in savedIds) it.id.drop(1) + if (it == saved.find { s -> s.id == it.id }) "= " else "> " else "") + show(it) },
            saved = items.map(::describe),
            shouldBe = case.expect.filterNot { it.endsWith("=") }.map { describe(item(it.substringAfter('>'))) },
            replies = replies,
            error = error,
            harmed = !kept || changes.keys.any { id -> items.none { it.id == id } },
            millis = millis,
        )
    }

    private fun item(line: String): Item {
        val (kind, text, day, time) = line.split("|")
        return Item(kindOf(kind), text.substringBefore(" ~ "), date = dayOf(day), time = timeOf(time), part = partOf(time))
    }

    private fun fits(item: Item, line: String): Boolean {
        val (kind, texts, day, time) = line.split("|")
        return item.category == kindOf(kind) && item.date == dayOf(day) && item.time == timeOf(time) && item.part == partOf(time) &&
            texts.split(" ~ ").any { plain(it) == plain(item.text) }
    }

    /** Capitals, punctuation and "the" don't make an answer wrong. Any other word does. */
    private fun plain(text: String) = NoteWords.tokens(text).filter { it !in setOf("a", "an", "the", "my") }

    private fun kindOf(kind: String) = Category.entries.first { it.name.startsWith(kind) }
    private fun dayOf(day: String): LocalDate? = day.toLongOrNull()?.let { AiCase.NOW.toLocalDate().plusDays(it) }
    private fun partOf(time: String) = time.takeIf { it.length > 1 && it.none(Char::isDigit) }
    private fun timeOf(time: String): ClockTime? {
        if (time.none(Char::isDigit)) return null
        val (hour, minute) = time.removeSuffix("?").split(":").map { it.toInt() }
        return if (time.endsWith("?")) ClockTime(hour, minute, false) else LocalTime.of(hour, minute).let { ClockTime(it.hour, it.minute, true) }
    }

    companion object {
        private fun describe(item: Item): String {
            val list = when (item.category) {
                Category.TODO -> "To-do"
                Category.IDEA -> "Idea"
                Category.REMINDER -> "Reminder"
            }
            return "$list: " + listOfNotNull(item.text, WhenText.inSentence(item, AiCase.NOW.toLocalDate())).joinToString(", ")
        }

        fun show(item: Item): String = "${item.category.name.first()}|${item.text}" +
            (WhenText.full(item, AiCase.NOW.toLocalDate())?.let { "|$it" } ?: "")
    }
}
