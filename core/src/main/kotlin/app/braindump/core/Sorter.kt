package app.braindump.core

/** Runs a ramble through the AI: split, ask, check, retry once, give up with a clear error. */
class Sorter(private val ai: TextAi) {

    suspend fun sort(text: String, onPart: (part: Int, total: Int) -> Unit = { _, _ -> }): SortResult {
        val parts = TextSplitter.split(text)
        val all = mutableListOf<SortedItem>()
        parts.forEachIndexed { index, part ->
            onPart(index + 1, parts.size)
            all += sortPart(part)
        }
        val items = all.distinctBy { it.text.lowercase() }
        return SortResult(items, LeftOut.find(text, items.map { it.text }))
    }

    private suspend fun sortPart(notes: String): List<SortedItem> {
        val first = ai.generate(Prompt.user(notes), attempt = 0)
        val problem = try {
            return ReplyChecker.check(first, notes)
        } catch (e: BadReplyException) {
            e.problem
        }
        val second = ai.generate(Prompt.retry(notes, problem), attempt = 1)
        return ReplyChecker.check(second, notes)
    }
}
